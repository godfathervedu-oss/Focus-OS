package dev.focusos.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.config.*
import dev.focusos.core.AppCategory
import java.text.SimpleDateFormat
import java.time.LocalTime
import java.util.Date
import java.util.Locale

@Composable
fun AiScreen(vm: FocusViewModel, back: () -> Unit, open: (String) -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    var from by remember { mutableIntStateOf(17 * 60) }
    var to by remember { mutableIntStateOf(20 * 60) }
    val now = LocalTime.now().let { it.hour * 60 + it.minute }
    val used = apps.filter { it.category == AppCategory.AI_EDUCATIONAL }.sumOf { usage.today[it.packageName] ?: 0L }
    val status = AiRules.status(p, now, used)

    Page("AI control", back) {
        Text(if (usage.hasAccess) "${fmtDur(status.remainingMs)} left today" else "Usage not measured", style = MaterialTheme.typography.headlineSmall)
        Note(when (status.gate) {
            AiGate.OPEN -> "Inside permitted hours."
            AiGate.OUTSIDE_HOURS -> "Outside permitted hours. Approved AI apps are closed during study."
            AiGate.ALLOWANCE_USED -> "Today's allowance is used. Approved AI apps are closed during study."
        })
        Note("Controls work per app. FOCUS OS does not read conversations, so it cannot tell whether a chat is about study.")

        Heading("Daily allowance")
        Stepper("Time across approved services", p.aiDailyMin, 0..240, 5, "Counts today's use; applies in Study Mode") { v -> vm.change { it.copy(aiDailyMin = v) } }

        Heading("Permitted hours")
        p.aiWindows.forEach { w ->
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f)) { Line("${Hhmm.format(w.from)} to ${Hhmm.format(w.to)}") }
                TextButton(onClick = { vm.change { it.copy(aiWindows = it.aiWindows - w) } }) { Text("Remove") }
            }
        }
        if (p.aiWindows.isEmpty()) Note("No hours set: AI is closed all day during study.", LocalTones.current.warn)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeField("From", from, Modifier.weight(1f)) { from = it }
            TimeField("To", to, Modifier.weight(1f)) { to = it }
        }
        SecondaryButton("Add these hours", enabled = from != to) { vm.change { it.copy(aiWindows = (it.aiWindows + TimeWindow(from, to)).distinct()) } }

        Heading("Approved services")
        AiCatalog.SERVICES.forEach { s ->
            val installed = apps.any { it.packageName == s.packageName }
            Toggle(s.name, s.note.ifEmpty { if (installed) "Installed" else "Not installed" }, s.id in p.approvedAi) { vm.setAiApproved(s.id, it) }
        }
        Heading("Blocked by default")
        Note("Blocked in Study Mode: " + AiCatalog.SERVICES.filter { it.id !in p.approvedAi }.joinToString { it.name }.ifEmpty { "none of the listed services" } +
            ". Other AI apps, coding assistants and AI development environments are blocked while unreviewed or in a blocked category. " +
            "Websites are blocked in supported browsers on a best-effort basis.")
        Line("Review individual apps", onClick = { open("apps") })

        Heading("Session length and cooldown")
        Stepper("AI session length", p.aiSessionMin, 1..60, 1) { v -> vm.change { it.copy(aiSessionMin = v) } }
        Stepper("Cooldown between sessions", p.aiCooldownMin, 0..60, 5) { v -> vm.change { it.copy(aiCooldownMin = v) } }
        NotYet("Only the daily allowance and permitted hours are applied. Session length and cooldown are stored for the restriction engine.")

        Heading("Usage history")
        val days = vm.dayStarts(7)
        val perDay = days.mapIndexed { i, start ->
            start to sessions.filter { it.startWallMs >= start && it.startWallMs < (days.getOrNull(i + 1) ?: Long.MAX_VALUE) }.sumOf { stats[it.id]?.aiMs ?: 0L }
        }
        Line("Today, all AI apps", value = if (usage.hasAccess) fmtDur(apps.filter { it.category == AppCategory.AI_EDUCATIONAL || it.category == AppCategory.AI_RESTRICTED }.sumOf { usage.today[it.packageName] ?: 0L }) else "Not measured")
        Note("AI time during study sessions:")
        perDay.reversed().forEach { (d, ms) -> Line(SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(d)), value = fmtDur(ms)) }

        Heading("Study AI Gateway")
        Line("Gateway", "A future study-only assistant", value = "Not built", tag = "row_gateway", onClick = { open("ai/gateway") })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GatewayScreen(vm: FocusViewModel, back: () -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    Page("Study AI Gateway", back) {
        Banner("Not built yet", "Nothing here sends or filters any request. The app has no internet permission.", LocalTones.current.warn)
        OutlinedTextField("", {}, Modifier.fillMaxWidth(), enabled = false, label = { Text("Ask a study question (unavailable)") })
        Heading("Planned to help with")
        listOf("Academic questions", "Mathematics problem solving", "Physics and chemistry explanations", "PDF analysis and chapter summaries",
            "Syllabus research", "Educational video recommendations", "Revision and practice questions").forEach { Line(it) }
        Heading("Designed to decline")
        Note("Unrelated coding, game development, app development and entertainment requests.", MaterialTheme.colorScheme.onSurface)
        Heading("Your subjects")
        Note("Saved now, for the gateway to use later.")
        listOf("Mathematics", "Physics", "Chemistry", "Biology", "English").forEach { subject ->
            Toggle(subject, null, subject in p.gatewaySubjects) { on -> vm.change { it.copy(gatewaySubjects = if (on) it.gatewaySubjects + subject else it.gatewaySubjects - subject) } }
        }
    }
}
