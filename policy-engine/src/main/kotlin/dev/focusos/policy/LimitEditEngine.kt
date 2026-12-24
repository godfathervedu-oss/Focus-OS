package dev.focusos.policy

import dev.focusos.core.*

data class LimitEditConfig(
    /** 0 = loosening changes apply immediately. Tightening ALWAYS applies immediately. */
    val looseningCooldownMs: Long = 0L,
)

enum class Outcome { APPLIED, SCHEDULED, REJECTED_LOCKED, CANCELLED }

data class ChangeRecord(val timeMs: Long, val packageName: String, val summary: String, val outcome: Outcome)
data class PendingChange(val packageName: String, val applyAtMs: Long, val policy: AppPolicy)

sealed interface EditResult {
    data object NoChange : EditResult
    data class Locked(val reason: String) : EditResult
    data class Applied(val policy: AppPolicy, val record: ChangeRecord) : EditResult
    data class Scheduled(val applyAtMs: Long, val policy: AppPolicy, val record: ChangeRecord) : EditResult
}

/**
 * Every field of an app policy is user-editable. Rules:
 *  - blocked entirely while a Maximum Study session is active
 *  - changes that give MORE access ("loosening") wait out an optional cooldown; changes that give less apply at once
 *  - every change is recorded
 */
object LimitEditEngine {
    private const val UNLIMITED = Long.MAX_VALUE

    fun normalLimitMs(p: AppPolicy): Long =
        if ((p.essential && p.essentialIgnoresNormalLimit) || !p.normalLimitEnabled) UNLIMITED else p.normalDailyLimitMs

    /** 0 blocked/unknown, 1 timed allowance, 2 allowed, 3 exempt (essential / unrestricted). */
    fun studyRank(p: AppPolicy): Int = when {
        !p.classified -> 0
        p.unrestrictedInStudy || p.essential -> 3
        else -> when (PolicyEngine.effectiveStudyPermission(p)) {
            StudyPermission.BLOCK -> 0
            StudyPermission.ALLOWANCE -> 1
            StudyPermission.ALLOW -> 2
            StudyPermission.DEFAULT -> 0
        }
    }

    private fun studyAllowance(p: AppPolicy) =
        if (studyRank(p) == 1) p.studyAllowanceMs else 0L

    fun isLoosening(old: AppPolicy, new: AppPolicy): Boolean =
        normalLimitMs(new) > normalLimitMs(old) ||
            studyRank(new) > studyRank(old) ||
            (studyRank(new) == 1 && studyRank(old) == 1 && studyAllowance(new) > studyAllowance(old)) ||
            maximumRank(new) > maximumRank(old)

    private fun maximumRank(p: AppPolicy): Int = when {
        !p.classified -> 0
        p.unrestrictedInStudy || p.essential -> 3
        else -> when (PolicyEngine.effectiveMaximumPermission(p)) {
            StudyPermission.ALLOW -> 2
            StudyPermission.ALLOWANCE -> 1
            else -> 0
        }
    }

    fun describe(old: AppPolicy, new: AppPolicy): String {
        val parts = mutableListOf<String>()
        fun min(ms: Long) = "${ms / 60_000} min"
        if (old.classified != new.classified) parts += "Reviewed: ${old.classified} → ${new.classified}"
        if (old.category != new.category) parts += "Category: ${old.category.display} → ${new.category.display}"
        if (old.essential != new.essential) parts += "Essential: ${if (old.essential) "on" else "off"} → ${if (new.essential) "on" else "off"}"
        if (old.unrestrictedInStudy != new.unrestrictedInStudy) parts += "Unrestricted in Study: ${old.unrestrictedInStudy} → ${new.unrestrictedInStudy}"
        if (old.normalLimitEnabled != new.normalLimitEnabled) parts += "Daily limit: ${if (old.normalLimitEnabled) min(old.normalDailyLimitMs) else "off"} → ${if (new.normalLimitEnabled) min(new.normalDailyLimitMs) else "off"}"
        else if (new.normalLimitEnabled && old.normalDailyLimitMs != new.normalDailyLimitMs) parts += "Daily limit: ${min(old.normalDailyLimitMs)} → ${min(new.normalDailyLimitMs)}"
        if (old.studyPermission != new.studyPermission) parts += "Study access: ${old.studyPermission.name.lowercase()} → ${new.studyPermission.name.lowercase()}"
        if (old.studyAllowanceMs != new.studyAllowanceMs) parts += "Study allowance: ${min(old.studyAllowanceMs)} → ${min(new.studyAllowanceMs)}"
        if (old.maximumPermission != new.maximumPermission) parts += "Maximum access: ${old.maximumPermission.name.lowercase()} → ${new.maximumPermission.name.lowercase()}"
        if (old.customCategory != new.customCategory) parts += "Custom category: ${old.customCategory.ifEmpty { "none" }} → ${new.customCategory.ifEmpty { "none" }}"
        if (old.guard != new.guard) parts += "Guard: ${old.guard} → ${new.guard}"
        if (old.essentialIgnoresNormalLimit != new.essentialIgnoresNormalLimit) parts += "Essential ignores daily limit: ${old.essentialIgnoresNormalLimit} → ${new.essentialIgnoresNormalLimit}"
        return parts.joinToString("; ").ifEmpty { "No visible change" }
    }

    fun propose(old: AppPolicy, new: AppPolicy, nowMs: Long, cfg: LimitEditConfig, locked: Boolean): EditResult {
        if (old == new) return EditResult.NoChange
        val summary = describe(old, new)
        if (locked) return EditResult.Locked("Policy editing is locked while a Maximum Study session is running.")
        if (cfg.looseningCooldownMs > 0 && isLoosening(old, new)) {
            val at = nowMs + cfg.looseningCooldownMs
            return EditResult.Scheduled(at, new, ChangeRecord(nowMs, old.packageName, summary, Outcome.SCHEDULED))
        }
        return EditResult.Applied(new, ChangeRecord(nowMs, old.packageName, summary, Outcome.APPLIED))
    }

    fun dueChanges(pending: List<PendingChange>, nowMs: Long): List<PendingChange> =
        pending.filter { it.applyAtMs <= nowMs }
}
