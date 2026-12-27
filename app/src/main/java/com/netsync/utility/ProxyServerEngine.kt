package com.netsync.utility

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class ClientSnapshot(
    val ip: String,
    val hostname: String,
    val conns: Int,
    val idleSec: Long,
    val active: Boolean
)

data class EngineSnapshot(
    val running: Boolean,
    val clients: List<ClientSnapshot>,
    val activeClients: Int,
    val totalSockets: Int,
    val bytesUp: Long,
    val bytesDown: Long
)

class ProxyServerEngine(private val onStateChanged: () -> Unit = {}) {

    companion object {
        private const val MAX_HEADER_BYTES = 32 * 1024
        private const val BUFFER_SIZE = 32 * 1024
        private const val HEADER_TIMEOUT_MS = 15_000
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val TUNNEL_IDLE_TIMEOUT_MS = 60_000
        private const val ACTIVE_TTL_MS = 45_000L
        private const val REPORT_TTL_MS = 60_000L
        private const val STALE_TTL_MS = 5 * 60_000L
        private const val MAX_TOTAL_SOCKETS = 64
        private const val MAX_CLIENT_THREADS = 64
        private const val MAX_RELAY_THREADS = 64
    }

    private class ClientState(val ip: String) {
        @Volatile
        var hostname: String = ""

        @Volatile
        var lastActiveMs: Long = System.currentTimeMillis()

        val conns = AtomicInteger(0)
    }

    private data class HttpTarget(
        val host: String,
        val port: Int,
        val path: String,
        val hostHeader: String
    )

    private val threadCounter = AtomicInteger(0)

    private val clientExecutor: ThreadPoolExecutor = ThreadPoolExecutor(
        4,
        MAX_CLIENT_THREADS,
        30L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
        newThreadFactory("ns-client"),
        ThreadPoolExecutor.AbortPolicy()
    ).apply {
        allowCoreThreadTimeOut(true)
    }

    private val relayExecutor: ThreadPoolExecutor = ThreadPoolExecutor(
        4,
        MAX_RELAY_THREADS,
        30L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
        newThreadFactory("ns-relay"),
        ThreadPoolExecutor.AbortPolicy()
    ).apply {
        allowCoreThreadTimeOut(true)
    }

    private val dnsExecutor: ThreadPoolExecutor = ThreadPoolExecutor(
        2,
        2,
        30L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(128),
        newThreadFactory("ns-dns"),
        ThreadPoolExecutor.AbortPolicy()
    )

    private val relayBuffer: ThreadLocal<ByteArray> = object : ThreadLocal<ByteArray>() {
        override fun initialValue(): ByteArray = ByteArray(BUFFER_SIZE)
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptThread: Thread? = null

    @Volatile
    private var running: Boolean = false

    @Volatile
    var boundIp: String = ""
        private set

    @Volatile
    var boundPort: Int = -1
        private set

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    private var auth: ProxyAuthCreds = ProxyAuthCreds(
        AppConfig.DEFAULT_AUTH_USER,
        AppConfig.DEFAULT_AUTH_PASS,
        true
    )

    @Volatile
    private var maxDevices: Int = AppConfig.DEFAULT_MAX_DEVICES

    private val authEpoch = AtomicLong(0)

    private val listenerEpoch = AtomicLong(0)

    private val blockedIps: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val activeSocketsByIp = ConcurrentHashMap<String, MutableSet<Socket>>()

    private val clientStates = ConcurrentHashMap<String, ClientState>()

    private val hostnameCache = ConcurrentHashMap<String, String>()

    private val hostnameInFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val bytesUp = AtomicLong(0)

    private val bytesDown = AtomicLong(0)

    private val whitespaceRegex = Regex("\\s+")

    val isRunning: Boolean
        get() = running && serverSocket?.isClosed == false

    val blockedCount: Int
        get() = blockedIps.size

    private fun newThreadFactory(prefix: String): ThreadFactory {
        return ThreadFactory { runnable ->
            Thread(runnable, "$prefix-${threadCounter.incrementAndGet()}").apply {
                isDaemon = true
            }
        }
    }

    @Synchronized
    fun start(bindIp: String, port: Int): Boolean {
        val cleanBindIp = bindIp.trim().ifEmpty { "0.0.0.0" }
        if (isRunning && this.boundIp == cleanBindIp && this.boundPort == port) {
            return true
        }
        stopInternal()
        var opened: ServerSocket? = null
        var lastFailure: Exception? = null
        for (attempt in 1..3) {
            var candidate: ServerSocket? = null
            try {
                candidate = ServerSocket()
                candidate.reuseAddress = true
                candidate.bind(InetSocketAddress(cleanBindIp, port), 64)
                opened = candidate
                lastFailure = null
                break
            } catch (e: Exception) {
                lastFailure = e
                closeQuietly(candidate)
                if (attempt < 3) {
                    try {
                        Thread.sleep(250L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }
        if (opened == null) {
            running = false
            this.boundIp = ""
            this.boundPort = -1
            lastError = lastFailure?.message ?: "bind_failed"
            notifyChanged()
            return false
        }
        serverSocket = opened
        this.boundIp = cleanBindIp
        this.boundPort = port
        lastError = null
        running = true
        val thread = Thread({ acceptLoop(opened) }, "ns-accept")
        thread.isDaemon = true
        acceptThread = thread
        thread.start()
        notifyChanged()
        return true
    }

    @Synchronized
    fun stop() {
        stopInternal()
        notifyChanged()
    }

    private fun stopInternal() {
        listenerEpoch.incrementAndGet()
        running = false
        boundIp = ""
        boundPort = -1
        val socket = serverSocket
        serverSocket = null
        closeQuietly(socket)
        val thread = acceptThread
        acceptThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(400L)
            } catch (_: Exception) {
            }
        }
        disconnectAllInternal()
    }

    fun updateAuth(user: String, pass: String, requireAuth: Boolean, forceDisconnect: Boolean) {
        auth = ProxyAuthCreds(user, pass, requireAuth)
        if (forceDisconnect) {
            authEpoch.incrementAndGet()
            disconnectAllInternal()
            notifyChanged()
        }
    }

    fun setMaxDevices(limit: Int) {
        maxDevices = limit.coerceIn(1, 100)
    }

    fun applyBlockedIps(newBlocked: Set<String>) {
        val cleaned = newBlocked.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        blockedIps.clear()
        blockedIps.addAll(cleaned)
        for (ip in cleaned) {
            closeSocketsForIp(ip)
            clientStates.remove(ip)
        }
        notifyChanged()
    }

    fun disconnectAll() {
        authEpoch.incrementAndGet()
        disconnectAllInternal()
        notifyChanged()
    }

    private fun disconnectAllInternal() {
        val keys = activeSocketsByIp.keys.toList()
        for (ip in keys) {
            closeSocketsForIp(ip)
        }
        activeSocketsByIp.clear()
        clientStates.clear()
    }

    private fun closeSocketsForIp(ip: String) {
        val sockets = activeSocketsByIp.remove(ip) ?: return
        for (socket in sockets) {
            closeQuietly(socket)
        }
    }

    private fun registerSocket(ip: String, socket: Socket) {
        val set = activeSocketsByIp.computeIfAbsent(ip) { ConcurrentHashMap.newKeySet<Socket>() }
        set.add(socket)
    }

    private fun unregisterSocket(ip: String, socket: Socket) {
        activeSocketsByIp[ip]?.remove(socket)
    }

    private fun countOpenSockets(): Int {
        var total = 0
        for (set in activeSocketsByIp.values) {
            total += set.size
        }
        return total
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running && !server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: Exception) {
                if (!running || server.isClosed) break
                continue
            }
            val generation = listenerEpoch.get()
            if (!running || server.isClosed) {
                closeQuietly(client)
                continue
            }
            val clientIp = client.inetAddress?.hostAddress?.substringBefore('%')?.removePrefix("::ffff:") ?: ""
            if (!SecurityGuard.isLanClientAddress(clientIp)) {
                closeQuietly(client)
                continue
            }
            if (blockedIps.contains(clientIp)) {
                closeQuietly(client)
                continue
            }
            if (countOpenSockets() >= MAX_TOTAL_SOCKETS) {
                rejectQuick(client)
                continue
            }
            try {
                clientExecutor.execute { handleClient(client, clientIp, generation) }
            } catch (_: RejectedExecutionException) {
                rejectQuick(client)
            }
        }
    }

    private fun rejectQuick(client: Socket) {
        try {
            val out = client.getOutputStream()
            out.write(SecurityGuard.buildErrorResponse(503, "Service Unavailable"))
            out.flush()
        } catch (_: Exception) {
        }
        closeQuietly(client)
    }

    private fun handleClient(client: Socket, clientIp: String, generation: Long) {
        var remote: Socket? = null
        var state: ClientState? = null
        try {
            try {
                client.tcpNoDelay = true
                client.keepAlive = true
                client.soTimeout = HEADER_TIMEOUT_MS
            } catch (_: Exception) {
            }
            val clientIn = BufferedInputStream(client.getInputStream(), 8192)
            val clientOut = BufferedOutputStream(client.getOutputStream(), 8192)
            val epoch = authEpoch.get()

            if (blockedIps.contains(clientIp) || SecurityGuard.isAuthLocked(clientIp)) {
                sendError(clientOut, 403, "Forbidden")
                return
            }

            val headerBytes = readHeaderBlock(clientIn, MAX_HEADER_BYTES)
            if (headerBytes == null || headerBytes.isEmpty()) {
                sendError(clientOut, 400, "Bad Request")
                return
            }
            val lines = parseHeaderLines(headerBytes)
            if (lines.isEmpty()) {
                sendError(clientOut, 400, "Bad Request")
                return
            }
            val requestParts = lines[0].trim().split(whitespaceRegex)
            if (requestParts.size != 3) {
                sendError(clientOut, 400, "Bad Request")
                return
            }
            val method = requestParts[0].uppercase(Locale.US)
            val target = requestParts[1]
            val version = requestParts[2]
            if (!version.startsWith("HTTP/")) {
                sendError(clientOut, 400, "Bad Request")
                return
            }

            if (auth.requireAuth) {
                val creds = auth
                if (!SecurityGuard.verifyBasicAuth(lines.drop(1), creds)) {
                    SecurityGuard.recordAuthFailure(clientIp)
                    if (SecurityGuard.isAuthLocked(clientIp)) {
                        sendError(clientOut, 403, "Forbidden")
                    } else {
                        sendError(
                            clientOut,
                            407,
                            "Proxy Authentication Required",
                            listOf("Proxy-Authenticate: Basic realm=\"proxy\"")
                        )
                    }
                    return
                }
                SecurityGuard.recordAuthSuccess(clientIp)
            }

            if (authEpoch.get() != epoch) {
                sendError(
                    clientOut,
                    407,
                    "Proxy Authentication Required",
                    listOf("Proxy-Authenticate: Basic realm=\"proxy\"")
                )
                return
            }
            if (!running || listenerEpoch.get() != generation) {
                return
            }
            if (blockedIps.contains(clientIp)) {
                sendError(clientOut, 403, "Forbidden")
                return
            }

            val now = System.currentTimeMillis()
            val existing = clientStates[clientIp]
            val alreadyActive = existing != null &&
                (existing.conns.get() > 0 || now - existing.lastActiveMs <= ACTIVE_TTL_MS)
            if (maxDevices > 0 && !alreadyActive && countActiveIps(now) >= maxDevices) {
                sendError(clientOut, 429, "Too Many Requests")
                return
            }

            val st = clientStates.computeIfAbsent(clientIp) { ip ->
                ClientState(ip).also { created ->
                    val cached = hostnameCache[ip]
                    if (!cached.isNullOrEmpty()) created.hostname = cached
                }
            }
            st.lastActiveMs = now
            st.conns.incrementAndGet()
            state = st
            registerSocket(clientIp, client)
            resolveHostnameAsync(clientIp)
            notifyChanged()

            val ownIp = if (boundIp == "0.0.0.0") "" else boundIp

            if (method == "CONNECT") {
                val connectTarget = parseConnectTarget(target)
                if (connectTarget == null) {
                    sendError(clientOut, 400, "Bad Request")
                    return
                }
                val destHost = connectTarget.first
                val destPort = connectTarget.second
                when (val result = SecurityGuard.validateDestination(destHost, destPort, ownIp)) {
                    is DestinationResult.Blocked -> {
                        sendError(clientOut, 403, "Forbidden")
                        return
                    }
                    is DestinationResult.Failed -> {
                        sendError(clientOut, 502, "Bad Gateway")
                        return
                    }
                    is DestinationResult.Allowed -> {
                        val remoteSocket = connectRemote(result.address, destPort)
                        if (remoteSocket == null) {
                            sendError(clientOut, 502, "Bad Gateway")
                            return
                        }
                        remote = remoteSocket
                        if (authEpoch.get() != epoch) {
                            sendError(
                                clientOut,
                                407,
                                "Proxy Authentication Required",
                                listOf("Proxy-Authenticate: Basic realm=\"proxy\"")
                            )
                            return
                        }
                        if (!running || listenerEpoch.get() != generation) {
                            return
                        }
                        if (blockedIps.contains(clientIp)) {
                            sendError(clientOut, 403, "Forbidden")
                            return
                        }
                        registerSocket(clientIp, remoteSocket)
                        try {
                            clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                            clientOut.flush()
                        } catch (_: Exception) {
                            return
                        }
                        relayTunnel(client, clientIn, clientOut, remoteSocket, st)
                    }
                }
            } else {
                val epochSnapshot = epoch
                handleHttpRequest(
                    method = method,
                    target = target,
                    version = version,
                    headerLines = lines.drop(1),
                    client = client,
                    clientIn = clientIn,
                    clientOut = clientOut,
                    clientIp = clientIp,
                    state = st,
                    ownIp = ownIp,
                    epoch = epochSnapshot,
                    generation = generation,
                    setRemote = { remote = it }
                )
            }
        } catch (_: Exception) {
        } finally {
            unregisterSocket(clientIp, client)
            remote?.let { unregisterSocket(clientIp, it) }
            val trackedState = state
            if (trackedState != null) {
                val current = clientStates[clientIp]
                if (current === trackedState) {
                    val left = trackedState.conns.decrementAndGet()
                    if (left < 0) trackedState.conns.set(0)
                    trackedState.lastActiveMs = System.currentTimeMillis()
                    if (left <= 0) notifyChanged()
                }
            }
            closeQuietly(client)
            closeQuietly(remote)
        }
    }

    private fun handleHttpRequest(
        method: String,
        target: String,
        version: String,
        headerLines: List<String>,
        client: Socket,
        clientIn: BufferedInputStream,
        clientOut: BufferedOutputStream,
        clientIp: String,
        state: ClientState,
        ownIp: String,
        epoch: Long,
        generation: Long,
        setRemote: (Socket) -> Unit
    ) {
        val httpTarget = resolveHttpTarget(target, headerLines)
        if (httpTarget == null) {
            sendError(clientOut, 400, "Bad Request")
            return
        }
        when (val result = SecurityGuard.validateDestination(httpTarget.host, httpTarget.port, ownIp)) {
            is DestinationResult.Blocked -> {
                sendError(clientOut, 403, "Forbidden")
                return
            }
            is DestinationResult.Failed -> {
                sendError(clientOut, 502, "Bad Gateway")
                return
            }
            is DestinationResult.Allowed -> {
                val remoteSocket = connectRemote(result.address, httpTarget.port)
                if (remoteSocket == null) {
                    sendError(clientOut, 502, "Bad Gateway")
                    return
                }
                setRemote(remoteSocket)
                if (authEpoch.get() != epoch) {
                    sendError(
                        clientOut,
                        407,
                        "Proxy Authentication Required",
                        listOf("Proxy-Authenticate: Basic realm=\"proxy\"")
                    )
                    return
                }
                if (!running || listenerEpoch.get() != generation) {
                    return
                }
                if (blockedIps.contains(clientIp)) {
                    sendError(clientOut, 403, "Forbidden")
                    return
                }
                registerSocket(clientIp, remoteSocket)

                val expectContinue = headerValue(headerLines, "expect")
                    ?.contains("100-continue", ignoreCase = true) == true
                if (expectContinue) {
                    try {
                        clientOut.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                        clientOut.flush()
                    } catch (_: Exception) {
                        return
                    }
                }

                val remoteOut = BufferedOutputStream(remoteSocket.getOutputStream(), 8192)
                val remoteIn = BufferedInputStream(remoteSocket.getInputStream(), 8192)
                val sanitizedHeaders = SecurityGuard.sanitizeRequestHeaders(
                    headerLines,
                    httpTarget.hostHeader
                )
                val requestHead = StringBuilder()
                requestHead.append(method).append(' ').append(httpTarget.path).append(' ').append(version).append("\r\n")
                for (header in sanitizedHeaders) {
                    requestHead.append(header).append("\r\n")
                }
                requestHead.append("\r\n")
                try {
                    remoteOut.write(requestHead.toString().toByteArray(Charsets.ISO_8859_1))
                    remoteOut.flush()
                } catch (_: Exception) {
                    sendError(clientOut, 502, "Bad Gateway")
                    return
                }

                try {
                    client.soTimeout = TUNNEL_IDLE_TIMEOUT_MS
                } catch (_: Exception) {
                }
                try {
                    relayExecutor.execute {
                        copyStream(clientIn, remoteOut, state, upload = true)
                    }
                } catch (_: RejectedExecutionException) {
                    sendError(clientOut, 503, "Service Unavailable")
                    return
                }

                var responseHeader: ByteArray = readHeaderBlock(remoteIn, MAX_HEADER_BYTES) ?: run {
                    sendError(clientOut, 502, "Bad Gateway")
                    return
                }
                while (true) {
                    val responseLines = parseHeaderLines(responseHeader)
                    val statusLine = responseLines.firstOrNull()
                    if (statusLine == null || !statusLine.startsWith("HTTP/", ignoreCase = true)) {
                        sendError(clientOut, 502, "Bad Gateway")
                        return
                    }
                    val statusCode = statusLine.split(whitespaceRegex).getOrNull(1)?.toIntOrNull() ?: 0
                    if (statusCode in 100..199 && statusCode != 101) {
                        try {
                            clientOut.write(SecurityGuard.buildInterimHead(statusLine, responseLines.drop(1)))
                            clientOut.flush()
                        } catch (_: Exception) {
                            return
                        }
                        val next = readHeaderBlock(remoteIn, MAX_HEADER_BYTES) ?: break
                        responseHeader = next
                        continue
                    }
                    if (statusCode == 0) {
                        sendError(clientOut, 502, "Bad Gateway")
                        return
                    }
                    if (statusCode == 101) {
                        try {
                            clientOut.write(responseHeader)
                            clientOut.flush()
                        } catch (_: Exception) {
                            return
                        }
                        copyStream(remoteIn, clientOut, state, upload = false)
                        return
                    }
                    try {
                        clientOut.write(SecurityGuard.buildResponseHead(statusLine, responseLines.drop(1)))
                        clientOut.flush()
                    } catch (_: Exception) {
                        return
                    }
                    copyStream(remoteIn, clientOut, state, upload = false)
                    return
                }
                sendError(clientOut, 502, "Bad Gateway")
                closeQuietly(client)
                closeQuietly(remoteSocket)
            }
        }
    }

    private fun relayTunnel(
        client: Socket,
        clientIn: BufferedInputStream,
        clientOut: BufferedOutputStream,
        remote: Socket,
        state: ClientState
    ) {
        try {
            client.soTimeout = TUNNEL_IDLE_TIMEOUT_MS
        } catch (_: Exception) {
        }
        try {
            remote.soTimeout = TUNNEL_IDLE_TIMEOUT_MS
        } catch (_: Exception) {
        }
        val remoteOut = try {
            BufferedOutputStream(remote.getOutputStream(), 8192)
        } catch (_: Exception) {
            return
        }
        val remoteIn = try {
            BufferedInputStream(remote.getInputStream(), 8192)
        } catch (_: Exception) {
            return
        }
        try {
            relayExecutor.execute {
                copyStream(clientIn, remoteOut, state, upload = true)
                closeQuietly(remote)
                closeQuietly(client)
            }
        } catch (_: RejectedExecutionException) {
            return
        }
        copyStream(remoteIn, clientOut, state, upload = false)
        closeQuietly(remote)
        closeQuietly(client)
    }

    private fun connectRemote(address: InetAddress, port: Int): Socket? {
        val socket = Socket()
        return try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = TUNNEL_IDLE_TIMEOUT_MS
            socket.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MS)
            socket
        } catch (_: Exception) {
            closeQuietly(socket)
            null
        }
    }

    private fun copyStream(
        input: InputStream,
        output: OutputStream,
        state: ClientState,
        upload: Boolean
    ) {
        val buffer = relayBuffer.get() ?: ByteArray(BUFFER_SIZE)
        val counter = if (upload) bytesUp else bytesDown
        try {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                output.write(buffer, 0, read)
                output.flush()
                counter.addAndGet(read.toLong())
                state.lastActiveMs = System.currentTimeMillis()
            }
        } catch (_: Exception) {
        }
    }

    private fun resolveHttpTarget(target: String, headerLines: List<String>): HttpTarget? {
        if (target.startsWith("http://", ignoreCase = true)) {
            val uri = try {
                URI(target)
            } catch (_: Exception) {
                return null
            }
            if (!uri.scheme.equals("http", ignoreCase = true)) return null
            val rawHost = uri.host ?: return null
            val host = rawHost.removePrefix("[").removeSuffix("]").trim()
            if (host.isEmpty()) return null
            val port = if (uri.port == -1) 80 else uri.port
            if (port !in 1..65535) return null
            val pathBuilder = StringBuilder()
            val rawPath = uri.rawPath
            pathBuilder.append(if (rawPath.isNullOrEmpty()) "/" else rawPath)
            val rawQuery = uri.rawQuery
            if (rawQuery != null) pathBuilder.append('?').append(rawQuery)
            val hostForHeader = if (host.contains(':')) "[$host]" else host
            val hostHeader = if (port == 80) hostForHeader else "$hostForHeader:$port"
            return HttpTarget(host, port, pathBuilder.toString(), hostHeader)
        }
        if (target.startsWith("/") || target == "*") {
            val hostHeaderValue = headerValue(headerLines, "host") ?: return null
            val parsed = parseHostHeader(hostHeaderValue) ?: return null
            val host = parsed.first
            val port = parsed.second
            val hostForHeader = if (host.contains(':')) "[$host]" else host
            val normalizedHostHeader = if (port == 80) hostForHeader else "$hostForHeader:$port"
            return HttpTarget(host, port, target, normalizedHostHeader)
        }
        return null
    }

    private fun parseHostHeader(value: String): Pair<String, Int>? {
        val raw = value.trim()
        if (raw.isEmpty()) return null
        if (raw.startsWith("[")) {
            val end = raw.indexOf(']')
            if (end <= 1) return null
            val host = raw.substring(1, end)
            val rest = raw.substring(end + 1)
            val port = if (rest.startsWith(":")) {
                rest.substring(1).toIntOrNull() ?: return null
            } else {
                80
            }
            if (port !in 1..65535) return null
            return host to port
        }
        val firstColon = raw.indexOf(':')
        val lastColon = raw.lastIndexOf(':')
        if (firstColon > 0 && firstColon == lastColon) {
            val host = raw.substring(0, firstColon).trim()
            val port = raw.substring(firstColon + 1).toIntOrNull() ?: return null
            if (host.isEmpty() || port !in 1..65535) return null
            return host to port
        }
        if (raw.contains(':')) return null
        return raw to 80
    }

    private fun parseConnectTarget(target: String): Pair<String, Int>? {
        val raw = target.trim()
        if (raw.isEmpty()) return null
        if (raw.startsWith("[")) {
            val end = raw.indexOf(']')
            if (end <= 1) return null
            val host = raw.substring(1, end)
            val rest = raw.substring(end + 1)
            val port = if (rest.startsWith(":")) {
                rest.substring(1).toIntOrNull() ?: return null
            } else {
                443
            }
            if (host.isEmpty() || port !in 1..65535) return null
            return host to port
        }
        val colon = raw.lastIndexOf(':')
        if (colon <= 0) {
            return raw to 443
        }
        val host = raw.substring(0, colon).trim()
        val port = raw.substring(colon + 1).toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return host to port
    }

    private fun headerValue(headerLines: List<String>, name: String): String? {
        for (line in headerLines) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val headerName = line.substring(0, colon).trim()
            if (headerName.equals(name, ignoreCase = true)) {
                return line.substring(colon + 1).trim()
            }
        }
        return null
    }

    private fun readHeaderBlock(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream(512)
        var matched = 0
        while (out.size() < maxBytes) {
            val b = input.read()
            if (b == -1) return null
            out.write(b)
            matched = when {
                b == '\r'.code && (matched == 0 || matched == 2) -> matched + 1
                b == '\n'.code && (matched == 1 || matched == 3) -> matched + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) return out.toByteArray()
        }
        return null
    }

    private fun parseHeaderLines(bytes: ByteArray): List<String> {
        val text = String(bytes, Charsets.ISO_8859_1).trimEnd('\r', '\n')
        if (text.isEmpty()) return emptyList()
        return text.split("\r\n").filter { it.isNotEmpty() }
    }

    private fun sendError(
        out: OutputStream,
        code: Int,
        reason: String,
        extraHeaders: List<String> = emptyList()
    ) {
        try {
            out.write(SecurityGuard.buildErrorResponse(code, reason, extraHeaders))
            out.flush()
        } catch (_: Exception) {
        }
    }

    private fun countActiveIps(now: Long): Int {
        var count = 0
        for ((ip, state) in clientStates) {
            val idleMs = (now - state.lastActiveMs).coerceAtLeast(0L)
            if (state.conns.get() > 0 || idleMs <= ACTIVE_TTL_MS) {
                count++
            } else if (idleMs > STALE_TTL_MS) {
                clientStates.remove(ip, state)
            }
        }
        return count
    }

    private fun resolveHostnameAsync(ip: String) {
        if (ip.isBlank()) return
        val cached = hostnameCache[ip]
        if (cached != null) {
            if (cached.isNotEmpty()) {
                clientStates[ip]?.hostname = cached
            }
            return
        }
        if (!hostnameInFlight.add(ip)) return
        try {
            dnsExecutor.execute {
                try {
                    val resolved = resolveHostnameBlocking(ip)
                    val clean = resolved.replace("|", "").replace(",", "").trim().take(32)
                    hostnameCache[ip] = clean
                    if (clean.isNotEmpty()) {
                        val state = clientStates[ip]
                        if (state != null) {
                            state.hostname = clean
                            notifyChanged()
                        }
                    }
                } catch (_: Exception) {
                    hostnameCache[ip] = ""
                } finally {
                    hostnameInFlight.remove(ip)
                }
            }
        } catch (_: RejectedExecutionException) {
            hostnameInFlight.remove(ip)
        }
    }

    private fun resolveHostnameBlocking(ip: String): String {
        try {
            val address = InetAddress.getByName(ip)
            val canonical = address.canonicalHostName?.trim().orEmpty()
            if (canonical.isNotEmpty() && canonical != ip) {
                val short = canonical.substringBefore('.').trim()
                if (short.isNotEmpty()) return short
            }
        } catch (_: Exception) {
        }
        return queryNetBiosName(ip)
    }

    private fun queryNetBiosName(ip: String): String {
        var socket: DatagramSocket? = null
        return try {
            val packet = ByteArray(50)
            packet[0] = 0x13
            packet[1] = 0x37
            packet[4] = 0x00
            packet[5] = 0x01
            packet[12] = 0x20
            val encoded = ("CK" + "AA".repeat(15)).toByteArray(Charsets.US_ASCII)
            System.arraycopy(encoded, 0, packet, 13, 32)
            packet[45] = 0x00
            packet[46] = 0x00
            packet[47] = 0x21
            packet[48] = 0x00
            packet[49] = 0x01

            socket = DatagramSocket()
            socket.soTimeout = 700
            val target = InetAddress.getByName(ip)
            socket.send(DatagramPacket(packet, packet.size, target, 137))

            val buffer = ByteArray(1024)
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            val length = response.length
            if (length < 57) return ""
            val numNames = buffer[56].toInt() and 0xFF
            var offset = 57
            var fallback = ""
            for (i in 0 until numNames) {
                if (offset + 18 > length) break
                val rawName = String(buffer, offset, 15, Charsets.US_ASCII).trim()
                val suffix = buffer[offset + 15].toInt() and 0xFF
                val flags = ((buffer[offset + 16].toInt() and 0xFF) shl 8) or
                    (buffer[offset + 17].toInt() and 0xFF)
                val isGroup = (flags and 0x8000) != 0
                if (rawName.isNotEmpty() && !isGroup) {
                    if (suffix == 0x00) return rawName
                    if (fallback.isEmpty()) fallback = rawName
                }
                offset += 18
            }
            fallback
        } catch (_: Exception) {
            ""
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    fun snapshot(): EngineSnapshot {
        val now = System.currentTimeMillis()
        val clients = ArrayList<ClientSnapshot>()
        val stale = ArrayList<String>()
        for ((ip, state) in clientStates) {
            val conns = state.conns.get().coerceAtLeast(0)
            val idleMs = (now - state.lastActiveMs).coerceAtLeast(0L)
            if (conns > 0 || idleMs <= REPORT_TTL_MS) {
                val active = conns > 0 || idleMs <= ACTIVE_TTL_MS
                clients.add(
                    ClientSnapshot(
                        ip = ip,
                        hostname = state.hostname,
                        conns = conns,
                        idleSec = idleMs / 1000L,
                        active = active
                    )
                )
            } else if (idleMs > STALE_TTL_MS) {
                stale.add(ip)
            }
        }
        for (ip in stale) {
            val state = clientStates[ip]
            if (state != null && state.conns.get() <= 0 &&
                System.currentTimeMillis() - state.lastActiveMs > STALE_TTL_MS
            ) {
                clientStates.remove(ip, state)
            }
        }
        clients.sortWith(
            compareByDescending<ClientSnapshot> { it.active }
                .thenByDescending { it.conns }
                .thenBy { it.ip }
        )
        val activeCount = clients.count { it.active }
        return EngineSnapshot(
            running = isRunning,
            clients = clients,
            activeClients = activeCount,
            totalSockets = countOpenSockets(),
            bytesUp = bytesUp.get(),
            bytesDown = bytesDown.get()
        )
    }

    fun clientsParam(): String {
        val snap = snapshot()
        val parts = ArrayList<String>(snap.clients.size)
        for (client in snap.clients) {
            if (client.conns > 0 || client.idleSec <= 60L) {
                val ip = client.ip.replace("|", "").replace(",", "")
                val host = client.hostname.replace("|", "").replace(",", "")
                parts.add("$ip|$host|${client.conns}|${client.idleSec}")
            }
        }
        return parts.joinToString(",")
    }

    fun shutdown() {
        stopInternal()
        clientExecutor.shutdownNow()
        relayExecutor.shutdownNow()
        dnsExecutor.shutdownNow()
        activeSocketsByIp.clear()
        clientStates.clear()
        hostnameCache.clear()
        hostnameInFlight.clear()
    }

    private fun closeQuietly(socket: Socket?) {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }

    private fun closeQuietly(socket: ServerSocket?) {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }

    private fun notifyChanged() {
        try {
            onStateChanged()
        } catch (_: Exception) {
        }
    }
}
