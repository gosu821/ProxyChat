package com.netsync.utility.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netsync.utility.AppConfig
import com.netsync.utility.ClientSnapshot
import com.netsync.utility.RuntimeState
import com.netsync.utility.ui.theme.NothingColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    runtime: RuntimeState,
    config: AppConfig,
    onToggleRunning: (Boolean) -> Unit,
    onForceSync: () -> Unit,
    onLockToDecoy: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var revealAuth by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NothingColors.Black)
    ) {
        DotMatrixBackground()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            TopBar(
                runtime = runtime,
                onLockToDecoy = onLockToDecoy,
                onOpenSettings = onOpenSettings
            )
            Spacer(Modifier.height(16.dp))
            HeroPowerCard(
                runtime = runtime,
                copied = copied,
                onToggleRunning = onToggleRunning,
                onCopy = {
                    val address = "${runtime.ip.ifBlank { "0.0.0.0" }}:${runtime.port}"
                    clipboard.setText(AnnotatedString(address))
                    copied = true
                }
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ClientsBento(Modifier.weight(1f).fillMaxHeight(), runtime)
                TrafficBento(Modifier.weight(1f).fillMaxHeight(), runtime)
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AuthBento(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    config = config,
                    revealed = revealAuth,
                    onToggleReveal = { revealAuth = !revealAuth }
                )
                SyncBento(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    runtime = runtime,
                    onForceSync = onForceSync
                )
            }
            Spacer(Modifier.height(18.dp))
            DevicesSection(runtime.clients)
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun TopBar(
    runtime: RuntimeState,
    onLockToDecoy: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlowDot(
            color = NothingColors.Red,
            dotSize = 9.dp,
            pulsing = runtime.running
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "NETSYNC",
            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 4.sp),
            color = NothingColors.White
        )
        Spacer(Modifier.weight(1f))
        val pillColor = when {
            runtime.running -> NothingColors.Green
            runtime.desiredOn -> NothingColors.Amber
            else -> NothingColors.Red
        }
        StatusPill(
            text = if (runtime.running) "ON" else "OFF",
            color = pillColor,
            glowing = runtime.running
        )
        Spacer(Modifier.width(8.dp))
        GhostIconButton(
            icon = Icons.Rounded.Lock,
            contentDescription = "Lock to decoy",
            onClick = onLockToDecoy
        )
        Spacer(Modifier.width(6.dp))
        GhostIconButton(
            icon = Icons.Rounded.Settings,
            contentDescription = "Settings",
            onClick = onOpenSettings
        )
    }
}

@Composable
private fun HeroPowerCard(
    runtime: RuntimeState,
    copied: Boolean,
    onToggleRunning: (Boolean) -> Unit,
    onCopy: () -> Unit
) {
    NothingCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionLabel("LOCAL GATEWAY")
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when {
                        runtime.running -> "SERVER\nACTIVE"
                        runtime.desiredOn -> "WAITING\nFOR WI-FI"
                        else -> "SERVER\nIDLE"
                    },
                    style = MaterialTheme.typography.titleLarge.copy(lineHeight = 24.sp),
                    color = when {
                        runtime.running -> NothingColors.White
                        runtime.desiredOn -> NothingColors.Amber
                        else -> NothingColors.Muted
                    }
                )
            }
            Spacer(Modifier.width(10.dp))
            PowerSwitch(
                checked = runtime.desiredOn,
                onCheckedChange = onToggleRunning,
                breathing = runtime.running
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Wifi,
                contentDescription = null,
                tint = NothingColors.Muted,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = runtime.ssid.ifBlank { "Wi-Fi" },
                style = MaterialTheme.typography.bodyMedium,
                color = NothingColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (runtime.blockedCount > 0) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = NothingColors.Amber,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "${runtime.blockedCount} BLOCKED",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = NothingColors.Amber
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        val address = "${runtime.ip.ifBlank { "0.0.0.0" }}:${runtime.port}"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(NothingColors.Black)
                .border(1.dp, NothingColors.Border, RoundedCornerShape(14.dp))
                .clickable(onClick = onCopy)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = address,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = if (runtime.ip.isNotBlank()) NothingColors.White else NothingColors.Muted,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                contentDescription = "Copy address",
                tint = if (copied) NothingColors.Green else NothingColors.Muted,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (copied) "COPIED" else "COPY",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = if (copied) NothingColors.Green else NothingColors.Muted
            )
        }
        if (runtime.desiredOn && runtime.bindError.isNotBlank() && !runtime.running) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = runtime.bindError,
                style = MaterialTheme.typography.bodySmall,
                color = NothingColors.Amber,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ClientsBento(modifier: Modifier, runtime: RuntimeState) {
    NothingCard(modifier = modifier, contentPadding = PaddingValues(16.dp)) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("CLIENTS")
                Spacer(Modifier.weight(1f))
                GlowDot(
                    color = if (runtime.activeClients > 0) NothingColors.Green else NothingColors.Dim,
                    dotSize = 6.dp,
                    pulsing = runtime.activeClients > 0
                )
            }
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "${runtime.activeClients}",
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = 34.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (runtime.activeClients > 0) NothingColors.White else NothingColors.Dim
                    )
                    Text(
                        text = " / ${runtime.maxDevices}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = NothingColors.Muted,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "ACTIVE DEVICES",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = NothingColors.Dim
                )
            }
        }
    }
}

@Composable
private fun TrafficBento(modifier: Modifier, runtime: RuntimeState) {
    NothingCard(modifier = modifier, contentPadding = PaddingValues(16.dp)) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("TRAFFIC")
                Spacer(Modifier.weight(1f))
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = null,
                    tint = if (runtime.running) NothingColors.Amber else NothingColors.Dim,
                    modifier = Modifier.size(14.dp)
                )
            }
            Column {
                val total = runtime.speedUpKbps + runtime.speedDownKbps
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = formatSpeedNumber(total),
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = 25.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (runtime.running) NothingColors.White else NothingColors.Dim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "KB/s",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = NothingColors.Muted,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = null,
                        tint = NothingColors.Muted,
                        modifier = Modifier.size(10.dp)
                    )
                    Text(
                        text = " ${formatSpeedNumber(runtime.speedUpKbps)}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = NothingColors.Muted
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = null,
                        tint = NothingColors.Muted,
                        modifier = Modifier.size(10.dp)
                    )
                    Text(
                        text = " ${formatSpeedNumber(runtime.speedDownKbps)}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = NothingColors.Muted
                    )
                }
            }
            Text(
                text = "SOCKETS ${runtime.totalSockets}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = NothingColors.Dim
            )
        }
    }
}

@Composable
private fun AuthBento(
    modifier: Modifier,
    config: AppConfig,
    revealed: Boolean,
    onToggleReveal: () -> Unit
) {
    NothingCard(
        modifier = modifier,
        onClick = onToggleReveal,
        contentPadding = PaddingValues(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("AUTH 407")
                Spacer(Modifier.weight(1f))
                Icon(
                    imageVector = if (revealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = "Toggle credentials",
                    tint = NothingColors.Muted,
                    modifier = Modifier.size(15.dp)
                )
            }
            Column {
                Text(
                    text = if (config.requireAuth) "ENFORCED" else "OPEN",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        letterSpacing = 1.sp
                    ),
                    color = if (config.requireAuth) NothingColors.Green else NothingColors.Amber
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (revealed) config.authUser else "•".repeat(config.authUser.length.coerceIn(4, 10)),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = NothingColors.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (revealed) config.authPass else "••••••••",
                    style = MaterialTheme.typography.bodySmall,
                    color = NothingColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (revealed) "TAP TO HIDE" else "TAP TO REVEAL",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                color = NothingColors.Dim
            )
        }
    }
}

@Composable
private fun SyncBento(
    modifier: Modifier,
    runtime: RuntimeState,
    onForceSync: () -> Unit
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val timeText = remember(runtime.lastSyncAtMs) {
        if (runtime.lastSyncAtMs > 0L) timeFormat.format(Date(runtime.lastSyncAtMs)) else "--:--:--"
    }
    NothingCard(modifier = modifier, contentPadding = PaddingValues(16.dp)) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("BACKEND")
                Spacer(Modifier.weight(1f))
                val dotColor = when {
                    runtime.syncInFlight -> NothingColors.Amber
                    runtime.lastSyncAtMs == 0L -> NothingColors.Dim
                    runtime.syncOk -> NothingColors.Green
                    else -> NothingColors.Red
                }
                GlowDot(
                    color = dotColor,
                    dotSize = 6.dp,
                    pulsing = runtime.syncInFlight
                )
            }
            Column {
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontFeatureSettings = "tnum",
                        letterSpacing = 1.sp
                    ),
                    color = if (runtime.lastSyncAtMs > 0L) NothingColors.White else NothingColors.Dim
                )
                Spacer(Modifier.height(3.dp))
                val statusText = when {
                    runtime.syncInFlight -> "SYNCING..."
                    runtime.lastSyncAtMs == 0L -> "NOT SYNCED"
                    runtime.syncOk -> "SYNCED"
                    else -> "SYNC ERROR"
                }
                val statusColor = when {
                    runtime.syncInFlight -> NothingColors.Amber
                    runtime.lastSyncAtMs == 0L -> NothingColors.Dim
                    runtime.syncOk -> NothingColors.Green
                    else -> NothingColors.Red
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = statusColor,
                    maxLines = 1
                )
                if (!runtime.syncOk && runtime.lastSyncAtMs > 0L && runtime.syncError.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = runtime.syncError,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                        color = NothingColors.Red,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(NothingColors.Black)
                    .border(1.dp, NothingColors.Border, RoundedCornerShape(10.dp))
                    .clickable(onClick = onForceSync)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Force sync",
                    tint = NothingColors.White,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "FORCE SYNC",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.sp,
                        letterSpacing = 0.8.sp
                    ),
                    color = NothingColors.White
                )
            }
        }
    }
}

@Composable
private fun DevicesSection(clients: List<ClientSnapshot>) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("CONNECTED DEVICES")
            Spacer(Modifier.weight(1f))
            Text(
                text = "${clients.size} TRACKED",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = NothingColors.Dim
            )
        }
        Spacer(Modifier.height(10.dp))
        if (clients.isEmpty()) {
            NothingCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Devices,
                        contentDescription = null,
                        tint = NothingColors.Dim,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "No devices connected",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NothingColors.Muted
                    )
                }
            }
        } else {
            NothingCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(0.dp)
            ) {
                clients.forEachIndexed { index, client ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 1.dp,
                            color = NothingColors.Border
                        )
                    }
                    DeviceRow(client)
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(client: ClientSnapshot) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlowDot(
            color = if (client.active) NothingColors.Green else NothingColors.Dim,
            dotSize = 8.dp,
            pulsing = client.active && client.conns > 0
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = client.hostname.ifBlank { client.ip },
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = if (client.active) NothingColors.White else NothingColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${client.ip}  •  ${client.conns} ${if (client.conns == 1) "conn" else "conns"}  •  ${formatIdle(client.idleSec)} idle",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = if (client.active) NothingColors.Muted else NothingColors.Dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        if (client.active) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(NothingColors.Green.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${client.conns}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Bold
                    ),
                    color = NothingColors.Green
                )
            }
        } else {
            Text(
                text = "IDLE",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                color = NothingColors.Dim
            )
        }
    }
}

private fun formatSpeedNumber(kbps: Double): String {
    return when {
        kbps <= 0.0 -> "0.0"
        kbps < 100.0 -> String.format(Locale.US, "%.1f", kbps)
        else -> String.format(Locale.US, "%.0f", kbps)
    }
}

private fun formatIdle(seconds: Long): String {
    return if (seconds >= 60L) {
        "${seconds / 60L}m ${seconds % 60L}s"
    } else {
        "${seconds}s"
    }
}
