package dev.focusos.config

import dev.focusos.core.AppCategory

/** An AI service FOCUS OS knows about. [packageName] null = web only. [domain] null = cannot be separated by domain. */
data class AiService(val id: String, val name: String, val packageName: String?, val domain: String?, val note: String = "")

object AiCatalog {
    val SERVICES = listOf(
        AiService("chatgpt", "ChatGPT", "com.openai.chatgpt", "chatgpt.com"),
        AiService("google_ai_mode", "Google AI Mode", "com.google.android.googlequicksearchbox", null,
            "Part of the Google app, so this setting covers the whole Google app."),
        AiService("gemini", "Gemini", "com.google.android.apps.bard", "gemini.google.com"),
        AiService("claude", "Claude", "com.anthropic.claude", "claude.ai"),
        AiService("kimi", "Kimi", "com.moonshot.kimichat", "kimi.com"),
        AiService("grok", "Grok", "ai.x.grok", "grok.com"),
        AiService("deepseek", "DeepSeek", "com.deepseek.chat", "chat.deepseek.com"),
        AiService("ai_studio", "Google AI Studio", null, "aistudio.google.com", "Website only: blocked through the browser rules."),
    )

    /** Websites of unapproved services, added to the browser block list during Study Mode. */
    fun blockedDomains(p: Prefs): List<String> = SERVICES.filter { it.id !in p.approvedAi }.mapNotNull { it.domain }
}

enum class AiGate { OPEN, OUTSIDE_HOURS, ALLOWANCE_USED }

data class AiStatus(val gate: AiGate, val remainingMs: Long)

object AiRules {
    /** Daily allowance and permitted hours. Session length and cooldown are saved but not yet enforced. */
    fun status(p: Prefs, minuteOfDay: Int, usedTodayMs: Long): AiStatus {
        val left = (p.aiDailyMin * 60_000L - usedTodayMs).coerceAtLeast(0)
        return when {
            p.aiWindows.none { it.contains(minuteOfDay) } -> AiStatus(AiGate.OUTSIDE_HOURS, left)
            left <= 0 -> AiStatus(AiGate.ALLOWANCE_USED, 0)
            else -> AiStatus(AiGate.OPEN, left)
        }
    }
}

enum class Enforcement { PERMISSION_MISSING, SERVICE_NOT_RUNNING, BEST_EFFORT_ON }

object EnforcementStatus {
    /** Never reports restrictions as active unless the blocking service is both permitted and connected. */
    fun of(accessibilityGranted: Boolean, serviceConnected: Boolean, usageGranted: Boolean): Enforcement = when {
        !accessibilityGranted || !usageGranted -> Enforcement.PERMISSION_MISSING
        !serviceConnected -> Enforcement.SERVICE_NOT_RUNNING
        else -> Enforcement.BEST_EFFORT_ON
    }
}

object Categories {
    fun custom(p: Prefs): List<String> = p.customCategories.lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun addCustom(p: Prefs, name: String): Prefs? {
        val n = name.trim().take(24)
        if (n.isEmpty() || custom(p).any { it.equals(n, true) } || AppCategory.values().any { it.display.equals(n, true) }) return null
        return p.copy(customCategories = (custom(p) + n).joinToString("\n"))
    }
}

/** "17:30" style formatting and parsing for schedule fields. */
object Hhmm {
    fun format(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)
    fun parse(s: String): Int? {
        val m = Regex("""^\s*(\d{1,2}):(\d{2})\s*$""").find(s) ?: return null
        val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }
}
