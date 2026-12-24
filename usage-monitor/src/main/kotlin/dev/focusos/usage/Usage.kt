package dev.focusos.usage

import java.time.Instant
import java.time.ZoneId

enum class EventKind { RESUMED, PAUSED, SCREEN_OFF }
data class UsageEvent(val timeMs: Long, val kind: EventKind, val packageName: String = "", val className: String = "")

/**
 * Turns UsageStatsManager-style events into foreground milliseconds per package.
 * Heuristics (documented limitations): at most one package is "foreground" at a time (a new RESUMED closes the others,
 * which also repairs lost PAUSED events); a PAUSED with no matching RESUMED inside the window is credited from the
 * window start (once per package); screen-off closes everything; anything still open is closed at the window end.
 * Split-screen / PiP / background audio are not modelled.
 */
object UsageAggregator {
    fun aggregate(events: List<UsageEvent>, startMs: Long, endMs: Long): Map<String, Long> {
        val totals = HashMap<String, Long>()
        val open = HashMap<String, MutableSet<String>>()
        val since = HashMap<String, Long>()
        val seen = HashSet<String>()
        fun credit(pkg: String, from: Long, to: Long) { if (to > from) totals[pkg] = (totals[pkg] ?: 0L) + (to - from) }
        fun close(pkg: String, t: Long) { since[pkg]?.let { credit(pkg, it, t) }; open.remove(pkg); since.remove(pkg) }
        fun closeAll(t: Long, except: String? = null) { for (p in open.keys.toList()) if (p != except) close(p, t) }

        for (e in events.sortedBy { it.timeMs }) {
            if (e.timeMs < startMs || e.timeMs > endMs) continue
            when (e.kind) {
                EventKind.RESUMED -> {
                    closeAll(e.timeMs, except = e.packageName)
                    val set = open.getOrPut(e.packageName) { mutableSetOf() }
                    if (set.isEmpty()) since[e.packageName] = e.timeMs
                    set.add(e.className)
                    seen.add(e.packageName)
                }
                EventKind.PAUSED -> {
                    val set = open[e.packageName]
                    if (set != null && e.className in set) {
                        set.remove(e.className)
                        if (set.isEmpty()) close(e.packageName, e.timeMs)
                    } else if ((set == null || set.isEmpty()) && e.packageName !in seen) {
                        credit(e.packageName, startMs, e.timeMs)   // was already open when the window began
                    }
                    seen.add(e.packageName)
                }
                EventKind.SCREEN_OFF -> closeAll(e.timeMs)
            }
        }
        closeAll(endMs)
        return totals
    }
}

object DayWindow {
    /** Start of the current "usage day" given a daily reset time (minutes after local midnight). */
    fun dayStartMs(nowMs: Long, resetMinutes: Int, zone: ZoneId): Long {
        val local = Instant.ofEpochMilli(nowMs).atZone(zone)
        val today = local.toLocalDate().atStartOfDay(zone).plusMinutes(resetMinutes.toLong())
        return (if (today.toInstant().toEpochMilli() > nowMs)
            local.toLocalDate().minusDays(1).atStartOfDay(zone).plusMinutes(resetMinutes.toLong()) else today)
            .toInstant().toEpochMilli()
    }

    /** Start times of the last [n] usage days, oldest first, ending with the current one. */
    fun lastDayStarts(nowMs: Long, resetMinutes: Int, zone: ZoneId, n: Int): List<Long> {
        val cur = Instant.ofEpochMilli(dayStartMs(nowMs, resetMinutes, zone)).atZone(zone)
        return (n - 1 downTo 0).map { cur.toLocalDate().minusDays(it.toLong()).atStartOfDay(zone).plusMinutes(resetMinutes.toLong()).toInstant().toEpochMilli() }
    }
}

object WarningPlanner {
    val THRESHOLDS = listOf(5 * 60_000L, 60_000L)

    /** Thresholds newly crossed and not yet announced. Announce the smallest, mark all as sent. */
    fun due(remainingMs: Long, alreadySent: Set<Long>, thresholds: List<Long> = THRESHOLDS): Set<Long> =
        thresholds.filter { remainingMs <= it && it !in alreadySent }.toSet()
}
