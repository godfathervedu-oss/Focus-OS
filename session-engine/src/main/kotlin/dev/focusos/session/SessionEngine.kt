package dev.focusos.session

import dev.focusos.core.Mode

enum class SessionStatus { ACTIVE, COMPLETED, CANCELLED }

/** Three clocks read at one instant. bootId = Settings.Global.BOOT_COUNT on Android. */
data class Clock(val wallMs: Long, val elapsedMs: Long, val bootId: Int)

/**
 * Persisted session record. We never persist "remaining"; we persist how much was CONSUMED at a
 * checkpoint plus the clocks at that checkpoint, and derive the rest:
 *  - same boot  -> elapsedRealtime delta (immune to the user changing the wall clock)
 *  - after reboot -> wall-clock delta since checkpoint, clamped at >= 0 (setting the clock back never extends)
 */
data class SessionSnapshot(
    val id: String,
    val mode: Mode,
    val durationMs: Long,
    val startWallMs: Long,
    val consumedMs: Long,
    val checkpointWallMs: Long,
    val checkpointElapsedMs: Long,
    val bootId: Int,
    val status: SessionStatus = SessionStatus.ACTIVE,
    val policyVersion: Int = 1,
    val allowanceUsedMs: Map<String, Long> = emptyMap(),
    val cancelRequestedAtConsumedMs: Long? = null,
    val endedWallMs: Long? = null,
)

data class SessionConfig(
    val minDurationMs: Long = 5 * 60_000L,
    val maxDurationMs: Long = 12 * 3_600_000L,
    /** Standard mode: how long after requesting cancel before it takes effect. */
    val standardCancelCooldownMs: Long = 60_000L,
    /** Maximum mode: emergency release delay. Never permanent lock-in. */
    val maximumEmergencyDelayMs: Long = 15 * 60_000L,
)

enum class CancelPath { STANDARD_COOLDOWN, MAXIMUM_EMERGENCY_RELEASE, RECOVERY_AUTH }
enum class DenyReason { NOT_ACTIVE, NOT_REQUESTED, COOLDOWN_PENDING }

sealed interface CancelResult {
    data class Cancelled(val snapshot: SessionSnapshot, val via: CancelPath) : CancelResult
    data class Denied(val reason: DenyReason, val waitMs: Long = 0) : CancelResult
}

object SessionEngine {

    fun start(id: String, mode: Mode, durationMs: Long, now: Clock,
              policyVersion: Int = 1, cfg: SessionConfig = SessionConfig()): SessionSnapshot {
        require(mode.isStudy) { "A session must be a Study mode" }
        require(durationMs in cfg.minDurationMs..cfg.maxDurationMs) { "Duration out of range" }
        return SessionSnapshot(
            id = id, mode = mode, durationMs = durationMs, startWallMs = now.wallMs,
            consumedMs = 0, checkpointWallMs = now.wallMs, checkpointElapsedMs = now.elapsedMs,
            bootId = now.bootId, policyVersion = policyVersion,
        )
    }

    fun consumedMs(s: SessionSnapshot, now: Clock): Long {
        if (s.status != SessionStatus.ACTIVE) return s.consumedMs
        val delta = if (now.bootId == s.bootId && now.elapsedMs >= s.checkpointElapsedMs)
            now.elapsedMs - s.checkpointElapsedMs
        else maxOf(0L, now.wallMs - s.checkpointWallMs)
        return minOf(s.durationMs, s.consumedMs + delta)
    }

    fun remainingMs(s: SessionSnapshot, now: Clock): Long =
        if (s.status == SessionStatus.ACTIVE) s.durationMs - consumedMs(s, now) else 0L

    /** Fold elapsed time into the record. Call every ~30 s, on boot, and before any state change; persist the result. */
    fun checkpoint(s: SessionSnapshot, now: Clock): SessionSnapshot =
        if (s.status != SessionStatus.ACTIVE) s
        else s.copy(consumedMs = consumedMs(s, now), checkpointWallMs = now.wallMs,
            checkpointElapsedMs = now.elapsedMs, bootId = now.bootId)

    /** Checkpoint + complete when time is up. This is also the crash/reboot recovery routine. */
    fun tick(s: SessionSnapshot, now: Clock): SessionSnapshot {
        val c = checkpoint(s, now)
        return if (c.status == SessionStatus.ACTIVE && c.consumedMs >= c.durationMs)
            c.copy(status = SessionStatus.COMPLETED, endedWallMs = now.wallMs) else c
    }

    /** The mode enforcement should use right now. Expired/ended/absent session => NORMAL automatically. */
    fun effectiveMode(s: SessionSnapshot?, now: Clock): Mode =
        if (s != null && s.status == SessionStatus.ACTIVE && remainingMs(s, now) > 0) s.mode else Mode.NORMAL

    fun canEditPolicies(s: SessionSnapshot?, now: Clock): Boolean =
        effectiveMode(s, now) != Mode.STUDY_MAXIMUM

    fun recordAllowanceUsage(s: SessionSnapshot, pkg: String, deltaMs: Long): SessionSnapshot =
        s.copy(allowanceUsedMs = s.allowanceUsedMs + (pkg to ((s.allowanceUsedMs[pkg] ?: 0L) + deltaMs)))

    fun requestCancel(s: SessionSnapshot, now: Clock): SessionSnapshot {
        val t = tick(s, now)
        return if (t.status == SessionStatus.ACTIVE && t.cancelRequestedAtConsumedMs == null)
            t.copy(cancelRequestedAtConsumedMs = t.consumedMs) else t
    }

    fun withdrawCancel(s: SessionSnapshot): SessionSnapshot = s.copy(cancelRequestedAtConsumedMs = null)

    /**
     * recoveryAuthorized = the caller verified the trusted-person recovery PIN (salted hash check lives in the app layer).
     * Standard: cancel after a short cooldown. Maximum: only after the emergency delay, or with recovery auth.
     */
    fun cancel(s: SessionSnapshot, now: Clock, recoveryAuthorized: Boolean = false,
               cfg: SessionConfig = SessionConfig()): CancelResult {
        val t = tick(s, now)
        if (t.status != SessionStatus.ACTIVE) return CancelResult.Denied(DenyReason.NOT_ACTIVE)
        fun done(path: CancelPath) = CancelResult.Cancelled(
            t.copy(status = SessionStatus.CANCELLED, endedWallMs = now.wallMs), path)
        if (recoveryAuthorized) return done(CancelPath.RECOVERY_AUTH)
        val req = t.cancelRequestedAtConsumedMs ?: return CancelResult.Denied(DenyReason.NOT_REQUESTED)
        val max = t.mode == Mode.STUDY_MAXIMUM
        val needed = if (max) cfg.maximumEmergencyDelayMs else cfg.standardCancelCooldownMs
        val waited = t.consumedMs - req
        return if (waited >= needed)
            done(if (max) CancelPath.MAXIMUM_EMERGENCY_RELEASE else CancelPath.STANDARD_COOLDOWN)
        else CancelResult.Denied(DenyReason.COOLDOWN_PENDING, needed - waited)
    }
}
