package com.netsync.utility

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

data class AppConfig(
    val backendUrl: String = "",
    val proxyPort: Int = 8080,
    val authUser: String = AppConfig.DEFAULT_AUTH_USER,
    val authPass: String = AppConfig.DEFAULT_AUTH_PASS,
    val requireAuth: Boolean = true,
    val authVersion: Int = 1,
    val maxDevices: Int = AppConfig.DEFAULT_MAX_DEVICES,
    val desiredOn: Boolean = false,
    val stealthEnabled: Boolean = false,
    val decoyPin: String = "",
    val excludeFromRecents: Boolean = false,
    val secureWindow: Boolean = true,
    val autoStartOnBoot: Boolean = true,
    val lastSyncSeq: Long = 0L
) {
    companion object {
        const val DEFAULT_AUTH_USER = "foxconn"
        const val DEFAULT_AUTH_PASS = "fox2026"
        const val DEFAULT_PORT = 8080
        const val DEFAULT_MAX_DEVICES = 5
    }
}

class ConfigStore private constructor(context: Context) {

    private val prefs: SharedPreferences = openEncryptedPreferences(context)
    private val _config = MutableStateFlow(load())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    private fun load(): AppConfig {
        val port = prefs.getInt(KEY_PORT, AppConfig.DEFAULT_PORT).coerceIn(1024, 65535)
        val user = sanitizeCredential(
            prefs.getString(KEY_AUTH_USER, AppConfig.DEFAULT_AUTH_USER) ?: "",
            AppConfig.DEFAULT_AUTH_USER
        )
        val pass = sanitizeCredential(
            prefs.getString(KEY_AUTH_PASS, AppConfig.DEFAULT_AUTH_PASS) ?: "",
            AppConfig.DEFAULT_AUTH_PASS
        )
        val pin = (prefs.getString(KEY_DECOY_PIN, "") ?: "").filter { it.isDigit() }.take(4)
        return AppConfig(
            backendUrl = prefs.getString(KEY_BACKEND_URL, "")?.trim().orEmpty(),
            proxyPort = port,
            authUser = user,
            authPass = pass,
            requireAuth = prefs.getBoolean(KEY_REQUIRE_AUTH, true),
            authVersion = prefs.getInt(KEY_AUTH_VERSION, 1).coerceAtLeast(1),
            maxDevices = prefs.getInt(KEY_MAX_DEVICES, AppConfig.DEFAULT_MAX_DEVICES).coerceIn(1, 100),
            desiredOn = prefs.getBoolean(KEY_DESIRED_ON, false),
            stealthEnabled = prefs.getBoolean(KEY_STEALTH_ENABLED, false),
            decoyPin = pin,
            excludeFromRecents = prefs.getBoolean(KEY_EXCLUDE_FROM_RECENTS, false),
            secureWindow = prefs.getBoolean(KEY_SECURE_WINDOW, true),
            autoStartOnBoot = prefs.getBoolean(KEY_AUTO_START_BOOT, true),
            lastSyncSeq = prefs.getLong(KEY_LAST_SYNC_SEQ, 0L)
        )
    }

    private fun persist(cfg: AppConfig) {
        prefs.edit()
            .putString(KEY_BACKEND_URL, cfg.backendUrl)
            .putInt(KEY_PORT, cfg.proxyPort)
            .putString(KEY_AUTH_USER, cfg.authUser)
            .putString(KEY_AUTH_PASS, cfg.authPass)
            .putBoolean(KEY_REQUIRE_AUTH, cfg.requireAuth)
            .putInt(KEY_AUTH_VERSION, cfg.authVersion)
            .putInt(KEY_MAX_DEVICES, cfg.maxDevices)
            .putBoolean(KEY_DESIRED_ON, cfg.desiredOn)
            .putBoolean(KEY_STEALTH_ENABLED, cfg.stealthEnabled)
            .putString(KEY_DECOY_PIN, cfg.decoyPin)
            .putBoolean(KEY_EXCLUDE_FROM_RECENTS, cfg.excludeFromRecents)
            .putBoolean(KEY_SECURE_WINDOW, cfg.secureWindow)
            .putBoolean(KEY_AUTO_START_BOOT, cfg.autoStartOnBoot)
            .putLong(KEY_LAST_SYNC_SEQ, cfg.lastSyncSeq)
            .apply()
    }

    @Synchronized
    private fun update(transform: (AppConfig) -> AppConfig): AppConfig {
        val next = transform(_config.value)
        if (next != _config.value) {
            persist(next)
            _config.value = next
        }
        return next
    }

    fun saveGeneralSettings(
        backendUrl: String,
        proxyPort: Int,
        stealthEnabled: Boolean,
        decoyPin: String,
        excludeFromRecents: Boolean,
        secureWindow: Boolean,
        autoStartOnBoot: Boolean
    ) {
        update { cfg ->
            cfg.copy(
                backendUrl = backendUrl.trim(),
                proxyPort = proxyPort.coerceIn(1024, 65535),
                stealthEnabled = stealthEnabled,
                decoyPin = decoyPin.filter { it.isDigit() }.take(4),
                excludeFromRecents = excludeFromRecents,
                secureWindow = secureWindow,
                autoStartOnBoot = autoStartOnBoot
            )
        }
    }

    fun setLocalAuth(user: String, pass: String, requireAuth: Boolean) {
        update { cfg ->
            cfg.copy(
                authUser = sanitizeCredential(user, cfg.authUser),
                authPass = sanitizeCredential(pass, cfg.authPass),
                requireAuth = requireAuth
            )
        }
    }

    fun setRemoteAuth(user: String, pass: String, requireAuth: Boolean, version: Int) {
        update { cfg ->
            cfg.copy(
                authUser = sanitizeCredential(user, cfg.authUser),
                authPass = sanitizeCredential(pass, cfg.authPass),
                requireAuth = requireAuth,
                authVersion = version.coerceAtLeast(1)
            )
        }
    }

    fun setDesiredOn(on: Boolean) {
        update { it.copy(desiredOn = on) }
    }

    fun setMaxDevices(max: Int) {
        update { it.copy(maxDevices = max.coerceIn(1, 100)) }
    }

    fun setLastSyncSeq(seq: Long) {
        update { it.copy(lastSyncSeq = seq.coerceAtLeast(0L)) }
    }

    companion object {
        private const val PREFS_NAME = "netsync_secure_prefs_v1"
        private const val KEY_BACKEND_URL = "backend_url"
        private const val KEY_PORT = "proxy_port"
        private const val KEY_AUTH_USER = "auth_user"
        private const val KEY_AUTH_PASS = "auth_pass"
        private const val KEY_REQUIRE_AUTH = "require_auth"
        private const val KEY_AUTH_VERSION = "auth_version"
        private const val KEY_MAX_DEVICES = "max_devices"
        private const val KEY_DESIRED_ON = "desired_on"
        private const val KEY_STEALTH_ENABLED = "stealth_enabled"
        private const val KEY_DECOY_PIN = "decoy_pin"
        private const val KEY_EXCLUDE_FROM_RECENTS = "exclude_from_recents"
        private const val KEY_SECURE_WINDOW = "secure_window"
        private const val KEY_AUTO_START_BOOT = "auto_start_boot"
        private const val KEY_LAST_SYNC_SEQ = "last_sync_seq"

        private const val PASS_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        @Volatile
        private var instance: ConfigStore? = null

        fun get(context: Context): ConfigStore {
            return instance ?: synchronized(this) {
                instance ?: ConfigStore(context.applicationContext).also { instance = it }
            }
        }

        private fun openEncryptedPreferences(context: Context): SharedPreferences {
            return try {
                createEncrypted(context)
            } catch (_: Throwable) {
                try {
                    context.deleteSharedPreferences(PREFS_NAME)
                } catch (_: Throwable) {
                }
                try {
                    createEncrypted(context)
                } catch (_: Throwable) {
                    context.getSharedPreferences(PREFS_NAME + "_plain", Context.MODE_PRIVATE)
                }
            }
        }

        private fun createEncrypted(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        fun sanitizeCredential(raw: String, fallback: String): String {
            val clean = raw.replace("\r", "").replace("\n", "").replace(":", "").trim()
            return clean.ifEmpty { fallback }
        }

        fun generateRandomPass(): String {
            val sb = StringBuilder(8)
            repeat(8) {
                sb.append(PASS_CHARS[Random.nextInt(PASS_CHARS.length)])
            }
            return sb.toString()
        }
    }
}
