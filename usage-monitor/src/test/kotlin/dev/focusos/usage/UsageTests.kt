package dev.focusos.usage

import dev.focusos.usage.EventKind.*
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.system.exitProcess

private var failures = 0
private var passes = 0
private fun test(name: String, body: () -> Unit) {
    try { body(); passes++; println("PASS  $name") } catch (t: Throwable) { failures++; println("FAIL  $name -> ${t.message}") }
}
private fun eq(a: Any?, b: Any?, msg: String = "") { if (a != b) error("expected <$b> but was <$a> $msg") }
private const val S = 1000L
private const val M = 60_000L
private fun ev(t: Long, k: EventKind, p: String = "", c: String = "A") = UsageEvent(t, k, p, c)

fun main() {
    test("simple resume/pause = 10 min") {
        val r = UsageAggregator.aggregate(listOf(ev(0, RESUMED, "x"), ev(10 * M, PAUSED, "x")), 0, 60 * M)
        eq(r["x"], 10 * M)
    }
    test("two activities of one app overlapping count once") {
        val r = UsageAggregator.aggregate(listOf(
            ev(0, RESUMED, "x", "A"), ev(5 * M, RESUMED, "x", "B"), ev(5 * M + S, PAUSED, "x", "A"), ev(10 * M, PAUSED, "x", "B")), 0, 60 * M)
        eq(r["x"], 10 * M)
    }
    test("switching A -> B splits time correctly") {
        val r = UsageAggregator.aggregate(listOf(
            ev(0, RESUMED, "a"), ev(3 * M, PAUSED, "a"), ev(3 * M, RESUMED, "b"), ev(8 * M, PAUSED, "b")), 0, 60 * M)
        eq(r["a"], 3 * M); eq(r["b"], 5 * M)
    }
    test("lost PAUSED is repaired when another app resumes (no double counting)") {
        val r = UsageAggregator.aggregate(listOf(ev(0, RESUMED, "a"), ev(4 * M, RESUMED, "b"), ev(6 * M, PAUSED, "b")), 0, 60 * M)
        eq(r["a"], 4 * M); eq(r["b"], 2 * M)
    }
    test("screen off closes the open app") {
        val r = UsageAggregator.aggregate(listOf(ev(0, RESUMED, "a"), ev(2 * M, SCREEN_OFF)), 0, 60 * M)
        eq(r["a"], 2 * M)
    }
    test("app still open at window end is credited up to 'now'") {
        val r = UsageAggregator.aggregate(listOf(ev(50 * M, RESUMED, "a")), 0, 55 * M)
        eq(r["a"], 5 * M)
    }
    test("app open before the window: first PAUSED credits from window start, duplicate PAUSED does not") {
        val r = UsageAggregator.aggregate(listOf(ev(3 * M, PAUSED, "a"), ev(4 * M, PAUSED, "a")), 0, 60 * M)
        eq(r["a"], 3 * M)
    }
    test("events outside the window are ignored; empty input is empty") {
        eq(UsageAggregator.aggregate(listOf(ev(-5, RESUMED, "a"), ev(999 * M, PAUSED, "a")), 0, 10 * M), emptyMap<String, Long>())
        eq(UsageAggregator.aggregate(emptyList(), 0, 10), emptyMap<String, Long>())
    }
    test("session window vs day window give different numbers from the same events") {
        val events = listOf(ev(0, RESUMED, "d"), ev(10 * M, PAUSED, "d"), ev(30 * M, RESUMED, "d"), ev(34 * M, PAUSED, "d"))
        eq(UsageAggregator.aggregate(events, 0, 60 * M)["d"], 14 * M)
        eq(UsageAggregator.aggregate(events, 20 * M, 60 * M)["d"], 4 * M)
    }

    val ist = ZoneId.of("Asia/Kolkata")
    fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, ist).toInstant().toEpochMilli()
    test("DayWindow: midnight reset") {
        eq(DayWindow.dayStartMs(ms(2026, 11, 20, 15, 30), 0, ist), ms(2026, 11, 20, 0, 0))
    }
    test("DayWindow: 4 AM reset – 2 AM still belongs to the previous usage day") {
        eq(DayWindow.dayStartMs(ms(2026, 11, 20, 2, 0), 240, ist), ms(2026, 11, 19, 4, 0))
        eq(DayWindow.dayStartMs(ms(2026, 11, 20, 4, 0), 240, ist), ms(2026, 11, 20, 4, 0))
        eq(DayWindow.dayStartMs(ms(2026, 11, 20, 23, 59), 240, ist), ms(2026, 11, 20, 4, 0))
    }
    test("DayWindow: last 7 day starts are ordered and 1 day apart") {
        val l = DayWindow.lastDayStarts(ms(2026, 11, 20, 15, 0), 0, ist, 7)
        eq(l.size, 7); eq(l.last(), ms(2026, 11, 20, 0, 0)); eq(l.first(), ms(2026, 11, 14, 0, 0))
    }
    test("WarningPlanner: 5-min and 1-min warnings fire once") {
        eq(WarningPlanner.due(6 * M, emptySet()), emptySet<Long>())
        eq(WarningPlanner.due(5 * M, emptySet()), setOf(5 * M))
        eq(WarningPlanner.due(4 * M, setOf(5 * M)), emptySet<Long>())
        eq(WarningPlanner.due(50 * S, setOf(5 * M)), setOf(M))
        eq(WarningPlanner.due(50 * S, emptySet()), setOf(5 * M, M))
    }
    println("\n$passes passed, $failures failed"); if (failures > 0) exitProcess(1)
}
