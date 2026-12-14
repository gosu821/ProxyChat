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
            text = "ProxyChatBridge v1.2 (Auth 407 + 10.23x)"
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
            setPadding(0, 24, 0, 4)
        }
        edtUrl = EditText(this).apply {
            hint = "https://script.google.com/macros/s/.../exec"
            setText(prefs.getString(ProxyBridgeService.KEY_WEBHOOK_URL, ""))
        }

        val lblPort = TextView(this).apply {
            text = "2. Cổng Proxy (mặc định 8080):"
            setPadding(0, 16, 0, 4)
        }
        edtPort = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.getInt(ProxyBridgeService.KEY_PROXY_PORT, 8080).toString())
        }

        val lblPrefix = TextView(this).apply {
            text = "3. Dải IP tự nhận diện (hỗ trợ 10.23x, 10.239., nhiều dải cách nhau dấu phẩy):"
            setPadding(0, 16, 0, 4)
        }
        val savedPrefix = prefs.getString(ProxyBridgeService.KEY_IP_PREFIX, ProxyBridgeService.DEFAULT_IP_PREFIX)
            ?.ifBlank { ProxyBridgeService.DEFAULT_IP_PREFIX }
            ?: ProxyBridgeService.DEFAULT_IP_PREFIX
        edtPrefix = EditText(this).apply {
            hint = "10.23x"
            setText(savedPrefix)
        }

        chkRequireAuth = CheckBox(this).apply {
            text = "Bắt buộc xác thực User/Pass (HTTP 407) đồng bộ từ Google Chat"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_REQUIRE_AUTH, true)
        }

        chkOnlyMatchPrefix = CheckBox(this).apply {
            text = "Chỉ chạy & đẩy IP khi vào đúng dải mạng trên (chặn đẩy nhầm 4G/Wi-Fi nhà)"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_ONLY_MATCH_PREFIX, true)
        }

        chkAutoStartOnMatch = CheckBox(this).apply {
            text = "Tự động bật Proxy & đẩy IP ngay khi vừa bắt Wi-Fi 10.23x"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_AUTO_START_ON_MATCH, true)
        }

        chkAutoPoll = CheckBox(this).apply {
            text = "Tự động nhận lệnh /start, /off & danh sách User từ Google Chat (4s/lần)"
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
                    putExtra(ProxyBridgeService.EXTRA_REQUIRE_AUTH, cfg.requireAuth)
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
                    putExtra(ProxyBridgeService.EXTRA_REQUIRE_AUTH, cfg.requireAuth)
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
        root.addView(chkRequireAuth)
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
        val requireAuth: Boolean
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

        getSharedPreferences(ProxyBridgeService.PREFS_NAME, MODE_PRIVATE).edit()
            .putString(ProxyBridgeService.KEY_WEBHOOK_URL, url)
            .putInt(ProxyBridgeService.KEY_PROXY_PORT, port)
            .putBoolean(ProxyBridgeService.KEY_AUTO_POLL, autoPoll)
            .putBoolean(ProxyBridgeService.KEY_AUTO_START, autoStart)
            .putString(ProxyBridgeService.KEY_IP_PREFIX, ipPrefix)
            .putBoolean(ProxyBridgeService.KEY_ONLY_MATCH_PREFIX, onlyMatchPrefix)
            .putBoolean(ProxyBridgeService.KEY_AUTO_START_ON_MATCH, autoStartOnMatch)
            .putBoolean(ProxyBridgeService.KEY_REQUIRE_AUTH, requireAuth)
            .apply()

        return BridgeConfig(url, port, autoPoll, autoStart, ipPrefix, onlyMatchPrefix, autoStartOnMatch, requireAuth)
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
        val activeSummary = prefs.getString(ProxyBridgeService.KEY_STATUS_ACTIVE_SUMMARY, "Chưa có máy nào đang chạy") ?: ""
        val credsCount = prefs.getInt(ProxyBridgeService.KEY_STATUS_CREDS_COUNT, 0)
        val authOn = prefs.getBoolean(ProxyBridgeService.KEY_REQUIRE_AUTH, true)

        val (stateText, colorHex) = when {
            running -> "ĐANG BẬT" to "#137333"
            waiting -> "ĐANG CHỜ MẠNG (${prefix.ifBlank { "Wi-Fi" }})" to "#B45309"
            else -> "ĐANG TẮT" to "#B3261E"
        }
        val endpoint = if (ip.isNotBlank()) "$ip:$port" else "Chưa nhận IP thuộc dải ${prefix.ifBlank { "Wi-Fi" }}"
        val authStatus = if (authOn) "Xác thực 407: BẬT ($credsCount tài khoản)" else "Xác thực 407: TẮT"
        txtStatus.text = "Trạng thái: $stateText\nProxy: $endpoint"
        txtStatus.setTextColor(Color.parseColor(colorHex))
        txtSync.text = if (errMsg.isNotBlank()) "$authStatus\n$syncMsg\nLỗi: $errMsg" else "$authStatus\n$syncMsg"
        txtClients.text = "Đang kết nối thực tế:\n$activeSummary"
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
