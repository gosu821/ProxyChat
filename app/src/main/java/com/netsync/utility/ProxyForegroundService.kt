package com.netsync.utility

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private sealed class SyncWork {
    object Sync : SyncWork()
    data class AuthUpdate(val user: String, val pass: String, val requireAuth: Boolean) : SyncWork()
}

internal object NetworkUtils {
    fun findWifiIpv4(context: Context): String {
        val candidates = ArrayList<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            if (interfaces != null) {
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    val name = intf.name.lowercase(Locale.US)
                    if (!name.startsWith("wlan") && !name.startsWith("wifi")) continue
                    for (addr in intf.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress
                            if (!host.isNullOrBlank()) candidates.add(host)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        candidates.firstOrNull { SecurityGuard.isLanClientAddress(it) }?.let { return it }
        candidates.firstOrNull()?.let { return it }

        try {
            val cm = context.applicationContext
                .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val active = cm.activeNetwork ?: return ""
            val caps = cm.getNetworkCapabilities(active) ?: return ""
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return ""
            val lp = cm.getLinkProperties(active) ?: return ""
            for (linkAddress in lp.linkAddresses) {
                val address = linkAddress.address
                if (address is Inet4Address && !address.isLoopbackAddress) {
                    val host = address.hostAddress
                    if (!host.isNullOrBlank()) return host
                }
            }
        } catch (_: Exception) {
        }
        return ""
    }

    @Suppress("DEPRECATION")
    fun readWifiSsid(context: Context): String {
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val raw = wm.connectionInfo?.ssid ?: ""
            val cleaned = raw.trim().trim('"').trim()
            if (cleaned.isEmpty() || cleaned.contains("unknown", ignoreCase = true) || cleaned == "0x") {
                "Wi-Fi"
            } else {
                cleaned
            }
        } catch (_: Exception) {
            "Wi-Fi"
        }
    }
}

class ProxyForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "netsync_background_service"
        private const val NOTIFICATION_ID = 4201

        const val ACTION_INIT = "com.netsync.utility.action.INIT"
        const val ACTION_SET_RUNNING = "com.netsync.utility.action.SET_RUNNING"
        const val ACTION_FORCE_SYNC = "com.netsync.utility.action.FORCE_SYNC"
        const val ACTION_UPDATE_AUTH = "com.netsync.utility.action.UPDATE_AUTH"
        const val ACTION_CONFIG_CHANGED = "com.netsync.utility.action.CONFIG_CHANGED"

        const val EXTRA_ENABLED = "extra_enabled"
        const val EXTRA_USER = "extra_user"
        const val EXTRA_PASS = "extra_pass"
        const val EXTRA_REQUIRE_AUTH = "extra_require_auth"

        fun start(context: Context) {
            val intent = Intent(context, ProxyForegroundService::class.java).apply {
                action = ACTION_INIT
            }
            dispatch(context, intent)
        }

        fun setRunning(context: Context, enabled: Boolean) {
            val intent = Intent(context, ProxyForegroundService::class.java).apply {
                action = ACTION_SET_RUNNING
                putExtra(EXTRA_ENABLED, enabled)
            }
            dispatch(context, intent)
        }

        fun forceSync(context: Context) {
            val intent = Intent(context, ProxyForegroundService::class.java).apply {
                action = ACTION_FORCE_SYNC
            }
            dispatch(context, intent)
        }

        fun updateAuth(context: Context, user: String, pass: String, requireAuth: Boolean) {
            val intent = Intent(context, ProxyForegroundService::class.java).apply {
                action = ACTION_UPDATE_AUTH
                putExtra(EXTRA_USER, user)
                putExtra(EXTRA_PASS, pass)
                putExtra(EXTRA_REQUIRE_AUTH, requireAuth)
            }
            dispatch(context, intent)
        }

        fun configChanged(context: Context) {
            val intent = Intent(context, ProxyForegroundService::class.java).apply {
                action = ACTION_CONFIG_CHANGED
            }
            dispatch(context, intent)
        }

        private fun dispatch(context: Context, intent: Intent) {
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = ProxyServerEngine { refreshRuntimeState() }
    private val backend = BackendSyncManager()
    private val syncChannel = Channel<SyncWork>(Channel.UNLIMITED)
    private val networkSignals = Channel<Unit>(Channel.CONFLATED)
    private val syncQueued = AtomicBoolean(false)
    private val pendingSetDesired = AtomicReference<String?>(null)
    private val pendingLocalAuth = AtomicBoolean(false)

    private lateinit var configStore: ConfigStore

    @Volatile
    private var desiredOn = false

    @Volatile
    private var currentIp = ""

    @Volatile
    private var currentSsid = "Wi-Fi"

    @Volatile
    private var lastBindError = ""

    @Volatile
    private var lastSyncAtMs = 0L

    @Volatile
    private var lastSyncOk = true

    @Volatile
    private var lastSyncError = ""

    @Volatile
    private var syncInFlight = false

    @Volatile
    private var lastResponse: BackendResponse? = null

    @Volatile
    private var queuedAuthUpdate: SyncWork.AuthUpdate? = null

    private var suppressNextAuthDisconnect = false
    private var lastForcedReportMs = 0L

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private var prevBytesUp = 0L
    private var prevBytesDown = 0L
    private var prevSampleMs = 0L

    override fun onCreate() {
        super.onCreate()
        configStore = ConfigStore.get(applicationContext)
        val cfg = configStore.config.value
        desiredOn = cfg.desiredOn
        engine.setMaxDevices(cfg.maxDevices)
        engine.updateAuth(cfg.authUser, cfg.authPass, cfg.requireAuth, forceDisconnect = false)
        createNotificationChannel()
        startAsForeground()
        registerNetworkWatcher()
        startTicker()
        startNetworkSignalWorker()
        startSyncWorker()
        startPollLoop()
        scope.launch {
            rescanNetworkAndApply()
            requestSync()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_INIT
        when (action) {
            ACTION_INIT -> requestSync()
            ACTION_SET_RUNNING -> {
                val enabled = intent?.getBooleanExtra(EXTRA_ENABLED, false) ?: false
                scope.launch { applyUserDesired(enabled) }
            }
            ACTION_FORCE_SYNC -> {
                scope.launch {
                    rescanNetworkAndApply()
                    refreshRuntimeState()
                    requestSync()
                }
            }
            ACTION_UPDATE_AUTH -> {
                val user = intent?.getStringExtra(EXTRA_USER) ?: ""
                val pass = intent?.getStringExtra(EXTRA_PASS) ?: ""
                val require = intent?.getBooleanExtra(EXTRA_REQUIRE_AUTH, configStore.config.value.requireAuth)
                    ?: configStore.config.value.requireAuth
                scope.launch { applyLocalAuthAndPush(user, pass, require) }
            }
            ACTION_CONFIG_CHANGED -> {
                scope.launch {
                    rescanNetworkAndApply()
                    refreshRuntimeState()
                    requestSync()
                }
            }
        }
        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Background service",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Background sync"
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("NetSync")
            .setContentText("Background sync active")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .build()
    }

    private fun startAsForeground() {
        val notification = buildNotification()
        try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                }
                else -> startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            try {
                startForeground(NOTIFICATION_ID, notification)
            } catch (_: Exception) {
            }
        }
    }

    private fun registerNetworkWatcher() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    networkSignals.trySend(Unit)
                }

                override fun onLost(network: Network) {
                    networkSignals.trySend(Unit)
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    networkSignals.trySend(Unit)
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    networkSignals.trySend(Unit)
                }
            }
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkWatcher() {
        try {
            val callback = networkCallback ?: return
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
        networkCallback = null
    }

    private fun startNetworkSignalWorker() {
        scope.launch {
            for (signal in networkSignals) {
                delay(600L)
                while (networkSignals.tryReceive().isSuccess) {
                }
                rescanNetworkAndApply()
                refreshRuntimeState()
                requestSync()
            }
        }
    }

    private fun startSyncWorker() {
        scope.launch {
            for (work in syncChannel) {
                when (work) {
                    is SyncWork.Sync -> {
                        syncQueued.set(false)
                        performSync()
                    }
                    is SyncWork.AuthUpdate -> performAuthUpdate(work.user, work.pass, work.requireAuth)
                }
            }
        }
    }

    private fun startPollLoop() {
        scope.launch {
            while (isActive) {
                val delayMs = if (engine.isRunning) 4000L else 10000L
                delay(delayMs)
                requestSync()
            }
        }
    }

    private fun startTicker() {
        scope.launch {
            while (isActive) {
                delay(1000L)
                refreshRuntimeState(computeSpeed = true)
            }
        }
    }

    private fun requestSync() {
        if (syncQueued.compareAndSet(false, true)) {
            syncChannel.trySend(SyncWork.Sync)
        }
    }

    @Synchronized
    private fun applyUserDesired(enabled: Boolean) {
        desiredOn = enabled
        configStore.setDesiredOn(enabled)
        pendingSetDesired.set(if (enabled) "ON" else "OFF")
        currentSsid = NetworkUtils.readWifiSsid(this)
        val ip = NetworkUtils.findWifiIpv4(this)
        if (ip.isNotEmpty()) currentIp = ip
        if (enabled) {
            if (currentIp.isNotEmpty()) {
                startEngineLocked(currentIp, configStore.config.value.proxyPort)
            } else {
                lastBindError = ""
                stopEngineLocked()
            }
        } else {
            stopEngineLocked()
        }
        refreshRuntimeState()
        requestSync()
    }

    @Synchronized
    private fun rescanNetworkAndApply(): Boolean {
        val cfg = configStore.config.value
        val newIp = NetworkUtils.findWifiIpv4(this)
        val newSsid = NetworkUtils.readWifiSsid(this)
        val ipChanged = newIp != currentIp
        currentIp = newIp
        currentSsid = newSsid
        if (desiredOn) {
            if (newIp.isNotEmpty()) {
                if (!engine.isRunning || ipChanged || engine.boundIp != newIp ||
                    engine.boundPort != cfg.proxyPort
                ) {
                    startEngineLocked(newIp, cfg.proxyPort)
                }
            } else if (engine.isRunning) {
                lastBindError = ""
                stopEngineLocked()
            }
        } else if (engine.isRunning) {
            stopEngineLocked()
        }
        refreshRuntimeState()
        return ipChanged
    }

    @Synchronized
    private fun startEngineLocked(ip: String, port: Int): Boolean {
        if (engine.isRunning && engine.boundIp == ip && engine.boundPort == port) {
            acquireLocksLocked()
            return true
        }
        val ok = engine.start(ip, port)
        if (ok) {
            lastBindError = ""
            acquireLocksLocked()
        } else {
            lastBindError = engine.lastError ?: "Unable to bind port $port"
            releaseLocksLocked()
        }
        refreshRuntimeState()
        return ok
    }

    @Synchronized
    private fun stopEngineLocked() {
        engine.stop()
        releaseLocksLocked()
        refreshRuntimeState()
    }

    @Suppress("DEPRECATION")
    @Synchronized
    private fun acquireLocksLocked() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NetSync:service").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire()
            }
        } catch (_: Exception) {
        }
        try {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "NetSync:wifi").apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld != true) {
                wifiLock?.acquire()
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    private fun releaseLocksLocked() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Exception) {
        }
        wifiLock = null
    }

    @Synchronized
    private fun applyLocalAuthAndPush(rawUser: String, rawPass: String, requireAuth: Boolean) {
        val cfg = configStore.config.value
        val user = ConfigStore.sanitizeCredential(rawUser, cfg.authUser)
        val pass = ConfigStore.sanitizeCredential(rawPass, cfg.authPass)
        val changed = user != cfg.authUser || pass != cfg.authPass || requireAuth != cfg.requireAuth
        rescanNetworkAndApply()
        if (!changed) {
            refreshRuntimeState()
            return
        }
        configStore.setLocalAuth(user, pass, requireAuth)
        engine.updateAuth(user, pass, requireAuth, forceDisconnect = true)
        suppressNextAuthDisconnect = true
        refreshRuntimeState()
        pendingLocalAuth.set(true)
        val update = SyncWork.AuthUpdate(user, pass, requireAuth)
        if (configStore.config.value.backendUrl.isNotBlank()) {
            syncChannel.trySend(update)
        } else {
            queuedAuthUpdate = update
        }
    }

    private suspend fun performAuthUpdate(user: String, pass: String, requireAuth: Boolean) {
        val baseUrl = configStore.config.value.backendUrl.trim()
        if (baseUrl.isEmpty()) {
            queuedAuthUpdate = SyncWork.AuthUpdate(user, pass, requireAuth)
            return
        }
        syncInFlight = true
        refreshRuntimeState()
        val fallback = buildFallbackResponse()
        val result = try {
            backend.updateAuth(baseUrl, user, pass, requireAuth, fallback)
        } catch (e: Exception) {
            Result.failure<BackendResponse>(e)
        }
        result.fold(
            onSuccess = { response ->
                pendingLocalAuth.set(false)
                queuedAuthUpdate = null
                lastResponse = response
                lastSyncAtMs = System.currentTimeMillis()
                lastSyncOk = true
                lastSyncError = ""
                val followUp = applyBackendResponse(response)
                syncInFlight = false
                refreshRuntimeState()
                if (followUp) requestSync()
            },
            onFailure = { error ->
                pendingLocalAuth.set(false)
                queuedAuthUpdate = null
                lastSyncAtMs = System.currentTimeMillis()
                lastSyncOk = false
                lastSyncError = error.message ?: "Auth update failed"
                syncInFlight = false
                refreshRuntimeState()
            }
        )
    }

    private suspend fun performSync() {
        val baseUrl = configStore.config.value.backendUrl.trim()
        if (baseUrl.isEmpty()) {
            lastSyncOk = false
            lastSyncError = "Backend URL not configured"
            syncInFlight = false
            refreshRuntimeState()
            return
        }
        if (pendingLocalAuth.get()) {
            val queued = queuedAuthUpdate
            if (queued != null) {
                queuedAuthUpdate = null
                syncChannel.trySend(queued)
            }
            syncInFlight = false
            return
        }
        syncInFlight = true
        refreshRuntimeState()
        rescanNetworkAndApply()
        val cfg = configStore.config.value
        val desiredToSend = pendingSetDesired.getAndSet(null)
        val running = engine.isRunning
        val report = SyncReport(
            ip = currentIp,
            port = cfg.proxyPort,
            ssid = currentSsid.ifBlank { "Wi-Fi" },
            running = running,
            clients = if (running) engine.clientsParam() else ""
        )
        val fallback = buildFallbackResponse()
        val result = try {
            backend.sync(baseUrl, report, desiredToSend, fallback)
        } catch (e: Exception) {
            Result.failure<BackendResponse>(e)
        }
        result.fold(
            onSuccess = { response ->
                lastResponse = response
                lastSyncAtMs = System.currentTimeMillis()
                lastSyncOk = true
                lastSyncError = ""
                val followUp = applyBackendResponse(response)
                syncInFlight = false
                refreshRuntimeState()
                if (followUp) requestSync()
            },
            onFailure = { error ->
                if (desiredToSend != null) {
                    pendingSetDesired.compareAndSet(null, desiredToSend)
                }
                lastSyncAtMs = System.currentTimeMillis()
                lastSyncOk = false
                lastSyncError = error.message ?: "Sync failed"
                syncInFlight = false
                refreshRuntimeState()
            }
        )
    }

    @Synchronized
    private fun applyBackendResponse(response: BackendResponse): Boolean {
        var needsFollowUp = false
        val wantOn = response.desiredState == "ON"
        if (wantOn != desiredOn) {
            desiredOn = wantOn
            configStore.setDesiredOn(wantOn)
            if (wantOn) {
                if (currentIp.isNotEmpty()) {
                    needsFollowUp = startEngineLocked(currentIp, configStore.config.value.proxyPort)
                } else {
                    stopEngineLocked()
                }
            } else {
                stopEngineLocked()
                needsFollowUp = true
            }
        } else if (wantOn && !engine.isRunning && currentIp.isNotEmpty()) {
            needsFollowUp = startEngineLocked(currentIp, configStore.config.value.proxyPort)
        } else if (!wantOn && engine.isRunning) {
            stopEngineLocked()
            needsFollowUp = true
        }

        val cfg = configStore.config.value
        if (!pendingLocalAuth.get()) {
            val versionIncreased = response.hasAuthVersion && response.authVersion > cfg.authVersion
            val credsChanged = response.authUser != cfg.authUser ||
                response.authPass != cfg.authPass ||
                response.requireAuth != cfg.requireAuth
            if (credsChanged || (response.hasAuthVersion && response.authVersion != cfg.authVersion)) {
                val newVersion = if (response.hasAuthVersion) response.authVersion else cfg.authVersion
                configStore.setRemoteAuth(response.authUser, response.authPass, response.requireAuth, newVersion)
                engine.updateAuth(response.authUser, response.authPass, response.requireAuth, forceDisconnect = false)
                val suppressed = suppressNextAuthDisconnect
                if (suppressed) suppressNextAuthDisconnect = false
                val shouldCut = credsChanged || (versionIncreased && !suppressed)
                if (shouldCut) {
                    engine.disconnectAll()
                }
            }
        }

        if (response.maxDevices != cfg.maxDevices) {
            configStore.setMaxDevices(response.maxDevices)
        }
        engine.setMaxDevices(response.maxDevices)
        engine.applyBlockedIps(response.blockedIps.toSet())

        val seqIncreased = response.syncSeq > cfg.lastSyncSeq
        if (seqIncreased) {
            configStore.setLastSyncSeq(response.syncSeq)
        }
        val force = response.forceSync || response.forceNetworkSync || seqIncreased
        if (force) {
            val ipChanged = rescanNetworkAndApply()
            val now = System.currentTimeMillis()
            if (ipChanged || now - lastForcedReportMs > 1500L) {
                lastForcedReportMs = now
                needsFollowUp = true
            }
        }

        refreshRuntimeState()
        return needsFollowUp
    }

    private fun buildFallbackResponse(): BackendResponse {
        val cfg = configStore.config.value
        val previous = lastResponse
        return BackendResponse(
            ok = true,
            desiredState = if (desiredOn) "ON" else "OFF",
            forceSync = false,
            forceNetworkSync = false,
            syncSeq = cfg.lastSyncSeq,
            hasAuthVersion = true,
            requireAuth = cfg.requireAuth,
            authUser = cfg.authUser,
            authPass = cfg.authPass,
            authVersion = cfg.authVersion,
            maxDevices = cfg.maxDevices,
            blockedIps = previous?.blockedIps ?: emptyList()
        )
    }

    private fun refreshRuntimeState(computeSpeed: Boolean = false) {
        val cfg = configStore.config.value
        val snapshot = engine.snapshot()
        val now = System.currentTimeMillis()
        var upKbps = 0.0
        var downKbps = 0.0
        if (computeSpeed) {
            val elapsed = (now - prevSampleMs) / 1000.0
            if (prevSampleMs > 0L && elapsed > 0.0) {
                upKbps = ((snapshot.bytesUp - prevBytesUp).coerceAtLeast(0L) / 1024.0) / elapsed
                downKbps = ((snapshot.bytesDown - prevBytesDown).coerceAtLeast(0L) / 1024.0) / elapsed
            }
            prevBytesUp = snapshot.bytesUp
            prevBytesDown = snapshot.bytesDown
            prevSampleMs = now
        }
        AppState.update { previous ->
            previous.copy(
                running = snapshot.running,
                desiredOn = desiredOn,
                ip = currentIp,
                port = cfg.proxyPort,
                ssid = currentSsid.ifBlank { "Wi-Fi" },
                activeClients = snapshot.activeClients,
                maxDevices = cfg.maxDevices,
                totalSockets = snapshot.totalSockets,
                speedUpKbps = if (computeSpeed) upKbps else previous.speedUpKbps,
                speedDownKbps = if (computeSpeed) downKbps else previous.speedDownKbps,
                clients = snapshot.clients,
                lastSyncAtMs = lastSyncAtMs,
                syncInFlight = syncInFlight,
                syncOk = lastSyncOk,
                syncError = lastSyncError,
                authVersion = cfg.authVersion,
                blockedCount = engine.blockedCount,
                bindError = lastBindError
            )
        }
    }

    override fun onDestroy() {
        unregisterNetworkWatcher()
        try {
            syncChannel.close()
        } catch (_: Exception) {
        }
        scope.cancel()
        releaseLocksLocked()
        engine.shutdown()
        backend.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
