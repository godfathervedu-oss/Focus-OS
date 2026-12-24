package dev.focusos.config

enum class ThemeChoice { DARK, LIGHT, SYSTEM }

/** A daily window in minutes after midnight. from > to means it wraps past midnight. */
data class TimeWindow(val from: Int, val to: Int) {
    fun contains(minute: Int) = if (from <= to) minute >= from && minute < to else minute >= from || minute < to
}

/**
 * Every user preference that is not a per-app policy. Field names shared with the v0.2 settings are unchanged so
 * stored values carry over. PIN material is deliberately NOT here (see [AdminSecurity]).
 */
data class Prefs(
    val name: String = "",
    val onboarded: Boolean = false,
    val onboardedAtMs: Long = 0,
    val theme: ThemeChoice = ThemeChoice.DARK,
    // Study targets (minutes)
    val dailyTargetMin: Int = 300,
    val selfMinMin: Int = 240,
    val selfStretchMin: Int = 360,
    val sessionMin: Int = 50,
    val breakMin: Int = 10,
    val studyStartMin: Int = 17 * 60,
    val studyEndMin: Int = 22 * 60,
    val defaultMaximum: Boolean = false,
    val offerBreakOnCompletion: Boolean = true,
    val missedReminder: Boolean = true,
    val parentReviewedDayMs: Long = 0,
    // AI
    val aiDailyMin: Int = 45,
    val aiWindows: List<TimeWindow> = listOf(TimeWindow(6 * 60, 22 * 60)),
    val aiSessionMin: Int = 15,
    val aiCooldownMin: Int = 10,
    val approvedAi: Set<String> = setOf("chatgpt", "google_ai_mode", "gemini"),
    val gatewaySubjects: Set<String> = setOf("Mathematics", "Physics", "Chemistry"),
    // Communication and calls
    val discordMaxMin: Int = 15,
    val callWarnMin: Int = 20,
    val callPreferredMin: Int = 10,
    // Device
    val grayscale: Boolean = false,
    // YouTube
    val ytBlockShorts: Boolean = true,
    val ytBlockHome: Boolean = true,
    val ytBlockTrending: Boolean = true,
    val ytBlockAccountSwitch: Boolean = true,
    val ytRestrictSearch: Boolean = false,
    val ytLectures: Boolean = true,
    val ytOneShots: Boolean = true,
    val ytAccounts: String = "",
    // Carried over from v0.2
    val resetHour: Int = 0,
    val looseningCooldownMin: Int = 0,
    val standardCancelWaitSec: Int = 60,
    val maxEmergencyWaitMin: Int = 15,
    val lockSettingsInMax: Boolean = true,
    val warningsEnabled: Boolean = true,
    val warnMin: Int = 5,
    val browserGuard: Boolean = true,
    val browserAllow: String = "wikipedia.org\nncert.nic.in\nkhanacademy.org\ngoogle.com",
    val browserBlock: String = "",
    val customCategories: String = "",
) {
    /** Clamp everything to its legal range. Applied on every load and save. */
    fun sanitized(): Prefs {
        val selfMin = selfMinMin.coerceIn(240, 360)
        return copy(
            name = name.trim().take(40),
            dailyTargetMin = dailyTargetMin.coerceIn(240, 360),
            selfMinMin = selfMin,
            selfStretchMin = selfStretchMin.coerceIn(selfMin, 360),
            sessionMin = sessionMin.coerceIn(5, 240),
            breakMin = breakMin.coerceIn(1, 60),
            studyStartMin = studyStartMin.coerceIn(0, 1439),
            studyEndMin = studyEndMin.coerceIn(0, 1439),
            aiDailyMin = aiDailyMin.coerceIn(0, 240),
            aiSessionMin = aiSessionMin.coerceIn(1, 120),
            aiCooldownMin = aiCooldownMin.coerceIn(0, 120),
            discordMaxMin = discordMaxMin.coerceIn(5, 60),
            callWarnMin = callWarnMin.coerceIn(1, 180),
            callPreferredMin = callPreferredMin.coerceIn(1, 180),
            resetHour = resetHour.coerceIn(0, 23),
            warnMin = warnMin.coerceIn(2, 30),
            looseningCooldownMin = looseningCooldownMin.coerceIn(0, 1440),
            standardCancelWaitSec = standardCancelWaitSec.coerceIn(0, 3600),
            maxEmergencyWaitMin = maxEmergencyWaitMin.coerceIn(1, 60),   // never a permanent lock-in
        )
    }
}

object PrefsCodec {
    fun encode(p: Prefs): Map<String, String> = with(p) {
        mapOf(
            "name" to name, "onboarded" to "$onboarded", "onboardedAtMs" to "$onboardedAtMs", "theme" to theme.name,
            "dailyTargetMin" to "$dailyTargetMin", "selfMinMin" to "$selfMinMin", "selfStretchMin" to "$selfStretchMin",
            "sessionMin" to "$sessionMin", "breakMin" to "$breakMin", "studyStartMin" to "$studyStartMin", "studyEndMin" to "$studyEndMin",
            "defaultMaximum" to "$defaultMaximum", "offerBreakOnCompletion" to "$offerBreakOnCompletion",
            "missedReminder" to "$missedReminder", "parentReviewedDayMs" to "$parentReviewedDayMs",
            "aiDailyMin" to "$aiDailyMin", "aiWindows" to aiWindows.joinToString(",") { "${it.from}-${it.to}" },
            "aiSessionMin" to "$aiSessionMin", "aiCooldownMin" to "$aiCooldownMin",
            "approvedAi" to approvedAi.joinToString(","), "gatewaySubjects" to gatewaySubjects.joinToString(","),
            "discordMaxMin" to "$discordMaxMin", "callWarnMin" to "$callWarnMin", "callPreferredMin" to "$callPreferredMin",
            "grayscale" to "$grayscale",
            "ytBlockShorts" to "$ytBlockShorts", "ytBlockHome" to "$ytBlockHome", "ytBlockTrending" to "$ytBlockTrending",
            "ytBlockAccountSwitch" to "$ytBlockAccountSwitch", "ytRestrictSearch" to "$ytRestrictSearch",
            "ytLectures" to "$ytLectures", "ytOneShots" to "$ytOneShots", "ytAccounts" to ytAccounts,
            "resetHour" to "$resetHour", "looseningCooldownMin" to "$looseningCooldownMin",
            "standardCancelWaitSec" to "$standardCancelWaitSec", "maxEmergencyWaitMin" to "$maxEmergencyWaitMin",
            "lockSettingsInMax" to "$lockSettingsInMax", "warningsEnabled" to "$warningsEnabled", "warnMin" to "$warnMin",
            "browserGuard" to "$browserGuard", "browserAllow" to browserAllow, "browserBlock" to browserBlock,
            "customCategories" to customCategories,
        )
    }

    /** Missing or malformed values fall back to the default, so a bad file can never crash the app. */
    fun decode(m: Map<String, String>): Prefs {
        val d = Prefs()
        fun i(k: String, v: Int) = m[k]?.toIntOrNull() ?: v
        fun l(k: String, v: Long) = m[k]?.toLongOrNull() ?: v
        fun b(k: String, v: Boolean) = m[k]?.toBooleanStrictOrNull() ?: v
        fun s(k: String, v: String) = m[k] ?: v
        fun set(k: String, v: Set<String>) = m[k]?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: v
        val windows = m["aiWindows"]?.split(',')?.mapNotNull {
            val (a, z) = it.split('-').takeIf { p -> p.size == 2 } ?: return@mapNotNull null
            TimeWindow(a.toIntOrNull() ?: return@mapNotNull null, z.toIntOrNull() ?: return@mapNotNull null)
        } ?: d.aiWindows
        return Prefs(
            name = s("name", d.name), onboarded = b("onboarded", d.onboarded), onboardedAtMs = l("onboardedAtMs", 0),
            theme = ThemeChoice.values().firstOrNull { it.name == m["theme"] } ?: d.theme,
            dailyTargetMin = i("dailyTargetMin", d.dailyTargetMin), selfMinMin = i("selfMinMin", d.selfMinMin),
            selfStretchMin = i("selfStretchMin", d.selfStretchMin), sessionMin = i("sessionMin", d.sessionMin),
            breakMin = i("breakMin", d.breakMin), studyStartMin = i("studyStartMin", d.studyStartMin),
            studyEndMin = i("studyEndMin", d.studyEndMin), defaultMaximum = b("defaultMaximum", d.defaultMaximum),
            offerBreakOnCompletion = b("offerBreakOnCompletion", d.offerBreakOnCompletion),
            missedReminder = b("missedReminder", d.missedReminder), parentReviewedDayMs = l("parentReviewedDayMs", 0),
            aiDailyMin = i("aiDailyMin", d.aiDailyMin), aiWindows = windows, aiSessionMin = i("aiSessionMin", d.aiSessionMin),
            aiCooldownMin = i("aiCooldownMin", d.aiCooldownMin), approvedAi = set("approvedAi", d.approvedAi),
            gatewaySubjects = set("gatewaySubjects", d.gatewaySubjects), discordMaxMin = i("discordMaxMin", d.discordMaxMin),
            callWarnMin = i("callWarnMin", d.callWarnMin), callPreferredMin = i("callPreferredMin", d.callPreferredMin),
            grayscale = b("grayscale", d.grayscale), ytBlockShorts = b("ytBlockShorts", d.ytBlockShorts),
            ytBlockHome = b("ytBlockHome", d.ytBlockHome), ytBlockTrending = b("ytBlockTrending", d.ytBlockTrending),
            ytBlockAccountSwitch = b("ytBlockAccountSwitch", d.ytBlockAccountSwitch),
            ytRestrictSearch = b("ytRestrictSearch", d.ytRestrictSearch), ytLectures = b("ytLectures", d.ytLectures),
            ytOneShots = b("ytOneShots", d.ytOneShots), ytAccounts = s("ytAccounts", d.ytAccounts),
            resetHour = i("resetHour", d.resetHour), looseningCooldownMin = i("looseningCooldownMin", d.looseningCooldownMin),
            standardCancelWaitSec = i("standardCancelWaitSec", d.standardCancelWaitSec),
            maxEmergencyWaitMin = i("maxEmergencyWaitMin", d.maxEmergencyWaitMin),
            lockSettingsInMax = b("lockSettingsInMax", d.lockSettingsInMax), warningsEnabled = b("warningsEnabled", d.warningsEnabled), warnMin = i("warnMin", d.warnMin),
            browserGuard = b("browserGuard", d.browserGuard), browserAllow = s("browserAllow", d.browserAllow),
            browserBlock = s("browserBlock", d.browserBlock), customCategories = s("customCategories", d.customCategories),
        ).sanitized()
    }
}

/** True when [new] gives the student more freedom than [old]; such changes need the administrator PIN. */
object PrefsProtection {
    private fun minutes(w: List<TimeWindow>) = (0 until 1440).filter { m -> w.any { it.contains(m) } }.toSet()
    private fun lines(s: String) = s.lines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    fun isLoosening(old: Prefs, new: Prefs): Boolean =
        new.aiDailyMin > old.aiDailyMin || new.aiSessionMin > old.aiSessionMin || new.aiCooldownMin < old.aiCooldownMin ||
            (minutes(new.aiWindows) - minutes(old.aiWindows)).isNotEmpty() ||
            (new.approvedAi - old.approvedAi).isNotEmpty() ||
            new.discordMaxMin > old.discordMaxMin ||
            new.dailyTargetMin < old.dailyTargetMin || new.selfMinMin < old.selfMinMin || new.selfStretchMin < old.selfStretchMin ||
            (old.ytBlockShorts && !new.ytBlockShorts) || (old.ytBlockHome && !new.ytBlockHome) ||
            (old.ytBlockTrending && !new.ytBlockTrending) || (old.ytBlockAccountSwitch && !new.ytBlockAccountSwitch) ||
            (old.ytRestrictSearch && !new.ytRestrictSearch) ||
            (old.browserGuard && !new.browserGuard) || (old.lockSettingsInMax && !new.lockSettingsInMax) ||
            (lines(new.browserAllow) - lines(old.browserAllow)).isNotEmpty() ||
            (lines(old.browserBlock) - lines(new.browserBlock)).isNotEmpty() ||
            (old.browserAllow.isNotBlank() && new.browserAllow.isBlank()) ||   // empty allow-list = allow everything
            new.standardCancelWaitSec < old.standardCancelWaitSec || new.maxEmergencyWaitMin < old.maxEmergencyWaitMin ||
            new.looseningCooldownMin < old.looseningCooldownMin || new.resetHour != old.resetHour
}
