package dev.focusos.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.config.Categories
import dev.focusos.core.AppCategory
import dev.focusos.core.AppPolicy
import dev.focusos.core.StudyPermission
import dev.focusos.policy.LimitEditEngine
import dev.focusos.policy.PolicyEngine

private fun permText(x: StudyPermission, allowMs: Long) = when (x) {
    StudyPermission.ALLOW -> "allowed"; StudyPermission.ALLOWANCE -> "${allowMs / 60_000} min per session"
    StudyPermission.BLOCK -> "blocked"; StudyPermission.DEFAULT -> "default"
}

fun studyText(a: AppPolicy) = when {
    !a.classified -> "Blocked in Study until reviewed"
    a.unrestrictedInStudy || a.essential -> "Always available"
    else -> "Study: " + permText(PolicyEngine.effectiveStudyPermission(a), a.studyAllowanceMs)
}

fun normalLimit(a: AppPolicy): Long? = LimitEditEngine.normalLimitMs(a).takeIf { it != Long.MAX_VALUE }

@Composable
fun AppsScreen(vm: FocusViewModel, open: (String) -> Unit) {
    val apps by vm.apps.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val p by vm.prefs.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    var adding by remember { mutableStateOf(false) }
    val custom = Categories.custom(p)
    val filters = listOf("All", "Unreviewed") + AppCategory.values().map { it.display }.filter { d -> apps.any { it.classified && it.category.display == d } } + custom
    val shown = apps.filter {
        (query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true)) && when (filter) {
            "All" -> true; "Unreviewed" -> !it.classified
            else -> it.customCategory == filter || (it.classified && it.category.display == filter)
        }
    }.sortedWith(compareBy({ it.classified }, { it.label.lowercase() }))

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 600.dp).fillMaxWidth(), contentPadding = PaddingValues(20.dp, 12.dp, 20.dp, 32.dp)) {
            item {
                PageTitle("Apps")
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("app_search"), singleLine = true, label = { Text("Search apps") })
                Choice(filters, filter, { it }, tag = "filter", singleRow = true) { filter = it }
                Note("Unknown apps are allowed in Normal Mode and blocked in Study and Maximum until you review them. " +
                    "${apps.count { !it.classified }} waiting.")
                TextButton(onClick = { adding = true }, contentPadding = PaddingValues(0.dp)) { Text("Add a custom category") }
                Rule()
            }
            if (shown.isEmpty()) item { Note(if (apps.isEmpty()) "Looking for installed apps…" else "No apps match.") }
            items(shown, key = { it.packageName }) { a ->
                val used = usage.today[a.packageName] ?: 0L
                val limit = normalLimit(a)
                Line(a.label, sub = "${if (a.classified) a.customCategory.ifEmpty { a.category.display } else "Unreviewed"}. ${studyText(a)}",
                    value = if (limit != null) "${used / 60_000}/${limit / 60_000} min" else "${used / 60_000} min",
                    valueColor = if (limit != null && used >= limit) LocalTones.current.danger else null,
                    tag = "app_row", onClick = { open("app/${a.packageName}") }, leading = { AppIcon(a.packageName) })
            }
        }
    }

    if (adding) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false }, title = { Text("New category") },
            text = { OutlinedTextField(name, { name = it.take(24) }, singleLine = true, label = { Text("Name") }) },
            confirmButton = { TextButton(onClick = {
                if (Categories.addCustom(p, name) == null) vm.say("Choose a new, non-empty name.")
                else { vm.change { Categories.addCustom(it, name) ?: it }; adding = false }
            }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun <T> Picker(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Line(title, value = label(selected), onClick = { expanded = true })
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(label(o)) }, onClick = { expanded = false; onSelect(o) }) }
        }
    }
}

@Composable
fun AppDetailScreen(vm: FocusViewModel, pkg: String, back: () -> Unit) {
    val apps by vm.apps.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val p by vm.prefs.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val locked by vm.locked.collectAsStateWithLifecycle()
    val extra by vm.extraTime.collectAsStateWithLifecycle()
    val orig = apps.firstOrNull { it.packageName == pkg }
    if (orig == null) { Page("App", back) { Note("This app is no longer installed.") }; return }
    var d by remember(orig) { mutableStateOf(orig) }
    val used = usage.today[pkg] ?: 0L
    val bonus = extra.firstOrNull { it.packageName == pkg && it.dayStartMs == vm.dayStarts(1).first() }?.extraMs ?: 0L

    Page(orig.label, back) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(pkg, 56.dp); Note(pkg)
        }
        if (locked) Banner("Locked", "A Maximum Study session is running.", LocalTones.current.danger)
        pending.firstOrNull { it.packageName == pkg }?.let {
            Banner("Change waiting for cooldown", "It applies automatically.", LocalTones.current.warn, "Cancel the change") { vm.cancelPending(it) }
        }
        Heading("Today")
        Line("Used", value = if (usage.hasAccess) fmtDur(used) else "Not measured")
        val limit = normalLimit(orig)
        Line("Remaining", value = if (limit == null) "No limit" else fmtDur((limit + bonus - used).coerceAtLeast(0)))
        if (limit != null) {
            SecondaryButton("Add 10 minutes for today", enabled = !locked) { vm.grantExtraTime(orig, 10) }
            if (bonus > 0) Note("${bonus / 60_000} extra minutes granted today.")
        }

        Heading("Classification")
        Picker("Category", AppCategory.values().toList(), d.category, { it.display }) { d = d.copy(category = it) }
        Picker("Custom category", listOf("") + Categories.custom(p), d.customCategory, { it.ifEmpty { "None" } }) { d = d.copy(customCategory = it) }
        Toggle("Essential", "Always available, including Maximum Mode", d.essential, !locked) { d = d.copy(essential = it) }
        Toggle("No restrictions in Study Mode", null, d.unrestrictedInStudy, !locked) { d = d.copy(unrestrictedInStudy = it) }

        Heading("Normal Mode")
        Toggle("Daily limit", if (d.essential && d.essentialIgnoresNormalLimit) "Essential apps ignore this limit" else null,
            d.normalLimitEnabled, !locked) { d = d.copy(normalLimitEnabled = it, normalDailyLimitMs = d.normalDailyLimitMs.takeIf { v -> v > 0 } ?: 30 * 60_000L) }
        if (d.normalLimitEnabled) Stepper("Minutes per day", (d.normalDailyLimitMs / 60_000).toInt(), 5..600, 5) { d = d.copy(normalDailyLimitMs = it * 60_000L) }

        Heading("Study Mode permission")
        Choice(StudyPermission.values().toList(), d.studyPermission, { listOf("Default", "Allow", "Timed", "Block")[it.ordinal] }, !locked, "study") {
            d = d.copy(studyPermission = it, studyAllowanceMs = if (it == StudyPermission.ALLOWANCE && d.studyAllowanceMs == 0L) 5 * 60_000L else d.studyAllowanceMs)
        }
        Note("Currently: ${permText(PolicyEngine.effectiveStudyPermission(d), d.studyAllowanceMs)}")
        if (PolicyEngine.effectiveStudyPermission(d) == StudyPermission.ALLOWANCE)
            Stepper("Minutes per session", (d.studyAllowanceMs / 60_000).toInt(), 1..120, 1) { d = d.copy(studyAllowanceMs = it * 60_000L) }

        Heading("Maximum Mode permission")
        Choice(listOf(StudyPermission.DEFAULT, StudyPermission.ALLOW, StudyPermission.BLOCK), d.maximumPermission,
            { if (it == StudyPermission.DEFAULT) "Default" else if (it == StudyPermission.ALLOW) "Allow" else "Block" }, !locked, "max") { d = d.copy(maximumPermission = it) }
        Note("Currently: ${permText(PolicyEngine.effectiveMaximumPermission(d), d.studyAllowanceMs)}")

        val next = d.copy(classified = true)
        if (next != orig) Note(LimitEditEngine.describe(orig, next), MaterialTheme.colorScheme.onSurface)
        PrimaryButton(if (orig.classified) "Save changes" else "Approve with these settings", enabled = !locked && next != orig, tag = "save_app") {
            vm.saveApp(orig, next)
        }
        if (next != orig) SecondaryButton("Discard changes") { d = orig }
    }
}
