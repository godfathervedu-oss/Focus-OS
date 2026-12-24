package dev.focusos.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.focusos.R
import dev.focusos.config.ThemeChoice

/** Status colours are the only colour in the app: they always mean something. */
@Immutable
data class Tones(val ok: Color, val warn: Color, val danger: Color, val muted: Color, val line: Color)

val LocalTones = staticCompositionLocalOf { Tones(Color.Green, Color.Yellow, Color.Red, Color.Gray, Color.Gray) }

private val DarkTones = Tones(Color(0xFF8BBF98), Color(0xFFD9B36A), Color(0xFFE5877C), Color(0xFF9C9C9C), Color(0xFF2C2C2C))
private val LightTones = Tones(Color(0xFF2C6A42), Color(0xFF84590A), Color(0xFFA6382C), Color(0xFF5E5E5E), Color(0xFFDADADA))

private fun scheme(dark: Boolean): ColorScheme {
    val bg = if (dark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val ink = if (dark) Color(0xFFF3F3F3) else Color(0xFF0C0C0C)
    val s1 = if (dark) Color(0xFF121212) else Color(0xFFF3F3F3)
    val s2 = if (dark) Color(0xFF1C1C1C) else Color(0xFFE9E9E9)
    val t = if (dark) DarkTones else LightTones
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = ink, onPrimary = bg, primaryContainer = s2, onPrimaryContainer = ink,
        secondary = ink, onSecondary = bg, secondaryContainer = s2, onSecondaryContainer = ink,
        background = bg, onBackground = ink, surface = bg, onSurface = ink, surfaceVariant = s1, onSurfaceVariant = t.muted,
        surfaceContainerLowest = bg, surfaceContainerLow = s1, surfaceContainer = s1, surfaceContainerHigh = s1, surfaceContainerHighest = s2,
        outline = t.muted, outlineVariant = t.line, error = t.danger, onError = bg,
        inverseSurface = ink, inverseOnSurface = bg,
    )
}

private val Plex = FontFamily(
    Font(R.font.plex_light, FontWeight.Light), Font(R.font.plex_regular, FontWeight.Normal),
    Font(R.font.plex_medium, FontWeight.Medium), Font(R.font.plex_semibold, FontWeight.SemiBold),
)

private fun style(size: Int, weight: FontWeight = FontWeight.Normal, line: Int = size * 4 / 3) =
    TextStyle(fontFamily = Plex, fontSize = size.sp, fontWeight = weight, lineHeight = line.sp)

/** Timer digits are tabular so the countdown never shifts sideways. */
val TimerStyle = TextStyle(fontFamily = Plex, fontWeight = FontWeight.Light, fontSize = 76.sp, lineHeight = 84.sp,
    letterSpacing = (-2).sp, fontFeatureSettings = "tnum")

private val Type = Typography(
    displayLarge = TimerStyle, displayMedium = style(44, FontWeight.Light), displaySmall = style(34, FontWeight.Light),
    headlineLarge = style(30, FontWeight.SemiBold), headlineMedium = style(26, FontWeight.SemiBold), headlineSmall = style(22, FontWeight.Medium),
    titleLarge = style(20, FontWeight.Medium), titleMedium = style(17, FontWeight.Medium), titleSmall = style(15, FontWeight.SemiBold),
    bodyLarge = style(16, line = 24), bodyMedium = style(14, line = 21), bodySmall = style(13, line = 18),
    labelLarge = style(15, FontWeight.Medium), labelMedium = style(12, FontWeight.Medium), labelSmall = style(11, FontWeight.Medium),
)

@Composable
fun FocusTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val dark = when (choice) { ThemeChoice.DARK -> true; ThemeChoice.LIGHT -> false; ThemeChoice.SYSTEM -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalTones provides if (dark) DarkTones else LightTones) {
        MaterialTheme(
            colorScheme = scheme(dark), typography = Type,
            shapes = Shapes(extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(8.dp),
                medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(20.dp)),
            content = content,
        )
    }
}
