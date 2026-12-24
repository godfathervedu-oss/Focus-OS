package dev.focusos.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.focusos.FocusApp
import dev.focusos.config.*
import dev.focusos.core.*
import dev.focusos.core.Mode
import dev.focusos.data.*
import dev.focusos.engine.Platform
import dev.focusos.engine.UsageReader
import dev.focusos.guards.ChannelRef
import dev.focusos.guards.ChannelUrlParser
import dev.focusos.guards.ScreenSignals
import dev.focusos.policy.*
import dev.focusos.session.*
import dev.focusos.usage.DayWindow
import dev.focusos.usage.UsageAggregator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.ZoneId
import java.util.Date

data class UsageUi(
    val today: Map<String, Long> = emptyMap(), val session: Map<String, Long> = emptyMap(),
    val attempts: Int = 0, val hasAccess: Boolean = false,
)

/** A protected action waiting for the administrator PIN. */
data class Gate(val reason: String, val action: () -> Unit)

/** Today's study numbers, including the running session. */
data class Today(val totals: DayTotals, val state: TargetState, val missedYesterday: DayTotals?)

private const val UNLOCK_MS = 60_000L

class FocusViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as FocusApp
    private val dao = app.database.dao()
    private val eager = SharingStarted.Eagerly

    // The UI talks to the repository interfaces only.
    private val appRepo: ApplicationPolicyRepository = app.repository
    private val restrictionRepo: RestrictionPolicyRepository = app.repository
    private val youtubeRepo: YouTubeConfigurationRepository = app.repository
    private val sessionRepo: StudySessionRepository = app.sessionController
    private val adminRepo: AdministratorSecurityRepository = app.admin
    private val deviceRepo: DevicePermissionRepository = app.devicePermissions
    val gatewayAvailable = app.aiConfig.gatewayAvailable
    val playerAvailable = youtubeRepo.playerAvailable

    val prefs: StateFlow<Prefs> = app.settings.cfg
    val admin: StateFlow<AdminRecord> = adminRepo.record
    val apps = appRepo.observeApps().stateIn(viewModelScope, eager, emptyList())
    val installs = appRepo.observeInstalls().stateIn(viewModelScope, eager, emptyList())
    val pending = restrictionRepo.observePending()
        .map { l -> l.map { PendingChange(it.packageName, it.applyAtMs, PolicyCodec.decode(it.policyJson)) } }
        .stateIn(viewModelScope, eager, emptyList())
    val log = restrictionRepo.observeLog().stateIn(viewModelScope, eager, emptyList())
    val extraTime = restrictionRepo.observeExtraTime().stateIn(viewModelScope, eager, emptyList())
    val channels = youtubeRepo.observeChannels().stateIn(viewModelScope, eager, emptyList())
    val session = dao.observeLatestSession().map { it?.toSnapshot() }.stateIn(viewModelScope, eager, null)
    val sessions = sessionRepo.observeSessions().map { l -> l.map { it.toSnapshot() } }.stateIn(viewModelScope, eager, emptyList())
    val stats = sessionRepo.observeStats().map { l -> l.associateBy { it.sessionId } }.stateIn(viewModelScope, eager, emptyMap())

    private val _clock = MutableStateFlow(Platform.clock(app)); val clock: StateFlow<Clock> = _clock
    private val _device = MutableStateFlow(deviceRepo.read()); val device: StateFlow<DeviceStatus> = _device
    private val _usage = MutableStateFlow(UsageUi()); val usage: StateFlow<UsageUi> = _usage
    private val _week = MutableStateFlow<List<Pair<Long, Long>>>(emptyList()); val week: StateFlow<List<Pair<Long, Long>>> = _week
    private val _diag = MutableStateFlow<ScreenSignals?>(null); val diag: StateFlow<ScreenSignals?> = _diag
    private val _message = MutableStateFlow<String?>(null); val message: StateFlow<String?> = _message
    private val _gate = MutableStateFlow<Gate?>(null); val gate: StateFlow<Gate?> = _gate
    private var unlockedUntil = 0L

    /** True while a Maximum Study session is running: policy and settings edits are refused. */
    val locked: StateFlow<Boolean> = combine(session, _clock) { s, c -> !SessionEngine.canEditPolicies(s, c) }.stateIn(viewModelScope, eager, false)

    val today: StateFlow<Today> = combine(sessions, stats, _clock, prefs) { s, st, c, p ->
        val starts = dayStarts(2)
        val days = Accountability.days(records(s, st, c, p), starts)
        val t = days.last()
        Today(t, Accountability.state(t.selfMs, p, false), days.first().takeIf { Accountability.missedDay(it, p) })
    }.stateIn(viewModelScope, eager, Today(DayTotals(0), TargetState.NOT_STARTED, null))

    init {
        viewModelScope.launch { while (true) { _clock.value = Platform.clock(app); _device.value = deviceRepo.read(); _diag.value = app.guardDiag; delay(1000) } }
        viewModelScope.launch(Dispatchers.IO) { while (true) { runCatching { sessionRepo.tick() }; runCatching { refreshUsage() }; delay(10_000) } }
        viewModelScope.launch { runCatching { appRepo.syncInstalledApps() } }
    }

    fun dayStarts(n: Int): List<Long> = DayWindow.lastDayStarts(System.currentTimeMillis(), prefs.value.resetHour * 60, ZoneId.systemDefault(), n)

    fun records(s: List<SessionSnapshot>, st: Map<String, SessionStatsEntity>, c: Clock, p: Prefs): List<SessionRecord> = s.map {
        val x = st[it.id]
        val consumed = SessionEngine.consumedMs(it, c)
        val open = x?.breakStartedAtConsumedMs?.takeIf { _ -> it.status == SessionStatus.ACTIVE }
        SessionRecord(it.startWallMs, consumed, Accountability.breakMs(x?.breakMs ?: 0, open, consumed, p.breakMin * 60_000L),
            x?.aiMs ?: 0, x?.commMs ?: 0, x?.measured ?: _usage.value.hasAccess)
    }

    private suspend fun refreshUsage() {
        val u = app.enforcer.usageNow(force = true)
        _usage.value = UsageUi(u.today.filterKeys { it != app.packageName }, u.session, dao.attemptsSince(dayStarts(1).first()), u.hasAccess)
    }

    fun loadWeek() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!Platform.hasUsageAccess(app)) { _week.value = emptyList(); return@launch }
            val now = System.currentTimeMillis()
            val starts = dayStarts(7)
            val ev = UsageReader.events(app, starts.first(), now)
            _week.value = starts.mapIndexed { i, s ->
                s to UsageAggregator.aggregate(ev, s, starts.getOrNull(i + 1) ?: now).filterKeys { it != app.packageName }.values.sum()
            }
        }
    }

    // ---------- messages and administrator gate ----------
    fun say(m: String) { _message.value = m }
    fun messageShown() { _message.value = null }

    /** Runs [action] at once if no PIN is set or it was just entered; otherwise asks for the PIN first. */
    fun protect(reason: String, always: Boolean = false, action: () -> Unit) {
        if (!admin.value.hasPin || (!always && _clock.value.elapsedMs < unlockedUntil)) action()
        else _gate.value = Gate(reason, action)
    }
    fun dismissGate() { _gate.value = null }
    fun lockAdmin() { unlockedUntil = 0; _gate.value = null }

    private fun authMessage(r: AuthResult) = when (r) {
        AuthResult.Ok -> ""
        is AuthResult.Wrong -> "Wrong PIN. ${r.triesLeft} ${if (r.triesLeft == 1) "try" else "tries"} before a short lockout."
        is AuthResult.LockedOut -> "Too many wrong attempts. Try again in ${fmtClock(r.waitMs)}."
        is AuthResult.Invalid -> r.message
    }

    fun enterGatePin(pin: String, onError: (String) -> Unit) {
        val g = _gate.value ?: return
        viewModelScope.launch {
            val r = adminRepo.verify(pin)
            if (r == AuthResult.Ok) { unlockedUntil = Platform.clock(app).elapsedMs + UNLOCK_MS; _gate.value = null; g.action() }
            else onError(authMessage(r))
        }
    }

    private fun refuseIfLocked(): Boolean {
        if (!locked.value) return false
        say("Locked while a Maximum Study session is running."); return true
    }

    fun createPin(pin: String, confirm: String, onResult: (error: String?, recoveryCode: String?) -> Unit) {
        if (refuseIfLocked()) return
        viewModelScope.launch { val (r, code) = adminRepo.create(pin, confirm); onResult(if (r == AuthResult.Ok) null else authMessage(r), code) }
    }
    private fun pinOp(success: String, onResult: (Boolean) -> Unit, op: suspend () -> AuthResult) {
        if (refuseIfLocked()) return
        viewModelScope.launch { val r = op(); if (r == AuthResult.Ok) { lockAdmin(); say(success) } else say(authMessage(r)); onResult(r == AuthResult.Ok) }
    }
    fun changePin(current: String, pin: String, confirm: String, onResult: (Boolean) -> Unit) =
        pinOp("PIN changed.", onResult) { adminRepo.change(current, pin, confirm) }
    fun recoverPin(code: String, pin: String, confirm: String, onResult: (Boolean) -> Unit) =
        pinOp("PIN reset with the recovery code.", onResult) { adminRepo.recover(code, pin, confirm) }
    fun removePin(current: String, onResult: (Boolean) -> Unit) = pinOp("PIN removed.", onResult) { adminRepo.remove(current) }

    // ---------- preferences ----------
    /** Every preference edit goes through here: giving more freedom needs the PIN. */
    fun change(f: (Prefs) -> Prefs) {
        val old = prefs.value
        val new = f(old).sanitized()
        if (new == old) return
        val cosmetic = new.copy(name = old.name, theme = old.theme) == old
        if (!cosmetic && refuseIfLocked()) return
        val save = { app.settings.update { f(it) } }
        if (PrefsProtection.isLoosening(old, new)) protect("This change gives more access.", action = save) else save()
    }

    fun finishOnboarding() { app.settings.update { it.copy(onboarded = true, onboardedAtMs = System.currentTimeMillis()) } }
    fun markReviewed(dayStart: Long) = protect("A parent or trusted person confirms they reviewed the missed day.", always = true) {
        app.settings.update { it.copy(parentReviewedDayMs = dayStart) }; say("Marked as reviewed.")
    }

    // ---------- app policies ----------
    private suspend fun apply(old: AppPolicy, new: AppPolicy): String {
        val fmt = DateFormat.getTimeInstance(DateFormat.SHORT)
        return when (val r = appRepo.applyEdit(old, new, prefs.value, locked.value)) {
            is EditResult.Applied -> "Saved."
            is EditResult.Scheduled -> "Saved. The extra access starts at ${fmt.format(Date(r.applyAtMs))}."
            is EditResult.Locked -> r.reason
            EditResult.NoChange -> "No changes."
        }
    }

    fun saveApp(old: AppPolicy, new: AppPolicy, quiet: Boolean = false, onSaved: () -> Unit = {}) {
        if (old == new || refuseIfLocked()) return
        val run = { viewModelScope.launch { val m = apply(old, new); if (!quiet) say(m); onSaved() }; Unit }
        if (LimitEditEngine.isLoosening(old, new)) protect("This change gives ${new.label} more access.", action = run) else run()
    }

    fun setCategoryLimit(category: AppCategory, minutes: Int) {
        if (refuseIfLocked()) return
        val changes = apps.value.filter { it.classified && it.category == category }
            .map { it to it.copy(normalLimitEnabled = minutes > 0, normalDailyLimitMs = minutes * 60_000L) }
            .filter { it.first != it.second }
        if (changes.isEmpty()) { say("Nothing to change."); return }
        val run = { viewModelScope.launch { changes.forEach { (o, n) -> apply(o, n) }; say("Updated ${changes.size} apps.") }; Unit }
        if (changes.any { LimitEditEngine.isLoosening(it.first, it.second) }) protect("Some apps get more time.", action = run) else run()
    }

    fun setAiApproved(serviceId: String, approved: Boolean) {
        if (refuseIfLocked()) return
        val service = AiCatalog.SERVICES.first { it.id == serviceId }
        val run = {
            app.settings.update { it.copy(approvedAi = if (approved) it.approvedAi + serviceId else it.approvedAi - serviceId) }
            apps.value.firstOrNull { it.packageName == service.packageName }?.let { old ->
                val new = old.copy(classified = true,
                    category = if (approved) AppCategory.AI_EDUCATIONAL else AppCategory.AI_RESTRICTED,
                    studyPermission = if (approved) StudyPermission.ALLOW else StudyPermission.BLOCK,
                    maximumPermission = StudyPermission.DEFAULT,
                    guard = if (approved) GuardType.AI else GuardType.NONE)
                viewModelScope.launch { apply(old, new) }
            }
            Unit
        }
        if (approved) protect("Approving ${service.name} gives more access.", action = run) else run()
    }

    fun grantExtraTime(p: AppPolicy, minutes: Int) {
        if (refuseIfLocked()) return
        protect("Extra time for ${p.label}.", always = true) {
            viewModelScope.launch {
                restrictionRepo.grantExtraTime(p.packageName, p.label, dayStarts(1).first(), minutes * 60_000L)
                say("$minutes extra minutes for today.")
            }
        }
    }

    fun cancelPending(p: PendingChange) {
        if (!refuseIfLocked()) viewModelScope.launch { restrictionRepo.cancelPending(p.packageName, p.policy.label) }
    }
    fun resetPolicies() {
        if (refuseIfLocked()) return
        protect("Reset every app policy.") { viewModelScope.launch { appRepo.resetToDefaults(); say("App policies reset to the suggested defaults.") } }
    }
    fun deleteHistory() {
        if (refuseIfLocked()) return
        protect("Delete study history.") { viewModelScope.launch { sessionRepo.deleteHistory(); say("Study history deleted.") } }
    }
    fun refreshApps() { viewModelScope.launch { appRepo.syncInstalledApps() } }

    // ---------- sessions ----------
    fun startSession(mode: Mode, minutes: Int) {
        viewModelScope.launch { sessionRepo.start(mode, minutes)?.let(::say) }
    }
    fun requestCancel() { viewModelScope.launch { sessionRepo.requestCancel() } }
    fun withdrawCancel() { viewModelScope.launch { sessionRepo.withdrawCancel() } }
    fun startBreak() { viewModelScope.launch { sessionRepo.startBreak() } }
    fun endBreak() { viewModelScope.launch { sessionRepo.endBreak() } }

    private fun finish(authorized: Boolean) {
        viewModelScope.launch {
            val r = sessionRepo.cancel(authorized)
            say(when (r) {
                is CancelResult.Cancelled -> "Session ended. You're in Normal Mode."
                is CancelResult.Denied -> if (r.reason == DenyReason.COOLDOWN_PENDING) "Wait ${fmtClock(r.waitMs)} more." else "No session to end."
            })
        }
    }
    fun endSession() = finish(false)
    /** Always asks for the PIN, even inside the unlock window. Uses the same rate limit as everything else. */
    fun endWithPin() {
        if (!admin.value.hasPin) { say("No PIN is set. The emergency release still works."); return }
        protect("End the Maximum session now.", always = true) { finish(true) }
    }

    /** null = no cancel requested; otherwise ms still to wait (0 = can end now). */
    fun cancelWaitMs(s: SessionSnapshot, c: Clock): Long? {
        val req = s.cancelRequestedAtConsumedMs ?: return null
        val need = if (s.mode == Mode.STUDY_MAXIMUM) prefs.value.maxEmergencyWaitMin * 60_000L else prefs.value.standardCancelWaitSec * 1000L
        return (need - (SessionEngine.consumedMs(s, c) - req)).coerceAtLeast(0)
    }

    // ---------- YouTube ----------
    fun addChannel(input: String, onAdded: () -> Unit) {
        if (refuseIfLocked()) return
        val ref = ChannelUrlParser.parse(input) ?: run { say("Use a youtube.com/@name, /channel/… or /playlist?list=… link."); return }
        val title = when (ref) {
            is ChannelRef.Handle -> ref.handle
            is ChannelRef.Id -> "Channel ${ref.id.take(8)}…"
            is ChannelRef.Playlist -> "Playlist ${ref.id.take(8)}…"
        }
        protect("Approve $title.") { viewModelScope.launch { youtubeRepo.upsert(ChannelEntity(ref.key, title, input.trim(), true)); say("Added $title"); onAdded() } }
    }
    fun toggleChannel(c: ChannelEntity) {
        if (refuseIfLocked()) return
        val run = { viewModelScope.launch { youtubeRepo.upsert(c.copy(enabled = !c.enabled)) }; Unit }
        if (!c.enabled) protect("Approve ${c.title}.", action = run) else run()
    }
    fun removeChannel(c: ChannelEntity) { if (!refuseIfLocked()) viewModelScope.launch { youtubeRepo.delete(c.channelKey) } }
}
