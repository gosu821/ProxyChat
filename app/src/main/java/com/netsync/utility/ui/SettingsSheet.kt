package com.netsync.utility.ui

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.netsync.utility.AppConfig
import com.netsync.utility.ConfigStore
import com.netsync.utility.ui.theme.NothingColors

data class SettingsDraft(
    val backendUrl: String,
    val port: Int,
    val authUser: String,
    val authPass: String,
    val requireAuth: Boolean,
    val stealthEnabled: Boolean,
    val decoyPin: String,
    val excludeFromRecents: Boolean,
    val secureWindow: Boolean,
    val autoStartOnBoot: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    config: AppConfig,
    onDismiss: () -> Unit,
    onSave: (SettingsDraft) -> Unit,
    onBatteryOptimization: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var backendUrl by remember { mutableStateOf(config.backendUrl) }
    var portText by remember { mutableStateOf(config.proxyPort.toString()) }
    var authUser by remember { mutableStateOf(config.authUser) }
    var authPass by remember { mutableStateOf(config.authPass) }
    var requireAuth by remember { mutableStateOf(config.requireAuth) }
    var stealthEnabled by remember { mutableStateOf(config.stealthEnabled) }
    var decoyPin by remember { mutableStateOf(config.decoyPin) }
    var excludeFromRecents by remember { mutableStateOf(config.excludeFromRecents) }
    var secureWindow by remember { mutableStateOf(config.secureWindow) }
    var autoStartOnBoot by remember { mutableStateOf(config.autoStartOnBoot) }
    var showPass by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val powerManager = remember(context) {
        context.getSystemService(Context.POWER_SERVICE) as PowerManager
    }
    var batteryExempt by remember {
        mutableStateOf(powerManager.isIgnoringBatteryOptimizations(context.packageName))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryExempt = powerManager.isIgnoringBatteryOptimizations(context.packageName)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NothingColors.Card,
        contentColor = NothingColors.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        scrimColor = Color.Black.copy(alpha = 0.72f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(NothingColors.Border)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SETTINGS",
                    style = MaterialTheme.typography.titleLarge,
                    color = NothingColors.White
                )
                Spacer(Modifier.weight(1f))
                GhostIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close",
                    onClick = onDismiss
                )
            }

            Spacer(Modifier.height(18.dp))
            SectionLabel("BACKEND")
            Spacer(Modifier.height(10.dp))
            NothingField(
                value = backendUrl,
                onValueChange = {
                    backendUrl = it
                    error = ""
                },
                label = "APPS SCRIPT WEB APP URL",
                placeholder = "https://script.google.com/macros/s/.../exec",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            Spacer(Modifier.height(12.dp))
            NothingField(
                value = portText,
                onValueChange = {
                    portText = it.filter { ch -> ch.isDigit() }.take(5)
                    error = ""
                },
                label = "PROXY PORT",
                placeholder = "8080",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            Spacer(Modifier.height(22.dp))
            SectionLabel("BASIC AUTH")
            Spacer(Modifier.height(4.dp))
            ToggleRow(
                title = "ENFORCE 407",
                subtitle = "Require Basic Auth for proxy clients",
                checked = requireAuth,
                onCheckedChange = {
                    requireAuth = it
                    error = ""
                }
            )
            Spacer(Modifier.height(10.dp))
            NothingField(
                value = authUser,
                onValueChange = {
                    authUser = it.replace(":", "").filter { ch -> !ch.isWhitespace() }
                    error = ""
                },
                label = "USERNAME"
            )
            Spacer(Modifier.height(12.dp))
            NothingField(
                value = authPass,
                onValueChange = {
                    authPass = it.replace(":", "").filter { ch -> !ch.isWhitespace() }
                    error = ""
                },
                label = "PASSWORD",
                visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                trailing = {
                    InlineIconButton(
                        icon = if (showPass) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = "Toggle password",
                        onClick = { showPass = !showPass }
                    )
                }
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                NothingButton(
                    text = "RANDOM PASS",
                    onClick = {
                        authPass = ConfigStore.generateRandomPass()
                        error = ""
                    },
                    filled = false,
                    color = NothingColors.White,
                    modifier = Modifier.wrapContentWidth()
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "AUTH v${config.authVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NothingColors.Dim
                )
            }

            Spacer(Modifier.height(22.dp))
            SectionLabel("STEALTH")
            Spacer(Modifier.height(4.dp))
            ToggleRow(
                title = "DECOY SCREEN",
                subtitle = "Open to a notes screen; hold title 3s to unlock",
                checked = stealthEnabled,
                onCheckedChange = {
                    stealthEnabled = it
                    error = ""
                }
            )
            Spacer(Modifier.height(8.dp))
            NothingField(
                value = decoyPin,
                onValueChange = {
                    decoyPin = it.filter { ch -> ch.isDigit() }.take(4)
                    error = ""
                },
                label = "UNLOCK PIN (OPTIONAL, 4 DIGITS)",
                placeholder = "••••",
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
            )
            Spacer(Modifier.height(4.dp))
            ToggleRow(
                title = "HIDE FROM RECENTS",
                subtitle = "Exclude this app from the recent apps screen",
                checked = excludeFromRecents,
                onCheckedChange = { excludeFromRecents = it }
            )
            ToggleRow(
                title = "BLOCK SCREENSHOTS",
                subtitle = "FLAG_SECURE while dashboard is visible",
                checked = secureWindow,
                onCheckedChange = { secureWindow = it }
            )

            Spacer(Modifier.height(22.dp))
            SectionLabel("SYSTEM")
            Spacer(Modifier.height(4.dp))
            ToggleRow(
                title = "START ON BOOT",
                subtitle = "Resume background service after reboot",
                checked = autoStartOnBoot,
                onCheckedChange = { autoStartOnBoot = it }
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(NothingColors.Black)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "BATTERY OPTIMIZATION",
                        style = MaterialTheme.typography.labelLarge,
                        color = NothingColors.White
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (batteryExempt) "EXEMPT" else "OPTIMIZED — MAY SLEEP",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (batteryExempt) NothingColors.Green else NothingColors.Amber
                    )
                }
                Spacer(Modifier.width(10.dp))
                if (!batteryExempt) {
                    NothingButton(
                        text = "DISABLE",
                        onClick = onBatteryOptimization,
                        filled = false,
                        color = NothingColors.Amber,
                        modifier = Modifier.wrapContentWidth()
                    )
                }
            }

            if (error.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = NothingColors.Red
                )
            }

            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NothingButton(
                    text = "CANCEL",
                    onClick = onDismiss,
                    filled = false,
                    color = NothingColors.White,
                    modifier = Modifier.weight(1f)
                )
                NothingButton(
                    text = "SAVE",
                    onClick = {
                        val url = backendUrl.trim()
                        val port = portText.trim().toIntOrNull()
                        val pin = decoyPin.filter { it.isDigit() }
                        val cleanUser = ConfigStore.sanitizeCredential(authUser, config.authUser)
                        val cleanPass = ConfigStore.sanitizeCredential(authPass, config.authPass)
                        when {
                            url.isNotEmpty() && !url.startsWith("https://") -> {
                                error = "URL must start with https://"
                            }
                            port == null || port !in 1024..65535 -> {
                                error = "Port must be between 1024 and 65535"
                            }
                            pin.isNotEmpty() && pin.length != 4 -> {
                                error = "PIN must be exactly 4 digits or empty"
                            }
                            else -> onSave(
                                SettingsDraft(
                                    backendUrl = url,
                                    port = port,
                                    authUser = cleanUser,
                                    authPass = cleanPass,
                                    requireAuth = requireAuth,
                                    stealthEnabled = stealthEnabled,
                                    decoyPin = pin,
                                    excludeFromRecents = excludeFromRecents,
                                    secureWindow = secureWindow,
                                    autoStartOnBoot = autoStartOnBoot
                                )
                            )
                        }
                    },
                    filled = true,
                    color = NothingColors.White,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = NothingColors.White
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                color = NothingColors.Muted
            )
        }
        Spacer(Modifier.width(12.dp))
        NothingToggle(checked = checked, onCheckedChange = onCheckedChange)
    }
}
