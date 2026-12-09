package dev.linuxlator.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Background = Color(0xFF0B0F14)
val Surface = Color(0xFF141B23)
val SurfaceHigh = Color(0xFF1C2630)
val Accent = Color(0xFF5CC8FF)
val AccentDark = Color(0xFF0E4A68)
val TextPrimary = Color(0xFFE8F1F8)
val TextSecondary = Color(0xFF9BB0C1)
val Success = Color(0xFF4ADE80)
val Warning = Color(0xFFFFB74D)
val Danger = Color(0xFFFF6B6B)
val Outline = Color(0xFF2A3A48)

private val scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF001E2B),
    primaryContainer = AccentDark,
    onPrimaryContainer = TextPrimary,
    secondary = Color(0xFF8AD8FF),
    onSecondary = Color(0xFF001E2B),
    background = Background,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceHigh,
    onSurfaceVariant = TextSecondary,
    outline = Outline,
    error = Danger,
    onError = Color(0xFF2B0000)
)

private val typography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 15.sp
    )
)

@Composable
fun LinuxlatorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = scheme,
        typography = typography
    ) {
        // Text outside a Surface (plain Column/Box) otherwise keeps the
        // platform default LocalContentColor, which is black on our dark
        // background.
        CompositionLocalProvider(LocalContentColor provides TextPrimary) {
            content()
        }
    }
}
