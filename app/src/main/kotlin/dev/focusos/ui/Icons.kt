package dev.focusos.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** One stroke weight, round caps, 24px grid: the whole navigation set. */
object FocusIcons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()

    val Home = icon("home", "M4 11 L12 4 L20 11 M6 10 V20 H18 V10")
    val Study = icon("study", "M12 21 A8 8 0 1 0 12 5 A8 8 0 1 0 12 21 M12 9 V13 L15 15 M10 2 H14")
    val Apps = icon("apps", "M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H20 V20 H14 Z")
    val Rules = icon("rules", "M4 7 H14 M18 7 H20 M4 17 H6 M10 17 H20 M14 7 a2 2 0 1 0 4 0 a2 2 0 1 0 -4 0 M6 17 a2 2 0 1 0 4 0 a2 2 0 1 0 -4 0")
    val Stats = icon("stats", "M5 20 V12 M12 20 V4 M19 20 V9")
    val Settings = icon("settings", "M12 15 a3 3 0 1 0 0 -6 a3 3 0 1 0 0 6 M12 3 V6 M12 18 V21 M3 12 H6 M18 12 H21 M5.6 5.6 L7.8 7.8 M16.2 16.2 L18.4 18.4 M18.4 5.6 L16.2 7.8 M7.8 16.2 L5.6 18.4")
}
