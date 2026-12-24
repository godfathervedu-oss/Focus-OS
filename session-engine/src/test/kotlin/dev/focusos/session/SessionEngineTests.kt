package dev.focusos.session

import dev.focusos.core.Mode
import kotlin.system.exitProcess

private var failures = 0
private var passes = 0
private fun test(name: String, body: () -> Unit) {
    try { body(); passes++; println("PASS  $name") }
    catch (t: Throwable) { failures++; println("FAIL  $name -> ${t.message}") }
}
private fun eq(a: Any?, b: Any?, msg: String = "") { if (a != b) error("expected <$b> but was <$a> $msg") }

private const val M = 60_000L
private fun clock(wall: Long, elapsed: Long, boot: Int = 1) = Clock(wall, elapsed, boot)
private val T0 = 1_700_000_000_000L

fun main() {
    test("T03 manual start: Standard 45 min, ACTIVE, full time remaining") {
        val s = SessionEngine.start("a", Mode.STUDY_STANDARD, 45 * M, clock(T0, 1000))
        eq(s.status, SessionStatus.ACTIVE); eq(SessionEngine.remainingMs(s, clock(T0, 1000)), 45 * M)
        eq(SessionEngine.effectiveMode(s, clock(T0, 1000)), Mode.STUDY_STANDARD)
    }
    test("start rejects Normal mode and out-of-range durations") {
        for (bad in listOf<() -> Unit>(
            { SessionEngine.start("a", Mode.NORMAL, 30 * M, clock(T0, 0)) },
            { SessionEngine.start("a", Mode.STUDY_STANDARD, 1 * M, clock(T0, 0)) },
            { SessionEngine.start("a", Mode.STUDY_STANDARD, 13 * 60 * M, clock(T0, 0)) }))
            try { bad(); error("should have thrown") } catch (e: IllegalArgumentException) { }
    }
    test("T04 countdown follows elapsedRealtime") {
        val s = SessionEngine.start("a", Mode.STUDY_STANDARD, 60 * M, clock(T0, 5_000))
        eq(SessionEngine.remainingMs(s, clock(T0 + 10 * M, 5_000 + 10 * M)), 50 * M)
    }
    test("wall clock changes within a boot do NOT extend or shorten the session") {
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 60 * M, clock(T0, 0))
        eq(SessionEngine.remainingMs(s, clock(T0 - 5 * 3600_000L, 10 * M)), 50 * M, "clock set back")
        eq(SessionEngine.remainingMs(s, clock(T0 + 5 * 3600_000L, 10 * M)), 50 * M, "clock set forward")
    }
    test("T11 process death: restoring the persisted snapshot gives the same remaining time") {
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 60 * M, clock(T0, 0))
        val saved = SessionEngine.checkpoint(s, clock(T0 + 20 * M, 20 * M))      // periodic checkpoint
        val restored = saved.copy()                                               // "reload from DB"
        eq(SessionEngine.remainingMs(restored, clock(T0 + 25 * M, 25 * M)), 35 * M)
        eq(SessionEngine.effectiveMode(restored, clock(T0 + 25 * M, 25 * M)), Mode.STUDY_MAXIMUM)
    }
    test("T12 reboot: remaining recovered from wall-clock gap since last checkpoint") {
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 60 * M, clock(T0, 0, boot = 7))
        val saved = SessionEngine.checkpoint(s, clock(T0 + 20 * M, 20 * M, 7))
        // reboot: elapsedRealtime restarts near 0, bootId changes; 5 minutes passed
        val after = clock(T0 + 25 * M, 30_000, boot = 8)
        eq(SessionEngine.remainingMs(saved, after), 35 * M)
        val re = SessionEngine.tick(saved, after)
        eq(re.bootId, 8); eq(re.consumedMs, 25 * M); eq(re.status, SessionStatus.ACTIVE)
        eq(SessionEngine.effectiveMode(re, clock(T0 + 26 * M, 30_000 + M, 8)), Mode.STUDY_MAXIMUM)
    }
    test("reboot + wall clock set BACK never extends the session (no negative gap)") {
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 60 * M, clock(T0, 0, 1))
        val saved = SessionEngine.checkpoint(s, clock(T0 + 20 * M, 20 * M, 1))
        eq(SessionEngine.remainingMs(saved, clock(T0 - 3600_000L, 1000, 2)), 40 * M)
    }
    test("T13/T14 expiry: COMPLETED and automatically back to Normal; stays Normal") {
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 30 * M, clock(T0, 0))
        val end = clock(T0 + 30 * M, 30 * M)
        eq(SessionEngine.effectiveMode(s, end), Mode.NORMAL, "even before tick persisted")
        val done = SessionEngine.tick(s, end)
        eq(done.status, SessionStatus.COMPLETED); eq(done.endedWallMs, T0 + 30 * M)
        eq(SessionEngine.effectiveMode(done, clock(T0 + 99 * M, 99 * M)), Mode.NORMAL)
        eq(SessionEngine.remainingMs(done, end), 0L)
    }
    test("session that expired while the phone was off completes on recovery") {
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 30 * M, clock(T0, 0, 1))
        val done = SessionEngine.tick(s, clock(T0 + 5 * 3600_000L, 1000, 2))
        eq(done.status, SessionStatus.COMPLETED); eq(done.consumedMs, 30 * M)
    }
    test("Maximum blocks policy edits; Standard and no-session allow them") {
        val now = clock(T0, 0)
        eq(SessionEngine.canEditPolicies(SessionEngine.start("a", Mode.STUDY_MAXIMUM, 30 * M, now), now), false)
        eq(SessionEngine.canEditPolicies(SessionEngine.start("a", Mode.STUDY_STANDARD, 30 * M, now), now), true)
        eq(SessionEngine.canEditPolicies(null, now), true)
    }
    test("Standard cancel needs a request and a cooldown") {
        val s = SessionEngine.start("a", Mode.STUDY_STANDARD, 60 * M, clock(T0, 0))
        eq((SessionEngine.cancel(s, clock(T0, 10)) as CancelResult.Denied).reason, DenyReason.NOT_REQUESTED)
        val req = SessionEngine.requestCancel(s, clock(T0 + M, M))
        val early = SessionEngine.cancel(req, clock(T0 + M + 20_000, M + 20_000)) as CancelResult.Denied
        eq(early.reason, DenyReason.COOLDOWN_PENDING); eq(early.waitMs, 40_000L)
        val ok = SessionEngine.cancel(req, clock(T0 + 2 * M + 1, 2 * M + 1)) as CancelResult.Cancelled
        eq(ok.snapshot.status, SessionStatus.CANCELLED); eq(ok.via, CancelPath.STANDARD_COOLDOWN)
        eq(SessionEngine.effectiveMode(ok.snapshot, clock(T0 + 3 * M, 3 * M)), Mode.NORMAL)
    }
    test("Maximum: casual cancel denied; emergency release only after the long delay; never permanent") {
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 180 * M, clock(T0, 0))
        val req = SessionEngine.requestCancel(s, clock(T0 + M, M))
        val d = SessionEngine.cancel(req, clock(T0 + 10 * M, 10 * M)) as CancelResult.Denied
        eq(d.reason, DenyReason.COOLDOWN_PENDING); eq(d.waitMs, 6 * M)
        val ok = SessionEngine.cancel(req, clock(T0 + 16 * M, 16 * M)) as CancelResult.Cancelled
        eq(ok.via, CancelPath.MAXIMUM_EMERGENCY_RELEASE)
    }
    test("Maximum: trusted-person recovery auth cancels immediately; withdraw resets the request") {
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 180 * M, clock(T0, 0))
        val ok = SessionEngine.cancel(s, clock(T0 + M, M), recoveryAuthorized = true) as CancelResult.Cancelled
        eq(ok.via, CancelPath.RECOVERY_AUTH)
        val req = SessionEngine.requestCancel(s, clock(T0 + M, M))
        eq(SessionEngine.withdrawCancel(req).cancelRequestedAtConsumedMs, null)
    }
    test("cancel wait is measured in session time, so a reboot does not reset or skip it") {
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 180 * M, clock(T0, 0, 1))
        val req = SessionEngine.requestCancel(s, clock(T0 + M, M, 1))
        val d = SessionEngine.cancel(req, clock(T0 + 6 * M, 20_000, 2)) as CancelResult.Denied   // rebooted, 5 min later
        eq(d.waitMs, 10 * M)
    }
    test("Discord-style allowance usage accumulates per package in the snapshot") {
        var s = SessionEngine.start("a", Mode.STUDY_STANDARD, 60 * M, clock(T0, 0))
        s = SessionEngine.recordAllowanceUsage(s, "com.discord", 2 * M)
        s = SessionEngine.recordAllowanceUsage(s, "com.discord", 3 * M)
        eq(s.allowanceUsedMs["com.discord"], 5 * M)
    }
    test("ended sessions cannot be cancelled again and ignore later ticks") {
        val s = SessionEngine.start("a", Mode.STUDY_STANDARD, 30 * M, clock(T0, 0))
        val done = SessionEngine.tick(s, clock(T0 + 31 * M, 31 * M))
        eq((SessionEngine.cancel(done, clock(T0 + 40 * M, 40 * M), true) as CancelResult.Denied).reason, DenyReason.NOT_ACTIVE)
        eq(SessionEngine.tick(done, clock(T0 + 90 * M, 90 * M)), done)
    }


    test("PIN: hash/verify, wrong PIN rejected, salts differ, format rules") {
        val salt = PinHasher.newSaltHex(); val h = PinHasher.hashHex("4821", salt)
        eq(PinHasher.verify("4821", salt, h), true); eq(PinHasher.verify("4822", salt, h), false)
        eq(PinHasher.verify("4821", "", ""), false)
        eq(PinHasher.newSaltHex() != salt, true)
        eq(PinHasher.isValidPin("123"), false); eq(PinHasher.isValidPin("12ab"), false); eq(PinHasher.isValidPin("123456"), true)
        eq(h.contains("4821"), false)
    }
    test("PIN: correct PIN drives recovery cancel in Maximum; wrong PIN does not") {
        val salt = PinHasher.newSaltHex(); val h = PinHasher.hashHex("9090", salt)
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 180 * M, clock(T0, 0))
        eq(SessionEngine.cancel(s, clock(T0 + M, M), PinHasher.verify("1111", salt, h)) is CancelResult.Denied, true)
        eq(SessionEngine.cancel(s, clock(T0 + M, M), PinHasher.verify("9090", salt, h)) is CancelResult.Cancelled, true)
    }
    test("custom config: cooldowns come from settings") {
        val cfg = SessionConfig(standardCancelCooldownMs = 5_000, maximumEmergencyDelayMs = 2 * M)
        val s = SessionEngine.start("a", Mode.STUDY_MAXIMUM, 60 * M, clock(T0, 0), cfg = cfg)
        val req = SessionEngine.requestCancel(s, clock(T0, 0))
        eq(SessionEngine.cancel(req, clock(T0 + 2 * M, 2 * M), cfg = cfg) is CancelResult.Cancelled, true)
    }

    println("\n$passes passed, $failures failed")
    if (failures > 0) exitProcess(1)
}
