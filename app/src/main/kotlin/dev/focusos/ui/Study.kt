package dev.focusos.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.core.Mode
import dev.focusos.policy.PolicyContext
import dev.focusos.policy.PolicyEngine
import dev.focusos.policy.Verdict
import dev.focusos.session.SessionEngine
import dev.focusos.session.SessionSnapshot

@Composable
fun StudyScreen(vm: FocusViewModel, open: (String) -> Unit) {
    val s by vm.session.collectAsStateWithLifecycle()
    val clock by vm.clock.collectAsStateWithLifecycle()
    val mode = SessionEngine.effectiveMode(s, clock)
    val active = s?.takeIf { mode.isStudy }
    Page(if (active != null) modeName(mode) else "Study") {
        if (active != null) Running(vm, active, open) else Setup(vm, open)
    }
}

@Composable
private fun Setup(vm: FocusViewModel, open: (String) -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val admin by vm.admin.collectAsStateWithLifecycle()
    val device by vm.device.collectAsStateWithLifecycle()
    var minutes by rememberSaveable { mutableIntStateOf(p.sessionMin) }
    var maximum by rememberSaveable { mutableStateOf(p.defaultMaximum) }
    var confirm by remember { mutableStateOf(false) }

    Heading("Length")
    Choice(listOf(25, p.sessionMin, 90, 120).distinct().sorted(), minutes, ::fmtMin, tag = "len") { minutes = it }
    Stepper("Custom length", minutes, 5..240, 5) { minutes = it }

    Heading("Level")
    Choice(listOf(false, true), maximum, { if (it) "Maximum" else "Standard" }, tag = "level") { maximum = it }
    val points = if (!maximum) listOf("Study apps and approved AI (within your allowance) stay open", "Entertainment is blocked",
        "Communication allowances apply", "You can end early after ${p.standardCancelWaitSec} seconds")
    else listOf("Everything in Standard, plus development tools and entertainment stay blocked", "Unknown apps are denied",
        "Policies and settings lock until the session ends", "Early exit needs the PIN, or a ${p.maxEmergencyWaitMin}-minute emergency release",
        "Calls and emergency features always work")
    points.forEach { Note("• $it", MaterialTheme.colorScheme.onSurface) }
    RestrictionStatus(device, if (maximum) Mode.STUDY_MAXIMUM else Mode.STUDY_STANDARD) { open("device") }
    PrimaryButton("Start ${fmtMin(minutes)} session", tag = "start_session") {
        if (maximum) confirm = true else vm.startSession(Mode.STUDY_STANDARD, minutes)
    }
    SecondaryButton("Configure Study Mode", tag = "configure_study") { open("rules/study") }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Start Maximum session?") },
        text = { Text("For ${fmtMin(minutes)} you can't change policies or settings. To leave early, use the PIN or wait ${p.maxEmergencyWaitMin} minutes." +
            if (!admin.hasPin) " No PIN is set yet." else "") },
        confirmButton = { TextButton(onClick = { confirm = false; vm.startSession(Mode.STUDY_MAXIMUM, minutes) }) { Text("Start") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Running(vm: FocusViewModel, s: SessionSnapshot, open: (String) -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val clock by vm.clock.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val device by vm.device.collectAsStateWithLifecycle()
    val consumed = SessionEngine.consumedMs(s, clock)

    Text(fmtClock(SessionEngine.remainingMs(s, clock)), style = TimerStyle, modifier = Modifier.padding(top = 8.dp).testTag("session_timer"))
    Bar(consumed.toFloat() / s.durationMs, height = 6.dp)
    Note("${fmtDur(consumed)} of ${fmtDur(s.durationMs)}")

    val breakStart = stats[s.id]?.breakStartedAtConsumedMs
    val breakLeft = breakStart?.let { p.breakMin * 60_000L - (consumed - it) }
    if (breakLeft != null && breakLeft > 0) {
        Banner("On a break: ${fmtClock(breakLeft)}", "The session timer keeps running. Restrictions stay on.", LocalTones.current.warn)
        PrimaryButton("End break") { vm.endBreak() }
    } else SecondaryButton("Take a ${p.breakMin}-minute break") { vm.startBreak() }

    Heading("Restrictions")
    RestrictionStatus(device, s.mode) { open("device") }
    val ctx = PolicyContext(s.mode, sessionUsageMs = usage.session)
    val decisions = apps.map { it to PolicyEngine.decide(it.packageName, it, ctx) }
    Line("Apps allowed by this policy", value = "${decisions.count { it.second.verdict != Verdict.BLOCK }}", onClick = { open("rules/study") })
    Line("Apps restricted by this policy", value = "${decisions.count { it.second.verdict == Verdict.BLOCK }}")
    decisions.filter { it.second.verdict == Verdict.ALLOW_TIMED }.forEach { (a, d) ->
        Line(a.label, sub = "Session allowance", value = "${fmtDur(d.remainingMs ?: 0)} left")
    }

    Heading("End early")
    val wait = vm.cancelWaitMs(s, clock)
    val max = s.mode == Mode.STUDY_MAXIMUM
    when {
        wait == null -> SecondaryButton(if (max) "Start ${p.maxEmergencyWaitMin}-minute emergency release" else "End session", tag = "end_session") { vm.requestCancel() }
        wait > 0 -> {
            Note("Ending in ${fmtClock(wait)}. You can still change your mind.")
            SecondaryButton("Keep studying") { vm.withdrawCancel() }
        }
        else -> SecondaryButton("End session now", tag = "end_now") { vm.endSession() }
    }
    if (max) SecondaryButton("End now with administrator PIN") { vm.endWithPin() }
    Note("Ending early never locks the phone or affects calls.")
}
