package dev.focusos.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.core.Mode
import dev.focusos.policy.PolicyContext
import dev.focusos.policy.PolicyEngine
import dev.focusos.policy.Verdict
import dev.focusos.session.SessionEngine
import dev.focusos.session.SessionStatus
import java.text.DateFormat
import java.util.Date

@Composable
fun StudyScreen(vm: FocusViewModel) {
    val session by vm.session.collectAsStateWithLifecycle()
    val clock by vm.clock.collectAsStateWithLifecycle()
    val s = session
    val active = s != null && s.status == SessionStatus.ACTIVE && SessionEngine.remainingMs(s, clock) > 0
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Study Mode", style = MaterialTheme.typography.headlineMedium)
        if (active && s != null) ActiveSession(vm) else {
            if (s != null) LastSession(vm)
            SetupSession(vm)
        }
    }
}

@Composable
private fun LastSession(vm: FocusViewModel) {
    val s = vm.session.collectAsStateWithLifecycle().value ?: return
    val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    val title = when (s.status) { SessionStatus.COMPLETED -> "Session complete ✓"; SessionStatus.CANCELLED -> "Session ended early"; else -> "Session finished" }
    SectionCard(title) {
        Text("${s.durationMs / 60_000} min ${if (s.mode == Mode.STUDY_MAXIMUM) "Maximum" else "Standard"} session, started ${fmt.format(Date(s.startWallMs))}.")
        Text("Focused for ${fmtMin(s.consumedMs)}. You're back in Normal Mode.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SetupSession(vm: FocusViewModel) {
    var minutes by remember { mutableIntStateOf(60) }
    var mode by remember { mutableStateOf(Mode.STUDY_STANDARD) }
    var message by remember { mutableStateOf("") }
    var confirmMax by remember { mutableStateOf(false) }
    val cfg by vm.cfg.collectAsStateWithLifecycle()

    SectionCard("Duration") {
        listOf(30, 45, 60, 90, 120, 180).chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { m -> FilterChip(selected = minutes == m, onClick = { minutes = m }, label = { Text(if (m >= 60) "${m / 60}h${if (m % 60 > 0) " ${m % 60}m" else ""}" else "${m}m") }) }
            }
        }
        MinutesField("Custom minutes", minutes, modifier = Modifier.fillMaxWidth()) { minutes = it }
    }
    SectionCard("Enforcement level") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == Mode.STUDY_STANDARD, onClick = { mode = Mode.STUDY_STANDARD }, label = { Text("Standard") })
            FilterChip(selected = mode == Mode.STUDY_MAXIMUM, onClick = { mode = Mode.STUDY_MAXIMUM }, label = { Text("Maximum") })
        }
        Text(
            if (mode == Mode.STUDY_STANDARD) "Applies your Study permissions. You can end the session after a ${cfg.standardCancelWaitSec}-second wait."
            else "Same restrictions, plus: policies and settings are locked, the Settings app is blocked, and ending early needs a ${cfg.maxEmergencyWaitMin}-minute wait or the recovery PIN. Emergency calls always work. This is software enforcement: it can't stop Safe Mode or uninstalling.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Button(modifier = Modifier.fillMaxWidth().height(56.dp), onClick = {
        if (mode == Mode.STUDY_MAXIMUM) confirmMax = true else vm.startSession(mode, minutes) { message = it }
    }) { Text("Start ${minutes} min session", fontSize = 18.sp) }
    if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)

    if (confirmMax) AlertDialog(
        onDismissRequest = { confirmMax = false },
        title = { Text("Start Maximum session?") },
        text = { Text("For $minutes minutes you won't be able to edit app policies or settings. To leave early you must wait ${cfg.maxEmergencyWaitMin} minutes or use the recovery PIN${if (cfg.pinHash.isEmpty()) " (none is set yet!)" else ""}.") },
        confirmButton = { Button(onClick = { confirmMax = false; vm.startSession(mode, minutes) { message = it } }) { Text("Start") } },
        dismissButton = { TextButton(onClick = { confirmMax = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ActiveSession(vm: FocusViewModel) {
    val s = vm.session.collectAsStateWithLifecycle().value ?: return
    val clock by vm.clock.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val cfg by vm.cfg.collectAsStateWithLifecycle()
    val rem = SessionEngine.remainingMs(s, clock)
    val fmt = DateFormat.getTimeInstance(DateFormat.SHORT)
    val decisions = remember(apps, s.mode, usage.session) {
        val ctx = PolicyContext(s.mode, sessionUsageMs = usage.session)
        apps.associateWith { PolicyEngine.decide(it.packageName, it, ctx) }
    }
    val allowed = decisions.filter { it.value.verdict == Verdict.ALLOW }.keys
    val timed = decisions.filter { it.value.verdict == Verdict.ALLOW_TIMED }
    val blocked = decisions.count { it.value.verdict == Verdict.BLOCK }

    Card(shape = RoundedCornerShape(32.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (s.mode == Mode.STUDY_MAXIMUM) "MAXIMUM" else "STANDARD", style = MaterialTheme.typography.labelLarge)
            Text(fmtHms(rem), fontSize = 72.sp, style = MaterialTheme.typography.displayLarge)
            LinearProgressIndicator(progress = { SessionEngine.consumedMs(s, clock).toFloat() / s.durationMs }, Modifier.fillMaxWidth())
            Text("${s.durationMs / 60_000} min session · started ${fmt.format(Date(s.startWallMs))}")
        }
    }
    SectionCard("Restrictions") {
        Text("$blocked apps blocked · ${usage.attempts} blocked attempts today")
        if (timed.isNotEmpty()) {
            Text("Communication / timed allowances", style = MaterialTheme.typography.labelLarge)
            timed.forEach { (p, d) -> UsageBar(p.label, p.packageName, p.studyAllowanceMs - (d.remainingMs ?: 0), p.studyAllowanceMs) }
        }
        Text("Allowed: " + allowed.map { it.label }.sorted().joinToString(", ").ifEmpty { "none" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("WhatsApp is unrestricted. Unknown apps are blocked.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    CancelSection(vm, s.mode == Mode.STUDY_MAXIMUM, vm.cancelWaitMs(s, clock), cfg.pinHash.isNotEmpty())
}

@Composable
private fun CancelSection(vm: FocusViewModel, maximum: Boolean, wait: Long?, hasPin: Boolean) {
    var pin by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    SectionCard("End session early") {
        when {
            wait == null -> OutlinedButton(onClick = { vm.requestCancel() }) { Text("End session…") }
            wait > 0 -> {
                Text("Ending in ${fmtHms(wait)}. Stay focused — you can change your mind.")
                TextButton(onClick = { vm.withdrawCancel() }) { Text("Keep studying") }
            }
            else -> Button(onClick = { vm.cancelSession("") { msg = it } }) { Text("End session now") }
        }
        if (maximum) {
            OutlinedTextField(value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(12) }, label = { Text("Recovery PIN (parent / trusted person)") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth())
            OutlinedButton(enabled = pin.length >= 4, onClick = { vm.cancelSession(pin) { msg = it }; pin = "" }) { Text("End with recovery PIN") }
            if (!hasPin) Text("No recovery PIN is set (Settings → Recovery).", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (msg.isNotEmpty()) Text(msg)
    }
}
