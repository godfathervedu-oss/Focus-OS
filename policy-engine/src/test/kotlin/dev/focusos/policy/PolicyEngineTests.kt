package dev.focusos.policy

import dev.focusos.core.*
import kotlin.system.exitProcess

private var failures = 0
private var passes = 0
private fun test(name: String, body: () -> Unit) {
    try { body(); passes++; println("PASS  $name") }
    catch (t: Throwable) { failures++; println("FAIL  $name -> ${t.message}") }
}
private fun eq(a: Any?, b: Any?, msg: String = "") { if (a != b) error("expected <$b> but was <$a> $msg") }

private const val M = 60_000L
private fun pol(pkg: String, label: String = pkg) = SeedCatalog.suggest(pkg, label) ?: error("no seed for $pkg")
private fun ctx(mode: Mode, today: Map<String, Long> = emptyMap(), session: Map<String, Long> = emptyMap(),
                temp: Map<String, Long> = emptyMap(), now: Long = 0) =
    PolicyContext(mode, todayUsageMs = today, sessionUsageMs = session, temporaryBlocks = temp, nowMs = now)

fun main() {
    // matrix #1
    test("T01 normal: limit reached blocks, remaining 0") {
        val ig = pol("com.instagram.android")
        val ok = PolicyEngine.decide(ig.packageName, ig, ctx(Mode.NORMAL, today = mapOf(ig.packageName to 5 * M)))
        eq(ok.verdict, Verdict.ALLOW_TIMED); eq(ok.remainingMs, 15 * M)
        val blocked = PolicyEngine.decide(ig.packageName, ig, ctx(Mode.NORMAL, today = mapOf(ig.packageName to 20 * M)))
        eq(blocked.verdict, Verdict.BLOCK); eq(blocked.reason, Reason.NORMAL_LIMIT_REACHED); eq(blocked.remainingMs, 0L)
    }
    // matrix #2 (policy side: edited limit takes effect immediately)
    test("T02 normal: edited limit is honoured immediately") {
        val ig = pol("com.instagram.android")
        val used = mapOf(ig.packageName to 20 * M)
        eq(PolicyEngine.decide(ig.packageName, ig, ctx(Mode.NORMAL, today = used)).verdict, Verdict.BLOCK)
        val edited = ig.copy(normalDailyLimitMs = 40 * M)
        eq(PolicyEngine.decide(ig.packageName, edited, ctx(Mode.NORMAL, today = used)).verdict, Verdict.ALLOW_TIMED)
    }
    // matrix #5
    test("T05 WhatsApp unrestricted in Study even with exhausted Normal limit") {
        val wa = pol("com.whatsapp").copy(normalLimitEnabled = true, normalDailyLimitMs = 1 * M)
        val used = mapOf(wa.packageName to 600 * M)
        for (mode in listOf(Mode.STUDY_STANDARD, Mode.STUDY_MAXIMUM)) {
            val d = PolicyEngine.decide(wa.packageName, wa, ctx(mode, today = used, session = used))
            eq(d.verdict, Verdict.ALLOW); eq(d.reason, Reason.UNRESTRICTED_EXCEPTION)
        }
        // Normal mode: the user's optional limit still applies to WhatsApp
        eq(PolicyEngine.decide(wa.packageName, wa, ctx(Mode.NORMAL, today = used)).verdict, Verdict.BLOCK)
        // ...and by default there is no limit
        eq(PolicyEngine.decide("com.whatsapp", pol("com.whatsapp"), ctx(Mode.NORMAL, today = used)).verdict, Verdict.ALLOW)
    }
    // matrix #6
    test("T06 essential apps bypass exhausted limits (Normal and Study)") {
        val clock = pol("com.sec.android.app.clockpackage").copy(normalLimitEnabled = true, normalDailyLimitMs = 1 * M)
        val used = mapOf(clock.packageName to 999 * M)
        for (mode in Mode.values()) eq(PolicyEngine.decide(clock.packageName, clock, ctx(mode, today = used)).verdict, Verdict.ALLOW, "$mode")
    }
    test("T06b essential beats an explicit Study BLOCK (priority 2 over 3)") {
        val c = pol("com.sec.android.app.camera").copy(studyPermission = StudyPermission.BLOCK)
        eq(PolicyEngine.decide(c.packageName, c, ctx(Mode.STUDY_MAXIMUM)).verdict, Verdict.ALLOW)
    }
    // matrix #7
    test("T07 Discord: 5-min study allowance expires and stays blocked") {
        val d = pol("com.discord")
        eq(d.studyAllowanceMs, 5 * M)
        val a = PolicyEngine.decide(d.packageName, d, ctx(Mode.STUDY_STANDARD, session = mapOf(d.packageName to 2 * M)))
        eq(a.verdict, Verdict.ALLOW_TIMED); eq(a.remainingMs, 3 * M)
        val b = PolicyEngine.decide(d.packageName, d, ctx(Mode.STUDY_STANDARD, session = mapOf(d.packageName to 5 * M)))
        eq(b.verdict, Verdict.BLOCK); eq(b.reason, Reason.STUDY_ALLOWANCE_EXHAUSTED); eq(b.remainingMs, 0L)
        val c = PolicyEngine.decide(d.packageName, d, ctx(Mode.STUDY_STANDARD, session = mapOf(d.packageName to 50 * M)))
        eq(c.verdict, Verdict.BLOCK)
    }
    test("T07b study allowance ignores Normal daily usage; Normal ignores session usage") {
        val d = pol("com.discord")
        eq(PolicyEngine.decide(d.packageName, d, ctx(Mode.STUDY_STANDARD, today = mapOf(d.packageName to 999 * M))).verdict, Verdict.ALLOW_TIMED)
        eq(PolicyEngine.decide(d.packageName, d, ctx(Mode.NORMAL, session = mapOf(d.packageName to 999 * M))).verdict, Verdict.ALLOW_TIMED)
    }
    // matrix #8
    test("T08 Instagram/Reddit/X/Threads blocked in both study modes") {
        for (pkg in listOf("com.instagram.android", "com.reddit.frontpage", "com.twitter.android", "com.instagram.barcelona"))
            for (mode in listOf(Mode.STUDY_STANDARD, Mode.STUDY_MAXIMUM))
                eq(PolicyEngine.decide(pkg, pol(pkg), ctx(mode)).verdict, Verdict.BLOCK, "$pkg $mode")
    }
    // matrix #9
    test("T09 unknown / unclassified app blocked in Study, pending approval; allowed in Normal") {
        val s = PolicyEngine.decide("com.random.new", null, ctx(Mode.STUDY_STANDARD))
        eq(s.verdict, Verdict.BLOCK); eq(s.reason, Reason.STUDY_UNKNOWN_APP); eq(s.pendingApproval, true)
        val unclassified = AppPolicy("com.random.new")
        eq(PolicyEngine.decide("com.random.new", unclassified, ctx(Mode.STUDY_MAXIMUM)).verdict, Verdict.BLOCK)
        eq(PolicyEngine.decide("com.random.new", null, ctx(Mode.NORMAL)).verdict, Verdict.ALLOW)
        // once the user approves it, it works
        val approved = unclassified.copy(classified = true, category = AppCategory.STUDY)
        eq(PolicyEngine.decide("com.random.new", approved, ctx(Mode.STUDY_STANDARD)).verdict, Verdict.ALLOW)
    }
    // matrix #10
    test("T10 approved study apps stay available; YouTube carries its guard only in Study") {
        val yt = pol("com.google.android.youtube")
        val s = PolicyEngine.decide(yt.packageName, yt, ctx(Mode.STUDY_MAXIMUM, today = mapOf(yt.packageName to 999 * M)))
        eq(s.verdict, Verdict.ALLOW, "study overrides exhausted Normal limit"); eq(s.guard, GuardType.YOUTUBE)
        eq(PolicyEngine.decide(yt.packageName, yt, ctx(Mode.NORMAL, today = mapOf(yt.packageName to 999 * M))).verdict, Verdict.BLOCK)
        for (pkg in listOf("com.openai.chatgpt", "com.google.android.apps.bard", "com.google.android.googlequicksearchbox"))
            eq(PolicyEngine.decide(pkg, pol(pkg), ctx(Mode.STUDY_MAXIMUM)).verdict, Verdict.ALLOW, pkg)
    }
    test("AI Guard: Claude/Kimi/Grok/DeepSeek blocked by default; user override allows") {
        for (pkg in listOf("com.anthropic.claude", "com.moonshot.kimichat", "ai.x.grok", "com.deepseek.chat"))
            eq(PolicyEngine.decide(pkg, pol(pkg), ctx(Mode.STUDY_STANDARD)).verdict, Verdict.BLOCK, pkg)
        val grok = pol("ai.x.grok").copy(studyPermission = StudyPermission.ALLOW)
        eq(PolicyEngine.decide("ai.x.grok", grok, ctx(Mode.STUDY_STANDARD)).verdict, Verdict.ALLOW)
    }
    // matrix #18
    test("T18 emergency/critical packages never blocked, even if marked blocked or unknown") {
        for (pkg in listOf("com.android.systemui", "com.samsung.android.dialer", "com.android.emergency", "com.sec.android.app.launcher", "dev.focusos"))
            for (mode in Mode.values()) {
                eq(PolicyEngine.decide(pkg, null, ctx(mode)).verdict, Verdict.ALLOW, "$pkg $mode")
                eq(PolicyEngine.decide(pkg, AppPolicy(pkg, classified = true, studyPermission = StudyPermission.BLOCK), ctx(mode)).verdict, Verdict.ALLOW)
            }
    }
    test("Maximum locks Settings; Standard and Normal do not") {
        val st = pol("com.android.settings")
        eq(PolicyEngine.decide(st.packageName, st, ctx(Mode.STUDY_MAXIMUM)).reason, Reason.MAXIMUM_SETTINGS_LOCKED)
        eq(PolicyEngine.decide(st.packageName, st, ctx(Mode.STUDY_STANDARD)).verdict, Verdict.ALLOW)
        eq(PolicyEngine.decide(st.packageName, st, ctx(Mode.NORMAL)).verdict, Verdict.ALLOW)
    }
    test("Temporary block applies to non-essential apps only, and expires") {
        val r = pol("com.reddit.frontpage"); val w = pol("com.whatsapp")
        eq(PolicyEngine.decide(r.packageName, r, ctx(Mode.NORMAL, temp = mapOf(r.packageName to 1000L), now = 500)).reason, Reason.TEMPORARY_BLOCK)
        eq(PolicyEngine.decide(r.packageName, r, ctx(Mode.NORMAL, temp = mapOf(r.packageName to 1000L), now = 1500)).verdict, Verdict.ALLOW_TIMED)
        eq(PolicyEngine.decide(w.packageName, w, ctx(Mode.NORMAL, temp = mapOf(w.packageName to 1000L), now = 500)).verdict, Verdict.ALLOW)
    }
    test("Communication without allowance defaults to blocked in Study") {
        val c = AppPolicy("com.x.chat", classified = true, category = AppCategory.COMMUNICATION)
        eq(PolicyEngine.decide(c.packageName, c, ctx(Mode.STUDY_STANDARD)).verdict, Verdict.BLOCK)
        eq(PolicyEngine.decide(c.packageName, c.copy(studyAllowanceMs = 3 * M), ctx(Mode.STUDY_STANDARD)).verdict, Verdict.ALLOW_TIMED)
    }
    test("Maximum blocks distracting categories even when Study allows them; explicit override wins") {
        val dev = pol("x.godot", "Godot Editor").copy(studyPermission = StudyPermission.ALLOW)
        eq(PolicyEngine.decide(dev.packageName, dev, ctx(Mode.STUDY_STANDARD)).verdict, Verdict.ALLOW)
        eq(PolicyEngine.decide(dev.packageName, dev, ctx(Mode.STUDY_MAXIMUM)).verdict, Verdict.BLOCK)
        val allowed = dev.copy(maximumPermission = StudyPermission.ALLOW)
        eq(PolicyEngine.decide(dev.packageName, allowed, ctx(Mode.STUDY_MAXIMUM)).verdict, Verdict.ALLOW)
        eq(LimitEditEngine.isLoosening(dev, allowed), true)
    }
    test("AI apps follow shared hours and allowance in Study only") {
        val ai = pol("com.openai.chatgpt")
        val closed = ctx(Mode.STUDY_STANDARD).copy(aiClosed = Reason.AI_OUTSIDE_HOURS)
        eq(PolicyEngine.decide(ai.packageName, ai, closed).reason, Reason.AI_OUTSIDE_HOURS)
        eq(PolicyEngine.decide(ai.packageName, ai, ctx(Mode.STUDY_MAXIMUM).copy(aiRemainingMs = 5 * M)).remainingMs, 5 * M)
        eq(PolicyEngine.decide(ai.packageName, ai, closed.copy(mode = Mode.NORMAL)).verdict, Verdict.ALLOW)
    }
    test("temporary extra time extends a Normal limit") {
        val ig = pol("com.instagram.android")
        val c = ctx(Mode.NORMAL, today = mapOf(ig.packageName to 20 * M)).copy(extraTodayMs = mapOf(ig.packageName to 5 * M))
        eq(PolicyEngine.decide(ig.packageName, ig, c).remainingMs, 5 * M)
    }
    test("SeedCatalog: keyword + label matching, unknown returns null") {
        eq(SeedCatalog.suggest("x.y.z", "PW")?.category, AppCategory.STUDY)
        eq(SeedCatalog.suggest("x.y.z", "MathGro: Maths Solver")?.category, AppCategory.STUDY)
        eq(SeedCatalog.suggest("x.y.z", "Godot Editor")?.category, AppCategory.DEVELOPMENT)
        eq(SeedCatalog.suggest("x.y.z", "Nexus Mods")?.category, AppCategory.DOWNLOADS_MODDING)
        eq(SeedCatalog.suggest("x.y.z", "Totally Unknown App"), null)
    }


    // ===== Limit editing: EVERY default is user-editable =====
    val cfg0 = LimitEditConfig(0)
    val cfg10 = LimitEditConfig(10 * M)
    test("EDIT: every seeded default limit can be changed (Instagram 20 -> 45, Discord 30 -> off, YouTube 60 -> 90)") {
        for ((pkg, edit) in listOf<Pair<String, (AppPolicy) -> AppPolicy>>(
            "com.instagram.android" to { it.copy(normalDailyLimitMs = 45 * M) },
            "com.discord" to { it.copy(normalLimitEnabled = false) },
            "com.google.android.youtube" to { it.copy(normalDailyLimitMs = 90 * M) })) {
            val old = pol(pkg); val new = edit(old)
            val r = LimitEditEngine.propose(old, new, 1000, cfg0, locked = false)
            eq(r is EditResult.Applied, true, pkg)
            eq((r as EditResult.Applied).policy, new)
            eq(r.record.outcome, Outcome.APPLIED)
        }
    }
    test("EDIT: study allowance, study permission, category, essential and WhatsApp are all editable too") {
        val d = pol("com.discord")
        eq(LimitEditEngine.propose(d, d.copy(studyAllowanceMs = 15 * M), 0, cfg0, false) is EditResult.Applied, true)
        val c = pol("com.anthropic.claude")
        eq(LimitEditEngine.propose(c, c.copy(studyPermission = StudyPermission.ALLOW), 0, cfg0, false) is EditResult.Applied, true)
        val w = pol("com.whatsapp")
        eq(LimitEditEngine.propose(w, w.copy(normalLimitEnabled = true, normalDailyLimitMs = 120 * M), 0, cfg0, false) is EditResult.Applied, true)
        eq(LimitEditEngine.propose(w, w.copy(category = AppCategory.OTHER), 0, cfg0, false) is EditResult.Applied, true)
    }
    test("EDIT: an edited limit changes the real decision") {
        val ig = pol("com.instagram.android"); val used = mapOf(ig.packageName to 25 * M)
        eq(PolicyEngine.decide(ig.packageName, ig, ctx(Mode.NORMAL, today = used)).verdict, Verdict.BLOCK)
        val ed = (LimitEditEngine.propose(ig, ig.copy(normalDailyLimitMs = 45 * M), 0, cfg0, false) as EditResult.Applied).policy
        eq(PolicyEngine.decide(ig.packageName, ed, ctx(Mode.NORMAL, today = used)).remainingMs, 20 * M)
    }
    test("EDIT: no-op edit is NoChange") {
        val ig = pol("com.instagram.android")
        eq(LimitEditEngine.propose(ig, ig.copy(), 0, cfg10, false), EditResult.NoChange)
    }
    test("EDIT: loosening waits for the cooldown, tightening is immediate") {
        val ig = pol("com.instagram.android")
        val up = LimitEditEngine.propose(ig, ig.copy(normalDailyLimitMs = 60 * M), 5000, cfg10, false) as EditResult.Scheduled
        eq(up.applyAtMs, 5000 + 10 * M); eq(up.record.outcome, Outcome.SCHEDULED)
        eq(LimitEditEngine.propose(ig, ig.copy(normalDailyLimitMs = 5 * M), 5000, cfg10, false) is EditResult.Applied, true)
        eq(LimitEditEngine.propose(ig, ig.copy(normalLimitEnabled = false), 5000, cfg10, false) is EditResult.Scheduled, true, "turning limit off = loosening")
        eq(LimitEditEngine.propose(ig, ig.copy(studyPermission = StudyPermission.ALLOW), 5000, cfg10, false) is EditResult.Scheduled, true, "allowing in study = loosening")
        val d = pol("com.discord")
        eq(LimitEditEngine.propose(d, d.copy(studyAllowanceMs = 10 * M), 0, cfg10, false) is EditResult.Scheduled, true)
        eq(LimitEditEngine.propose(d, d.copy(studyAllowanceMs = 2 * M), 0, cfg10, false) is EditResult.Applied, true)
        eq(LimitEditEngine.propose(ig, ig.copy(essential = true), 0, cfg10, false) is EditResult.Scheduled, true, "making essential = loosening")
    }
    test("EDIT: approving an unknown app counts as loosening; rejecting does not") {
        val unk = AppPolicy("com.new.app")
        eq(LimitEditEngine.propose(unk, unk.copy(classified = true, category = AppCategory.STUDY), 0, cfg10, false) is EditResult.Scheduled, true)
        eq(LimitEditEngine.propose(unk, unk.copy(classified = true, studyPermission = StudyPermission.BLOCK), 0, cfg10, false) is EditResult.Applied, true)
    }
    test("EDIT: locked during Maximum session, nothing applied") {
        val ig = pol("com.instagram.android")
        eq(LimitEditEngine.propose(ig, ig.copy(normalDailyLimitMs = 99 * M), 0, cfg0, locked = true) is EditResult.Locked, true)
        eq(LimitEditEngine.propose(ig, ig, 0, cfg0, locked = true), EditResult.NoChange)
    }
    test("EDIT: due pending changes are selected by time") {
        val ig = pol("com.instagram.android")
        val list = listOf(PendingChange("a", 100, ig), PendingChange("b", 500, ig))
        eq(LimitEditEngine.dueChanges(list, 200).map { it.packageName }, listOf("a"))
        eq(LimitEditEngine.dueChanges(list, 500).size, 2)
    }
    test("EDIT: change description is human readable") {
        val ig = pol("com.instagram.android")
        eq(LimitEditEngine.describe(ig, ig.copy(normalDailyLimitMs = 45 * M)), "Daily limit: 20 min → 45 min")
    }

    println("\n$passes passed, $failures failed")
    if (failures > 0) exitProcess(1)
}
