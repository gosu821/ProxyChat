package com.netsync.utility

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class RuntimeState(
    val running: Boolean = false,
    val desiredOn: Boolean = false,
    val ip: String = "",
    val port: Int = AppConfig.DEFAULT_PORT,
    val ssid: String = "Wi-Fi",
    val activeClients: Int = 0,
    val maxDevices: Int = AppConfig.DEFAULT_MAX_DEVICES,
    val totalSockets: Int = 0,
    val speedUpKbps: Double = 0.0,
    val speedDownKbps: Double = 0.0,
    val clients: List<ClientSnapshot> = emptyList(),
    val lastSyncAtMs: Long = 0L,
    val syncInFlight: Boolean = false,
    val syncOk: Boolean = true,
    val syncError: String = "",
    val authVersion: Int = 1,
    val blockedCount: Int = 0,
    val bindError: String = ""
)

object AppState {
    private val _runtime = MutableStateFlow(RuntimeState())
    val runtime: StateFlow<RuntimeState> = _runtime.asStateFlow()

    fun update(transform: (RuntimeState) -> RuntimeState) {
        _runtime.update(transform)
    }

    fun current(): RuntimeState = _runtime.value
}
