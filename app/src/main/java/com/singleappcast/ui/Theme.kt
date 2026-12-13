package com.singleappcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val SacBackground = Color(0xFF0B0B0F)
val SacSurface = Color(0xFF14141C)
val SacSurfaceHigh = Color(0xFF1E1E28)
val SacAccent = Color(0xFFE50914)
val SacText = Color(0xFFF3F3F6)
val SacMuted = Color(0xFF9E9EAF)
val SacGood = Color(0xFF3DDC84)
val SacWarn = Color(0xFFFFC857)

private val SacColors = darkColorScheme(
    primary = SacAccent,
    onPrimary = Color.White,
    secondary = SacAccent,
    onSecondary = Color.White,
    background = SacBackground,
    onBackground = SacText,
    surface = SacSurface,
    onSurface = SacText,
    surfaceVariant = SacSurfaceHigh,
    onSurfaceVariant = SacMuted,
    outline = Color(0xFF2C2C3A),
    error = Color(0xFFFF6B6B)
)

private val SacTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 32.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.8.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun SingleAppCastTheme(content: @Composable () -> Unit) {
    // The design is dark on purpose; the system setting does not flip it.
    MaterialTheme(
        colorScheme = SacColors,
        typography = SacTypography,
        content = content
    )
}
