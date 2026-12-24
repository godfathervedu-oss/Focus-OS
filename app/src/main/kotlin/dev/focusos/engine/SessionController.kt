package dev.focusos.engine

import dev.focusos.FocusApp
import dev.focusos.core.Mode
import dev.focusos.config.Accountability
import dev.focusos.core.AppCategory
import dev.focusos.data.Cfg
import dev.focusos.data.SessionStatsEntity
import dev.focusos.data.StudySessionRepository
import dev.focusos.data.toEntity
import dev.focusos.data.toSnapshot
import dev.focusos.service.EnforcementService
import dev.focusos.session.*
import java.util.UUID

fun Cfg.toSessionConfig() = SessionConfig(
    standardCancelCooldownMs = standardCancelWaitSec * 1000L,
    maximumEmergencyDelayMs = maxEmergencyWaitMin * 60_000L,
)

/** Persists every state change; the in-memory value is never the source of truth. */
class SessionController(private val app: FocusApp) : StudySessionRepository {
    private val dao get() = app.database.dao()
    private val cfg get() = app.settings.cfg.value

    override fun observeSessions() = dao.observeSessions()
    override fun observeStats() = dao.observeStats()

    private suspend fun statsFor(id: String) = dao.stats(id) ?: SessionStatsEntity(id)
    private val breakLimitMs get() = cfg.breakMin * 60_000L

    override suspend fun startBreak() {
        val s = tick() ?: return
        val st = statsFor(s.id)
        if (s.status == SessionStatus.ACTIVE && st.breakStartedAtConsumedMs == null) dao.upsertStats(st.copy(breakStartedAtConsumedMs = s.consumedMs))
    }

    override suspend fun endBreak() {
        val s = tick() ?: return
        val st = statsFor(s.id)
        val open = st.breakStartedAtConsumedMs ?: return
        dao.upsertStats(st.copy(breakMs = Accountability.breakMs(st.breakMs, open, s.consumedMs, breakLimitMs), breakStartedAtConsumedMs = null))
    }

    override suspend fun deleteHistory() { dao.deleteEndedSessions(); dao.pruneStats() }

    /** Records AI and communication app time for this session, and closes over-long or unfinished breaks. */
    private suspend fun record(s: SessionSnapshot) {
        var st = statsFor(s.id)
        val open = st.breakStartedAtConsumedMs
        if (open != null && (s.consumedMs - open >= breakLimitMs || s.status != SessionStatus.ACTIVE)) {
            st = st.copy(breakMs = Accountability.breakMs(st.breakMs, open, s.consumedMs, breakLimitMs), breakStartedAtConsumedMs = null)
        }
        val u = app.enforcer.usageNow(force = true)
        st = if (!u.hasAccess) st.copy(measured = false) else {
            val byPkg = app.enforcer.categories()
            fun sum(vararg c: AppCategory) = u.session.filterKeys { byPkg[it] in c }.values.sum()
            st.copy(
                aiMs = maxOf(st.aiMs, sum(AppCategory.AI_EDUCATIONAL, AppCategory.AI_RESTRICTED)),
                commMs = maxOf(st.commMs, sum(AppCategory.COMMUNICATION)),
            )
        }
        dao.upsertStats(st)
    }

    suspend fun current(): SessionSnapshot? = dao.latestSession()?.toSnapshot()

    /** Returns an error message, or null on success. */
    override suspend fun start(mode: Mode, minutes: Int): String? {
        val clock = Platform.clock(app)
        val cur = current()
        if (cur != null && cur.status == SessionStatus.ACTIVE && SessionEngine.remainingMs(cur, clock) > 0) return "A session is already running."
        val sc = cfg.toSessionConfig()
        val ms = minutes * 60_000L
        if (ms < sc.minDurationMs) return "Minimum session length is ${sc.minDurationMs / 60_000} minutes."
        if (ms > sc.maxDurationMs) return "Maximum session length is ${sc.maxDurationMs / 3_600_000} hours."
        val snap = SessionEngine.start(UUID.randomUUID().toString(), mode, ms, clock, cfg = sc)
        dao.upsertSession(snap.toEntity())
        EnforcementService.start(app)
        return null
    }

    /** Checkpoint + completion. Called every 15 s by the service and on every app start (crash / reboot recovery). */
    override suspend fun tick(): SessionSnapshot? {
        val cur = current() ?: return null
        if (cur.status != SessionStatus.ACTIVE) return cur
        val t = SessionEngine.tick(cur, Platform.clock(app))
        dao.upsertSession(t.toEntity())
        runCatching { record(t) }
        if (t.status == SessionStatus.COMPLETED) {
            val next = if (cfg.offerBreakOnCompletion) " Take a ${cfg.breakMin}-minute break." else " Back to Normal Mode."
            Notifier.alert(app, 2001, "Study session complete", "${t.durationMs / 60_000} minutes done.$next")
        }
        return t
    }

    override suspend fun requestCancel() { current()?.let { dao.upsertSession(SessionEngine.requestCancel(it, Platform.clock(app)).toEntity()) } }
    override suspend fun withdrawCancel() { current()?.let { dao.upsertSession(SessionEngine.withdrawCancel(it).toEntity()) } }

    /** [recoveryAuthorized] must only be true after the rate-limited PIN check succeeded. */
    override suspend fun cancel(recoveryAuthorized: Boolean): CancelResult {
        val cur = tick() ?: return CancelResult.Denied(DenyReason.NOT_ACTIVE)
        val r = SessionEngine.cancel(cur, Platform.clock(app), recoveryAuthorized, cfg.toSessionConfig())
        if (r is CancelResult.Cancelled) { dao.upsertSession(r.snapshot.toEntity()); record(r.snapshot) }
        return r
    }
}
