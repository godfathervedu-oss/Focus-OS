package dev.focusos.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.config.*
import dev.focusos.core.AppCategory
import dev.focusos.core.AppPolicy
import dev.focusos.core.Mode
import dev.focusos.data.DeviceStatus
import dev.focusos.session.SessionEngine
import dev.focusos.session.SessionStatus
import java.time.LocalTime

fun modeName(m: Mode) = when (m) { Mode.NORMAL -> "Normal Mode"; Mode.STUDY_STANDARD -> "Study Mode"; Mode.STUDY_MAXIMUM -> "Maximum Study Mode" }

/** The only place restriction status is worded, so no screen can overstate it. */
@Composable
fun RestrictionStatus(d: DeviceStatus, mode: Mode, onFix: () -> Unit) {
    val tones = LocalTones.current
    when (EnforcementStatus.of(d.accessibility, d.accessibilityConnected, d.usage)) {
        Enforcement.PERMISSION_MISSING -> {
            val missing = listOfNotNull("Accessibility".takeIf { !d.accessibility }, "Usage access".takeIf { !d.usage })
            Banner("Restrictions are not enforced", "Permission missing: ${missing.joinToString(" and ")}. " +
                if (mode.isStudy) "The timer runs, but no app will be blocked." else "Limits are saved but no app will be blocked.",
                tones.danger, "Set up permissions", onFix)
        }
        Enforcement.SERVICE_NOT_RUNNING -> Banner("App blocking unavailable",
            "Permission is granted but Android has not started the blocking service. Switch Accessibility off and on again.", tones.warn, "Open device control", onFix)
        Enforcement.BEST_EFFORT_ON -> {
            Status(if (mode.isStudy) "Study restrictions on" else "Normal limits on", tones.ok)
            Note("Best-effort app blocking. A blocked app can flash briefly, and safe mode or uninstalling bypasses it.")
        }
    }
}

fun aiRemaining(p: Prefs, apps: List<AppPolicy>, today: Map<String, Long>): Long {
    val used = apps.filter { it.category == AppCategory.AI_EDUCATIONAL }.sumOf { today[it.packageName] ?: 0L }
    return (p.aiDailyMin * 60_000L - used).coerceAtLeast(0)
}

@Composable
fun HomeScreen(vm: FocusViewModel, tab: (String) -> Unit, open: (String) -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val s by vm.session.collectAsStateWithLifecycle()
    val clock by vm.clock.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val device by vm.device.collectAsStateWithLifecycle()
    val tones = LocalTones.current
    val mode = SessionEngine.effectiveMode(s, clock)
    val hour = LocalTime.now().hour
    val greeting = if (hour < 12) "Good morning" else if (hour < 17) "Good afternoon" else "Good evening"

    Page(if (p.name.isBlank()) greeting else "$greeting, ${p.name}") {
        Status(modeName(mode), if (mode.isStudy) tones.ok else tones.muted)
        val active = s?.takeIf { mode.isStudy }
        if (active != null) {
            Text(fmtClock(SessionEngine.remainingMs(active, clock)), style = TimerStyle, modifier = Modifier.padding(top = 8.dp).testTag("timer"))
            Bar(SessionEngine.consumedMs(active, clock).toFloat() / active.durationMs)
            val onBreak = stats[active.id]?.breakStartedAtConsumedMs != null
            Note(if (onBreak) "On a break. Break time is not counted as self-study." else "Remaining in this session.")
            PrimaryButton("Open session") { tab("study") }
            SecondaryButton(if (mode == Mode.STUDY_MAXIMUM) "Request early exit" else "Return to Normal Mode") {
                if (mode != Mode.STUDY_MAXIMUM) vm.requestCancel(); tab("study")
            }
        } else {
            Text(fmtClock(p.sessionMin * 60_000L), style = TimerStyle, color = tones.muted, modifier = Modifier.padding(top = 8.dp).testTag("timer"))
            val start = if (p.defaultMaximum) Mode.STUDY_MAXIMUM else Mode.STUDY_STANDARD
            PrimaryButton("Start ${p.sessionMin}-minute session", tag = "quick_start") {
                if (start == Mode.STUDY_MAXIMUM) tab("study") else vm.startSession(start, p.sessionMin)
            }
            SecondaryButton("Choose length and level") { tab("study") }
        }

        val last = s
        if (last != null && last.status != SessionStatus.ACTIVE && last.startWallMs >= vm.dayStarts(1).first()) {
            if (last.status == SessionStatus.COMPLETED) Banner("Session completed",
                "${fmtDur(last.consumedMs)} done." + if (p.offerBreakOnCompletion) " Take a ${p.breakMin}-minute break before the next one." else "", tones.ok)
            else Banner("Session ended early", "${fmtDur(last.consumedMs)} of ${fmtDur(last.durationMs)}. That time still counts.", tones.warn)
        }
        today.missedYesterday?.let {
            Banner("Yesterday's target was missed", "${fmtDur(it.selfMs)} of ${fmtMin(p.selfMinMin)} self-study. Nothing is locked. Review it with a parent when you can.",
                tones.warn, "Open statistics") { tab("stats") }
        }
        when (today.state) {
            TargetState.MINIMUM_MET -> Banner("Daily target achieved", "You've met your ${fmtMin(p.selfMinMin)} minimum.", tones.ok)
            TargetState.STRETCH_MET -> Banner("Stretch target achieved", "${fmtDur(today.totals.selfMs)} of self-study. That's a full day.", tones.ok)
            else -> {}
        }

        Heading("Self-study today: ${fmtDur(today.totals.selfMs)}")
        DayRuler(today.totals.selfMs, today.totals.aiMs, p.selfMinMin, p.selfStretchMin)
        if (!today.totals.measured && today.totals.studyMs >= 60_000) Note("Some sessions ran without Usage access, so AI time could not be subtracted.", tones.warn)

        Heading("Total study today")
        Text("${fmtDur(today.totals.studyMs)} of ${fmtMin(p.dailyTargetMin)}", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Bar(today.totals.studyMs / (p.dailyTargetMin * 60_000f))

        Heading("Left today")
        Line("AI allowance", value = if (usage.hasAccess) fmtDur(aiRemaining(p, apps, usage.today)) else "Not measured", onClick = { open("ai") })
        val comm = apps.filter { it.category == AppCategory.COMMUNICATION && it.studyPermission == dev.focusos.core.StudyPermission.ALLOWANCE }
        Line("Communication, per session", sub = comm.joinToString { it.label }.ifEmpty { "No timed apps" },
            value = if (comm.isEmpty()) "No limit set" else fmtDur(comm.sumOf { (it.studyAllowanceMs - if (mode.isStudy) usage.session[it.packageName] ?: 0 else 0).coerceAtLeast(0) }),
            onClick = { open("communication") })
        val now = LocalTime.now().let { it.hour * 60 + it.minute }
        Line("Next planned session", sub = "Does not start by itself", value = (if (now < p.studyStartMin) "Today " else "Tomorrow ") + Hhmm.format(p.studyStartMin),
            onClick = { open("settings/schedule") })

        Heading("Restrictions")
        RestrictionStatus(device, mode) { open("device") }

        Heading("Today's summary")
        Line("Sessions", value = "${today.totals.sessions}")
        Line("AI-assisted", value = fmtDur(today.totals.aiMs))
        Line("Breaks", value = fmtDur(today.totals.breakMs))
        Line("Phone use", value = if (usage.hasAccess) fmtDur(usage.today.values.sum()) else "Not measured")
        Line("Blocked attempts", value = "${usage.attempts}")
    }
}
