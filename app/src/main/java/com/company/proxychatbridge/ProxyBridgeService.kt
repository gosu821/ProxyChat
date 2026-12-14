package com.company.proxychatbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Base64
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.BindException
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ProxyBridgeService : Service() {

    companion object {
        const val PREFS_NAME = "bridge_prefs"
        const val KEY_WEBHOOK_URL = "webhook_url"
        const val KEY_PROXY_PORT = "proxy_port"
        const val KEY_AUTO_POLL = "auto_poll"
        const val KEY_AUTO_START = "auto_start"
        const val KEY_IP_PREFIX = "ip_prefix"
        const val KEY_ONLY_MATCH_PREFIX = "only_match_prefix"
        const val KEY_AUTO_START_ON_MATCH = "auto_start_on_match"
        const val KEY_REQUIRE_AUTH = "require_auth"
        const val KEY_AUTH_USER = "shared_auth_user"
        const val KEY_AUTH_PASS = "shared_auth_pass"
        const val KEY_MAX_DEVICES = "max_devices"

        const val KEY_STATUS_RUNNING = "status_running"
        const val KEY_STATUS_IP = "status_ip"
        const val KEY_STATUS_SYNC = "status_sync"
        const val KEY_STATUS_ERROR = "status_error"
        const val KEY_STATUS_WAITING = "status_waiting"
        const val KEY_STATUS_ACTIVE_SUMMARY = "status_active_summary"

        const val DEFAULT_IP_PREFIX = "10.23x"
        const val DEFAULT_AUTH_USER = "foxconn"
        const val DEFAULT_AUTH_PASS = "fox2026"

        const val ACTION_START_BRIDGE = "com.company.proxychatbridge.START_BRIDGE"
        const val ACTION_STOP_BRIDGE = "com.company.proxychatbridge.STOP_BRIDGE"
        const val ACTION_SYNC_NOW = "com.company.proxychatbridge.SYNC_NOW"
        const val ACTION_UPDATE_AUTH = "com.company.proxychatbridge.UPDATE_AUTH"

        const val EXTRA_WEBHOOK_URL = "extra_webhook_url"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_AUTO_POLL = "extra_auto_poll"
        const val EXTRA_IP_PREFIX = "extra_ip_prefix"
        const val EXTRA_ONLY_MATCH_PREFIX = "extra_only_match_prefix"
        const val EXTRA_AUTO_START_ON_MATCH = "extra_auto_start_on_match"
        const val EXTRA_REQUIRE_AUTH = "extra_require_auth"
        const val EXTRA_AUTH_USER = "extra_auth_user"
        const val EXTRA_AUTH_PASS = "extra_auth_pass"

        private const val CHANNEL_ID = "proxy_bridge_channel"
        private const val NOTIF_ID = 1001
        private const val ACTIVE_CLIENT_TTL_MS = 60_000L

        fun matchesIpPattern(ip: String, rawPattern: String): Boolean {
            if (ip.isBlank()) return false
            val tokens = rawPattern.split(Regex("[,;\\s]+"))
                .map { it.trim().lowercase(Locale.US) }
                .filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return true

            val ipLower = ip.trim().lowercase(Locale.US)
            for (token in tokens) {
                if (token.contains('x') || token.contains('*')) {
                    val sb = StringBuilder("^")
                    for (ch in token) {
                        when {
                            ch == '.' -> sb.append("\\.")
                            ch == 'x' -> sb.append("[0-9]")
                            ch == '*' -> sb.append(".*")
                            ch.isDigit() -> sb.append(ch)
                            else -> sb.append(Regex.escape(ch.toString()))
                        }
                    }
                    if (token.endsWith("x")) {
                        sb.append("\\.")
                    }
                    if (Regex(sb.toString()).containsMatchIn(ipLower)) {
                        return true
                    }
                } else {
                    if (ipLower.startsWith(token)) {
                        return true
                    }
                }
            }
            return false
        }
    }

    private data class DeviceActivity(
        val clientIp: String,
        @Volatile var hostname: String,
        @Volatile var lastActiveMs: Long,
        val activeConns: AtomicInteger = AtomicInteger(0)
    )

    private val clientPool = Executors.newCachedThreadPool()
    private val syncExecutor = Executors.newSingleThreadExecutor()
    private val dnsExecutor = Executors.newFixedThreadPool(2)
    private var pollScheduler: ScheduledExecutorService? = null
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val proxyRunning = AtomicBoolean(false)
    private val inOfficeNetwork = AtomicBoolean(false)

    // clientIp -> tap hop socket dang mo de cat tuc thi khi doi Pass hoac chan IP
    private val activeSocketsByIp = ConcurrentHashMap<String, MutableSet<Socket>>()
    // clientIp -> trang thai ket noi + ten may
    private val deviceStats = ConcurrentHashMap<String, DeviceActivity>()
    // clientIp -> ten may da giai ma (tranh tra DNS/NetBIOS lap lai)
    private val hostnameCache = ConcurrentHashMap<String, String>()
    private val hostnameInFlight = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    // Danh sach IP bi Admin chan tren Bot
    private val blockedIps = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    @Volatile private var webhookUrl: String = ""
    @Volatile private var proxyPort: Int = 8080
    @Volatile private var autoPoll: Boolean = true
    @Volatile private var ipPrefix: String = DEFAULT_IP_PREFIX
    @Volatile private var onlyMatchPrefix: Boolean = true
    @Volatile private var autoStartOnMatch: Boolean = true
    @Volatile private var requireAuth: Boolean = true
    @Volatile private var authUser: String = DEFAULT_AUTH_USER
    @Volatile private var authPass: String = DEFAULT_AUTH_PASS
    @Volatile private var maxDevices: Int = 5
    @Volatile private var cachedWifiIps: List<String> = emptyList()
    @Volatile private var lastPushedIp: String = ""
    @Volatile private var boundPort: Int = -1
    @Volatile private var lastBindError: String = ""

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        acquireWakeLock()
        loadSavedConfig()
        registerNetworkWatcher()
    }

    private fun loadSavedConfig() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        webhookUrl = prefs.getString(KEY_WEBHOOK_URL, "")?.trim() ?: ""
        proxyPort = prefs.getInt(KEY_PROXY_PORT, 8080)
        autoPoll = prefs.getBoolean(KEY_AUTO_POLL, true)
        ipPrefix = prefs.getString(KEY_IP_PREFIX, DEFAULT_IP_PREFIX)?.trim() ?: DEFAULT_IP_PREFIX
        onlyMatchPrefix = prefs.getBoolean(KEY_ONLY_MATCH_PREFIX, true)
        autoStartOnMatch = prefs.getBoolean(KEY_AUTO_START_ON_MATCH, true)
        requireAuth = prefs.getBoolean(KEY_REQUIRE_AUTH, true)
        authUser = prefs.getString(KEY_AUTH_USER, DEFAULT_AUTH_USER)?.trim().orEmpty().ifEmpty { DEFAULT_AUTH_USER }
        authPass = prefs.getString(KEY_AUTH_PASS, DEFAULT_AUTH_PASS)?.trim().orEmpty().ifEmpty { DEFAULT_AUTH_PASS }
        maxDevices = prefs.getInt(KEY_MAX_DEVICES, 5)
    }

    private fun applySyncedAuthAndPolicy(json: JSONObject) {
        val nextUser = json.optString("authUser", "").trim()
        val nextPass = json.optString("authPass", "").trim()
        val hasReq = json.has("requireAuth")
        val nextReq = if (hasReq) json.optBoolean("requireAuth", requireAuth) else requireAuth
        val nextMax = json.optInt("maxDevices", maxDevices)

        var credsChanged = false
        if (nextUser.isNotEmpty() && !nextUser.equals(authUser, ignoreCase = true)) {
            authUser = nextUser
            credsChanged = true
        }
        if (nextPass.isNotEmpty() && nextPass != authPass) {
            authPass = nextPass
            credsChanged = true
        }
        if (hasReq && nextReq != requireAuth) {
            val turnedOn = nextReq && !requireAuth
            requireAuth = nextReq
            if (turnedOn) credsChanged = true
        }
        if (nextMax > 0) {
            maxDevices = nextMax
        }

        val nextBlocked = HashSet<String>()
        val arr: JSONArray? = json.optJSONArray("blockedIps")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val ip = arr.optString(i, "").trim()
                if (ip.isNotEmpty()) nextBlocked.add(ip)
            }
        }
        val newlyBlocked = nextBlocked.filter { !blockedIps.contains(it) }
        blockedIps.clear()
        blockedIps.addAll(nextBlocked)

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putString(KEY_AUTH_USER, authUser)
            .putString(KEY_AUTH_PASS, authPass)
            .putBoolean(KEY_REQUIRE_AUTH, requireAuth)
            .putInt(KEY_MAX_DEVICES, maxDevices)
            .apply()

        if (credsChanged) {
            // Doi User/Pass hoac vua bat Auth -> ngat toan bo ket noi cu ngay lap tuc
            disconnectAllSockets()
            deviceStats.clear()
        } else {
            for (bip in newlyBlocked) {
                disconnectIpSockets(bip)
                deviceStats.remove(bip)
            }
        }
    }

    private fun registerSocket(clientIp: String, socket: Socket) {
        val set = activeSocketsByIp.computeIfAbsent(clientIp) {
            Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())
        }
        set.add(socket)
    }

    private fun unregisterSocket(clientIp: String, socket: Socket) {
        activeSocketsByIp[clientIp]?.remove(socket)
    }

    private fun disconnectIpSockets(clientIp: String) {
        val set = activeSocketsByIp.remove(clientIp) ?: return
        for (sock in set) {
            try {
                sock.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun disconnectAllSockets() {
        val ips = activeSocketsByIp.keys.toList()
        for (ip in ips) {
            disconnectIpSockets(ip)
        }
    }

    private fun resolveHostnameAsync(clientIp: String) {
        if (clientIp.isBlank() || hostnameCache.containsKey(clientIp)) return
        if (!hostnameInFlight.add(clientIp)) return
        dnsExecutor.execute {
            try {
                var resolved = ""
                // 1. Thu Reverse DNS (PTR record trong mang cong ty)
                try {
                    val addr = InetAddress.getByName(clientIp)
                    val canon = addr.canonicalHostName?.trim().orEmpty()
                    val host = addr.hostName?.trim().orEmpty()
                    val pick = when {
                        canon.isNotEmpty() && canon != clientIp -> canon
                        host.isNotEmpty() && host != clientIp -> host
                        else -> ""
                    }
                    if (pick.isNotEmpty()) {
                        resolved = pick.substringBefore(".")
                    }
                } catch (_: Exception) {
                }

                // 2. Neu DNS khong co PTR, thu hoi ten may Windows qua NetBIOS NBSTAT (UDP 137)
                if (resolved.isEmpty()) {
                    resolved = queryNetBiosName(clientIp)
                }

                val clean = resolved.replace("|", "").replace(",", "").trim().take(32)
                hostnameCache[clientIp] = clean
                if (clean.isNotEmpty()) {
                    deviceStats[clientIp]?.hostname = clean
                }
            } finally {
                hostnameInFlight.remove(clientIp)
            }
        }
    }

    private fun queryNetBiosName(ip: String): String {
        var ds: DatagramSocket? = null
        return try {
            val pkt = ByteArray(50)
            pkt[0] = 0x13
            pkt[1] = 0x37
            pkt[4] = 0x00
            pkt[5] = 0x01
            pkt[12] = 0x20
            val encoded = ("CK" + "AA".repeat(15)).toByteArray(Charsets.US_ASCII)
            System.arraycopy(encoded, 0, pkt, 13, 32)
            pkt[45] = 0x00
            pkt[46] = 0x00
            pkt[47] = 0x21
            pkt[48] = 0x00
            pkt[49] = 0x01

            ds = DatagramSocket()
            ds.soTimeout = 700
            val target = InetAddress.getByName(ip)
            ds.send(DatagramPacket(pkt, pkt.size, target, 137))

            val buf = ByteArray(1024)
            val resp = DatagramPacket(buf, buf.size)
            ds.receive(resp)
            val len = resp.length
            if (len < 57) return ""

            val numNames = buf[56].toInt() and 0xFF
            var offset = 57
            var fallback = ""
            for (i in 0 until numNames) {
                if (offset + 18 > len) break
                val rawName = String(buf, offset, 15, Charsets.US_ASCII).trim()
                val suffix = buf[offset + 15].toInt() and 0xFF
                val flags = ((buf[offset + 16].toInt() and 0xFF) shl 8) or (buf[offset + 17].toInt() and 0xFF)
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
            try { ds?.close() } catch (_: Exception) {}
        }
    }

    private fun countCurrentlyActiveIps(): Int {
        val now = System.currentTimeMillis()
        var count = 0
        for ((_, act) in deviceStats) {
            if (act.activeConns.get() > 0 || (now - act.lastActiveMs) <= ACTIVE_CLIENT_TTL_MS) {
                count++
            }
        }
        return count
    }

    private fun recordDeviceConnect(clientIp: String): DeviceActivity {
        val now = System.currentTimeMillis()
        val cachedHost = hostnameCache[clientIp] ?: ""
        val act = deviceStats.computeIfAbsent(clientIp) {
            DeviceActivity(clientIp = clientIp, hostname = cachedHost, lastActiveMs = now)
        }
        if (cachedHost.isNotEmpty() && act.hostname.isEmpty()) {
            act.hostname = cachedHost
        }
        act.lastActiveMs = now
        act.activeConns.incrementAndGet()
        resolveHostnameAsync(clientIp)
        return act
    }

    private fun recordDeviceDisconnect(act: DeviceActivity?) {
        if (act == null) return
        val left = act.activeConns.decrementAndGet()
        if (left < 0) act.activeConns.set(0)
        act.lastActiveMs = System.currentTimeMillis()
    }

    private fun buildActiveDevicesParam(): String {
        val now = System.currentTimeMillis()
        val items = mutableListOf<String>()
        val uiLines = mutableListOf<String>()

        for ((ip, act) in deviceStats) {
            val conns = act.activeConns.get().coerceAtLeast(0)
            val idleMs = (now - act.lastActiveMs).coerceAtLeast(0L)
            if (conns > 0 || idleMs <= ACTIVE_CLIENT_TTL_MS) {
                val idleSec = idleMs / 1000L
                val safeIp = ip.replace("|", "").replace(",", "")
                val safeHost = act.hostname.replace("|", "").replace(",", "")
                items.add("$safeIp|$safeHost|$conns|$idleSec")
                val label = if (safeHost.isNotEmpty() && safeHost != safeIp) "$safeHost ($safeIp)" else safeIp
                uiLines.add("$label • $conns luồng")
            } else {
                deviceStats.remove(ip)
            }
        }

        val summary = if (uiLines.isEmpty()) {
            "Chưa có máy nào đang đăng nhập"
        } else {
            uiLines.joinToString("\n")
        }
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putString(KEY_STATUS_ACTIVE_SUMMARY, summary)
            .apply()

        return items.joinToString(",")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_BRIDGE

        if (action == ACTION_STOP_BRIDGE) {
            stopProxyServer(updateUi = false)
            stopPollLoop()
            inOfficeNetwork.set(false)
            lastPushedIp = ""
            val urlCopy = webhookUrl
            syncExecutor.execute {
                try {
                    if (urlCopy.isNotBlank()) {
                        syncWithAppsScript(urlCopy, setDesired = "OFF", forcedIp = "", forcedSsid = "Đã dừng")
                    }
                } catch (_: Exception) {
                }
            }
            saveRuntimeStatus(
                running = false,
                waiting = false,
                ip = "",
                syncMsg = "Đã dừng dịch vụ",
                errorMsg = ""
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        intent?.getStringExtra(EXTRA_WEBHOOK_URL)?.let { webhookUrl = it.trim() }
        intent?.getIntExtra(EXTRA_PORT, proxyPort)?.let {
            if (it in 1024..65535) proxyPort = it
        }
        if (intent?.hasExtra(EXTRA_AUTO_POLL) == true) {
            autoPoll = intent.getBooleanExtra(EXTRA_AUTO_POLL, true)
        }
        intent?.getStringExtra(EXTRA_IP_PREFIX)?.let { ipPrefix = it.trim() }
        if (intent?.hasExtra(EXTRA_ONLY_MATCH_PREFIX) == true) {
            onlyMatchPrefix = intent.getBooleanExtra(EXTRA_ONLY_MATCH_PREFIX, true)
        }
        if (intent?.hasExtra(EXTRA_AUTO_START_ON_MATCH) == true) {
            autoStartOnMatch = intent.getBooleanExtra(EXTRA_AUTO_START_ON_MATCH, true)
        }

        if (action == ACTION_UPDATE_AUTH) {
            val newU = intent?.getStringExtra(EXTRA_AUTH_USER)?.trim().orEmpty()
            val newP = intent?.getStringExtra(EXTRA_AUTH_PASS)?.trim().orEmpty()
            val newReq = intent?.getBooleanExtra(EXTRA_REQUIRE_AUTH, requireAuth) ?: requireAuth
            if (newU.isNotEmpty()) authUser = newU
            if (newP.isNotEmpty()) authPass = newP
            requireAuth = newReq
            disconnectAllSockets()
            deviceStats.clear()
            startAsForeground("Proxy ${if (proxyRunning.get()) "ĐANG BẬT" else "ĐANG CHỜ"} | Cổng $proxyPort")
            syncExecutor.execute {
                try {
                    pushAuthUpdateToAppsScript(webhookUrl, authUser, authPass, requireAuth)
                } catch (e: Exception) {
                    saveRuntimeStatus(
                        running = proxyRunning.get(),
                        waiting = !proxyRunning.get(),
                        ip = getTargetIpv4(),
                        syncMsg = "Lỗi cập nhật User/Pass lúc ${nowTime()}",
                        errorMsg = e.message ?: "Network error"
                    )
                }
            }
            return START_STICKY
        }

        startAsForeground("Đang theo dõi mạng ${ipPrefix.ifEmpty { "Wi-Fi" }} | Cổng $proxyPort")

        if (action == ACTION_START_BRIDGE) {
            syncExecutor.execute {
                val targetIp = getTargetIpv4()
                if (targetIp.isNotEmpty()) {
                    inOfficeNetwork.set(true)
                    if (proxyRunning.get() && boundPort != proxyPort) {
                        stopProxyServer(updateUi = false)
                    }
                    startProxyServer(targetIp)
                    try {
                        syncWithAppsScript(webhookUrl, setDesired = "ON", forcedIp = targetIp)
                        lastPushedIp = targetIp
                    } catch (e: Exception) {
                        saveRuntimeStatus(
                            running = proxyRunning.get(),
                            waiting = false,
                            ip = targetIp,
                            syncMsg = "Lỗi đẩy IP lúc ${nowTime()}",
                            errorMsg = e.message ?: "Network error"
                        )
                    }
                } else {
                    inOfficeNetwork.set(false)
                    lastPushedIp = ""
                    stopProxyServer(updateUi = false)
                    val label = ipPrefix.ifEmpty { "Wi-Fi" }
                    updateNotification("Đang chờ Wi-Fi mạng $label để tự đẩy IP...")
                    saveRuntimeStatus(
                        running = false,
                        waiting = true,
                        ip = "",
                        syncMsg = "Chưa vào mạng $label — sẽ tự bật & đẩy IP ngay khi bắt đúng Wi-Fi",
                        errorMsg = ""
                    )
                }
            }
        } else if (action == ACTION_SYNC_NOW) {
            syncExecutor.execute {
                evaluateNetworkAndSync(triggerFromNetworkEvent = false, forceManualSync = true)
            }
        }

        if (autoPoll) {
            startPollLoop()
        } else {
            stopPollLoop()
        }

        return START_STICKY
    }

    private fun pushAuthUpdateToAppsScript(baseUrl: String, user: String, pass: String, reqAuth: Boolean) {
        if (baseUrl.isBlank()) return
        val ip = getTargetIpv4()
        val ssid = getWifiSsid()
        val running = if (proxyRunning.get() && ip.isNotEmpty()) "1" else "0"
        val sep = if (baseUrl.contains("?")) "&" else "?"
        val sb = StringBuilder(baseUrl)
        sb.append(sep)
        sb.append("action=update_auth")
        sb.append("&setAuthUser=").append(URLEncoder.encode(user, "UTF-8"))
        sb.append("&setAuthPass=").append(URLEncoder.encode(pass, "UTF-8"))
        sb.append("&setRequireAuth=").append(if (reqAuth) "1" else "0")
        if (ip.isNotEmpty()) {
            sb.append("&ip=").append(URLEncoder.encode(ip, "UTF-8"))
            sb.append("&port=").append(proxyPort)
            sb.append("&ssid=").append(URLEncoder.encode(ssid, "UTF-8"))
            sb.append("&running=").append(running)
        }
        val responseText = httpGetWithRedirect(sb.toString())
        val json = JSONObject(responseText)
        applySyncedAuthAndPolicy(json)
        saveRuntimeStatus(
            running = proxyRunning.get(),
            waiting = !proxyRunning.get() && ip.isEmpty(),
            ip = ip,
            syncMsg = "Đã đẩy Basic Auth ($authUser / $authPass) lên Google Chat lúc ${nowTime()}",
            errorMsg = ""
        )
    }

    private fun registerNetworkWatcher() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()

            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    refreshWifiIpsFromNetwork(cm, network)
                    scheduleNetworkCheck()
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    cachedWifiIps = extractIpv4List(linkProperties)
                    scheduleNetworkCheck()
                }

                override fun onLost(network: Network) {
                    cachedWifiIps = emptyList()
                    scheduleNetworkCheck()
                }
            }
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkWatcher() {
        try {
            val cb = networkCallback ?: return
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
        networkCallback = null
    }

    private fun refreshWifiIpsFromNetwork(cm: ConnectivityManager, network: Network) {
        try {
            val lp = cm.getLinkProperties(network)
            if (lp != null) {
                cachedWifiIps = extractIpv4List(lp)
            }
        } catch (_: Exception) {
        }
    }

    private fun extractIpv4List(lp: LinkProperties): List<String> {
        val list = mutableListOf<String>()
        for (la in lp.linkAddresses) {
            val addr = la.address
            if (addr is Inet4Address && !addr.isLoopbackAddress) {
                addr.hostAddress?.let { list.add(it) }
            }
        }
        return list
    }

    private fun scheduleNetworkCheck() {
        syncExecutor.execute {
            try {
                Thread.sleep(800)
            } catch (_: InterruptedException) {
            }
            evaluateNetworkAndSync(triggerFromNetworkEvent = true, forceManualSync = false)
        }
    }

    private fun evaluateNetworkAndSync(triggerFromNetworkEvent: Boolean, forceManualSync: Boolean) {
        val targetIp = getTargetIpv4()

        if (onlyMatchPrefix && ipPrefix.isNotEmpty() && targetIp.isEmpty()) {
            val wasIn = inOfficeNetwork.getAndSet(false)
            if (proxyRunning.get()) {
                stopProxyServer(updateUi = false)
            }
            val label = ipPrefix
            updateNotification("Đang chờ Wi-Fi mạng $label...")

            if (wasIn || forceManualSync) {
                lastPushedIp = ""
                if (webhookUrl.isNotBlank()) {
                    try {
                        syncWithAppsScript(
                            baseUrl = webhookUrl,
                            setDesired = null,
                            forcedIp = "",
                            forcedSsid = "Ngoài mạng $label"
                        )
                    } catch (_: Exception) {
                    }
                }
            }
            saveRuntimeStatus(
                running = false,
                waiting = true,
                ip = "",
                syncMsg = "Ngoài mạng $label (lúc ${nowTime()}) — tự động đẩy khi kết nối lại",
                errorMsg = ""
            )
            return
        }

        if (targetIp.isEmpty()) {
            saveRuntimeStatus(
                running = proxyRunning.get(),
                waiting = true,
                ip = "",
                syncMsg = "Chưa có địa chỉ IP mạng lúc ${nowTime()}",
                errorMsg = ""
            )
            return
        }

        val wasIn = inOfficeNetwork.getAndSet(true)
        val ipChanged = targetIp != lastPushedIp

        try {
            if (!wasIn && autoStartOnMatch) {
                startProxyServer(targetIp)
                if (webhookUrl.isNotBlank()) {
                    syncWithAppsScript(webhookUrl, setDesired = "ON", forcedIp = targetIp)
                    lastPushedIp = targetIp
                }
                return
            }

            if (ipChanged && proxyRunning.get()) {
                updateNotification("Proxy ĐANG BẬT tại $targetIp:$proxyPort (Basic Auth)")
            }

            if (webhookUrl.isNotBlank()) {
                val desired = syncWithAppsScript(webhookUrl, setDesired = null, forcedIp = targetIp)
                lastPushedIp = targetIp
                if (desired == "ON" && !proxyRunning.get()) {
                    startProxyServer(targetIp)
                    syncWithAppsScript(webhookUrl, setDesired = null, forcedIp = targetIp)
                } else if (desired == "OFF" && proxyRunning.get()) {
                    stopProxyServer(updateUi = true)
                    syncWithAppsScript(webhookUrl, setDesired = null, forcedIp = targetIp)
                }
            } else if (triggerFromNetworkEvent && autoStartOnMatch && !proxyRunning.get()) {
                startProxyServer(targetIp)
            }
        } catch (e: Exception) {
            saveRuntimeStatus(
                running = proxyRunning.get(),
                waiting = false,
                ip = targetIp,
                syncMsg = "Lỗi đồng bộ lúc ${nowTime()}",
                errorMsg = e.message ?: "Network error"
            )
        }
    }

    private fun startAsForeground(message: String) {
        val notif = buildNotification(message)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun startPollLoop() {
        if (pollScheduler != null && !pollScheduler!!.isShutdown) return
        pollScheduler = Executors.newSingleThreadScheduledExecutor()
        pollScheduler?.scheduleWithFixedDelay({
            syncExecutor.execute {
                evaluateNetworkAndSync(triggerFromNetworkEvent = false, forceManualSync = false)
            }
        }, 3, 4, TimeUnit.SECONDS)
    }

    private fun stopPollLoop() {
        pollScheduler?.shutdownNow()
        pollScheduler = null
    }

    @Synchronized
    private fun startProxyServer(knownIp: String = "") {
        if (proxyRunning.get() && serverSocket?.isClosed == false && boundPort == proxyPort) return

        // Dam bao dong sach socket cu truoc khi mo lai (tranh EADDRINUSE khi /off -> /start nhanh)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        boundPort = -1

        var lastEx: Exception? = null
        var openedSock: ServerSocket? = null

        for (attempt in 1..4) {
            var candidate: ServerSocket? = null
            try {
                candidate = ServerSocket()
                candidate.reuseAddress = true
                candidate.bind(InetSocketAddress("0.0.0.0", proxyPort), 64)
                openedSock = candidate
                lastEx = null
                break
            } catch (e: Exception) {
                lastEx = e
                try {
                    candidate?.close()
                } catch (_: Exception) {
                }
                if (attempt < 4) {
                    try {
                        Thread.sleep(350L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }

        if (openedSock == null) {
            proxyRunning.set(false)
            val isAddrInUse = lastEx is BindException ||
                (lastEx?.message?.contains("EADDRINUSE", ignoreCase = true) == true)
            val friendlyErr = if (isAddrInUse) {
                "Cổng $proxyPort đang bị ứng dụng khác chiếm (tắt EveryProxy hoặc đổi sang cổng 8081). [${lastEx?.message ?: "EADDRINUSE"}]"
            } else {
                lastEx?.message ?: "Bind failed"
            }
            lastBindError = friendlyErr
            updateNotification("Lỗi mở cổng $proxyPort (EADDRINUSE)")
            saveRuntimeStatus(
                running = false,
                waiting = false,
                ip = getTargetIpv4(),
                syncMsg = "Không mở được cổng $proxyPort",
                errorMsg = friendlyErr
            )
            return
        }

        val sock = openedSock
        serverSocket = sock
        boundPort = proxyPort
        lastBindError = ""
        proxyRunning.set(true)
        val ip = knownIp.ifBlank { getTargetIpv4() }
        val authTag = if (requireAuth) " (Basic Auth)" else ""
        updateNotification("Proxy ĐANG BẬT tại $ip:$proxyPort$authTag")
        saveRuntimeStatus(
            running = true,
            waiting = false,
            ip = ip,
            syncMsg = "Proxy đã bật lúc ${nowTime()}",
            errorMsg = ""
        )

        acceptThread = Thread {
            while (proxyRunning.get()) {
                try {
                    val client = sock.accept()
                    clientPool.execute { handleClient(client) }
                } catch (_: Exception) {
                    if (!proxyRunning.get() || sock.isClosed) break
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    private fun stopProxyServer(updateUi: Boolean = true) {
        proxyRunning.set(false)
        boundPort = -1
        lastBindError = ""
        val oldSock = serverSocket
        serverSocket = null
        try {
            oldSock?.close()
        } catch (_: Exception) {
        }
        disconnectAllSockets()
        val oldThread = acceptThread
        acceptThread = null
        if (oldThread != null && oldThread !== Thread.currentThread()) {
            try {
                oldThread.interrupt()
                oldThread.join(350L)
            } catch (_: Exception) {
            }
        }
        deviceStats.clear()
        if (updateUi) {
            val ip = getTargetIpv4()
            updateNotification("Proxy ĐANG TẮT (Đang chờ lệnh từ Google Chat)")
            saveRuntimeStatus(
                running = false,
                waiting = false,
                ip = ip,
                syncMsg = "Proxy đã tắt lúc ${nowTime()}",
                errorMsg = ""
            )
        }
    }

    private fun verifyBasicAuth(lines: List<String>): Boolean {
        if (!requireAuth) return true
        var authHeader: String? = null
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.lowercase(Locale.US).startsWith("proxy-authorization:")) {
                authHeader = line.substringAfter(":").trim()
                break
            }
        }
        if (authHeader.isNullOrBlank() || !authHeader.lowercase(Locale.US).startsWith("basic ")) {
            return false
        }
        return try {
            val b64 = authHeader.substring(6).trim()
            val decoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
            val colon = decoded.indexOf(':')
            if (colon <= 0) return false
            val u = decoded.substring(0, colon).trim()
            val p = decoded.substring(colon + 1)
            u.equals(authUser, ignoreCase = true) && p == authPass
        } catch (_: Exception) {
            false
        }
    }

    private fun sendHttpError(outStream: OutputStream, statusLine: String, bodyText: String, extraHeaders: String = "") {
        val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
        val resp = "HTTP/1.1 $statusLine\r\n" +
            extraHeaders +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${bodyBytes.size}\r\n" +
            "Proxy-Connection: close\r\n" +
            "Connection: close\r\n\r\n"
        outStream.write(resp.toByteArray(Charsets.ISO_8859_1))
        outStream.write(bodyBytes)
        outStream.flush()
    }

    private fun handleClient(client: Socket) {
        var remote: Socket? = null
        val clientIp = client.inetAddress?.hostAddress ?: ""
        var registered = false
        var activity: DeviceActivity? = null
        try {
            client.soTimeout = 15000
            val inStream = BufferedInputStream(client.getInputStream())
            val outStream = BufferedOutputStream(client.getOutputStream())

            // 1. Kiem tra IP bi Admin chan
            if (clientIp.isNotEmpty() && blockedIps.contains(clientIp)) {
                sendHttpError(outStream, "403 Forbidden", "IP cua ban ($clientIp) da bi Admin chan.\n")
                client.close()
                return
            }

            val headerBytes = readHeaders(inStream)
            if (headerBytes.isEmpty()) {
                client.close()
                return
            }

            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            val reqParts = lines[0].split(" ")
            if (reqParts.size < 3) {
                client.close()
                return
            }

            // 2. Kiem tra Basic Auth (HTTP 407)
            if (!verifyBasicAuth(lines)) {
                sendHttpError(
                    outStream,
                    "407 Proxy Authentication Required",
                    "Proxy Authentication Required. Go /status tren Google Chat de lay User/Pass.\n",
                    "Proxy-Authenticate: Basic realm=\"Foxconn Proxy\"\r\n"
                )
                client.close()
                return
            }

            // 3. Kiem tra gioi han so may ket noi dong thoi
            if (clientIp.isNotEmpty() && maxDevices > 0 && !deviceStats.containsKey(clientIp)) {
                if (countCurrentlyActiveIps() >= maxDevices) {
                    sendHttpError(
                        outStream,
                        "429 Too Many Requests",
                        "Da du gioi han $maxDevices may ket noi dong thoi.\n"
                    )
                    client.close()
                    return
                }
            }

            if (clientIp.isNotEmpty()) {
                registerSocket(clientIp, client)
                registered = true
                activity = recordDeviceConnect(clientIp)
            }

            val method = reqParts[0].uppercase(Locale.US)
            val target = reqParts[1]
            val version = reqParts[2]

            if (method == "CONNECT") {
                val idx = target.lastIndexOf(':')
                val host = if (idx > 0) target.substring(0, idx) else target
                val port = if (idx > 0) target.substring(idx + 1).toIntOrNull() ?: 443 else 443

                remote = Socket()
                remote.connect(InetSocketAddress(host, port), 10000)
                remote.soTimeout = 30000
                if (clientIp.isNotEmpty()) registerSocket(clientIp, remote)

                outStream.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                outStream.flush()

                forwardBidirectional(inStream, outStream, remote.getInputStream(), remote.getOutputStream(), activity)
            } else {
                val url = URL(target)
                val host = url.host
                val port = if (url.port != -1) url.port else 80
                val path = url.file.ifEmpty { "/" }

                remote = Socket()
                remote.connect(InetSocketAddress(host, port), 10000)
                remote.soTimeout = 30000
                if (clientIp.isNotEmpty()) registerSocket(clientIp, remote)

                val rebuilt = StringBuilder()
                rebuilt.append("$method $path $version\r\n")
                for (i in 1 until lines.size) {
                    val line = lines[i]
                    val lower = line.lowercase(Locale.US)
                    if (line.isNotBlank() &&
                        !lower.startsWith("proxy-connection:") &&
                        !lower.startsWith("proxy-authorization:")
                    ) {
                        rebuilt.append(line).append("\r\n")
                    }
                }
                rebuilt.append("\r\n")

                val remOut = remote.getOutputStream()
                remOut.write(rebuilt.toString().toByteArray(Charsets.ISO_8859_1))
                remOut.flush()

                forwardBidirectional(inStream, outStream, remote.getInputStream(), remOut, activity)
            }
        } catch (_: Exception) {
        } finally {
            if (registered && clientIp.isNotEmpty()) {
                unregisterSocket(clientIp, client)
                if (remote != null) unregisterSocket(clientIp, remote)
            }
            recordDeviceDisconnect(activity)
            try { client.close() } catch (_: Exception) {}
            try { remote?.close() } catch (_: Exception) {}
        }
    }

    private fun readHeaders(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        var matched = 0
        while (out.size() < 65536) {
            val b = input.read()
            if (b == -1) break
            out.write(b)
            matched = when {
                matched == 0 && b == '\r'.code -> 1
                matched == 1 && b == '\n'.code -> 2
                matched == 2 && b == '\r'.code -> 3
                matched == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) break
        }
        return out.toByteArray()
    }

    private fun forwardBidirectional(
        cIn: InputStream,
        cOut: OutputStream,
        rIn: InputStream,
        rOut: OutputStream,
        activity: DeviceActivity?
    ) {
        val t1 = Thread {
            copyStream(cIn, rOut, activity)
        }.apply {
            isDaemon = true
            start()
        }
        copyStream(rIn, cOut, activity)
        try {
            t1.join(1000)
        } catch (_: Exception) {
        }
    }

    private fun copyStream(src: InputStream, dst: OutputStream, activity: DeviceActivity?) {
        val buf = ByteArray(16384)
        var lastTouch = 0L
        try {
            while (true) {
                val n = src.read(buf)
                if (n <= 0) break
                dst.write(buf, 0, n)
                dst.flush()
                if (activity != null) {
                    val now = System.currentTimeMillis()
                    if (now - lastTouch >= 2000L) {
                        activity.lastActiveMs = now
                        lastTouch = now
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun syncWithAppsScript(
        baseUrl: String,
        setDesired: String?,
        forcedIp: String? = null,
        forcedSsid: String? = null
    ): String? {
        if (baseUrl.isBlank()) return null

        val ip = forcedIp ?: getTargetIpv4()
        val ssid = forcedSsid ?: getWifiSsid()
        val running = if (proxyRunning.get() && ip.isNotEmpty()) "1" else "0"
        val clientsParam = if (proxyRunning.get() && ip.isNotEmpty()) buildActiveDevicesParam() else ""

        val sep = if (baseUrl.contains("?")) "&" else "?"
        val sb = StringBuilder(baseUrl)
        sb.append(sep)
        sb.append("action=sync")
        sb.append("&ip=").append(URLEncoder.encode(ip, "UTF-8"))
        sb.append("&port=").append(proxyPort)
        sb.append("&ssid=").append(URLEncoder.encode(ssid, "UTF-8"))
        sb.append("&running=").append(running)
        sb.append("&clients=").append(URLEncoder.encode(clientsParam, "UTF-8"))
        if (!setDesired.isNullOrBlank()) {
            sb.append("&setDesired=").append(URLEncoder.encode(setDesired, "UTF-8"))
        }

        val responseText = httpGetWithRedirect(sb.toString())
        val json = JSONObject(responseText)
        val desired = json.optString("desiredState", "")
        applySyncedAuthAndPolicy(json)

        if (ip.isNotEmpty()) {
            val authInfo = if (requireAuth) " • Auth: $authUser" else " • Không Auth"
            val keepErr = if (!proxyRunning.get() && lastBindError.isNotBlank()) lastBindError else ""
            saveRuntimeStatus(
                running = proxyRunning.get(),
                waiting = false,
                ip = ip,
                syncMsg = "Đồng bộ OK lúc ${nowTime()} (Chat: ${desired.ifEmpty { "?" }}$authInfo)",
                errorMsg = keepErr
            )
        }
        return desired.ifEmpty { null }
    }

    private fun httpGetWithRedirect(startUrl: String): String {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects < 5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 10000
                readTimeout = 10000
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: break
                    currentUrl = loc
                    redirects++
                    continue
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                return stream?.bufferedReader()?.use { it.readText() } ?: "{}"
            } finally {
                conn.disconnect()
            }
        }
        return "{}"
    }

    private fun getTargetIpv4(): String {
        val allCandidates = LinkedHashSet<String>()

        for (ip in cachedWifiIps) {
            if (ip.isNotBlank()) allCandidates.add(ip)
        }

        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val activeNet = cm.activeNetwork
            val caps = activeNet?.let { cm.getNetworkCapabilities(it) }
            if (activeNet != null && caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                val lp = cm.getLinkProperties(activeNet)
                if (lp != null) {
                    for (ip in extractIpv4List(lp)) {
                        allCandidates.add(ip)
                    }
                }
            }
        } catch (_: Exception) {
        }

        val nonWifiCandidates = mutableListOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            if (interfaces != null) {
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    val name = intf.name.lowercase(Locale.US)
                    val addrs = intf.inetAddresses
                    for (addr in addrs) {
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            val host = addr.hostAddress ?: continue
                            if (name.startsWith("wlan") || name.startsWith("wifi")) {
                                allCandidates.add(host)
                            } else {
                                nonWifiCandidates.add(host)
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        allCandidates.addAll(nonWifiCandidates)

        val pattern = ipPrefix.trim()
        if (pattern.isNotEmpty()) {
            val matched = allCandidates.firstOrNull { matchesIpPattern(it, pattern) }
            if (matched != null) return matched
            if (onlyMatchPrefix) return ""
        }

        return allCandidates.firstOrNull() ?: ""
    }

    @Suppress("DEPRECATION")
    private fun getWifiSsid(): String {
        return try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val raw = wm.connectionInfo?.ssid ?: ""
            val cleaned = raw.trim('"')
            if (cleaned.isBlank() || cleaned == "<unknown ssid>") "Wi-Fi" else cleaned
        } catch (_: Exception) {
            "Wi-Fi"
        }
    }

    private fun saveRuntimeStatus(
        running: Boolean,
        waiting: Boolean,
        ip: String,
        syncMsg: String,
        errorMsg: String
    ) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putBoolean(KEY_STATUS_RUNNING, running)
            .putBoolean(KEY_STATUS_WAITING, waiting)
            .putString(KEY_STATUS_IP, ip)
            .putString(KEY_STATUS_SYNC, syncMsg)
            .putString(KEY_STATUS_ERROR, errorMsg)
            .apply()
    }

    private fun nowTime(): String {
        return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ProxyChatBridge::WakeLock")
            wakeLock?.setReferenceCounted(false)
            wakeLock?.acquire(12 * 60 * 60 * 1000L)
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(content: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ProxyChatBridge")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(content: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(content))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Proxy Chat Bridge Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        unregisterNetworkWatcher()
        stopProxyServer(updateUi = false)
        stopPollLoop()
        releaseWakeLock()
        clientPool.shutdownNow()
        syncExecutor.shutdownNow()
        dnsExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
