package dev.focusos.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.config.Accountability
import dev.focusos.core.Mode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun date(ms: Long, pattern: String) = SimpleDateFormat(pattern, Locale.getDefault()).format(Date(ms))

@Composable
fun StatsScreen(vm: FocusViewModel) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val clock by vm.clock.collectAsStateWithLifecycle()
    val week by vm.week.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf("Today") }
    LaunchedEffect(usage.hasAccess) { vm.loadWeek() }
    val byPkg = apps.associateBy { it.packageName }
    val records = vm.records(sessions, stats, clock, p)

    Page("Statistics") {
        Choice(listOf("Today", "Week", "History"), view, { it }, tag = "stats") { view = it }
        today.missedYesterday?.let { m ->
            Banner("Yesterday's target was missed", "${fmtDur(m.selfMs)} of ${fmtMin(p.selfMinMin)} self-study. Nothing is locked or restricted because of this.",
                LocalTones.current.warn, "Parent reviewed this") { vm.markReviewed(m.dayStartMs) }
        }
        when (view) {
            "Today" -> {
                val t = today.totals
                Heading("Self-study: ${fmtDur(t.selfMs)}")
                DayRuler(t.selfMs, t.aiMs, p.selfMinMin, p.selfStretchMin)
                Note("Self-study is session time minus breaks, AI apps and communication apps. It is an estimate: the phone cannot see your books.")
                Line("Total Study Mode time", value = fmtDur(t.studyMs))
                Line("Self-study (estimated)", value = fmtDur(t.selfMs))
                Line("AI-assisted", value = if (t.measured) fmtDur(t.aiMs) else "Not measured")
                Line("Breaks", value = fmtDur(t.breakMs))
                val phone = usage.today.values.sum()
                Line("Phone use outside study", value = if (usage.hasAccess) fmtDur((phone - t.studyMs).coerceAtLeast(0)) else "Not measured")

                Heading("Apps today")
                if (!usage.hasAccess) Note("Grant Usage access in Device control to see app usage.", LocalTones.current.warn)
                else if (usage.today.isEmpty()) Note("No app use recorded yet.")
                val max = (usage.today.values.maxOrNull() ?: 1L).coerceAtLeast(1)
                usage.today.entries.sortedByDescending { it.value }.take(15).forEach { (pkg, ms) ->
                    Line(byPkg[pkg]?.label ?: pkg, value = fmtDur(ms))
                    Bar(ms.toFloat() / max, height = androidx.compose.ui.unit.Dp(2f))
                }
            }
            "Week" -> {
                val days = Accountability.days(records, vm.dayStarts(7))
                val total = days.sumOf { it.selfMs }
                Heading("Seven days: ${fmtDur(total)} self-study")
                Bar(total / (p.selfMinMin * 7 * 60_000f))
                Note("Against ${fmtMin(p.selfMinMin * 7)} (the daily minimum, seven times).")
                days.reversed().forEach { d ->
                    val phone = week.firstOrNull { it.first == d.dayStartMs }?.second
                    Line(date(d.dayStartMs, "EEEE d MMM"), sub = "Study ${fmtDur(d.studyMs)}" + (phone?.let { ". Phone ${fmtDur(it)}" } ?: ""), value = fmtDur(d.selfMs))
                    Bar(d.selfMs / (p.selfMinMin * 60_000f), if (d.selfMs >= p.selfMinMin * 60_000L) LocalTones.current.ok else MaterialTheme.colorScheme.onSurface, androidx.compose.ui.unit.Dp(2f))
                }
                Note("Android keeps detailed phone-use events for only a few days, so older phone totals may read low.")
            }
            else -> {
                if (sessions.isEmpty()) Note("No sessions yet. Start one from Home.")
                sessions.take(60).forEachIndexed { i, s ->
                    val r = records[i]
                    Line("${date(s.startWallMs, "EEE d MMM, HH:mm")}, ${if (s.mode == Mode.STUDY_MAXIMUM) "Maximum" else "Standard"}",
                        sub = "${s.status.name.lowercase().replaceFirstChar { it.uppercase() }}. Self ${fmtDur(r.selfMs)}, AI ${fmtDur(r.aiMs)}, break ${fmtDur(r.breakMs)}",
                        value = fmtDur(r.studyMs))
                }
            }
        }
    }
}
