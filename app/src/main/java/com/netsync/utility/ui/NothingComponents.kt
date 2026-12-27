package com.netsync.utility.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netsync.utility.ui.theme.NothingColors

@Composable
fun DotMatrixBackground(modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .background(NothingColors.Black)
            .drawWithCache {
                val spacing = 16.dp.toPx()
                val dotRadius = 1.1.dp.toPx()
                val points = ArrayList<Offset>()
                var y = spacing / 2f
                while (y < size.height) {
                    var x = spacing / 2f
                    while (x < size.width) {
                        points.add(Offset(x, y))
                        x += spacing
                    }
                    y += spacing
                }
                onDrawBehind {
                    if (points.isNotEmpty()) {
                        drawPoints(
                            points = points,
                            pointMode = PointMode.Points,
                            color = Color.White.copy(alpha = 0.07f),
                            strokeWidth = dotRadius * 2f,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
    )
}

@Composable
fun NothingCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    val clickModifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Column(
        modifier = modifier
            .clip(shape)
            .background(NothingColors.Card)
            .border(1.dp, NothingColors.Border, shape)
            .then(clickModifier)
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun GlowDot(
    color: Color,
    modifier: Modifier = Modifier,
    dotSize: Dp = 10.dp,
    pulsing: Boolean = false
) {
    val alpha = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "dotPulse")
        val animated by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dotAlpha"
        )
        animated
    } else {
        1f
    }
    Canvas(modifier = modifier.size(dotSize * 2.4f)) {
        val centerPoint = center
        val dotRadius = dotSize.toPx() / 2f
        val glowRadius = dotSize.toPx() * 1.2f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(color.copy(alpha = 0.45f * alpha), Color.Transparent),
                center = centerPoint,
                radius = glowRadius
            ),
            radius = glowRadius,
            center = centerPoint
        )
        drawCircle(
            color = color.copy(alpha = alpha),
            radius = dotRadius,
            center = centerPoint
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    glowing: Boolean = false
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlowDot(color = color, dotSize = 6.dp, pulsing = glowing)
        Spacer(Modifier.width(1.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                color = color,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            )
        )
    }
}

@Composable
fun PowerSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    breathing: Boolean = checked
) {
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "powerProgress"
    )
    val breathScale = if (checked && breathing) {
        val transition = rememberInfiniteTransition(label = "powerBreath")
        val scale by transition.animateFloat(
            initialValue = 1f,
            targetValue = 1.045f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "powerScale"
        )
        scale
    } else {
        1f
    }
    val trackColor = if (checked) NothingColors.GreenSoft else NothingColors.CardRaised
    val borderColor = if (checked) NothingColors.Green.copy(alpha = 0.6f) else NothingColors.Border
    val shape = RoundedCornerShape(36.dp)
    Box(
        modifier = modifier
            .width(160.dp)
            .height(72.dp)
            .clip(shape)
            .background(trackColor)
            .border(1.dp, borderColor, shape)
            .clickable { onCheckedChange(!checked) }
            .padding(8.dp)
    ) {
        Text(
            text = if (checked) "ON" else "OFF",
            style = MaterialTheme.typography.labelLarge.copy(
                color = if (checked) NothingColors.Green else NothingColors.Muted,
                letterSpacing = 1.5.sp
            ),
            modifier = Modifier
                .align(if (checked) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(
                    start = if (checked) 14.dp else 0.dp,
                    end = if (checked) 0.dp else 16.dp
                )
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 88.dp * progress)
                .size(56.dp)
                .graphicsLayer {
                    scaleX = breathScale
                    scaleY = breathScale
                }
                .shadow(
                    elevation = if (checked) 16.dp else 0.dp,
                    shape = CircleShape,
                    ambientColor = NothingColors.Green,
                    spotColor = NothingColors.Green
                )
                .clip(CircleShape)
                .background(if (checked) NothingColors.White else Color(0xFF262626)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PowerSettingsNew,
                contentDescription = "Power",
                tint = if (checked) NothingColors.Black else NothingColors.Muted,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
fun GhostIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = NothingColors.White
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(NothingColors.Card)
            .border(1.dp, NothingColors.Border, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
fun InlineIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = NothingColors.Muted
) {
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun NothingToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "toggleProgress"
    )
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .width(50.dp)
            .height(28.dp)
            .clip(shape)
            .background(if (checked) NothingColors.Green.copy(alpha = 0.18f) else NothingColors.CardRaised)
            .border(1.dp, if (checked) NothingColors.Green.copy(alpha = 0.6f) else NothingColors.Border, shape)
            .clickable { onCheckedChange(!checked) }
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .offset(x = 22.dp * progress)
                .size(22.dp)
                .clip(CircleShape)
                .background(if (checked) NothingColors.Green else NothingColors.Muted)
        )
    }
}

@Composable
fun NothingButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    color: Color = NothingColors.White,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(16.dp)
    val bgColor = when {
        !enabled -> NothingColors.CardRaised
        filled -> color
        else -> Color.Transparent
    }
    val contentColor = when {
        !enabled -> NothingColors.Dim
        !filled -> color
        color == NothingColors.White || color == NothingColors.Green || color == NothingColors.Amber -> NothingColors.Black
        else -> NothingColors.White
    }
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(shape)
            .background(bgColor)
            .border(1.dp, if (filled) Color.Transparent else NothingColors.Border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.2.sp),
            color = contentColor
        )
    }
}

@Composable
fun NothingField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = true,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = NothingColors.Muted
        )
        Spacer(Modifier.height(6.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = NothingColors.White),
            cursorBrush = SolidColor(NothingColors.Red),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions
        ) { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(NothingColors.Black)
                    .border(1.dp, NothingColors.Border, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = NothingColors.Dim,
                            maxLines = 1
                        )
                    }
                    innerTextField()
                }
                if (trailing != null) {
                    Spacer(Modifier.width(8.dp))
                    trailing()
                }
            }
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
        color = NothingColors.Muted,
        modifier = modifier
    )
}
