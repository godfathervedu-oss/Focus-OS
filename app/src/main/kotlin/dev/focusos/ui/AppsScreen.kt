package dev.focusos.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.core.AppCategory
import dev.focusos.core.AppPolicy
import dev.focusos.core.StudyPermission
import dev.focusos.policy.LimitEditEngine
import dev.focusos.policy.PolicyEngine

@Composable
fun AppsScreen(vm: FocusViewModel) {
    val apps by vm.apps.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val locked by vm.locked.collectAsStateWithLifecycle()
    val cfg by vm.cfg.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var onlyPending by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<AppPolicy?>(null) }
    val unreviewed = apps.count { !it.classified }
    val shown = apps.filter {
        (query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true)) && (!onlyPending || !it.classified)
    }.sortedWith(compareBy({ it.classified }, { it.label.lowercase() }))

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Applications", style = MaterialTheme.typography.headlineMedium)
            Text("${apps.size} discovered · $unreviewed unreviewed (blocked in Study Mode). Tap any app to edit every limit.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
            if (locked) LockedBanner()
            OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Search apps") }, modifier = Modifier.fillMaxWidth())
            FilterChip(selected = onlyPending, onClick = { onlyPending = !onlyPending }, label = { Text("Unreviewed only ($unreviewed)") })
        }
        items(shown, key = { it.packageName }) { app ->
            AppRow(app, usage.today[app.packageName] ?: 0L, pending.any { it.packageName == app.packageName }) { editing = app }
        }
    }

    editing?.let { orig ->
        AppEditorDialog(orig, cfg.looseningCooldownMin, locked, onDismiss = { editing = null }) { new ->
            vm.saveEdit(orig, new) { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
            editing = null
        }
    }
}

@Composable
private fun AppRow(app: AppPolicy, usedMs: Long, hasPending: Boolean, onClick: () -> Unit) {
    val studyPerm = PolicyEngine.effectiveStudyPermission(app)
    val studyText = when {
        !app.classified -> "Study: blocked until reviewed"
        app.unrestrictedInStudy -> "Study: unrestricted"
        app.essential -> "Study: essential (always allowed)"
        studyPerm == StudyPermission.ALLOW -> "Study: allowed"
        studyPerm == StudyPermission.ALLOWANCE -> "Study: ${app.studyAllowanceMs / 60_000} min per session"
        else -> "Study: blocked"
    }
    val limitText = if (LimitEditEngine.normalLimitMs(app) == Long.MAX_VALUE) "No daily limit" else "Daily limit ${app.normalDailyLimitMs / 60_000} min"
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon(app.packageName)
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(app.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${if (app.classified) app.category.display else "Unreviewed"} · $limitText · ${usedMs / 60_000} min today", style = MaterialTheme.typography.bodySmall)
                Text(studyText + if (hasPending) " · change scheduled" else "", style = MaterialTheme.typography.bodySmall,
                    color = if (!app.classified) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun AppEditorDialog(orig: AppPolicy, cooldownMin: Int, locked: Boolean, onDismiss: () -> Unit, onConfirm: (AppPolicy) -> Unit) {
    var d by remember { mutableStateOf(orig) }
    var confirming by remember { mutableStateOf(false) }
    val result = d.copy(classified = true)
    val effective = PolicyEngine.effectiveStudyPermission(d)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { AppIcon(orig.packageName, 32.dp); Text(orig.label, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (locked) LockedBanner()
                if (confirming) {
                    Text("Confirm this change", style = MaterialTheme.typography.titleSmall)
                    Text(LimitEditEngine.describe(orig, result))
                    if (cooldownMin > 0 && LimitEditEngine.isLoosening(orig, result))
                        Text("This gives you more access, so it will only take effect after a $cooldownMin-minute cooldown.", color = MaterialTheme.colorScheme.primary)
                    Text("Every change is recorded in Settings → Change log.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(orig.packageName, style = MaterialTheme.typography.bodySmall)
                    CategoryDropdown(d.category) { d = d.copy(category = it) }
                    SwitchRow("Essential app", d.essential, !locked, "Always available, even in Study Mode and when limits are used up.") { d = d.copy(essential = it) }
                    SwitchRow("Unrestricted in Study Mode", d.unrestrictedInStudy, !locked, "Like WhatsApp: no session limit at all.") { d = d.copy(unrestrictedInStudy = it) }
                    HorizontalDivider()
                    Text("Normal Mode", style = MaterialTheme.typography.titleSmall)
                    SwitchRow("Daily time limit", d.normalLimitEnabled, !locked) { d = d.copy(normalLimitEnabled = it) }
                    if (d.normalLimitEnabled) MinutesField("Minutes per day", (d.normalDailyLimitMs / 60_000).toInt(), !locked, Modifier.fillMaxWidth()) { d = d.copy(normalDailyLimitMs = it * 60_000L) }
                    HorizontalDivider()
                    Text("Study Mode", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StudyPermission.values().forEach { p ->
                            FilterChip(selected = d.studyPermission == p, enabled = !locked, onClick = { d = d.copy(studyPermission = p) },
                                label = { Text(when (p) { StudyPermission.DEFAULT -> "Default"; StudyPermission.ALLOW -> "Allow"; StudyPermission.ALLOWANCE -> "Timed"; StudyPermission.BLOCK -> "Block" }) })
                        }
                    }
                    if (d.studyPermission == StudyPermission.DEFAULT)
                        Text("Default follows the category: currently ${effective.name.lowercase()}.", style = MaterialTheme.typography.bodySmall)
                    if (effective == StudyPermission.ALLOWANCE)
                        MinutesField("Minutes per study session", (d.studyAllowanceMs / 60_000).toInt(), !locked, Modifier.fillMaxWidth()) { d = d.copy(studyAllowanceMs = it * 60_000L) }
                    if (!orig.classified) OutlinedButton(enabled = !locked, onClick = { d = d.copy(category = AppCategory.OTHER, studyPermission = StudyPermission.BLOCK, essential = false, unrestrictedInStudy = false); confirming = true }) { Text("Reject (block in Study Mode)") }
                }
            }
        },
        confirmButton = {
            if (!confirming) Button(enabled = !locked, onClick = { confirming = true }) { Text(if (orig.classified) "Review" else "Approve…") }
            else Button(onClick = { onConfirm(result) }) { Text("Confirm") }
        },
        dismissButton = { TextButton(onClick = { if (confirming) confirming = false else onDismiss() }) { Text(if (confirming) "Back" else "Cancel") } },
    )
}

@Composable
private fun CategoryDropdown(selected: AppCategory, onSelect: (AppCategory) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text("Category: ${selected.display}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            AppCategory.values().forEach { c -> DropdownMenuItem(text = { Text(c.display) }, onClick = { open = false; onSelect(c) }) }
        }
    }
}
