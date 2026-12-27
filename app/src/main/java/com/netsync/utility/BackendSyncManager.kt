package com.netsync.utility

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class SyncReport(
    val ip: String,
    val port: Int,
    val ssid: String,
    val running: Boolean,
    val clients: String
)

data class BackendResponse(
    val ok: Boolean = true,
    val desiredState: String = "OFF",
    val forceSync: Boolean = false,
    val forceNetworkSync: Boolean = false,
    val syncSeq: Long = 0L,
    val hasAuthVersion: Boolean = false,
    val requireAuth: Boolean = true,
    val authUser: String = AppConfig.DEFAULT_AUTH_USER,
    val authPass: String = AppConfig.DEFAULT_AUTH_PASS,
    val authVersion: Int = 1,
    val maxDevices: Int = AppConfig.DEFAULT_MAX_DEVICES,
    val blockedIps: List<String> = emptyList()
)

class BackendSyncManager {

    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun sync(
        baseUrl: String,
        report: SyncReport,
        setDesired: String?,
        fallback: BackendResponse
    ): Result<BackendResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = baseUrl.trim().toHttpUrlOrNull()?.newBuilder()
                ?: throw IllegalArgumentException("Invalid backend URL")
            builder.addQueryParameter("action", "sync")
            builder.addQueryParameter("ip", report.ip)
            builder.addQueryParameter("port", report.port.toString())
            builder.addQueryParameter("ssid", report.ssid.ifBlank { "Wi-Fi" })
            builder.addQueryParameter("running", if (report.running) "true" else "false")
            builder.addQueryParameter("clients", report.clients)
            if (setDesired == "ON" || setDesired == "OFF") {
                builder.addQueryParameter("setDesired", setDesired)
            }
            val body = execute(builder.build().toString())
            parseResponse(body, fallback)
        }
    }

    suspend fun updateAuth(
        baseUrl: String,
        user: String,
        pass: String,
        requireAuth: Boolean,
        fallback: BackendResponse
    ): Result<BackendResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = baseUrl.trim().toHttpUrlOrNull()?.newBuilder()
                ?: throw IllegalArgumentException("Invalid backend URL")
            builder.addQueryParameter("action", "update_auth")
            builder.addQueryParameter("setAuthUser", user)
            builder.addQueryParameter("setAuthPass", pass)
            builder.addQueryParameter("setRequireAuth", if (requireAuth) "true" else "false")
            val body = execute(builder.build().toString())
            parseResponse(body, fallback)
        }
    }

    private fun execute(url: String): String {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}")
            }
            response.body?.string() ?: throw IllegalStateException("Empty response")
        }
    }

    private fun parseResponse(rawBody: String, fallback: BackendResponse): BackendResponse {
        val text = rawBody.trim().removePrefix("\uFEFF")
        if (text.isEmpty()) throw IllegalStateException("Empty response")
        val json = JSONObject(text)
        if (json.has("ok") && !json.optBoolean("ok", true)) {
            throw IllegalStateException(json.optString("error", "Backend error"))
        }

        val desiredRaw = json.optString("desiredState", fallback.desiredState).trim().uppercase()
        val desired = if (desiredRaw == "ON" || desiredRaw == "OFF") desiredRaw else fallback.desiredState

        val hasAuthVersion = json.has("authVersion") && !json.isNull("authVersion")
        val blocked = ArrayList<String>()
        if (json.has("blockedIps") && !json.isNull("blockedIps")) {
            val array = json.optJSONArray("blockedIps")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val ip = array.optString(i, "").trim()
                    if (ip.isNotEmpty()) blocked.add(ip)
                }
            }
        }

        val userRaw = json.optString("authUser", fallback.authUser).trim()
        val passRaw = json.optString("authPass", fallback.authPass).trim()
        val maxRaw = json.optInt("maxDevices", fallback.maxDevices)
        val seq = if (json.has("syncSeq")) json.optLong("syncSeq", fallback.syncSeq) else fallback.syncSeq

        return BackendResponse(
            ok = true,
            desiredState = desired,
            forceSync = json.optBoolean("forceSync", false),
            forceNetworkSync = json.optBoolean("forceNetworkSync", false),
            syncSeq = seq,
            hasAuthVersion = hasAuthVersion,
            requireAuth = if (json.has("requireAuth")) {
                json.optBoolean("requireAuth", fallback.requireAuth)
            } else {
                fallback.requireAuth
            },
            authUser = userRaw.ifEmpty { fallback.authUser },
            authPass = passRaw.ifEmpty { fallback.authPass },
            authVersion = if (hasAuthVersion) json.optInt("authVersion", fallback.authVersion) else fallback.authVersion,
            maxDevices = if (maxRaw in 1..100) maxRaw else fallback.maxDevices,
            blockedIps = if (json.has("blockedIps") && !json.isNull("blockedIps")) blocked else fallback.blockedIps
        )
    }

    fun shutdown() {
        try {
            client.dispatcher.executorService.shutdown()
        } catch (_: Exception) {
        }
        try {
            client.connectionPool.evictAll()
        } catch (_: Exception) {
        }
    }
}
