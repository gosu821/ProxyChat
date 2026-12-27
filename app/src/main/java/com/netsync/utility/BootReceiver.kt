package com.netsync.utility

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val cfg = try {
            ConfigStore.get(context).config.value
        } catch (_: Exception) {
            return
        }
        if (action == Intent.ACTION_BOOT_COMPLETED && !cfg.autoStartOnBoot) return
        ProxyForegroundService.start(context)
    }
}
