package dev.focusos.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.config.Hhmm
import dev.focusos.core.AppCategory
import dev.focusos.session.SessionEngine

@Composable
fun RulesScreen(vm: FocusViewModel, open: (String) -> Unit) {
    val s by vm.session.collectAsStateWithLifecycle()
    val clock by vm.clock.collectAsStateWithLifecycle()
    val device by vm.device.collectAsStateWithLifecycle()
    val admin by vm.admin.collectAsStateWithLifecycle()
    Page("Rules") {
        RestrictionStatus(device, SessionEngine.effectiveMode(s, clock)) { open("device") }
        Line("Study Mode", "Levels, targets and allowances", tag = "row_study", onClick = { open("rules/study") })
        Line("Normal Mode", "Daily app and category limits", tag = "row_normal", onClick = { open("rules/normal") })
        Line("AI control", "Approved services, hours, allowance", tag = "row_ai", onClick = { open("ai") })
        Line("YouTube study control", "Channels, playlists, Shorts", tag = "row_youtube", onClick = { open("youtube") })
        Line("Communication", "WhatsApp, Discord, calls", tag = "row_comm", onClick = { open("communication") })
        Line("Device control", "Permissions, grayscale, background", tag = "row_device", onClick = { open("device") })
        Line("Administrator protection", if (admin.hasPin) "PIN is set" else "No PIN yet", tag = "row_admin", onClick = { open("admin") })
    }
}

@Composable
fun StudyConfigScreen(vm: FocusViewModel, back: () -> Unit, open: (String) -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    Page("Study Mode", back) {
        Heading("Default level")
        Choice(listOf(false, true), p.defaultMaximum, { if (it) "Maximum" else "Standard" }) { v -> vm.change { it.copy(defaultMaximum = v) } }
        Note("Maximum locks policies and settings, blocks development tools and entertainment, and denies unknown apps. Essential and emergency functions stay available.")

        Heading("Targets")
        Stepper("Daily study target", p.dailyTargetMin, 240..360, 15) { v -> vm.change { it.copy(dailyTargetMin = v) } }
        Stepper("Self-study minimum", p.selfMinMin, 240..360, 15) { v -> vm.change { it.copy(selfMinMin = v) } }
        Stepper("Self-study stretch", p.selfStretchMin, p.selfMinMin..360, 15) { v -> vm.change { it.copy(selfStretchMin = v) } }

        Heading("Sessions and breaks")
        Stepper("Session length", p.sessionMin, 5..240, 5) { v -> vm.change { it.copy(sessionMin = v) } }
        Stepper("Break length", p.breakMin, 1..60, 1, "One break per session is suggested") { v -> vm.change { it.copy(breakMin = v) } }
        Toggle("Suggest a break when a session completes", null, p.offerBreakOnCompletion) { v -> vm.change { it.copy(offerBreakOnCompletion = v) } }

        Heading("Allowances")
        Line("AI", value = "${p.aiDailyMin} min a day", onClick = { open("ai") })
        Line("WhatsApp and Discord", onClick = { open("communication") })
        Line("Call-duration warning", value = fmtMin(p.callWarnMin), onClick = { open("communication") })

        Heading("Restrictions")
        Line("Application policies", "What each app may do in Study and Maximum", onClick = { open("apps") })
        Note("Study Mode ignores Normal Mode limits for apps it allows.")
        Toggle("Grayscale during study", "Saved, but Android does not let this app switch it yet", p.grayscale) { v -> vm.change { it.copy(grayscale = v) } }
        Toggle("Block Settings app in Maximum", "Stops permissions being switched off mid-session", p.lockSettingsInMax) { v -> vm.change { it.copy(lockSettingsInMax = v) } }
        Stepper("Standard early-exit wait", p.standardCancelWaitSec, 0..600, 30, format = { "$it s" }) { v -> vm.change { it.copy(standardCancelWaitSec = v) } }
        Stepper("Maximum emergency release", p.maxEmergencyWaitMin, 5..60, 5, "Recovery without the PIN, so you are never locked out") { v -> vm.change { it.copy(maxEmergencyWaitMin = v) } }
    }
}

@Composable
fun NormalModeScreen(vm: FocusViewModel, back: () -> Unit, open: (String) -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val device by vm.device.collectAsStateWithLifecycle()
    var category by remember { mutableStateOf(AppCategory.SOCIAL) }
    var minutes by remember { mutableIntStateOf(20) }
    Page("Normal Mode", back) {
        RestrictionStatus(device, dev.focusos.core.Mode.NORMAL) { open("device") }
        Heading("Daily limits")
        val limited = apps.mapNotNull { a -> normalLimit(a)?.let { a to it } }.sortedByDescending { usage.today[it.first.packageName] ?: 0L }
        if (limited.isEmpty()) Note("No app has a limit. Set one here by category, or from an app's page.")
        limited.forEach { (a, limit) ->
            val used = usage.today[a.packageName] ?: 0L
            val left = limit - used
            Line(a.label, sub = if (left <= 0) "Limit reached" else if (left <= p.warnMin * 60_000L) "Nearly used up" else "${fmtDur(left)} left",
                value = "${used / 60_000}/${limit / 60_000} min", valueColor = if (left <= 0) LocalTones.current.danger else null,
                onClick = { open("app/${a.packageName}") }, leading = { AppIcon(a.packageName, 32.dp) })
            Bar(used.toFloat() / limit, if (left <= 0) LocalTones.current.danger else MaterialTheme.colorScheme.onSurface, 2.dp)
        }

        Heading("Limit a whole category")
        Choice(listOf(AppCategory.SOCIAL, AppCategory.ENTERTAINMENT, AppCategory.GAMING, AppCategory.BROWSER, AppCategory.COMMUNICATION), category, { it.display }) { category = it }
        Stepper("Minutes per app per day", minutes, 0..240, 5, "0 removes the limit") { minutes = it }
        SecondaryButton("Apply to ${category.display}") { vm.setCategoryLimit(category, minutes) }

        Heading("Warnings and reset")
        Toggle("Warn before a limit ends", "Also warns at 1 minute", p.warningsEnabled) { v -> vm.change { it.copy(warningsEnabled = v) } }
        Stepper("First warning", p.warnMin, 2..30, 1) { v -> vm.change { it.copy(warnMin = v) } }
        Stepper("Daily reset time", p.resetHour, 0..23, 1, format = { Hhmm.format(it * 60) }) { v -> vm.change { it.copy(resetHour = v) } }
        Stepper("Delay before extra access applies", p.looseningCooldownMin, 0..120, 5, "0 applies at once") { v -> vm.change { it.copy(looseningCooldownMin = v) } }
        Note("Raising a limit or adding temporary time needs the administrator PIN, if one is set.")
    }
}
