package dev.focusos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.focusos.config.Hhmm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun fmtClock(ms: Long): String {
    val s = (ms.coerceAtLeast(0) + 999) / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

fun fmtDur(ms: Long): String {
    val m = ms / 60_000
    return when { m < 60 -> "$m min"; m % 60 == 0L -> "${m / 60} h"; else -> "${m / 60} h ${m % 60} min" }
}

fun fmtMin(min: Int) = fmtDur(min * 60_000L)

/** Every screen: a title, optional back arrow, and a scrolling column capped for wide screens. */
@Composable
fun Page(title: String, back: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 32.dp),
        ) {
            PageTitle(title, back)
            content()
        }
    }
}

@Composable
fun PageTitle(title: String, back: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(onClick = back, modifier = Modifier.offset(x = (-12).dp).testTag("back")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("title"))
    }
}

@Composable
fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 28.dp, bottom = 4.dp))

@Composable
fun Note(text: String, color: Color = LocalTones.current.muted) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.padding(vertical = 6.dp))

@Composable
fun Rule() = HorizontalDivider(color = LocalTones.current.line)

/** The one list row used everywhere. */
@Composable
fun Line(
    title: String, sub: String? = null, value: String? = null, tag: String? = null, valueColor: Color? = null,
    onClick: (() -> Unit)? = null, leading: (@Composable () -> Unit)? = null,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .then(if (tag != null) Modifier.testTag(tag) else Modifier).heightIn(min = 56.dp).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = LocalTones.current.muted)
            }
            if (value != null) Text(value, style = MaterialTheme.typography.labelLarge, color = valueColor ?: MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.widthIn(max = 150.dp))
            if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = LocalTones.current.muted)
        }
        Rule()
    }
}

@Composable
fun Toggle(title: String, sub: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Switch, onChange).heightIn(min = 56.dp).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) MaterialTheme.colorScheme.onSurface else LocalTones.current.muted)
                if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = LocalTones.current.muted)
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
        Rule()
    }
}

@Composable
fun Stepper(title: String, value: Int, range: IntRange, step: Int, sub: String? = null, format: (Int) -> String = ::fmtMin, onChange: (Int) -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = LocalTones.current.muted)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { onChange((value - step).coerceIn(range)) }, enabled = value > range.first,
                modifier = Modifier.size(56.dp, 44.dp).semantics { contentDescription = "Decrease $title" }, contentPadding = PaddingValues(0.dp)) {
                Text("−", style = MaterialTheme.typography.titleLarge)
            }
            Text(format(value), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
            OutlinedButton(onClick = { onChange((value + step).coerceIn(range)) }, enabled = value < range.last,
                modifier = Modifier.size(56.dp, 44.dp).semantics { contentDescription = "Increase $title" }, contentPadding = PaddingValues(0.dp)) {
                Text("+", style = MaterialTheme.typography.titleLarge)
            }
        }
    }
    Rule()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, enabled: Boolean = true, tag: String = "choice", singleRow: Boolean = false, onSelect: (T) -> Unit) {
    val scroll = if (singleRow) Modifier.horizontalScroll(rememberScrollState()) else Modifier
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp).then(scroll),
        maxItemsInEachRow = Int.MAX_VALUE) {
        options.forEach { o ->
            val on = o == selected
            val cs = MaterialTheme.colorScheme
            Box(
                Modifier.clip(MaterialTheme.shapes.small).background(if (on) cs.primary else Color.Transparent)
                    .border(1.dp, if (on) cs.primary else LocalTones.current.line, MaterialTheme.shapes.small)
                    .selectable(on, enabled, Role.RadioButton) { onSelect(o) }.testTag("${tag}_${label(o)}")
                    .heightIn(min = 44.dp).padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label(o), style = MaterialTheme.typography.labelLarge, color = if (on) cs.onPrimary else cs.onSurface) }
        }
    }
}

@Composable
fun PrimaryButton(text: String, enabled: Boolean = true, tag: String? = null, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 54.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier),
        enabled = enabled, shape = MaterialTheme.shapes.medium) { Text(text, style = MaterialTheme.typography.titleMedium) }

@Composable
fun SecondaryButton(text: String, enabled: Boolean = true, tag: String? = null, onClick: () -> Unit) =
    OutlinedButton(onClick, Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier),
        enabled = enabled, shape = MaterialTheme.shapes.medium) { Text(text) }

@Composable
fun Status(text: String, color: Color) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** A boxed message for states that need attention. */
@Composable
fun Banner(title: String, body: String, color: Color, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).border(1.dp, color, MaterialTheme.shapes.medium).padding(14.dp)) {
        Status(title, color)
        Text(body, style = MaterialTheme.typography.bodySmall, color = LocalTones.current.muted)
        if (action != null) TextButton(onClick = onAction, contentPadding = PaddingValues(0.dp)) { Text(action) }
    }
}

/** The single way the app says "this setting is saved, but nothing enforces it yet". */
@Composable
fun NotYet(body: String) = Banner("Saved, not yet active", body, LocalTones.current.warn)

@Composable
fun Bar(fraction: Float, color: Color = MaterialTheme.colorScheme.onSurface, height: Dp = 4.dp) {
    val track = LocalTones.current.line
    Canvas(Modifier.fillMaxWidth().height(height)) {
        drawRect(track)
        drawRect(color, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height))
    }
}

/**
 * The signature element: the study day as a ruler. Ticks every 30 minutes, a mark at the self-study minimum,
 * solid fill for self-study and a hatched run for AI-assisted time, which never counts as self-study.
 */
@Composable
fun DayRuler(selfMs: Long, aiMs: Long, minMin: Int, stretchMin: Int) {
    val ink = MaterialTheme.colorScheme.onSurface
    val tones = LocalTones.current
    val scale = stretchMin * 60_000f
    Column {
        Canvas(Modifier.fillMaxWidth().height(44.dp).semantics {
            contentDescription = "${fmtDur(selfMs)} self-study of ${fmtMin(minMin)} minimum, ${fmtDur(aiMs)} AI-assisted"
        }) {
            val h = 26.dp.toPx(); val w = size.width
            drawRect(tones.line.copy(alpha = 0.5f), size = Size(w, h))
            val selfW = (selfMs / scale).coerceIn(0f, 1f) * w
            val aiW = minOf((aiMs / scale) * w, w - selfW)
            drawRect(if (selfMs >= minMin * 60_000L) tones.ok else ink, size = Size(selfW, h))
            clipRect(selfW, 0f, selfW + aiW, h) {
                var x = selfW - h
                while (x < selfW + aiW) { drawLine(ink, Offset(x, h), Offset(x + h, 0f), 1.5.dp.toPx()); x += 6.dp.toPx() }
            }
            val ticks = stretchMin / 30
            for (i in 0..ticks) {
                val x = w * i * 30 / stretchMin
                drawLine(tones.muted, Offset(x, h + 3.dp.toPx()), Offset(x, h + if (i % 2 == 0) 12.dp.toPx() else 7.dp.toPx()), 1.dp.toPx())
            }
            val mx = w * minMin / stretchMin
            drawLine(tones.warn, Offset(mx - 1.dp.toPx(), 0f), Offset(mx - 1.dp.toPx(), size.height), 2.dp.toPx())
        }
        Row(Modifier.fillMaxWidth()) {
            Text("0", style = MaterialTheme.typography.labelSmall, color = tones.muted, modifier = Modifier.weight(1f))
            Text("Minimum ${minMin / 60.0}".removeSuffix(".0") + " h" + if (stretchMin > minMin) ", stretch ${(stretchMin / 60.0).toString().removeSuffix(".0")} h" else "",
                style = MaterialTheme.typography.labelSmall, color = tones.muted)
        }
    }
}

/** HH:mm entry that only reports complete, valid times. */
@Composable
fun TimeField(label: String, minute: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    var text by remember(minute) { mutableStateOf(Hhmm.format(minute)) }
    OutlinedTextField(
        value = text, label = { Text(label) }, singleLine = true, modifier = modifier,
        isError = Hhmm.parse(text) == null, supportingText = { Text("24-hour, like 17:30") },
        onValueChange = { t -> text = t.take(5); Hhmm.parse(t)?.let { if (it != minute) onChange(it) } },
    )
}

@Composable
fun PinField(value: String, label: String, tag: String, onChange: (String) -> Unit) = OutlinedTextField(
    value = value, onValueChange = { onChange(it.filter(Char::isDigit).take(12)) }, label = { Text(label) }, singleLine = true,
    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag(tag),
)

@Composable
fun AppIcon(pkg: String, size: Dp = 40.dp) {
    val ctx = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) { runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    }
    Box(Modifier.size(size).clip(MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        val i = icon
        if (i != null) Image(i, null, Modifier.fillMaxSize()) else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
    }
}
