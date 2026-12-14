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
        val ipPrefix = prefs.getString(ProxyBridgeService.KEY_IP_PREFIX, ProxyBridgeService.DEFAULT_IP_PREFIX)
            ?: ProxyBridgeService.DEFAULT_IP_PREFIX
        val onlyMatchPrefix = prefs.getBoolean(ProxyBridgeService.KEY_ONLY_MATCH_PREFIX, true)
        val autoStartOnMatch = prefs.getBoolean(ProxyBridgeService.KEY_AUTO_START_ON_MATCH, true)
        val requireAuth = prefs.getBoolean(ProxyBridgeService.KEY_REQUIRE_AUTH, true)

        val svcIntent = Intent(context, ProxyBridgeService::class.java).apply {
            this.action = ProxyBridgeService.ACTION_START_BRIDGE
            putExtra(ProxyBridgeService.EXTRA_WEBHOOK_URL, url)
            putExtra(ProxyBridgeService.EXTRA_PORT, port)
            putExtra(ProxyBridgeService.EXTRA_AUTO_POLL, autoPoll)
            putExtra(ProxyBridgeService.EXTRA_IP_PREFIX, ipPrefix)
            putExtra(ProxyBridgeService.EXTRA_ONLY_MATCH_PREFIX, onlyMatchPrefix)
            putExtra(ProxyBridgeService.EXTRA_AUTO_START_ON_MATCH, autoStartOnMatch)
            putExtra(ProxyBridgeService.EXTRA_REQUIRE_AUTH, requireAuth)
        }
        try {
            ContextCompat.startForegroundService(context, svcIntent)
        } catch (_: Exception) {
        }
    }
}
