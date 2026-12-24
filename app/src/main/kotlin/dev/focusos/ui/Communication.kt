package dev.focusos.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.core.AppPolicy
import dev.focusos.core.StudyPermission

private const val M = 60_000L

fun AppPolicy.normalMinutes() = if (normalLimitEnabled) (normalDailyLimitMs / M).toInt() else 0
fun AppPolicy.withNormalMinutes(v: Int) = copy(classified = true, normalLimitEnabled = v > 0, normalDailyLimitMs = v * M)

/** 0 = always available, 1 = timed per session, 2 = blocked. */
private fun whatsappMode(a: AppPolicy) = when {
    a.essential || a.unrestrictedInStudy -> 0
    a.studyPermission == StudyPermission.BLOCK -> 2
    else -> 1
}

private fun AppPolicy.withWhatsappMode(mode: Int) = copy(
    classified = true, essential = mode == 0, unrestrictedInStudy = mode == 0,
    studyPermission = when (mode) { 0 -> StudyPermission.DEFAULT; 1 -> StudyPermission.ALLOWANCE; else -> StudyPermission.BLOCK },
    studyAllowanceMs = if (mode == 1 && studyAllowanceMs == 0L) 10 * M else studyAllowanceMs,
)

@Composable
fun CommunicationScreen(vm: FocusViewModel, back: () -> Unit, open: (String) -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val whatsapp = apps.firstOrNull { it.packageName == "com.whatsapp" }
    val discord = apps.firstOrNull { it.packageName == "com.discord" }

    Page("Communication", back) {
        Note("Phone calls and emergency features are never blocked.", MaterialTheme.colorScheme.onSurface)

        Heading("WhatsApp")
        if (whatsapp == null) Note("Not installed on this phone.") else {
            Note("During study")
            Choice(listOf(0, 1, 2), whatsappMode(whatsapp), { listOf("Always", "Timed", "Blocked")[it] }, tag = "wa") { vm.saveApp(whatsapp, whatsapp.withWhatsappMode(it)) }
            if (whatsappMode(whatsapp) == 1) Stepper("Study allowance per session", (whatsapp.studyAllowanceMs / M).toInt(), 5..60, 5) {
                vm.saveApp(whatsapp, whatsapp.copy(studyAllowanceMs = it * M))
            }
            Stepper("Daily limit outside study", whatsapp.normalMinutes(), 0..240, 15, "0 means no limit") { vm.saveApp(whatsapp, whatsapp.withNormalMinutes(it)) }
        }
        Note("Family messages, study material, PDFs, images and notes work whenever WhatsApp is open. FOCUS OS cannot tell study chats from others, and does not read messages.")

        Heading("Discord")
        if (discord == null) Note("Not installed on this phone.") else {
            val allowance = if (discord.studyPermission == StudyPermission.BLOCK) 0 else (discord.studyAllowanceMs / M).toInt()
            Stepper("Allowance per study session", allowance, 0..p.discordMaxMin, 1, "0 blocks it during study") {
                vm.saveApp(discord, discord.copy(classified = true, essential = false, unrestrictedInStudy = false,
                    studyPermission = if (it == 0) StudyPermission.BLOCK else StudyPermission.ALLOWANCE, studyAllowanceMs = it * M))
            }
            Stepper("Daily limit outside study", discord.normalMinutes(), 0..240, 5, "0 means no limit") { vm.saveApp(discord, discord.withNormalMinutes(it)) }
        }
        Stepper("Highest allowance that can be chosen", p.discordMaxMin, 5..60, 5) { max ->
            vm.change { it.copy(discordMaxMin = max) }
            if (discord != null && discord.studyAllowanceMs > max * M) vm.saveApp(discord, discord.copy(studyAllowanceMs = max * M))
        }

        Heading("Phone calls")
        Stepper("Warn when a call lasts", p.callWarnMin, 1..180, 1) { v -> vm.change { it.copy(callWarnMin = v) } }
        Stepper("Preferred call length", p.callPreferredMin, 1..180, 1) { v -> vm.change { it.copy(callPreferredMin = v) } }
        NotYet("Call timing needs a phone permission this version does not request. No call history is collected.")
        Line("Other messaging apps", "Telegram, Gmail and more", onClick = { open("apps") })
    }
}
