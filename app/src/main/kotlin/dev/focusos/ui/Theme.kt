package dev.focusos.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    primary = Color(0xFF8FB8FF), onPrimary = Color(0xFF0A1B33),
    background = Color(0xFF0E1013), surface = Color(0xFF16191E), surfaceVariant = Color(0xFF1F2329),
    onBackground = Color(0xFFE6E8EB), onSurface = Color(0xFFE6E8EB), error = Color(0xFFFF8A80),
)
private val Light = lightColorScheme(
    primary = Color(0xFF2F5FB3), background = Color(0xFFF6F7F9), surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEBEEF2),
)

@Composable
fun FocusTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
