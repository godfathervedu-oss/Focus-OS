package dev.focusos.policy

import dev.focusos.core.*

enum class Verdict { ALLOW, ALLOW_TIMED, BLOCK }

enum class Reason {
    CRITICAL_SYSTEM, MAXIMUM_SETTINGS_LOCKED,
    UNRESTRICTED_EXCEPTION, ESSENTIAL, TEMPORARY_BLOCK,
    STUDY_ALLOWED, STUDY_ALLOWANCE, STUDY_ALLOWANCE_EXHAUSTED, STUDY_BLOCKED, STUDY_UNKNOWN_APP,
    AI_OUTSIDE_HOURS, AI_ALLOWANCE_USED,
    NORMAL_NO_LIMIT, NORMAL_LIMIT, NORMAL_LIMIT_REACHED, NORMAL_UNKNOWN_PENDING,
}

data class Decision(
    val verdict: Verdict,
    val reason: Reason,
    /** Remaining allowance for ALLOW_TIMED / exhausted BLOCK (0). */
    val remainingMs: Long? = null,
    /** Fine-grained guard the enforcement layer must apply while the app is open. */
    val guard: GuardType = GuardType.NONE,
    /** True when the app has never been classified by the user. */
    val pendingApproval: Boolean = false,
)

data class PolicyContext(
    val mode: Mode,
    val criticalPackages: Set<String> = CriticalPackages.DEFAULTS,
    val settingsPackages: Set<String> = setOf("com.android.settings"),
    val lockSettingsInMaximum: Boolean = true,
    /** Foreground time today per package (Normal Mode limits). */
    val todayUsageMs: Map<String, Long> = emptyMap(),
    /** Foreground time since the session started per package (Study allowances). */
    val sessionUsageMs: Map<String, Long> = emptyMap(),
    /** package -> blocked until (same clock as nowMs), e.g. cooldowns. */
    val temporaryBlocks: Map<String, Long> = emptyMap(),
    val nowMs: Long = 0,
    /** Non-null when approved AI apps are closed right now (Study Mode only). */
    val aiClosed: Reason? = null,
    /** Today's remaining shared AI allowance; null = no shared allowance. */
    val aiRemainingMs: Long? = null,
    /** Temporary extra Normal Mode time granted for today. */
    val extraTodayMs: Map<String, Long> = emptyMap(),
)

/**
 * Central, pure decision function. Priority (highest first):
 *  1 critical/emergency  2 Maximum settings lock  3 unrestricted exception / essential
 *  4 temporary block     5 unknown app            6 explicit Study permission (+communication allowance)
 *  7 category default    8 Normal Mode daily limit
 * Study Mode never consults Normal Mode limits.
 */
object PolicyEngine {

    fun decide(packageName: String, policy: AppPolicy?, ctx: PolicyContext): Decision {
        // 1. Safety-critical: never blocked in any mode.
        if (packageName in ctx.criticalPackages) return Decision(Verdict.ALLOW, Reason.CRITICAL_SYSTEM)

        val study = ctx.mode.isStudy

        // 2. Maximum Study Mode locks the Settings app (session always ends; recovery paths exist in SessionEngine).
        if (ctx.mode == Mode.STUDY_MAXIMUM && ctx.lockSettingsInMaximum && packageName in ctx.settingsPackages) {
            return Decision(Verdict.BLOCK, Reason.MAXIMUM_SETTINGS_LOCKED)
        }

        // Unknown / never-classified apps.
        if (policy == null || !policy.classified) {
            return if (study) Decision(Verdict.BLOCK, Reason.STUDY_UNKNOWN_APP, pendingApproval = true)
            else Decision(Verdict.ALLOW, Reason.NORMAL_UNKNOWN_PENDING, pendingApproval = true)
        }

        // 3. Exemptions.
        if (study && policy.unrestrictedInStudy) return Decision(Verdict.ALLOW, Reason.UNRESTRICTED_EXCEPTION)
        if (policy.essential && (study || policy.essentialIgnoresNormalLimit)) {
            return Decision(Verdict.ALLOW, Reason.ESSENTIAL)
        }

        // 4. Temporary blocks (cooldowns etc.). Essential apps are immune: a cooldown must never cut off family contact.
        val until = ctx.temporaryBlocks[packageName]
        if (!policy.essential && until != null && ctx.nowMs < until) return Decision(Verdict.BLOCK, Reason.TEMPORARY_BLOCK, remainingMs = 0)

        return if (study) studyDecision(policy, ctx) else normalDecision(policy, ctx)
    }

    private fun studyDecision(p: AppPolicy, ctx: PolicyContext): Decision {
        val perm = if (ctx.mode == Mode.STUDY_MAXIMUM) effectiveMaximumPermission(p) else effectiveStudyPermission(p)
        if (p.category == AppCategory.AI_EDUCATIONAL && perm != StudyPermission.BLOCK) {
            ctx.aiClosed?.let { return Decision(Verdict.BLOCK, it, remainingMs = 0) }
            val left = ctx.aiRemainingMs
            if (perm == StudyPermission.ALLOW && left != null) {
                return Decision(Verdict.ALLOW_TIMED, Reason.STUDY_ALLOWANCE, remainingMs = left, guard = p.guard)
            }
        }
        return when (perm) {
            StudyPermission.BLOCK -> Decision(Verdict.BLOCK, Reason.STUDY_BLOCKED)
            StudyPermission.ALLOW -> Decision(Verdict.ALLOW, Reason.STUDY_ALLOWED, guard = p.guard)
            StudyPermission.ALLOWANCE -> {
                val left = p.studyAllowanceMs - (ctx.sessionUsageMs[p.packageName] ?: 0L)
                if (left <= 0) Decision(Verdict.BLOCK, Reason.STUDY_ALLOWANCE_EXHAUSTED, remainingMs = 0)
                else Decision(Verdict.ALLOW_TIMED, Reason.STUDY_ALLOWANCE, remainingMs = left, guard = p.guard)
            }
            StudyPermission.DEFAULT -> error("unreachable")
        }
    }

    private val MAXIMUM_BLOCKED = setOf(
        AppCategory.DEVELOPMENT, AppCategory.ENTERTAINMENT, AppCategory.SOCIAL,
        AppCategory.GAMING, AppCategory.DOWNLOADS_MODDING,
    )

    /** Maximum Mode: explicit override, else distracting categories are blocked, else the Study permission. */
    fun effectiveMaximumPermission(p: AppPolicy): StudyPermission = when {
        p.maximumPermission != StudyPermission.DEFAULT -> p.maximumPermission
        p.category in MAXIMUM_BLOCKED -> StudyPermission.BLOCK
        else -> effectiveStudyPermission(p)
    }

    /** Explicit override if set, otherwise derived from the category. Never returns DEFAULT. */
    fun effectiveStudyPermission(p: AppPolicy): StudyPermission =
        if (p.studyPermission != StudyPermission.DEFAULT) p.studyPermission else defaultFor(p)

    private fun defaultFor(p: AppPolicy): StudyPermission = when (p.category) {
        AppCategory.STUDY, AppCategory.AI_EDUCATIONAL, AppCategory.ESSENTIAL -> StudyPermission.ALLOW
        AppCategory.COMMUNICATION ->
            if (p.studyAllowanceMs > 0) StudyPermission.ALLOWANCE else StudyPermission.BLOCK
        else -> StudyPermission.BLOCK
    }

    private fun normalDecision(p: AppPolicy, ctx: PolicyContext): Decision {
        if (!p.normalLimitEnabled) return Decision(Verdict.ALLOW, Reason.NORMAL_NO_LIMIT)
        val left = p.normalDailyLimitMs + (ctx.extraTodayMs[p.packageName] ?: 0L) - (ctx.todayUsageMs[p.packageName] ?: 0L)
        return if (left <= 0) Decision(Verdict.BLOCK, Reason.NORMAL_LIMIT_REACHED, remainingMs = 0)
        else Decision(Verdict.ALLOW_TIMED, Reason.NORMAL_LIMIT, remainingMs = left)
    }
}
