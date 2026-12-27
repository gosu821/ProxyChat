package com.netsync.utility

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.netsync.utility.ui.DashboardScreen
import com.netsync.utility.ui.DecoyScreen
import com.netsync.utility.ui.SettingsSheet
import com.netsync.utility.ui.theme.NothingTheme

class MainActivity : ComponentActivity() {

    private val configStore by lazy { ConfigStore.get(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        ProxyForegroundService.start(this)
        setContent {
            NothingTheme {
                val config by configStore.config.collectAsStateWithLifecycle()
                val runtime by AppState.runtime.collectAsStateWithLifecycle()
                var unlocked by remember { mutableStateOf(!config.stealthEnabled) }
                var forcedDecoy by remember { mutableStateOf(false) }
                var showSettings by remember { mutableStateOf(false) }
                val showDecoy = forcedDecoy || (config.stealthEnabled && !unlocked)

                LaunchedEffect(showDecoy, config.secureWindow) {
                    val window = this@MainActivity.window
                    if (!showDecoy && config.secureWindow) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                LaunchedEffect(config.excludeFromRecents) {
                    applyExcludeFromRecents(config.excludeFromRecents)
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner, config.stealthEnabled) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_STOP && config.stealthEnabled) {
                            unlocked = false
                            forcedDecoy = false
                            showSettings = false
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                val notificationLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { }
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                if (showDecoy) {
                    DecoyScreen(
                        pin = config.decoyPin,
                        onUnlock = {
                            unlocked = true
                            forcedDecoy = false
                        }
                    )
                } else {
                    DashboardScreen(
                        runtime = runtime,
                        config = config,
                        onToggleRunning = { enabled ->
                            ProxyForegroundService.setRunning(this@MainActivity, enabled)
                        },
                        onForceSync = {
                            ProxyForegroundService.forceSync(this@MainActivity)
                        },
                        onLockToDecoy = {
                            if (config.stealthEnabled) {
                                unlocked = false
                            } else {
                                forcedDecoy = true
                            }
                        },
                        onOpenSettings = { showSettings = true }
                    )
                    if (showSettings) {
                        SettingsSheet(
                            config = config,
                            onDismiss = { showSettings = false },
                            onSave = { draft ->
                                val currentConfig = configStore.config.value
                                configStore.saveGeneralSettings(
                                    backendUrl = draft.backendUrl,
                                    proxyPort = draft.port,
                                    stealthEnabled = draft.stealthEnabled,
                                    decoyPin = draft.decoyPin,
                                    excludeFromRecents = draft.excludeFromRecents,
                                    secureWindow = draft.secureWindow,
                                    autoStartOnBoot = draft.autoStartOnBoot
                                )
                                val authChanged = draft.authUser != currentConfig.authUser ||
                                    draft.authPass != currentConfig.authPass ||
                                    draft.requireAuth != currentConfig.requireAuth
                                if (authChanged) {
                                    ProxyForegroundService.updateAuth(
                                        this@MainActivity,
                                        draft.authUser,
                                        draft.authPass,
                                        draft.requireAuth
                                    )
                                } else {
                                    ProxyForegroundService.configChanged(this@MainActivity)
                                }
                                showSettings = false
                            },
                            onBatteryOptimization = { requestIgnoreBatteryOptimization() }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyExcludeFromRecents(configStore.config.value.excludeFromRecents)
    }

    private fun applyExcludeFromRecents(exclude: Boolean) {
        try {
            val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            for (task in activityManager.appTasks) {
                task.setExcludeFromRecents(exclude)
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimization() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (powerManager.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } else {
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
