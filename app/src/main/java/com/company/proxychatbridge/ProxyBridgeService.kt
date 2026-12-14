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
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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

        const val KEY_STATUS_RUNNING = "status_running"
        const val KEY_STATUS_IP = "status_ip"
        const val KEY_STATUS_SYNC = "status_sync"
        const val KEY_STATUS_ERROR = "status_error"
        const val KEY_STATUS_WAITING = "status_waiting"

        const val DEFAULT_IP_PREFIX = "10.23x"

        const val ACTION_START_BRIDGE = "com.company.proxychatbridge.START_BRIDGE"
        const val ACTION_STOP_BRIDGE = "com.company.proxychatbridge.STOP_BRIDGE"
        const val ACTION_SYNC_NOW = "com.company.proxychatbridge.SYNC_NOW"

        const val EXTRA_WEBHOOK_URL = "extra_webhook_url"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_AUTO_POLL = "extra_auto_poll"
        const val EXTRA_IP_PREFIX = "extra_ip_prefix"
        const val EXTRA_ONLY_MATCH_PREFIX = "extra_only_match_prefix"
        const val EXTRA_AUTO_START_ON_MATCH = "extra_auto_start_on_match"

        private const val CHANNEL_ID = "proxy_bridge_channel"
        private const val NOTIF_ID = 1001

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

    private val clientPool = Executors.newCachedThreadPool()
    private val syncExecutor = Executors.newSingleThreadExecutor()
    private var pollScheduler: ScheduledExecutorService? = null
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val proxyRunning = AtomicBoolean(false)
    private val inOfficeNetwork = AtomicBoolean(false)

    @Volatile private var webhookUrl: String = ""
    @Volatile private var proxyPort: Int = 8080
    @Volatile private var autoPoll: Boolean = true
    @Volatile private var ipPrefix: String = DEFAULT_IP_PREFIX
    @Volatile private var onlyMatchPrefix: Boolean = true
    @Volatile private var autoStartOnMatch: Boolean = true
    @Volatile private var cachedWifiIps: List<String> = emptyList()
    @Volatile private var lastPushedIp: String = ""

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

        startAsForeground("Đang theo dõi mạng ${ipPrefix.ifEmpty { "Wi-Fi" }} | Cổng $proxyPort")

        if (action == ACTION_START_BRIDGE) {
            syncExecutor.execute {
                val targetIp = getTargetIpv4()
                if (targetIp.isNotEmpty()) {
                    inOfficeNetwork.set(true)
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
                // Cho Wi-Fi on dinh routing trong 800ms sau khi nhan DHCP
                Thread.sleep(800)
            } catch (_: InterruptedException) {
            }
            evaluateNetworkAndSync(triggerFromNetworkEvent = true, forceManualSync = false)
        }
    }

    private fun evaluateNetworkAndSync(triggerFromNetworkEvent: Boolean, forceManualSync: Boolean) {
        val targetIp = getTargetIpv4()

        // 1. Truong hop KHONG nam trong dai 10.23x (khi bat che do chi nhan mang 10.23x)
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

        // 2. Truong hop DA NHAN DIEN dung dai 10.23x (hoac tat loc mang)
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
                // Vua vao lai mang 10.23x -> tu bat Proxy va day IP len Google Chat ngay
                startProxyServer(targetIp)
                if (webhookUrl.isNotBlank()) {
                    syncWithAppsScript(webhookUrl, setDesired = "ON", forcedIp = targetIp)
                    lastPushedIp = targetIp
                }
                return
            }

            if (ipChanged && proxyRunning.get()) {
                updateNotification("Proxy ĐANG BẬT tại $targetIp:$proxyPort")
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
        if (proxyRunning.get()) return
        try {
            val sock = ServerSocket()
            sock.reuseAddress = true
            sock.bind(InetSocketAddress("0.0.0.0", proxyPort))
            serverSocket = sock
            proxyRunning.set(true)
            val ip = knownIp.ifBlank { getTargetIpv4() }
            updateNotification("Proxy ĐANG BẬT tại $ip:$proxyPort")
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
                        if (!proxyRunning.get()) break
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            proxyRunning.set(false)
            updateNotification("Lỗi mở cổng $proxyPort")
            saveRuntimeStatus(
                running = false,
                waiting = false,
                ip = getTargetIpv4(),
                syncMsg = "Không mở được cổng $proxyPort",
                errorMsg = e.message ?: ""
            )
        }
    }

    @Synchronized
    private fun stopProxyServer(updateUi: Boolean = true) {
        proxyRunning.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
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

    private fun handleClient(client: Socket) {
        var remote: Socket? = null
        try {
            client.soTimeout = 15000
            val inStream = BufferedInputStream(client.getInputStream())
            val outStream = BufferedOutputStream(client.getOutputStream())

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

                outStream.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                outStream.flush()

                forwardBidirectional(inStream, outStream, remote.getInputStream(), remote.getOutputStream())
            } else {
                val url = URL(target)
                val host = url.host
                val port = if (url.port != -1) url.port else 80
                val path = url.file.ifEmpty { "/" }

                remote = Socket()
                remote.connect(InetSocketAddress(host, port), 10000)
                remote.soTimeout = 30000

                val rebuilt = StringBuilder()
                rebuilt.append("$method $path $version\r\n")
                for (i in 1 until lines.size) {
                    val line = lines[i]
                    if (line.isNotBlank() && !line.lowercase(Locale.US).startsWith("proxy-connection:")) {
                        rebuilt.append(line).append("\r\n")
                    }
                }
                rebuilt.append("\r\n")

                val remOut = remote.getOutputStream()
                remOut.write(rebuilt.toString().toByteArray(Charsets.ISO_8859_1))
                remOut.flush()

                forwardBidirectional(inStream, outStream, remote.getInputStream(), remOut)
            }
        } catch (_: Exception) {
        } finally {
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
        rOut: OutputStream
    ) {
        val t1 = Thread {
            copyStream(cIn, rOut)
        }.apply {
            isDaemon = true
            start()
        }
        copyStream(rIn, cOut)
        try {
            t1.join(1000)
        } catch (_: Exception) {
        }
    }

    private fun copyStream(src: InputStream, dst: OutputStream) {
        val buf = ByteArray(16384)
        try {
            while (true) {
                val n = src.read(buf)
                if (n <= 0) break
                dst.write(buf, 0, n)
                dst.flush()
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

        val sep = if (baseUrl.contains("?")) "&" else "?"
        val sb = StringBuilder(baseUrl)
        sb.append(sep)
        sb.append("action=sync")
        sb.append("&ip=").append(URLEncoder.encode(ip, "UTF-8"))
        sb.append("&port=").append(proxyPort)
        sb.append("&ssid=").append(URLEncoder.encode(ssid, "UTF-8"))
        sb.append("&running=").append(running)
        if (!setDesired.isNullOrBlank()) {
            sb.append("&setDesired=").append(URLEncoder.encode(setDesired, "UTF-8"))
        }

        val responseText = httpGetWithRedirect(sb.toString())
        val json = JSONObject(responseText)
        val desired = json.optString("desiredState", "")
        if (ip.isNotEmpty()) {
            saveRuntimeStatus(
                running = proxyRunning.get(),
                waiting = false,
                ip = ip,
                syncMsg = "Đồng bộ OK lúc ${nowTime()} (Lệnh Chat: ${desired.ifEmpty { "?" }})",
                errorMsg = ""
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

        // 1. Uu tien IP tu LinkProperties cua Wi-Fi Callback
        for (ip in cachedWifiIps) {
            if (ip.isNotBlank()) allCandidates.add(ip)
        }

        // 2. Kiem tra them activeNetwork tu ConnectivityManager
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

        // 3. Quet tat ca NetworkInterface (uu tien giao dien wlan/wifi)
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
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
