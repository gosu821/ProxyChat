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
    private lateinit var chkAutoPoll: CheckBox
    private lateinit var chkAutoStart: CheckBox
    private lateinit var txtStatus: TextView
    private lateinit var txtSync: TextView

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
            text = "ProxyChatBridge (EveryProxy + Google Chat)"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 16)
        }

        txtStatus = TextView(this).apply {
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(24, 24, 24, 16)
            setBackgroundColor(Color.parseColor("#EEF3FD"))
        }

        txtSync = TextView(this).apply {
            textSize = 13f
            setPadding(24, 8, 24, 24)
            setBackgroundColor(Color.parseColor("#EEF3FD"))
        }

        val lblUrl = TextView(this).apply {
            text = "1. Apps Script Web App URL:"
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
            text = "3. Ưu tiên dải IP mạng office (ví dụ 10.239., bỏ trống nếu lấy tự động):"
            setPadding(0, 16, 0, 4)
        }
        edtPrefix = EditText(this).apply {
            hint = "10.239."
            setText(prefs.getString(ProxyBridgeService.KEY_IP_PREFIX, "10.239."))
        }

        chkAutoPoll = CheckBox(this).apply {
            text = "Tự động nhận lệnh Bật/Tắt từ Google Chat (4 giây/lần)"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_AUTO_POLL, true)
        }

        chkAutoStart = CheckBox(this).apply {
            text = "Tự động chạy nền khi khởi động lại điện thoại"
            isChecked = prefs.getBoolean(ProxyBridgeService.KEY_AUTO_START, true)
        }

        val btnStart = Button(this).apply {
            text = "BẬT PROXY & ĐẨY IP LÊN GOOGLE CHAT"
            setOnClickListener {
                val cfg = saveConfig()
                val intent = Intent(this@MainActivity, ProxyBridgeService::class.java).apply {
                    action = ProxyBridgeService.ACTION_START_BRIDGE
                    putExtra(ProxyBridgeService.EXTRA_WEBHOOK_URL, cfg.url)
                    putExtra(ProxyBridgeService.EXTRA_PORT, cfg.port)
                    putExtra(ProxyBridgeService.EXTRA_AUTO_POLL, cfg.autoPoll)
                    putExtra(ProxyBridgeService.EXTRA_IP_PREFIX, cfg.ipPrefix)
                }
                ContextCompat.startForegroundService(this@MainActivity, intent)
                refreshStatusView()
            }
        }

        val btnSync = Button(this).apply {
            text = "ĐẨY LẠI IP NGAY"
            setOnClickListener {
                val cfg = saveConfig()
                val intent = Intent(this@MainActivity, ProxyBridgeService::class.java).apply {
                    action = ProxyBridgeService.ACTION_SYNC_NOW
                    putExtra(ProxyBridgeService.EXTRA_WEBHOOK_URL, cfg.url)
                    putExtra(ProxyBridgeService.EXTRA_PORT, cfg.port)
                    putExtra(ProxyBridgeService.EXTRA_AUTO_POLL, cfg.autoPoll)
                    putExtra(ProxyBridgeService.EXTRA_IP_PREFIX, cfg.ipPrefix)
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
        root.addView(lblUrl)
        root.addView(edtUrl)
        root.addView(lblPort)
        root.addView(edtPort)
        root.addView(lblPrefix)
        root.addView(edtPrefix)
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
        val ipPrefix: String
    )

    private fun saveConfig(): BridgeConfig {
        val url = edtUrl.text.toString().trim()
        val port = edtPort.text.toString().trim().toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
        val autoPoll = chkAutoPoll.isChecked
        val autoStart = chkAutoStart.isChecked
        val ipPrefix = edtPrefix.text.toString().trim()

        getSharedPreferences(ProxyBridgeService.PREFS_NAME, MODE_PRIVATE).edit()
            .putString(ProxyBridgeService.KEY_WEBHOOK_URL, url)
            .putInt(ProxyBridgeService.KEY_PROXY_PORT, port)
            .putBoolean(ProxyBridgeService.KEY_AUTO_POLL, autoPoll)
            .putBoolean(ProxyBridgeService.KEY_AUTO_START, autoStart)
            .putString(ProxyBridgeService.KEY_IP_PREFIX, ipPrefix)
            .apply()

        return BridgeConfig(url, port, autoPoll, autoStart, ipPrefix)
    }

    private fun refreshStatusView() {
        val prefs = getSharedPreferences(ProxyBridgeService.PREFS_NAME, MODE_PRIVATE)
        val running = prefs.getBoolean(ProxyBridgeService.KEY_STATUS_RUNNING, false)
        val ip = prefs.getString(ProxyBridgeService.KEY_STATUS_IP, "") ?: ""
        val port = prefs.getInt(ProxyBridgeService.KEY_PROXY_PORT, 8080)
        val syncMsg = prefs.getString(ProxyBridgeService.KEY_STATUS_SYNC, "Chưa kết nối") ?: ""
        val errMsg = prefs.getString(ProxyBridgeService.KEY_STATUS_ERROR, "") ?: ""

        val stateText = if (running) "ĐANG BẬT" else "ĐANG TẮT"
        val endpoint = if (ip.isNotBlank()) "$ip:$port" else "Chưa có IP"
        txtStatus.text = "Trạng thái: $stateText\nProxy: $endpoint"
        txtStatus.setTextColor(if (running) Color.parseColor("#137333") else Color.parseColor("#B3261E"))
        txtSync.text = if (errMsg.isNotBlank()) "$syncMsg\nLỗi: $errMsg" else syncMsg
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
