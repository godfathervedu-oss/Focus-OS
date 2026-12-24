package dev.focusos.engine

import dev.focusos.FocusApp
import dev.focusos.core.Mode
import dev.focusos.data.Cfg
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
class SessionController(private val app: FocusApp) {
    private val dao get() = app.database.dao()
    private val cfg get() = app.settings.cfg.value

    suspend fun current(): SessionSnapshot? = dao.latestSession()?.toSnapshot()

    /** Returns an error message, or null on success. */
    suspend fun start(mode: Mode, minutes: Int): String? {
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
    suspend fun tick(): SessionSnapshot? {
        val cur = current() ?: return null
        if (cur.status != SessionStatus.ACTIVE) return cur
        val t = SessionEngine.tick(cur, Platform.clock(app))
        dao.upsertSession(t.toEntity())
        if (t.status == SessionStatus.COMPLETED) {
            Notifier.alert(app, 2001, "Study session complete", "${t.durationMs / 60_000} minutes done. Back to Normal Mode.")
        }
        return t
    }

    suspend fun requestCancel() { current()?.let { dao.upsertSession(SessionEngine.requestCancel(it, Platform.clock(app)).toEntity()) } }
    suspend fun withdrawCancel() { current()?.let { dao.upsertSession(SessionEngine.withdrawCancel(it).toEntity()) } }

    suspend fun cancel(pin: String?): CancelResult {
        val cur = current() ?: return CancelResult.Denied(DenyReason.NOT_ACTIVE)
        val c = cfg
        val authorized = !pin.isNullOrEmpty() && PinHasher.verify(pin, c.pinSalt, c.pinHash)
        val r = SessionEngine.cancel(cur, Platform.clock(app), authorized, c.toSessionConfig())
        if (r is CancelResult.Cancelled) dao.upsertSession(r.snapshot.toEntity())
        return r
    }
}
