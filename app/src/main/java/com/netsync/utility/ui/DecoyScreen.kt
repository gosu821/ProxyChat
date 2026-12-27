package com.netsync.utility.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netsync.utility.ui.theme.NothingColors
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DecoyScreen(
    pin: String,
    onUnlock: () -> Unit
) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(1000L)
        }
    }
    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEE, dd MMM", Locale.getDefault()) }
    val longDateFormat = remember { DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()) }
    var note by rememberSaveable {
        mutableStateOf("To do\n\n• Pick up charger\n• 14:00 — team sync\n• Call back")
    }
    var showPinPad by remember { mutableStateOf(false) }
    var clockTaps by remember { mutableStateOf(0) }
    var lastTapMs by remember { mutableStateOf(0L) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NothingColors.Black)
    ) {
        DotMatrixBackground()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
        ) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HoldToReveal(
                    onComplete = {
                        if (pin.isBlank()) {
                            onUnlock()
                        } else {
                            showPinPad = true
                        }
                    }
                ) { progress ->
                    Column {
                        Text(
                            text = "NOTES",
                            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 5.sp),
                            color = NothingColors.White
                        )
                        Spacer(Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .width(52.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(NothingColors.Border)
                        ) {
                            if (progress > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(progress)
                                        .fillMaxHeight()
                                        .background(NothingColors.Red)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = now.format(dateFormat).uppercase(Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = NothingColors.Muted
                )
            }
            Spacer(Modifier.height(46.dp))
            Text(
                text = now.format(timeFormat),
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 78.sp,
                    letterSpacing = (-2).sp
                ),
                color = NothingColors.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .pointerInput(pin) {
                        detectTapGestures(
                            onTap = {
                                val nowMs = System.currentTimeMillis()
                                clockTaps = if (nowMs - lastTapMs < 1300L) clockTaps + 1 else 1
                                lastTapMs = nowMs
                                if (clockTaps >= 5 && pin.isNotBlank()) {
                                    clockTaps = 0
                                    showPinPad = true
                                }
                            }
                        )
                    }
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = now.format(longDateFormat),
                style = MaterialTheme.typography.bodyMedium,
                color = NothingColors.Muted
            )
            Spacer(Modifier.height(34.dp))
            NothingCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(20.dp)
            ) {
                BasicTextField(
                    value = note,
                    onValueChange = { note = it },
                    modifier = Modifier.fillMaxSize(),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = NothingColors.White,
                        lineHeight = 24.sp
                    ),
                    cursorBrush = SolidColor(NothingColors.Red)
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        if (showPinPad) {
            PinPadOverlay(
                pin = pin,
                onUnlock = {
                    showPinPad = false
                    onUnlock()
                },
                onDismiss = { showPinPad = false }
            )
        }
    }
}

@Composable
private fun HoldToReveal(
    onComplete: () -> Unit,
    content: @Composable (Float) -> Unit
) {
    var pressing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    LaunchedEffect(pressing) {
        if (!pressing) {
            progress = 0f
            return@LaunchedEffect
        }
        var startMs = -1L
        while (pressing) {
            val frameMs = withFrameMillis { it }
            if (startMs < 0L) startMs = frameMs
            val value = ((frameMs - startMs) / 3000f).coerceIn(0f, 1f)
            progress = value
            if (value >= 1f) {
                onComplete()
                pressing = false
                break
            }
        }
    }
    Box(
        modifier = Modifier.pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    pressing = true
                    try {
                        awaitRelease()
                    } finally {
                        pressing = false
                    }
                }
            )
        }
    ) {
        content(progress)
    }
}

@Composable
private fun PinPadOverlay(
    pin: String,
    onUnlock: () -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    LaunchedEffect(input) {
        if (input.length == 4) {
            if (input == pin) {
                delay(60L)
                onUnlock()
            } else {
                wrong = true
                delay(380L)
                input = ""
                wrong = false
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NothingColors.Black.copy(alpha = 0.97f))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "ENTER PIN",
                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 3.sp),
                color = NothingColors.Muted
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(4) { index ->
                    val filled = index < input.length
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    wrong -> NothingColors.Red
                                    filled -> NothingColors.White
                                    else -> NothingColors.Border
                                }
                            )
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("", "0", "back")
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        row.forEach { key ->
                            when (key) {
                                "" -> Spacer(Modifier.size(64.dp))
                                "back" -> PinKey(
                                    onClick = {
                                        if (!wrong && input.isNotEmpty()) input = input.dropLast(1)
                                    },
                                    icon = Icons.Rounded.Backspace
                                )
                                else -> PinKey(
                                    onClick = {
                                        if (!wrong && input.length < 4) input += key
                                    },
                                    text = key
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "CANCEL",
                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
                color = NothingColors.Muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun PinKey(
    onClick: () -> Unit,
    text: String = "",
    icon: ImageVector? = null
) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(NothingColors.Card)
            .border(1.dp, NothingColors.Border, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = "Backspace",
                tint = NothingColors.White,
                modifier = Modifier.size(22.dp)
            )
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 22.sp,
                    letterSpacing = 0.sp
                ),
                color = NothingColors.White
            )
        }
    }
}
