package dev.focusos.config

import dev.focusos.session.Clock
import kotlin.system.exitProcess

private var failures = 0
private var passes = 0
private fun test(name: String, body: () -> Unit) {
    try { body(); passes++; println("PASS  $name") }
    catch (t: Throwable) { failures++; println("FAIL  $name -> ${t.message}") }
}
private fun eq(a: Any?, b: Any?) { if (a != b) error("expected <$b> but was <$a>") }
private const val M = 60_000L
private fun at(ms: Long, boot: Int = 1) = Clock(1_000_000 + ms, ms, boot)

fun main() {
    test("prefs survive an encode/decode round trip (persistence)") {
        val p = Prefs(name = "Vedu", onboarded = true, theme = ThemeChoice.LIGHT, aiWindows = listOf(TimeWindow(60, 120), TimeWindow(1300, 30)),
            approvedAi = emptySet(), browserBlock = "a.com\nb.com", sessionMin = 45)
        eq(PrefsCodec.decode(PrefsCodec.encode(p)), p)
    }
    test("decode tolerates garbage and clamps ranges") {
        val p = PrefsCodec.decode(mapOf("selfMinMin" to "10", "selfStretchMin" to "999", "aiDailyMin" to "x", "maxEmergencyWaitMin" to "9999", "theme" to "PINK"))
        eq(p.selfMinMin, 240); eq(p.selfStretchMin, 360); eq(p.aiDailyMin, 45); eq(p.maxEmergencyWaitMin, 60); eq(p.theme, ThemeChoice.DARK)
    }
    test("v0.2 settings keys carry over") {
        val p = PrefsCodec.decode(mapOf("resetHour" to "4", "ytBlockHome" to "false", "browserAllow" to "x.org"))
        eq(p.resetHour, 4); eq(p.ytBlockHome, false); eq(p.browserAllow, "x.org"); eq(p.onboarded, false)
    }
    test("loosening is detected, tightening and cosmetics are not") {
        val d = Prefs()
        for (loose in listOf(d.copy(aiDailyMin = 60), d.copy(aiWindows = listOf(TimeWindow(0, 1440))), d.copy(approvedAi = d.approvedAi + "claude"),
            d.copy(ytBlockShorts = false), d.copy(browserAllow = ""), d.copy(dailyTargetMin = 240), d.copy(maxEmergencyWaitMin = 1)))
            eq(PrefsProtection.isLoosening(d, loose), true)
        for (ok in listOf(d.copy(aiDailyMin = 30), d.copy(theme = ThemeChoice.LIGHT), d.copy(name = "A"), d.copy(browserBlock = "x.com"),
            d.copy(aiWindows = listOf(TimeWindow(600, 700))), d.copy(grayscale = true)))
            eq(PrefsProtection.isLoosening(d, ok), false)
    }

    test("PIN setup stores only hashes and returns a recovery code once") {
        val (r, out) = AdminSecurity.create(AdminRecord(), "2580", "2580")
        eq(out.first, AuthResult.Ok); eq(out.second!!.length, 14); eq(r.pinHash.contains("2580"), false); eq(r.hasPin, true)
        eq(AdminSecurity.create(r, "1111", "1111").second.first is AuthResult.Invalid, true)
        eq(AdminSecurity.create(AdminRecord(), "12", "12").second.first is AuthResult.Invalid, true)
        eq(AdminSecurity.create(AdminRecord(), "1234", "4321").second.first is AuthResult.Invalid, true)
    }
    val base = AdminSecurity.create(AdminRecord(), "2580", "2580")
    test("PIN change needs the old PIN and takes effect immediately") {
        val (same, bad) = AdminSecurity.change(base.first, "0000", "9999", "9999", at(0))
        eq(bad, AuthResult.Wrong(4)); eq(AdminSecurity.verify(same, "2580", at(1)).second, AuthResult.Ok)
        val (next, ok) = AdminSecurity.change(base.first, "2580", "9999", "9999", at(0))
        eq(ok, AuthResult.Ok); eq(AdminSecurity.verify(next, "9999", at(0)).second, AuthResult.Ok)
        eq(AdminSecurity.verify(next, "2580", at(0)).second, AuthResult.Wrong(4))
    }
    test("five failures lock out; wall-clock changes don't skip it; it expires and then doubles") {
        var r = base.first
        repeat(5) { r = AdminSecurity.verify(r, "0000", at(0)).first }
        eq(AdminSecurity.verify(r, "2580", at(1000)).second, AuthResult.LockedOut(29_000))
        eq(AdminSecurity.lockRemainingMs(r, Clock(999_999_999, 1000, 1)), 29_000L)
        eq(AdminSecurity.verify(r, "0000", at(31_000)).second, AuthResult.LockedOut(60_000))
        eq(AdminSecurity.verify(r, "2580", at(31_000)).second, AuthResult.Ok)
    }
    test("lockout is capped at 15 minutes") {
        var r = base.first; var t = 0L; var last = 0L
        repeat(20) { val (n, res) = AdminSecurity.verify(r, "0000", at(t)); r = n; if (res is AuthResult.LockedOut) last = res.waitMs; t += 16 * M }
        eq(last, 15 * M)
    }
    test("recovery code resets a forgotten PIN; wrong code does not") {
        val code = base.second.second!!
        eq(AdminSecurity.recover(base.first, "AAAA-AAAA-AAAA", "7777", "7777", at(0)).second, AuthResult.Wrong(4))
        val (r, res) = AdminSecurity.recover(base.first, code.lowercase().replace("-", " "), "7777", "7777", at(0))
        eq(res, AuthResult.Ok); eq(AdminSecurity.verify(r, "7777", at(0)).second, AuthResult.Ok)
    }

    test("AI time and communication time are not self-study") {
        val s = SessionRecord(0, studyMs = 60 * M, breakMs = 5 * M, aiMs = 20 * M, commMs = 5 * M)
        eq(s.selfMs, 30 * M)
        eq(SessionRecord(0, 10 * M, aiMs = 30 * M).selfMs, 0L)
    }
    test("sessions group into days and unmeasured days are flagged") {
        val d = Accountability.days(listOf(SessionRecord(5, 10 * M), SessionRecord(105, 20 * M, measured = false)), listOf(0, 100))
        eq(d.map { it.studyMs }, listOf(10 * M, 20 * M)); eq(d.map { it.measured }, listOf(true, false))
    }
    test("target states and the missed day rule") {
        val p = Prefs(onboarded = true, onboardedAtMs = 50)
        eq(Accountability.state(0, p, false), TargetState.NOT_STARTED)
        eq(Accountability.state(241 * M, p, false), TargetState.MINIMUM_MET)
        eq(Accountability.state(360 * M, p, true), TargetState.STRETCH_MET)
        eq(Accountability.missedDay(DayTotals(100, selfMs = M), p), true)
        eq(Accountability.missedDay(DayTotals(0, selfMs = M), p), false)                              // before setup
        eq(Accountability.missedDay(DayTotals(100, selfMs = M), p.copy(parentReviewedDayMs = 100)), false)
    }
    test("break time is capped at the break length") {
        eq(Accountability.breakMs(5 * M, null, 30 * M, 10 * M), 5 * M)
        eq(Accountability.breakMs(5 * M, 20 * M, 24 * M, 10 * M), 9 * M)
        eq(Accountability.breakMs(0, 20 * M, 90 * M, 10 * M), 10 * M)
    }
    test("AI hours and daily allowance, including overnight windows") {
        val p = Prefs(aiDailyMin = 30, aiWindows = listOf(TimeWindow(1320, 60)))
        eq(AiRules.status(p, 600, 0).gate, AiGate.OUTSIDE_HOURS)
        eq(AiRules.status(p, 30, 10 * M), AiStatus(AiGate.OPEN, 20 * M))
        eq(AiRules.status(p, 1400, 30 * M).gate, AiGate.ALLOWANCE_USED)
    }
    test("default AI policy approves ChatGPT, AI Mode and Gemini only") {
        eq(AiCatalog.SERVICES.filter { it.id in Prefs().approvedAi }.map { it.name }, listOf("ChatGPT", "Google AI Mode", "Gemini"))
        eq("claude.ai" in AiCatalog.blockedDomains(Prefs()), true); eq("aistudio.google.com" in AiCatalog.blockedDomains(Prefs()), true)
        eq("chatgpt.com" in AiCatalog.blockedDomains(Prefs()), false)
    }
    test("enforcement is never reported active without permission and a connected service") {
        eq(EnforcementStatus.of(false, true, true), Enforcement.PERMISSION_MISSING)
        eq(EnforcementStatus.of(true, true, false), Enforcement.PERMISSION_MISSING)
        eq(EnforcementStatus.of(true, false, true), Enforcement.SERVICE_NOT_RUNNING)
        eq(EnforcementStatus.of(true, true, true), Enforcement.BEST_EFFORT_ON)
    }
    test("custom categories and clock parsing") {
        val p = Categories.addCustom(Prefs(), " Coaching ")!!
        eq(Categories.custom(p), listOf("Coaching")); eq(Categories.addCustom(p, "coaching"), null); eq(Categories.addCustom(p, "Games"), null)
        eq(Hhmm.parse("7:05"), 425); eq(Hhmm.parse("24:00"), null); eq(Hhmm.format(425), "07:05")
    }
    test("YouTube link states") {
        val keys = setOf(dev.focusos.guards.ChannelUrlParser.parse("youtube.com/@physics")!!.key,
            dev.focusos.guards.ChannelUrlParser.parse("https://www.youtube.com/playlist?list=PL1234567890abc")!!.key)
        eq(YouTubeCheck.classify("youtube.com/@physics", keys), VideoState.APPROVED_CHANNEL)
        eq(YouTubeCheck.classify("https://www.youtube.com/playlist?list=PL1234567890abc", keys), VideoState.APPROVED_PLAYLIST)
        eq(YouTubeCheck.classify("youtube.com/@gaming", keys), VideoState.UNAPPROVED_CHANNEL)
        eq(YouTubeCheck.classify("https://youtube.com/shorts/abc123", keys), VideoState.SHORTS_BLOCKED)
        eq(YouTubeCheck.classify("https://www.youtube.com/watch?v=abc", keys), VideoState.UNAVAILABLE)
        eq(YouTubeCheck.classify("example.com/x", keys), VideoState.UNRECOGNISED)
    }
    println("\n$passes passed, $failures failed")
    if (failures > 0) exitProcess(1)
}
