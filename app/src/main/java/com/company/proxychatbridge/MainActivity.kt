package com.company.proxychatbridge

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var edtUrl: EditText
    private lateinit var edtPort: EditText
    private lateinit var edtPrefix: EditText
    private lateinit var edtAuthUser: EditText
    private lateinit var edtAuthPass: EditText
    private lateinit var chkRequireAuth: CheckBox
    private lateinit var chkOnlyMatchPrefix: CheckBox
    private lateinit var chkAutoStartOnMatch: CheckBox
    private lateinit var chkAutoPoll: CheckBox
    private lateinit var chkAutoStart: CheckBox
    private lateinit var txtStatus: TextView
    private lateinit var txtSync: TextView
    private lateinit var txtClients: TextView

    private val uiHandler = Handler(Looper.getMainLooper())
    private val statusRefresher = object : Runnable {
        override fun run() {
            refreshStatusView()
            uiHandler.postDelayed(this, 1500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()

        val prefs = getSharedPreferences(ProxyBridgeService.PREFS_NAME, MODE_PRIVATE)

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 44, 44, 44)
        }

        val title = TextView(this).apply {
            text = "ProxyChatBridge v1.3.1 (Basic Auth + Fix 8080)"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 16)
        }

        txtStatus = TextView(this).apply {
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(24, 24, 24, 12)
            setBackgroundColor(Color.parseColor("#EEF3FD"))
        }

        txtSync = TextView(this).apply {
            textSize = 13f
            setPadding(24, 4, 24, 12)
            setBackgroundColor(Color.parseColor("#EEF3FD"))
        }

        txtClients = TextView(this).apply {
            textSize = 12.5f
            setPadding(24, 8, 24, 20)
            setBackgroundColor(Color.parseColor("#E8F5E9"))
            setTextColor(Color.parseColor("#1B5E20"))
        }

        val lblUrl = TextView(this).apply {
            text = "1. Apps Script Web App URL (đuôi /exec):"
            setPadding(0, 20, 0, 4)
        }
        edtUrl = EditText(this).apply {
            hint = "https://script.google.com/macros/s/.../exec"
            setText(prefs.getString(ProxyBridgeService.KEY_WEBHOOK_URL, ""))
        }

        val lblPort = TextView(this).apply {
            text = "2. Cổng Proxy (mặc định 8080):"
            setPadding(0, 12, 0, 4)
        }
        edtPort = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.getInt(ProxyBridgeService.KEY_PROXY_PORT, 8080).toString())
        }

        val lblPrefix = TextView(this).apply {
            text = "3. Dải IP tự nhận diện (VD: 10.23x):"
            setPadding(0, 12, 0, 4)
        }
        val savedPrefix = prefs.getString(ProxyBridgeService.KEY_IP_PREFIX, ProxyBridgeService.DEFAULT_IP_PREFIX)
            ?.ifBlank { ProxyBridgeService.DEFAULT_IP_PREFIX }
            ?: ProxyBridgeService.DEFAULT_IP_PREFIX
        edtPrefix = EditText(this).apply {
            hint = "10.23x"
            setText(savedPrefix)
        }

        val lblAuthUser = TextView(this).apply {
            text = "4. Basic Auth Username (đồng bộ 2 chiều với Hub Bot):"
            setPadding(0, 16, 0, 4)
        }
        edtAuthUser = EditText(this).apply {
            hint = ProxyBridgeService.DEFAULT_AUTH_USER
            setText(prefs.getString(ProxyBridgeService.KEY_AUTH_USER, ProxyBridgeService.DEFAULT_AUTH_USER))
        }

        val lblAuthPass = TextView(this).apply {
            text = "5. Basic Auth Password:"
            setPadding(0, 10, 0, 4)
        }
        edtAuthPass = EditText(this).apply {
            hint = ProxyBridgeService.DEFAULT_AUTH_PASS
            setText(prefs.getString(ProxyBridgeService.KEY_AUTH_PASS, ProxyBridgeService.DEFAULT_AUTH_PASS))
        }

        chkRequireAuth = CheckBox(this).apply {
            text = "Bắt buộc xác thực Basic Auth (HTTP 407)"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_REQUIRE_AUTH, true)
        }

        val btnSaveAuth = Button(this).apply {
            text = "ĐẨY USER/PASS NÀY LÊN GOOGLE CHAT BOT"
            setOnClickListener {
                val cfg = saveConfig()
                val intent = Intent(this@MainActivity, ProxyBridgeService::class.java).apply {
                    action = ProxyBridgeService.ACTION_UPDATE_AUTH
                    putExtra(ProxyBridgeService.EXTRA_WEBHOOK_URL, cfg.url)
                    putExtra(ProxyBridgeService.EXTRA_PORT, cfg.port)
                    putExtra(ProxyBridgeService.EXTRA_AUTO_POLL, cfg.autoPoll)
                    putExtra(ProxyBridgeService.EXTRA_IP_PREFIX, cfg.ipPrefix)
                    putExtra(ProxyBridgeService.EXTRA_ONLY_MATCH_PREFIX, cfg.onlyMatchPrefix)
                    putExtra(ProxyBridgeService.EXTRA_AUTO_START_ON_MATCH, cfg.autoStartOnMatch)
                    putExtra(ProxyBridgeService.EXTRA_REQUIRE_AUTH, cfg.requireAuth)
                    putExtra(ProxyBridgeService.EXTRA_AUTH_USER, cfg.authUser)
                    putExtra(ProxyBridgeService.EXTRA_AUTH_PASS, cfg.authPass)
                }
                ContextCompat.startForegroundService(this@MainActivity, intent)
                refreshStatusView()
            }
        }

        chkOnlyMatchPrefix = CheckBox(this).apply {
            text = "Chỉ chạy & đẩy IP khi vào đúng dải mạng trên (chặn 4G/Wi-Fi nhà)"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_ONLY_MATCH_PREFIX, true)
        }

        chkAutoStartOnMatch = CheckBox(this).apply {
            text = "Tự động bật Proxy & đẩy IP ngay khi vừa bắt Wi-Fi 10.23x"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_AUTO_START_ON_MATCH, true)
        }

        chkAutoPoll = CheckBox(this).apply {
            text = "Tự động nhận lệnh /start, /off & User/Pass từ Google Chat (4s/lần)"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_AUTO_POLL, true)
        }

        chkAutoStart = CheckBox(this).apply {
            text = "Tự động chạy nền & canh mạng 10.23x khi khởi động lại điện thoại"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_AUTO_START, true)
        }

        val btnStart = Button(this).apply {
            text = "BẬT DỊCH VỤ & TỰ ĐẨY IP 10.23x"
            setOnClickListener {
                val cfg = saveConfig()
                val intent = Intent(this@MainActivity, ProxyBridgeService::class.java).apply {
                    action = ProxyBridgeService.ACTION_START_BRIDGE
                    putExtra(ProxyBridgeService.EXTRA_WEBHOOK_URL, cfg.url)
                    putExtra(ProxyBridgeService.EXTRA_PORT, cfg.port)
                    putExtra(ProxyBridgeService.EXTRA_AUTO_POLL, cfg.autoPoll)
                    putExtra(ProxyBridgeService.EXTRA_IP_PREFIX, cfg.ipPrefix)
                    putExtra(ProxyBridgeService.EXTRA_ONLY_MATCH_PREFIX, cfg.onlyMatchPrefix)
                    putExtra(ProxyBridgeService.EXTRA_AUTO_START_ON_MATCH, cfg.autoStartOnMatch)
                }
                ContextCompat.startForegroundService(this@MainActivity, intent)
                refreshStatusView()
            }
        }

        val btnSync = Button(this).apply {
            text = "QUÉT MẠNG & ĐỒNG BỘ NGAY"
            setOnClickListener {
                val cfg = saveConfig()
                val intent = Intent(this@MainActivity, ProxyBridgeService::class.java).apply {
                    action = ProxyBridgeService.ACTION_SYNC_NOW
                    putExtra(ProxyBridgeService.EXTRA_WEBHOOK_URL, cfg.url)
                    putExtra(ProxyBridgeService.EXTRA_PORT, cfg.port)
                    putExtra(ProxyBridgeService.EXTRA_AUTO_POLL, cfg.autoPoll)
                    putExtra(ProxyBridgeService.EXTRA_IP_PREFIX, cfg.ipPrefix)
                    putExtra(ProxyBridgeService.EXTRA_ONLY_MATCH_PREFIX, cfg.onlyMatchPrefix)
                    putExtra(ProxyBridgeService.EXTRA_AUTO_START_ON_MATCH, cfg.autoStartOnMatch)
                }
                ContextCompat.startForegroundService(this@MainActivity, intent)
            }
        }

        val btnStop = Button(this).apply {
            text = "TẮT PROXY & DỪNG DỊCH VỤ"
            setOnClickListener {
                val intent = Intent(this@MainActivity, ProxyBridgeService::class.java).apply {
                    action = ProxyBridgeService.ACTION_STOP_BRIDGE
                }
                startService(intent)
                refreshStatusView()
            }
        }

        val btnBattery = Button(this).apply {
            text = "TẮT TIẾT KIỆM PIN (GIỮ CHẠY KHI KHÓA MÀN HÌNH)"
            setOnClickListener {
                requestIgnoreBatteryOptimization()
            }
        }

        root.addView(title)
        root.addView(txtStatus)
        root.addView(txtSync)
        root.addView(txtClients)
        root.addView(lblUrl)
        root.addView(edtUrl)
        root.addView(lblPort)
        root.addView(edtPort)
        root.addView(lblPrefix)
        root.addView(edtPrefix)
        root.addView(lblAuthUser)
        root.addView(edtAuthUser)
        root.addView(lblAuthPass)
        root.addView(edtAuthPass)
        root.addView(chkRequireAuth)
        root.addView(btnSaveAuth)
        root.addView(chkOnlyMatchPrefix)
        root.addView(chkAutoStartOnMatch)
        root.addView(chkAutoPoll)
        root.addView(chkAutoStart)
        root.addView(btnStart)
        root.addView(btnSync)
        root.addView(btnStop)
        root.addView(btnBattery)

        scroll.addView(root)
        setContentView(scroll)
    }

    private data class BridgeConfig(
        val url: String,
        val port: Int,
        val autoPoll: Boolean,
        val autoStart: Boolean,
        val ipPrefix: String,
        val onlyMatchPrefix: Boolean,
        val autoStartOnMatch: Boolean,
        val requireAuth: Boolean,
        val authUser: String,
        val authPass: String
    )

    private fun saveConfig(): BridgeConfig {
        val url = edtUrl.text.toString().trim()
        val port = edtPort.text.toString().trim().toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
        val autoPoll = chkAutoPoll.isChecked
        val autoStart = chkAutoStart.isChecked
        val ipPrefix = edtPrefix.text.toString().trim()
        val onlyMatchPrefix = chkOnlyMatchPrefix.isChecked
        val autoStartOnMatch = chkAutoStartOnMatch.isChecked
        val requireAuth = chkRequireAuth.isChecked
        val authUser = edtAuthUser.text.toString().trim().ifEmpty { ProxyBridgeService.DEFAULT_AUTH_USER }
        val authPass = edtAuthPass.text.toString().trim().ifEmpty { ProxyBridgeService.DEFAULT_AUTH_PASS }

        getSharedPreferences(ProxyBridgeService.PREFS_NAME, MODE_PRIVATE).edit()
            .putString(ProxyBridgeService.KEY_WEBHOOK_URL, url)
            .putInt(ProxyBridgeService.KEY_PROXY_PORT, port)
            .putBoolean(ProxyBridgeService.KEY_AUTO_POLL, autoPoll)
            .putBoolean(ProxyBridgeService.KEY_AUTO_START, autoStart)
            .putString(ProxyBridgeService.KEY_IP_PREFIX, ipPrefix)
            .putBoolean(ProxyBridgeService.KEY_ONLY_MATCH_PREFIX, onlyMatchPrefix)
            .putBoolean(ProxyBridgeService.KEY_AUTO_START_ON_MATCH, autoStartOnMatch)
            .apply()

        return BridgeConfig(
            url, port, autoPoll, autoStart, ipPrefix,
            onlyMatchPrefix, autoStartOnMatch, requireAuth, authUser, authPass
        )
    }

    private fun refreshStatusView() {
        val prefs = getSharedPreferences(ProxyBridgeService.PREFS_NAME, MODE_PRIVATE)
        val running = prefs.getBoolean(ProxyBridgeService.KEY_STATUS_RUNNING, false)
        val waiting = prefs.getBoolean(ProxyBridgeService.KEY_STATUS_WAITING, false)
        val ip = prefs.getString(ProxyBridgeService.KEY_STATUS_IP, "") ?: ""
        val port = prefs.getInt(ProxyBridgeService.KEY_PROXY_PORT, 8080)
        val prefix = prefs.getString(ProxyBridgeService.KEY_IP_PREFIX, ProxyBridgeService.DEFAULT_IP_PREFIX)
            ?: ProxyBridgeService.DEFAULT_IP_PREFIX
        val syncMsg = prefs.getString(ProxyBridgeService.KEY_STATUS_SYNC, "Chưa kết nối") ?: ""
        val errMsg = prefs.getString(ProxyBridgeService.KEY_STATUS_ERROR, "") ?: ""
        val activeSummary = prefs.getString(ProxyBridgeService.KEY_STATUS_ACTIVE_SUMMARY, "Chưa có máy nào đang đăng nhập") ?: ""
        val authOn = prefs.getBoolean(ProxyBridgeService.KEY_REQUIRE_AUTH, true)
        val curUser = prefs.getString(ProxyBridgeService.KEY_AUTH_USER, ProxyBridgeService.DEFAULT_AUTH_USER) ?: ProxyBridgeService.DEFAULT_AUTH_USER
        val curPass = prefs.getString(ProxyBridgeService.KEY_AUTH_PASS, ProxyBridgeService.DEFAULT_AUTH_PASS) ?: ProxyBridgeService.DEFAULT_AUTH_PASS
        val maxDev = prefs.getInt(ProxyBridgeService.KEY_MAX_DEVICES, 5)

        if (!edtAuthUser.hasFocus() && edtAuthUser.text.toString() != curUser) {
            edtAuthUser.setText(curUser)
        }
        if (!edtAuthPass.hasFocus() && edtAuthPass.text.toString() != curPass) {
            edtAuthPass.setText(curPass)
        }
        if (chkRequireAuth.isChecked != authOn) {
            chkRequireAuth.isChecked = authOn
        }

        val (stateText, colorHex) = when {
            running -> "ĐANG BẬT" to "#137333"
            waiting -> "ĐANG CHỜ MẠNG (${prefix.ifBlank { "Wi-Fi" }})" to "#B45309"
            else -> "ĐANG TẮT" to "#B3261E"
        }
        val endpoint = if (ip.isNotBlank()) "$ip:$port" else "Chưa nhận IP thuộc dải ${prefix.ifBlank { "Wi-Fi" }}"
        val authStatus = if (authOn) "Basic Auth: $curUser / $curPass (Tối đa $maxDev máy)" else "Basic Auth: TẮT (Tối đa $maxDev máy)"
        txtStatus.text = "Trạng thái: $stateText\nProxy: $endpoint"
        txtStatus.setTextColor(Color.parseColor(colorHex))
        txtSync.text = if (errMsg.isNotBlank()) "$authStatus\n$syncMsg\nLỗi: $errMsg" else "$authStatus\n$syncMsg"
        txtClients.text = "Máy đang đăng nhập (Tên máy / IP):\n$activeSummary"
    }

    override fun onResume() {
        super.onResume()
        refreshStatusView()
        uiHandler.post(statusRefresher)
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(statusRefresher)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    2001
                )
            }
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimization() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }
}
