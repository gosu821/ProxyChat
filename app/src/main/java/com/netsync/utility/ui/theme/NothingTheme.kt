package com.netsync.utility.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object NothingColors {
    val Black = Color(0xFF000000)
    val Card = Color(0xFF0E0E0E)
    val CardRaised = Color(0xFF141414)
    val Border = Color(0xFF242424)
    val Red = Color(0xFFD71921)
    val RedSoft = Color(0xFF3A0B0E)
    val Green = Color(0xFF22C55E)
    val GreenSoft = Color(0xFF0C2416)
    val Amber = Color(0xFFF59E0B)
    val AmberSoft = Color(0xFF2A1F08)
    val White = Color(0xFFFFFFFF)
    val Muted = Color(0xFF9A9A9A)
    val Dim = Color(0xFF5C5C5C)
}

private val Monospace = FontFamily.Monospace

val NothingTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Light,
        fontSize = 76.sp,
        lineHeight = 80.sp,
        letterSpacing = (-2).sp,
        fontFeatureSettings = "tnum"
    ),
    displayMedium = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        letterSpacing = 1.sp,
        fontFeatureSettings = "tnum"
    ),
    titleLarge = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 26.sp,
        letterSpacing = 3.sp
    ),
    titleMedium = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        letterSpacing = 2.sp
    ),
    titleSmall = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 1.5.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.4.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.3.sp
    ),
    bodySmall = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.3.sp
    ),
    labelLarge = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        letterSpacing = 1.2.sp
    ),
    labelMedium = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 1.5.sp
    )
)

private val NothingDarkColors = darkColorScheme(
    primary = NothingColors.Red,
    onPrimary = Color.White,
    primaryContainer = NothingColors.RedSoft,
    onPrimaryContainer = Color.White,
    secondary = NothingColors.Green,
    onSecondary = Color.Black,
    secondaryContainer = NothingColors.GreenSoft,
    onSecondaryContainer = Color.White,
    tertiary = NothingColors.Amber,
    onTertiary = Color.Black,
    tertiaryContainer = NothingColors.AmberSoft,
    onTertiaryContainer = Color.White,
    background = NothingColors.Black,
    onBackground = NothingColors.White,
    surface = NothingColors.Card,
    onSurface = NothingColors.White,
    surfaceVariant = NothingColors.CardRaised,
    onSurfaceVariant = NothingColors.Muted,
    outline = NothingColors.Border,
    outlineVariant = NothingColors.Border,
    error = NothingColors.Red,
    onError = Color.White,
    scrim = Color.Black
)

@Composable
fun NothingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NothingDarkColors,
        typography = NothingTypography,
        content = content
    )
}
