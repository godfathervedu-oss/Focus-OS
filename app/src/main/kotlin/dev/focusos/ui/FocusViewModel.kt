package dev.focusos.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.focusos.FocusApp
import dev.focusos.core.AppPolicy
import dev.focusos.core.Mode
import dev.focusos.data.*
import dev.focusos.engine.Platform
import dev.focusos.engine.UsageReader
import dev.focusos.guards.ChannelRef
import dev.focusos.guards.ChannelUrlParser
import dev.focusos.guards.ScreenSignals
import dev.focusos.policy.EditResult
import dev.focusos.policy.PendingChange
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

data class Perms(val usage: Boolean, val accessibility: Boolean, val notifications: Boolean, val battery: Boolean)
data class UsageUi(
    val today: Map<String, Long> = emptyMap(), val session: Map<String, Long> = emptyMap(),
    val attempts: Int = 0, val hasAccess: Boolean = true,
)

class FocusViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as FocusApp
    private val dao = app.database.dao()
    private val eager = SharingStarted.Eagerly

    val apps = app.repository.observeApps().stateIn(viewModelScope, eager, emptyList())
    val cfg: StateFlow<Cfg> = app.settings.cfg
    val session = dao.observeLatestSession().map { it?.toSnapshot() }.stateIn(viewModelScope, eager, null)
    val sessions = dao.observeSessions().map { l -> l.map { it.toSnapshot() } }.stateIn(viewModelScope, eager, emptyList())
    val pending = dao.observePending().map { l -> l.map { PendingChange(it.packageName, it.applyAtMs, PolicyCodec.decode(it.policyJson)) } }.stateIn(viewModelScope, eager, emptyList())
    val log = dao.observeLog().stateIn(viewModelScope, eager, emptyList())
    val installs = dao.observeInstalls().stateIn(viewModelScope, eager, emptyList())
    val channels = dao.observeChannels().stateIn(viewModelScope, eager, emptyList())

    private val _clock = MutableStateFlow(Platform.clock(app)); val clock: StateFlow<Clock> = _clock
    private val _perms = MutableStateFlow(readPerms()); val perms: StateFlow<Perms> = _perms
    private val _usage = MutableStateFlow(UsageUi()); val usage: StateFlow<UsageUi> = _usage
    private val _week = MutableStateFlow<List<Pair<Long, Long>>>(emptyList()); val week: StateFlow<List<Pair<Long, Long>>> = _week
    private val _diag = MutableStateFlow<ScreenSignals?>(null); val diag: StateFlow<ScreenSignals?> = _diag

    /** True while a Maximum Study session is running: policy and settings edits are refused. */
    val locked: StateFlow<Boolean> = combine(session, _clock) { s, c -> !SessionEngine.canEditPolicies(s, c) }.stateIn(viewModelScope, eager, false)

    init {
        viewModelScope.launch { while (true) { _clock.value = Platform.clock(app); _perms.value = readPerms(); _diag.value = app.guardDiag; delay(1000) } }
        viewModelScope.launch(Dispatchers.IO) { while (true) { runCatching { app.sessionController.tick() }; runCatching { refreshUsage() }; delay(10_000) } }
        viewModelScope.launch { app.repository.syncInstalledApps() }
    }

    private fun readPerms() = Perms(
        Platform.hasUsageAccess(app), Platform.isAccessibilityEnabled(app),
        Platform.notificationsEnabled(app), Platform.ignoringBatteryOptimizations(app),
    )

    private suspend fun refreshUsage() {
        val u = app.enforcer.usageNow(force = true)
        val dayStart = DayWindow.dayStartMs(System.currentTimeMillis(), cfg.value.resetHour * 60, ZoneId.systemDefault())
        _usage.value = UsageUi(u.today, u.session, dao.attemptsSince(dayStart), u.hasAccess)
    }

    fun loadWeek() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!Platform.hasUsageAccess(app)) return@launch
            val now = System.currentTimeMillis()
            val starts = DayWindow.lastDayStarts(now, cfg.value.resetHour * 60, ZoneId.systemDefault(), 7)
            val ev = UsageReader.events(app, starts.first(), now)
            _week.value = starts.mapIndexed { i, s ->
                val end = if (i + 1 < starts.size) starts[i + 1] else now
                s to UsageAggregator.aggregate(ev, s, end).filterKeys { it != app.packageName }.values.sum()
            }
        }
    }

    // ---------- sessions ----------
    fun startSession(mode: Mode, minutes: Int, onResult: (String) -> Unit) {
        viewModelScope.launch { onResult(app.sessionController.start(mode, minutes) ?: "") }
    }
    fun requestCancel() { viewModelScope.launch { app.sessionController.requestCancel() } }
    fun withdrawCancel() { viewModelScope.launch { app.sessionController.withdrawCancel() } }
    fun cancelSession(pin: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val r = app.sessionController.cancel(pin.ifEmpty { null })
            onResult(when (r) {
                is CancelResult.Cancelled -> "Session ended."
                is CancelResult.Denied -> when (r.reason) {
                    DenyReason.NOT_ACTIVE -> "No active session."
                    DenyReason.NOT_REQUESTED -> "Tap “End session” first."
                    DenyReason.COOLDOWN_PENDING -> "Please wait ${fmtHms(r.waitMs)} more, or use the recovery PIN."
                }
            })
        }
    }
    /** null = no cancel requested; otherwise ms still to wait (0 = can end now). */
    fun cancelWaitMs(s: SessionSnapshot, c: Clock): Long? {
        val req = s.cancelRequestedAtConsumedMs ?: return null
        val need = if (s.mode == Mode.STUDY_MAXIMUM) cfg.value.maxEmergencyWaitMin * 60_000L else cfg.value.standardCancelWaitSec * 1000L
        return (need - (SessionEngine.consumedMs(s, c) - req)).coerceAtLeast(0)
    }

    // ---------- policies ----------
    private fun lockedMsg(onResult: (String) -> Unit): Boolean {
        if (!locked.value) return false
        onResult("Locked while a Maximum Study session is running."); return true
    }

    fun saveEdit(old: AppPolicy, new: AppPolicy, onResult: (String) -> Unit) {
        if (lockedMsg(onResult)) return
        viewModelScope.launch {
            val fmt = DateFormat.getTimeInstance(DateFormat.SHORT)
            onResult(when (val r = app.repository.applyEdit(old, new, cfg.value, locked.value)) {
                is EditResult.Applied -> "Saved."
                is EditResult.Scheduled -> "Saved. This loosening takes effect at ${fmt.format(Date(r.applyAtMs))}."
                is EditResult.Locked -> r.reason
                EditResult.NoChange -> "No changes."
            })
        }
    }
    fun cancelPending(p: PendingChange) { if (!locked.value) viewModelScope.launch { app.repository.cancelPending(p.packageName, p.policy.label) } }
    fun resetPolicies(onResult: (String) -> Unit) {
        if (lockedMsg(onResult)) return
        viewModelScope.launch { app.repository.resetToDefaults(); onResult("Policies reset to the suggested defaults.") }
    }
    fun refreshApps() { viewModelScope.launch { app.repository.syncInstalledApps() } }

    // ---------- settings ----------
    fun updateCfg(f: (Cfg) -> Cfg) { if (!locked.value) app.settings.update(f) }

    fun setPin(pin: String, confirm: String, onResult: (String) -> Unit) {
        if (lockedMsg(onResult)) return
        if (!PinHasher.isValidPin(pin)) { onResult("PIN must be 4–12 digits."); return }
        if (pin != confirm) { onResult("PINs don't match."); return }
        val salt = PinHasher.newSaltHex()
        app.settings.update { it.copy(pinSalt = salt, pinHash = PinHasher.hashHex(pin, salt)) }
        onResult("Recovery PIN saved. Give it to a parent or trusted person.")
    }
    fun clearPin(onResult: (String) -> Unit) {
        if (lockedMsg(onResult)) return
        app.settings.update { it.copy(pinSalt = "", pinHash = "") }; onResult("Recovery PIN removed.")
    }

    // ---------- YouTube channels ----------
    fun addChannel(input: String, onResult: (String) -> Unit) {
        if (lockedMsg(onResult)) return
        val ref = ChannelUrlParser.parse(input) ?: run { onResult("Not a channel/playlist link. Use youtube.com/@name, /channel/UC… or /playlist?list=…"); return }
        val title = when (ref) {
            is ChannelRef.Handle -> ref.handle
            is ChannelRef.Id -> "Channel ${ref.id.take(8)}…"
            is ChannelRef.Playlist -> "Playlist ${ref.id.take(8)}…"
        }
        viewModelScope.launch { dao.upsertChannel(ChannelEntity(ref.key, title, input.trim(), true)); onResult("Added $title") }
    }
    fun toggleChannel(c: ChannelEntity) { if (!locked.value) viewModelScope.launch { dao.upsertChannel(c.copy(enabled = !c.enabled)) } }
    fun removeChannel(c: ChannelEntity) { if (!locked.value) viewModelScope.launch { dao.deleteChannel(c.channelKey) } }
}
