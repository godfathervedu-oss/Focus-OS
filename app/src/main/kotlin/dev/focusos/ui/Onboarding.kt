package dev.focusos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.config.*
import dev.focusos.core.AppCategory
import dev.focusos.core.AppPolicy
import dev.focusos.core.StudyPermission
import dev.focusos.policy.PolicyEngine

private val titles = listOf("Welcome to FOCUS OS", "Your daily targets", "Sessions and schedule", "AI during study",
    "Your apps", "Staying in touch", "YouTube for study", "Limits and restrictions", "Parent protection", "Permissions checklist")

@Composable
fun Onboarding(vm: FocusViewModel) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val p by vm.prefs.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    BackHandler(step > 0) { step-- }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Bar((step + 1f) / titles.size)
            Note("Step ${step + 1} of ${titles.size}")
        }
        key(step) {
            LazyColumn(Modifier.weight(1f).widthIn(max = 600.dp).fillMaxWidth(), state = rememberLazyListState(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                item { Text(titles[step], style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(bottom = 16.dp).testTag("title")) }
                if (step == 4) {
                    item { Note("Choose what stays open during study. Essential apps also ignore daily limits. New apps stay blocked in study until you approve them.") }
                    items(apps.sortedWith(compareBy({ it.classified }, { it.label.lowercase() })), key = { it.packageName }) { AppChoice(vm, it) }
                    if (apps.isEmpty()) item { Note("Looking for installed apps…") }
                } else item {
                    Column { StepContent(step, vm, p, apps) }
                }
            }
        }
        Row(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step > 0) OutlinedButton({ step-- }, Modifier.heightIn(min = 52.dp), shape = MaterialTheme.shapes.medium) { Text("Back") }
            Button({ if (step < titles.lastIndex) step++ else vm.finishOnboarding() },
                Modifier.weight(1f).heightIn(min = 52.dp).testTag("next"), shape = MaterialTheme.shapes.medium) {
                Text(if (step == titles.lastIndex) "Finish setup" else "Continue")
            }
        }
    }
}

@Composable
private fun AppChoice(vm: FocusViewModel, a: AppPolicy) {
    val selected = when {
        a.essential || a.unrestrictedInStudy -> 0
        !a.classified -> -1
        PolicyEngine.effectiveStudyPermission(a) == StudyPermission.BLOCK -> 2
        else -> 1
    }
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppIcon(a.packageName, 32.dp)
        Text(a.label, style = MaterialTheme.typography.bodyLarge)
    }
    Choice(listOf(0, 1, 2), selected, { listOf("Essential", "Allowed", "Blocked")[it] }, tag = "ob_${a.packageName}") { c ->
        val base = a.copy(classified = true, essential = c == 0, unrestrictedInStudy = false)
        vm.saveApp(a, when (c) {
            0 -> base
            1 -> base.copy(studyPermission = StudyPermission.ALLOW)
            else -> base.copy(studyPermission = StudyPermission.BLOCK)
        }, quiet = true)
    }
    Rule()
}

@Composable
private fun ColumnScope.StepContent(step: Int, vm: FocusViewModel, p: Prefs, apps: List<AppPolicy>) {
    when (step) {
        0 -> {
            Text("A study timer and phone rules that you set up once. Everything stays on this phone.", style = MaterialTheme.typography.bodyLarge)
            var name by rememberSaveable { mutableStateOf(p.name) }
            OutlinedTextField(name, { name = it.take(40); vm.change { s -> s.copy(name = name) } },
                Modifier.fillMaxWidth().padding(top = 16.dp).testTag("name"), singleLine = true, label = { Text("What should we call you?") })
        }
        1 -> {
            Stepper("Daily study target", p.dailyTargetMin, 240..360, 15) { v -> vm.change { it.copy(dailyTargetMin = v) } }
            Stepper("Self-study minimum", p.selfMinMin, 240..360, 15, "Without AI help") { v -> vm.change { it.copy(selfMinMin = v) } }
            Stepper("Self-study maximum (stretch)", p.selfStretchMin, p.selfMinMin..360, 15) { v -> vm.change { it.copy(selfStretchMin = v) } }
        }
        2 -> {
            Stepper("Session length", p.sessionMin, 5..240, 5) { v -> vm.change { it.copy(sessionMin = v) } }
            Stepper("Break length", p.breakMin, 1..60, 1) { v -> vm.change { it.copy(breakMin = v) } }
            TimeField("Usual start", p.studyStartMin, Modifier.fillMaxWidth()) { v -> vm.change { it.copy(studyStartMin = v) } }
            TimeField("Usual finish", p.studyEndMin, Modifier.fillMaxWidth()) { v -> vm.change { it.copy(studyEndMin = v) } }
        }
        3 -> {
            Stepper("Daily AI allowance", p.aiDailyMin, 0..240, 5) { v -> vm.change { it.copy(aiDailyMin = v) } }
            val w = p.aiWindows.firstOrNull() ?: TimeWindow(360, 1320)
            TimeField("AI allowed from", w.from, Modifier.fillMaxWidth()) { v -> vm.change { it.copy(aiWindows = listOf(TimeWindow(v, w.to)) + it.aiWindows.drop(1)) } }
            TimeField("AI allowed until", w.to, Modifier.fillMaxWidth()) { v -> vm.change { it.copy(aiWindows = listOf(TimeWindow(w.from, v)) + it.aiWindows.drop(1)) } }
            Heading("Approved study services")
            AiCatalog.SERVICES.forEach { s -> Toggle(s.name, s.note.ifEmpty { null }, s.id in p.approvedAi) { vm.setAiApproved(s.id, it) } }
        }
        5 -> {
            val wa = apps.firstOrNull { it.packageName == "com.whatsapp" }
            val dc = apps.firstOrNull { it.packageName == "com.discord" }
            if (wa == null) Note("WhatsApp is not installed.")
            else Toggle("WhatsApp always available in study", "For family contact and study material", wa.essential || wa.unrestrictedInStudy) { on ->
                vm.saveApp(wa, wa.copy(classified = true, essential = on, unrestrictedInStudy = on,
                    studyPermission = if (on) StudyPermission.DEFAULT else StudyPermission.ALLOWANCE,
                    studyAllowanceMs = wa.studyAllowanceMs.takeIf { it > 0 } ?: 600_000L), quiet = true)
            }
            if (dc == null) Note("Discord is not installed. Its default allowance is 5 minutes per session.")
            else Stepper("Discord per session", (dc.studyAllowanceMs / 60_000).toInt(), 1..p.discordMaxMin, 1) {
                vm.saveApp(dc, dc.copy(classified = true, studyPermission = StudyPermission.ALLOWANCE, studyAllowanceMs = it * 60_000L), quiet = true)
            }
            Stepper("Call-length warning", p.callWarnMin, 1..180, 1, "Saved for later: calls are not timed yet") { v -> vm.change { it.copy(callWarnMin = v) } }
            Note("Phone calls and emergency features are never blocked.")
        }
        6 -> {
            Toggle("Block Shorts during study", "Best effort in the official app", p.ytBlockShorts) { v -> vm.change { it.copy(ytBlockShorts = v) } }
            Toggle("Block Home recommendations", "Best effort", p.ytBlockHome) { v -> vm.change { it.copy(ytBlockHome = v) } }
            var accounts by rememberSaveable { mutableStateOf(p.ytAccounts) }
            OutlinedTextField(accounts, { accounts = it; vm.change { s -> s.copy(ytAccounts = it) } }, Modifier.fillMaxWidth().padding(top = 8.dp),
                label = { Text("Study Google account (optional)") })
            var link by rememberSaveable { mutableStateOf("") }
            OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text("A study channel link (optional)") })
            SecondaryButton("Add channel", enabled = link.isNotBlank()) { vm.addChannel(link) { link = "" } }
        }
        7 -> {
            Heading("Normal Mode")
            var minutes by rememberSaveable { mutableIntStateOf(20) }
            Stepper("Social, video and games, per app each day", minutes, 5..180, 5) { minutes = it }
            SecondaryButton("Apply these limits") {
                listOf(AppCategory.SOCIAL, AppCategory.ENTERTAINMENT, AppCategory.GAMING).filter { c -> apps.any { it.category == c } }
                    .forEach { vm.setCategoryLimit(it, minutes) }
            }
            Heading("Study Mode")
            Choice(listOf(false, true), p.defaultMaximum, { if (it) "Maximum" else "Standard" }) { v -> vm.change { it.copy(defaultMaximum = v) } }
            Note("Maximum also locks settings and blocks development tools and unknown apps.")
            Toggle("Prefer grayscale while studying", "Saved; Android does not let this app switch it yet", p.grayscale) { v -> vm.change { it.copy(grayscale = v) } }
        }
        8 -> {
            Note("The PIN protects Maximum sessions, giving more access, extra time, permissions and history. It cannot stop the app being uninstalled.")
            PinSetup(vm)
            Note("You can skip this and set it later under Rules.")
        }
        9 -> {
            Note("Nothing is required to finish. Until Usage access and Accessibility are granted, no app is blocked.")
            PermissionList(vm)
        }
    }
}
