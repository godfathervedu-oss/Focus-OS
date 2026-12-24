package dev.focusos.config

/** One study session, reduced to the numbers accountability needs. */
data class SessionRecord(
    val startWallMs: Long,
    val studyMs: Long,
    val breakMs: Long = 0,
    val aiMs: Long = 0,
    val commMs: Long = 0,
    /** false when Usage access was missing, so AI/communication time could not be subtracted. */
    val measured: Boolean = true,
) {
    /** Estimate: session time minus breaks, AI app time and communication app time. */
    val selfMs get() = (studyMs - breakMs - aiMs - commMs).coerceAtLeast(0)
}

data class DayTotals(
    val dayStartMs: Long, val studyMs: Long = 0, val selfMs: Long = 0, val aiMs: Long = 0,
    val breakMs: Long = 0, val sessions: Int = 0, val measured: Boolean = true,
)

enum class TargetState { NOT_STARTED, IN_PROGRESS, MINIMUM_MET, STRETCH_MET, MISSED }

object Accountability {
    private const val MIN = 60_000L

    /** [dayStarts] ascending; a session belongs to the day in which it started. */
    fun days(records: List<SessionRecord>, dayStarts: List<Long>): List<DayTotals> = dayStarts.mapIndexed { i, start ->
        val end = dayStarts.getOrNull(i + 1) ?: Long.MAX_VALUE
        val r = records.filter { it.startWallMs >= start && it.startWallMs < end }
        DayTotals(start, r.sumOf { it.studyMs }, r.sumOf { it.selfMs }, r.sumOf { it.aiMs }, r.sumOf { it.breakMs }, r.size, r.all { it.measured })
    }

    fun state(selfMs: Long, p: Prefs, dayOver: Boolean): TargetState = when {
        selfMs >= p.selfStretchMin * MIN -> TargetState.STRETCH_MET
        selfMs >= p.selfMinMin * MIN -> TargetState.MINIMUM_MET
        dayOver -> TargetState.MISSED
        selfMs > 0 -> TargetState.IN_PROGRESS
        else -> TargetState.NOT_STARTED
    }

    /** A missed day is only reported once setup was finished before that day began, and until a parent reviews it. */
    fun missedDay(yesterday: DayTotals, p: Prefs): Boolean =
        p.onboarded && p.onboardedAtMs <= yesterday.dayStartMs && p.parentReviewedDayMs < yesterday.dayStartMs &&
            state(yesterday.selfMs, p, dayOver = true) == TargetState.MISSED

    /**
     * Break time of a session, measured on the session's own consumed-time clock (reboot safe).
     * Each break is capped at the configured length, so forgetting to end a break cannot eat the whole session.
     */
    fun breakMs(finishedMs: Long, openBreakAtConsumedMs: Long?, consumedMs: Long, breakLimitMs: Long): Long =
        finishedMs + if (openBreakAtConsumedMs == null) 0 else (consumedMs - openBreakAtConsumedMs).coerceIn(0, breakLimitMs)
}
