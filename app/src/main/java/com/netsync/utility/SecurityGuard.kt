package com.netsync.utility

import android.util.Base64
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ProxyAuthCreds(
    val user: String,
    val pass: String,
    val requireAuth: Boolean
)

sealed class DestinationResult {
    data class Allowed(val address: InetAddress) : DestinationResult()
    data class Blocked(val reason: String) : DestinationResult()
    data class Failed(val reason: String) : DestinationResult()
}

object SecurityGuard {

    private const val AUTH_FAILURE_WINDOW_MS = 60_000L
    private const val AUTH_LOCK_DURATION_MS = 5 * 60_000L
    private const val AUTH_MAX_FAILURES = 5

    private class FailureWindow {
        val failures = ArrayDeque<Long>()
        var lockedUntil = 0L
    }

    private val authFailures = ConcurrentHashMap<String, FailureWindow>()

    private val blockedHostnames = setOf(
        "localhost",
        "localhost.localdomain",
        "ip6-localhost",
        "ip6-loopback",
        "broadcasthost",
        "metadata",
        "metadata.google.internal",
        "instance-data"
    )

    private val blockedHostSuffixes = listOf(
        ".localhost",
        ".local",
        ".internal",
        ".lan",
        ".localdomain",
        ".home.arpa"
    )

    private val strippedRequestHeaders = setOf(
        "proxy-authorization",
        "proxy-connection",
        "via",
        "x-forwarded-for",
        "forwarded",
        "x-forwarded-host",
        "x-forwarded-proto",
        "x-real-ip",
        "client-ip",
        "true-client-ip",
        "connection",
        "keep-alive",
        "expect",
        "te",
        "trailer"
    )

    private val strippedResponseHeaders = setOf(
        "connection",
        "keep-alive",
        "proxy-connection",
        "proxy-authenticate",
        "proxy-authorization"
    )

    fun isLanClientAddress(rawIp: String): Boolean {
        val ip = normalizeIpLiteral(rawIp)
        val bytes = parseIpv4(ip) ?: return false
        val a = bytes[0].toInt() and 0xFF
        val b = bytes[1].toInt() and 0xFF
        return a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
    }

    fun validateDestination(rawHost: String, port: Int, ownIp: String): DestinationResult {
        if (port !in 1..65535) return DestinationResult.Blocked("invalid_port")
        val host = rawHost.trim().removePrefix("[").removeSuffix("]").trim().trimEnd('.')
        if (host.isEmpty()) return DestinationResult.Blocked("empty_host")
        val lower = host.lowercase(Locale.US)
        if (lower in blockedHostnames || blockedHostSuffixes.any { lower.endsWith(it) }) {
            return DestinationResult.Blocked("blocked_host")
        }
        if (host.any { it.code <= 0x20 || it.code == 0x7F || it == '/' || it == '\\' || it == '@' }) {
            return DestinationResult.Blocked("invalid_host")
        }

        val literal = parseLiteral(host)
        if (literal != null) {
            if (isBlockedDestinationAddress(literal)) return DestinationResult.Blocked("blocked_address")
            if (matchesOwnIp(literal, ownIp)) return DestinationResult.Blocked("own_address")
            return DestinationResult.Allowed(literal)
        }

        if (!host.contains('.')) return DestinationResult.Blocked("blocked_single_label")

        val resolved = try {
            InetAddress.getAllByName(host)
        } catch (_: Exception) {
            return DestinationResult.Failed("dns_failure")
        }
        if (resolved.isEmpty()) return DestinationResult.Failed("dns_failure")
        for (address in resolved) {
            if (isBlockedDestinationAddress(address) || matchesOwnIp(address, ownIp)) {
                return DestinationResult.Blocked("blocked_address")
            }
        }
        val preferred = resolved.firstOrNull { it is Inet4Address } ?: resolved.first()
        return DestinationResult.Allowed(preferred)
    }

    fun isBlockedDestinationAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) {
            return true
        }
        val bytes = address.address
        if (address is Inet4Address && bytes.size == 4) {
            return isBlockedIpv4(bytes)
        }
        if (address is Inet6Address && bytes.size == 16) {
            val first = bytes[0].toInt() and 0xFF
            val second = bytes[1].toInt() and 0xFF
            if ((first and 0xFE) == 0xFC) return true
            if (first == 0xFE && (second and 0xC0) == 0x80) return true
            if (first == 0xFF) return true
            if (first == 0x00 && second == 0x00 && bytes[2].toInt() == 0 && bytes[3].toInt() == 0) {
                for (i in 4..14) {
                    if (bytes[i].toInt() != 0) return false
                }
                return (bytes[15].toInt() and 0xFF) == 1
            }
            if (first == 0x20 && second == 0x01 && (bytes[2].toInt() and 0xFF) == 0x0D &&
                (bytes[3].toInt() and 0xFF) == 0xB8
            ) {
                return true
            }
            if (isIpv4Mapped(bytes)) {
                return isBlockedIpv4(bytes.copyOfRange(12, 16))
            }
            return false
        }
        return true
    }

    fun verifyBasicAuth(headerLines: List<String>, creds: ProxyAuthCreds): Boolean {
        if (!creds.requireAuth) return true
        var authValue: String? = null
        for (line in headerLines) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim()
            if (name.equals("Proxy-Authorization", ignoreCase = true)) {
                authValue = line.substring(colon + 1).trim()
                break
            }
        }
        if (authValue.isNullOrBlank()) return false
        if (!authValue.startsWith("Basic ", ignoreCase = true)) return false
        val encoded = authValue.substring(6).trim()
        if (encoded.isEmpty()) return false
        val decoded = try {
            String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
        } catch (_: Exception) {
            return false
        }
        val sep = decoded.indexOf(':')
        if (sep <= 0) return false
        val givenUser = decoded.substring(0, sep).toByteArray(Charsets.UTF_8)
        val givenPass = decoded.substring(sep + 1).toByteArray(Charsets.UTF_8)
        val expectedUser = creds.user.toByteArray(Charsets.UTF_8)
        val expectedPass = creds.pass.toByteArray(Charsets.UTF_8)
        val userOk = MessageDigest.isEqual(givenUser, expectedUser)
        val passOk = MessageDigest.isEqual(givenPass, expectedPass)
        return userOk and passOk
    }

    fun isAuthLocked(ip: String): Boolean {
        val window = authFailures[ip] ?: return false
        synchronized(window) {
            val now = System.currentTimeMillis()
            if (window.lockedUntil > now) return true
            if (window.lockedUntil != 0L) {
                window.lockedUntil = 0L
                window.failures.clear()
            }
            return false
        }
    }

    fun recordAuthFailure(ip: String) {
        if (ip.isBlank()) return
        if (authFailures.size > 2048) pruneAuthFailures()
        val window = authFailures.computeIfAbsent(ip) { FailureWindow() }
        synchronized(window) {
            val now = System.currentTimeMillis()
            if (window.lockedUntil > now) return
            if (window.lockedUntil != 0L) {
                window.lockedUntil = 0L
                window.failures.clear()
            }
            while (window.failures.isNotEmpty() && now - window.failures.first() > AUTH_FAILURE_WINDOW_MS) {
                window.failures.removeFirst()
            }
            window.failures.addLast(now)
            if (window.failures.size > AUTH_MAX_FAILURES) {
                window.lockedUntil = now + AUTH_LOCK_DURATION_MS
                window.failures.clear()
            }
        }
    }

    fun recordAuthSuccess(ip: String) {
        if (ip.isNotBlank()) authFailures.remove(ip)
    }

    fun authLockRemainingSec(ip: String): Int {
        val window = authFailures[ip] ?: return 0
        synchronized(window) {
            val remaining = window.lockedUntil - System.currentTimeMillis()
            return if (remaining > 0L) (remaining / 1000L).toInt() else 0
        }
    }

    private fun pruneAuthFailures() {
        val now = System.currentTimeMillis()
        val iterator = authFailures.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val window = entry.value
            synchronized(window) {
                if (window.lockedUntil <= now &&
                    (window.failures.isEmpty() || now - window.failures.first() > AUTH_FAILURE_WINDOW_MS)
                ) {
                    iterator.remove()
                }
            }
        }
    }

    fun sanitizeRequestHeaders(headerLines: List<String>, fallbackHost: String?): List<String> {
        val out = ArrayList<String>(headerLines.size + 2)
        var hasHost = false
        for (line in headerLines) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim()
            if (name.isEmpty()) continue
            val lower = name.lowercase(Locale.US)
            if (lower in strippedRequestHeaders) continue
            if (lower == "host") {
                val value = line.substring(colon + 1).trim()
                if (value.isEmpty()) continue
                hasHost = true
                out.add("Host: $value")
                continue
            }
            out.add(line)
        }
        if (!hasHost && !fallbackHost.isNullOrBlank()) {
            out.add(0, "Host: $fallbackHost")
        }
        out.add("Connection: close")
        return out
    }

    fun buildResponseHead(statusLine: String, headerLines: List<String>): ByteArray {
        val sb = StringBuilder()
        sb.append(statusLine).append("\r\n")
        for (line in headerLines) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim()
            if (name.isEmpty()) continue
            if (name.lowercase(Locale.US) in strippedResponseHeaders) continue
            sb.append(line).append("\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        return sb.toString().toByteArray(Charsets.ISO_8859_1)
    }

    fun buildInterimHead(statusLine: String, headerLines: List<String>): ByteArray {
        val sb = StringBuilder()
        sb.append(statusLine).append("\r\n")
        for (line in headerLines) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim()
            if (name.isEmpty()) continue
            if (name.lowercase(Locale.US) in strippedResponseHeaders) continue
            sb.append(line).append("\r\n")
        }
        sb.append("\r\n")
        return sb.toString().toByteArray(Charsets.ISO_8859_1)
    }

    fun buildErrorResponse(
        code: Int,
        reason: String,
        extraHeaders: List<String> = emptyList()
    ): ByteArray {
        val body = "$code $reason\n".toByteArray(Charsets.US_ASCII)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        for (header in extraHeaders) {
            sb.append(header).append("\r\n")
        }
        sb.append("Content-Type: text/plain; charset=utf-8\r\n")
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        sb.append("Connection: close\r\n\r\n")
        val head = sb.toString().toByteArray(Charsets.ISO_8859_1)
        val result = ByteArray(head.size + body.size)
        System.arraycopy(head, 0, result, 0, head.size)
        System.arraycopy(body, 0, result, head.size, body.size)
        return result
    }

    private fun normalizeIpLiteral(raw: String): String {
        var value = raw.trim().removePrefix("[").removeSuffix("]")
        if (value.lowercase(Locale.US).startsWith("::ffff:")) {
            value = value.substring(7)
        }
        return value.substringBefore('%')
    }

    private fun parseIpv4(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3) return null
            if (!part.all { it in '0'..'9' }) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            out[i] = value.toByte()
        }
        return out
    }

    private fun parseLiteral(host: String): InetAddress? {
        val clean = host.substringBefore('%')
        val v4 = parseIpv4(clean)
        if (v4 != null) {
            return try {
                InetAddress.getByAddress(v4)
            } catch (_: Exception) {
                null
            }
        }
        if (clean.contains(':')) {
            return try {
                InetAddress.getByName(clean)
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private fun matchesOwnIp(address: InetAddress, ownIp: String): Boolean {
        val clean = normalizeIpLiteral(ownIp)
        if (clean.isEmpty()) return false
        val ownBytes = parseIpv4(clean) ?: parseLiteral(clean)?.address ?: return false
        return address.address.contentEquals(ownBytes)
    }

    private fun isIpv4Mapped(bytes: ByteArray): Boolean {
        for (i in 0..9) {
            if (bytes[i].toInt() != 0) return false
        }
        return (bytes[10].toInt() and 0xFF) == 0xFF && (bytes[11].toInt() and 0xFF) == 0xFF
    }

    private fun isBlockedIpv4(bytes: ByteArray): Boolean {
        val a0 = bytes[0].toInt() and 0xFF
        val a1 = bytes[1].toInt() and 0xFF
        val a2 = bytes[2].toInt() and 0xFF
        if (a0 == 0 || a0 == 10 || a0 == 127) return true
        if (a0 == 100 && a1 in 64..127) return true
        if (a0 == 169 && a1 == 254) return true
        if (a0 == 172 && a1 in 16..31) return true
        if (a0 == 192 && a1 == 168) return true
        if (a0 == 192 && a1 == 0 && (a2 == 0 || a2 == 2)) return true
        if (a0 == 192 && a1 == 88 && a2 == 99) return true
        if (a0 == 198 && (a1 == 18 || a1 == 19)) return true
        if (a0 == 198 && a1 == 51 && a2 == 100) return true
        if (a0 == 203 && a1 == 0 && a2 == 113) return true
        if (a0 >= 224) return true
        return false
    }
}
