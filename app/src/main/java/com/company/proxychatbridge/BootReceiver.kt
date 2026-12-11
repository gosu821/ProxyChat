package com.company.proxychatbridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val prefs = context.getSharedPreferences(ProxyBridgeService.PREFS_NAME, Context.MODE_PRIVATE)
        val autoStart = prefs.getBoolean(ProxyBridgeService.KEY_AUTO_START, false)
        if (!autoStart) return

        val url = prefs.getString(ProxyBridgeService.KEY_WEBHOOK_URL, "") ?: ""
        val port = prefs.getInt(ProxyBridgeService.KEY_PROXY_PORT, 8080)
        val autoPoll = prefs.getBoolean(ProxyBridgeService.KEY_AUTO_POLL, true)
        val ipPrefix = prefs.getString(ProxyBridgeService.KEY_IP_PREFIX, "") ?: ""

        val svcIntent = Intent(context, ProxyBridgeService::class.java).apply {
            this.action = ProxyBridgeService.ACTION_START_BRIDGE
            putExtra(ProxyBridgeService.EXTRA_WEBHOOK_URL, url)
            putExtra(ProxyBridgeService.EXTRA_PORT, port)
            putExtra(ProxyBridgeService.EXTRA_AUTO_POLL, autoPoll)
            putExtra(ProxyBridgeService.EXTRA_IP_PREFIX, ipPrefix)
        }
        try {
            ContextCompat.startForegroundService(context, svcIntent)
        } catch (_: Exception) {
        }
    }
}
