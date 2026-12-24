package dev.focusos.ui

import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.config.ThemeChoice
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(open: (String) -> Unit) = Page("Settings") {
    listOf(
        "Appearance" to "settings/appearance", "Study schedule" to "settings/schedule", "Application policies" to "apps",
        "AI settings" to "ai", "YouTube settings" to "youtube", "Communication" to "communication", "Administrator protection" to "admin",
        "Device permissions" to "device", "Battery and performance" to "settings/battery", "Privacy" to "settings/privacy",
        "Data management" to "settings/data", "About FOCUS OS" to "settings/about",
    ).forEach { (title, route) -> Line(title, tag = "set_$route", onClick = { open(route) }) }
}

@Composable
fun AppearanceScreen(vm: FocusViewModel, back: () -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    var name by remember(p.name) { mutableStateOf(p.name) }
    Page("Appearance", back) {
        Heading("Theme")
        Choice(ThemeChoice.values().toList(), p.theme, { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } }, tag = "theme") { t -> vm.change { it.copy(theme = t) } }
        Heading("Your name")
        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Preferred name") })
        SecondaryButton("Save name", enabled = name.trim() != p.name) { vm.change { it.copy(name = name) } }
    }
}

@Composable
fun ScheduleScreen(vm: FocusViewModel, back: () -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    Page("Study schedule", back) {
        TimeField("Usual start", p.studyStartMin, Modifier.fillMaxWidth()) { v -> vm.change { it.copy(studyStartMin = v) } }
        TimeField("Usual finish", p.studyEndMin, Modifier.fillMaxWidth()) { v -> vm.change { it.copy(studyEndMin = v) } }
        Note("Used to show your next planned session. Sessions do not start by themselves.")
        Stepper("Session length", p.sessionMin, 5..240, 5) { v -> vm.change { it.copy(sessionMin = v) } }
        Stepper("Break length", p.breakMin, 1..60, 1) { v -> vm.change { it.copy(breakMin = v) } }
        Toggle("Remind me if the target is missed", "One notification after your finish time, when the background service is running", p.missedReminder) { v -> vm.change { it.copy(missedReminder = v) } }
    }
}

@Composable
fun BatteryScreen(vm: FocusViewModel, back: () -> Unit) {
    val ctx = LocalContext.current
    val d by vm.device.collectAsStateWithLifecycle()
    Page("Battery and performance", back) {
        Line("Battery optimisation", value = if (d.battery) "Off for FOCUS OS" else "On")
        Note("While optimisation is on, the phone may stop the timer service. The session record is saved and catches up when the app reopens.")
        SecondaryButton("Open battery settings") { vm.protect("Change battery settings.") { openSettings(ctx, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) } }
        Note("Samsung: Settings, Battery, Background usage limits, Never sleeping apps, then add FOCUS OS.")
        Note("The background service updates every 15 seconds. It uses no network, camera, microphone or location.")
    }
}

@Composable
fun PrivacyScreen(back: () -> Unit) = Page("Privacy", back) {
    listOf(
        "Everything stays on this phone" to "The app has no internet permission.",
        "What is stored" to "Your settings, app policies, study sessions, blocked attempts and a change log.",
        "What Accessibility sees" to "The open app. In YouTube and browsers also tab names, view IDs and the site address.",
        "Never collected" to "Messages, contacts, call logs, passwords, typed text, browser history, screenshots, camera or microphone.",
        "Backups" to "Cloud backup and device transfer are switched off for this app.",
    ).forEach { (t, b) -> Line(t, b) }
}

@Composable
fun DataScreen(vm: FocusViewModel, back: () -> Unit) {
    val log by vm.log.collectAsStateWithLifecycle()
    val installs by vm.installs.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    Page("Data management", back) {
        SecondaryButton("Reset app policies to defaults") { confirm = "Every limit and classification you changed is replaced." to vm::resetPolicies }
        SecondaryButton("Delete study history") { confirm = "Finished sessions and their totals are deleted. This cannot be undone." to vm::deleteHistory }
        SecondaryButton("Rescan installed apps") { vm.refreshApps(); vm.say("Rescanning.") }
        if (pending.isNotEmpty()) {
            Heading("Changes waiting for cooldown")
            pending.forEach { p -> Line(p.policy.label, "Applies ${fmt.format(Date(p.applyAtMs))}. Tap to cancel.", onClick = { vm.cancelPending(p) }) }
        }
        Heading("Change log")
        if (log.isEmpty()) Note("No changes yet.")
        log.take(30).forEach { Line(it.summary, "${fmt.format(Date(it.timeMs))}, ${it.outcome.lowercase()}") }
        Heading("Install history")
        if (installs.isEmpty()) Note("No installs seen yet.")
        installs.take(30).forEach { Line(it.label, "${it.kind.lowercase()}, ${fmt.format(Date(it.timeMs))}") }
    }
    confirm?.let { (text, action) ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Are you sure?") }, text = { Text(text) },
            confirmButton = { TextButton(onClick = { confirm = null; action() }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
}

@Composable
fun AboutScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty() }
    Page("About FOCUS OS", back) {
        Note("Version $version")
        Heading("Works now")
        listOf("Study timer, breaks, history and targets", "Per-app policies and daily limits", "Administrator PIN")
            .forEach { Line(it) }
        Heading("Best effort, needs permissions")
        listOf("Closing blocked apps", "AI hours and daily allowance", "YouTube Shorts and feed detection", "Browser site rules").forEach { Line(it) }
        Heading("Not built yet")
        listOf("Study AI Gateway", "Study video player", "Grayscale switching", "Call timing", "Uninstall protection",
            "Observer, Think and local AI models", "Camera study assistance", "Fire TV companion").forEach { Line(it) }
    }
}
