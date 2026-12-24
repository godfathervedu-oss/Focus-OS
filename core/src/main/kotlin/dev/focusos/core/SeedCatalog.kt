package dev.focusos.core

import dev.focusos.core.AppCategory.*
import dev.focusos.core.StudyPermission.*

/**
 * INITIAL SUGGESTIONS ONLY. Applied once when an app is first discovered, then fully user-editable.
 * Package names are from memory and MUST be verified on the real device (the Apps screen shows them);
 * apps that don't match an exact package fall back to label keywords.
 */
object SeedCatalog {
    private const val MIN = 60_000L

    private data class Seed(
        val category: AppCategory,
        val essential: Boolean = false,
        val ignoresLimit: Boolean = true,
        val unrestricted: Boolean = false,
        val limitMin: Int = 0,
        val study: StudyPermission = DEFAULT,
        val allowMin: Int = 0,
        val guard: GuardType = GuardType.NONE,
    ) {
        fun toPolicy(pkg: String, label: String) = AppPolicy(
            packageName = pkg, label = label, classified = true, category = category,
            essential = essential, essentialIgnoresNormalLimit = ignoresLimit,
            unrestrictedInStudy = unrestricted,
            normalLimitEnabled = limitMin > 0, normalDailyLimitMs = limitMin * MIN,
            studyPermission = study, studyAllowanceMs = allowMin * MIN, guard = guard,
        )
    }

    private val ESS = Seed(ESSENTIAL, essential = true)
    private val STUDY_OK = Seed(STUDY, study = ALLOW)
    private val BROWSER_OK = Seed(BROWSER, study = ALLOW, guard = GuardType.BROWSER)
    private val SOCIAL10 = Seed(SOCIAL, limitMin = 10, study = BLOCK)
    private val AI_OK = Seed(AI_EDUCATIONAL, study = ALLOW, guard = GuardType.AI)
    private val AI_NO = Seed(AI_RESTRICTED, limitMin = 30, study = BLOCK)
    private val ENT30 = Seed(ENTERTAINMENT, limitMin = 30, study = BLOCK)
    private val GAME30 = Seed(GAMING, limitMin = 30, study = BLOCK)
    private val DEV30 = Seed(DEVELOPMENT, limitMin = 30, study = BLOCK)
    private val DL30 = Seed(DOWNLOADS_MODDING, limitMin = 30, study = BLOCK)

    private val exact: Map<String, Seed> = mapOf(
        // Essentials (Samsung + Google defaults)
        "com.samsung.android.dialer" to ESS, "com.google.android.dialer" to ESS,
        "com.samsung.android.app.contacts" to ESS, "com.google.android.contacts" to ESS,
        "com.samsung.android.messaging" to ESS, "com.google.android.apps.messaging" to ESS,
        "com.sec.android.app.camera" to ESS, "com.sec.android.app.clockpackage" to ESS,
        "com.sec.android.app.popupcalculator" to ESS, "com.samsung.android.calendar" to ESS,
        "com.sec.android.app.myfiles" to ESS, "com.sec.android.gallery3d" to ESS,
        "com.samsung.android.app.reminder" to ESS,
        // Google and AOSP equivalents of the Samsung basics
        "com.google.android.calendar" to ESS, "com.google.android.deskclock" to ESS, "com.google.android.calculator" to ESS,
        "com.google.android.GoogleCamera" to ESS, "com.android.camera2" to ESS,
        // Settings: essential in Standard, locked by the policy engine in Maximum.
        "com.android.settings" to ESS,
        // WhatsApp: mandatory unrestricted exception in Study Mode; optional Normal limit still honoured.
        "com.whatsapp" to Seed(COMMUNICATION, essential = true, ignoresLimit = false, unrestricted = true),
        // Communication
        "com.discord" to Seed(COMMUNICATION, limitMin = 30, study = ALLOWANCE, allowMin = 5),
        "org.telegram.messenger" to Seed(COMMUNICATION, study = ALLOWANCE, allowMin = 5),
        "com.google.android.gm" to Seed(COMMUNICATION, study = ALLOWANCE, allowMin = 10),
        // Study / AI / browsers
        "com.google.android.youtube" to Seed(STUDY, limitMin = 60, study = ALLOW, guard = GuardType.YOUTUBE),
        "com.openai.chatgpt" to AI_OK,
        "com.google.android.apps.bard" to AI_OK,
        "com.google.android.googlequicksearchbox" to AI_OK,
        "com.android.chrome" to BROWSER_OK,
        "com.sec.android.app.sbrowser" to BROWSER_OK,
        "notion.id" to STUDY_OK,
        "com.samsung.android.app.notes" to STUDY_OK,
        // Restricted AI
        "com.anthropic.claude" to AI_NO, "com.moonshot.kimichat" to AI_NO,
        "ai.x.grok" to AI_NO, "com.deepseek.chat" to AI_NO,
        // Social / entertainment
        "com.instagram.android" to Seed(SOCIAL, limitMin = 20, study = BLOCK),
        "com.instagram.barcelona" to SOCIAL10, // Threads
        "com.reddit.frontpage" to SOCIAL10,
        "com.twitter.android" to SOCIAL10,
        "com.amazon.avod.thirdpartyclient" to ENT30, "in.startv.hotstar" to ENT30,
        "com.amazon.mp3" to ENT30, "com.patreon.android" to ENT30,
        // Gaming
        "com.roblox.client" to GAME30, "com.mojang.minecraftpe" to GAME30,
        "com.valvesoftware.android.steam.community" to GAME30,
        // Development
        "com.github.android" to DEV30, "com.termux" to DEV30,
        // Downloads & modding
        "ru.zdevs.zarchiver" to DL30, "com.snaptube.premium" to DL30,
    )

    /** (lowercase label fragment, seed). Used when no exact package matches. */
    private val keywords: List<Pair<String, Seed>> = listOf(
        "copilot" to AI_NO, "perplexity" to AI_NO, "meta ai" to AI_NO, "poe" to AI_NO,
        "cursor" to DEV30, "replit" to DEV30, "godot" to DEV30, "lovable" to DEV30, "meshy" to DEV30, "nodevideo" to DEV30,
        "node video" to DEV30, "premiere" to DEV30,
        "nexus mods" to DL30, "steamdb" to DL30, "xapk" to DL30, "uptodown" to DL30,
        "itch.io" to GAME30,
        "mathgro" to STUDY_OK, "naturalreader" to STUDY_OK, "natural reader" to STUDY_OK,
        "mj pdf" to STUDY_OK, "mjpdf" to STUDY_OK, "physics wallah" to STUDY_OK, "pw books" to STUDY_OK,
        "notion" to STUDY_OK,
    )

    /** Returns a suggested policy, or null if the app is unknown (-> pending, blocked in Study Mode). */
    fun suggest(packageName: String, label: String): AppPolicy? {
        exact[packageName]?.let { return it.toPolicy(packageName, label) }
        val l = label.trim().lowercase()
        if (l == "pw" || l.startsWith("pw ")) return STUDY_OK.toPolicy(packageName, label)
        if (l == "notes") return STUDY_OK.toPolicy(packageName, label)
        keywords.firstOrNull { l.contains(it.first) }?.let { return it.second.toPolicy(packageName, label) }
        return null
    }
}
