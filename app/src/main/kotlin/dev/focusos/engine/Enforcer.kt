package dev.focusos.engine

import dev.focusos.FocusApp
import dev.focusos.config.AiGate
import dev.focusos.config.AiRules
import dev.focusos.core.AppCategory
import dev.focusos.core.AppPolicy
import dev.focusos.core.CriticalPackages
import dev.focusos.core.Mode
import dev.focusos.data.BlockedAttemptEntity
import dev.focusos.data.TempAllowanceEntity
import dev.focusos.data.toModel
import dev.focusos.data.toSnapshot
import dev.focusos.policy.*
import dev.focusos.session.SessionEngine
import dev.focusos.session.SessionSnapshot
import dev.focusos.session.SessionStatus
import dev.focusos.usage.DayWindow
import dev.focusos.usage.UsageAggregator
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

data class UsageNumbers(val atMs: Long, val today: Map<String, Long>, val session: Map<String, Long>, val hasAccess: Boolean)

data class Verdicts(val decision: Decision, val label: String, val mode: Mode, val scopeKey: String)

/**
 * Glue between Android signals and the pure PolicyEngine. Reads policies and the persisted session from Room,
 * usage from UsageStatsManager (cached 15 s + live delta for the foreground app), and asks PolicyEngine.
 */
class Enforcer(private val app: FocusApp) {
    @Volatile private var policies: Map<String, AppPolicy> = emptyMap()
    @Volatile private var loaded = false
    @Volatile private var session: SessionSnapshot? = null
    @Volatile private var usage = UsageNumbers(0, emptyMap(), emptyMap(), false)
    @Volatile private var critical: Set<String> = CriticalPackages.DEFAULTS
    @Volatile private var home: String? = null
    private var criticalAt = 0L
    private val launchable = ConcurrentHashMap<String, Boolean>()
    private val notLaunchableAt = ConcurrentHashMap<String, Long>()
    private val lastBlockAt = ConcurrentHashMap<String, Long>()
    @Volatile private var extra: List<TempAllowanceEntity> = emptyList()

    init {
        app.appScope.launch { app.repository.observeApps().collect { policies = it.associateBy { p -> p.packageName }; loaded = true } }
        app.appScope.launch { app.database.dao().observeLatestSession().collect { session = it?.toSnapshot() } }
        app.appScope.launch { app.repository.observeExtraTime().collect { extra = it } }
    }

    fun categories(): Map<String, AppCategory> = policies.mapValues { it.value.category }

    fun currentMode(): Mode = SessionEngine.effectiveMode(session, Platform.clock(app))
    fun isHome(pkg: String) = pkg == home

    /** Is this package an app we manage (has a launcher icon)? System services, overlays etc. are ignored. */
    fun isManaged(pkg: String): Boolean {
        if (pkg == app.packageName) return false
        if (launchable[pkg] == true) return true
        val now = System.currentTimeMillis()
        if (now - (notLaunchableAt[pkg] ?: 0L) < 60_000) return false     // short negative cache (system services, IMEs, overlays)
        val ok = app.packageManager.getLaunchIntentForPackage(pkg) != null
        if (ok) launchable[pkg] = true else notLaunchableAt[pkg] = now
        return ok
    }

    @Synchronized
    fun usageNow(force: Boolean = false): UsageNumbers {
        val now = System.currentTimeMillis()
        if (!force && now - usage.atMs < 15_000) return usage
        if (!Platform.hasUsageAccess(app)) { usage = UsageNumbers(now, emptyMap(), emptyMap(), false); return usage }
        val cfg = app.settings.cfg.value
        val dayStart = DayWindow.dayStartMs(now, cfg.resetHour * 60, ZoneId.systemDefault())
        val s = session
        val sessionActive = s != null && s.status == SessionStatus.ACTIVE
        val from = if (sessionActive) minOf(dayStart, s!!.startWallMs) else dayStart
        val ev = UsageReader.events(app, from, now)
        usage = UsageNumbers(
            now, UsageAggregator.aggregate(ev, dayStart, now),
            if (sessionActive) UsageAggregator.aggregate(ev, s!!.startWallMs, now) else emptyMap(), true,
        )
        return usage
    }

    /** null = not managed / not ready → leave alone. */
    fun evaluate(pkg: String, foregroundNow: Boolean): Verdicts? {
        if (!loaded || !isManaged(pkg)) return null
        val clock = Platform.clock(app)
        if (clock.wallMs - criticalAt > 60_000) { Platform.dynamicCritical(app).let { critical = CriticalPackages.DEFAULTS + it.first; home = it.second }; criticalAt = clock.wallMs }
        val cfg = app.settings.cfg.value
        val s = session
        val mode = SessionEngine.effectiveMode(s, clock)
        val u = usageNow()
        val delta = if (foregroundNow) (clock.wallMs - u.atMs).coerceAtLeast(0) else 0L
        fun bump(m: Map<String, Long>) = if (delta > 0) m + (pkg to ((m[pkg] ?: 0L) + delta)) else m
        val today = bump(u.today)
        val dayStart = DayWindow.dayStartMs(clock.wallMs, cfg.resetHour * 60, ZoneId.systemDefault())
        val now = java.time.LocalTime.now()
        val aiUsed = today.filterKeys { policies[it]?.category == AppCategory.AI_EDUCATIONAL }.values.sum()
        val ai = AiRules.status(cfg, now.hour * 60 + now.minute, aiUsed)
        val ctx = PolicyContext(
            mode = mode, criticalPackages = critical, lockSettingsInMaximum = cfg.lockSettingsInMax,
            todayUsageMs = today, sessionUsageMs = bump(u.session), nowMs = clock.wallMs,
            aiClosed = when (ai.gate) { AiGate.OUTSIDE_HOURS -> Reason.AI_OUTSIDE_HOURS; AiGate.ALLOWANCE_USED -> Reason.AI_ALLOWANCE_USED; AiGate.OPEN -> null },
            aiRemainingMs = ai.remainingMs,
            extraTodayMs = extra.filter { it.dayStartMs == dayStart }.associate { it.packageName to it.extraMs },
        )
        val d = PolicyEngine.decide(pkg, policies[pkg], ctx)
        val scope = if (mode.isStudy && s != null) s.id else DayWindow.dayStartMs(clock.wallMs, cfg.resetHour * 60, ZoneId.systemDefault()).toString()
        return Verdicts(d, policies[pkg]?.label ?: pkg, mode, scope)
    }

    fun recordBlocked(pkg: String, reason: String) {
        val now = System.currentTimeMillis()
        if (now - (lastBlockAt[pkg] ?: 0L) < 3_000) return
        lastBlockAt[pkg] = now
        app.appScope.launch { app.database.dao().insertAttempt(BlockedAttemptEntity(timeMs = now, packageName = pkg, reason = reason)) }
    }

    fun messageFor(v: Verdicts): Pair<String, String> = when (v.decision.reason) {
        Reason.NORMAL_LIMIT_REACHED -> "Daily limit reached" to "${v.label}: 0 min remaining today. It resets at %02d:00.".format(app.settings.cfg.value.resetHour)
        Reason.STUDY_ALLOWANCE_EXHAUSTED -> "Study allowance used up" to "${v.label}: 0 min left for this session."
        Reason.AI_OUTSIDE_HOURS -> "Outside AI hours" to "${v.label} is closed right now. See AI control for the permitted hours."
        Reason.AI_ALLOWANCE_USED -> "AI allowance used up" to "Today's AI time is finished. Keep going on your own."
        Reason.STUDY_UNKNOWN_APP -> "New app needs approval" to "${v.label} hasn't been reviewed. Open FOCUS OS → Apps to approve it."
        Reason.MAXIMUM_SETTINGS_LOCKED -> "Settings locked" to "Maximum Study Mode is active. Emergency calls still work."
        Reason.TEMPORARY_BLOCK -> "Temporarily blocked" to "${v.label} is blocked for a short while."
        else -> "Blocked during Study Mode" to "${v.label} isn't allowed in this session."
    }
}
