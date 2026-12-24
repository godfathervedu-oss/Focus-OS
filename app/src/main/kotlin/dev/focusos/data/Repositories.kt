package dev.focusos.data

import dev.focusos.config.AdminRecord
import dev.focusos.config.AuthResult
import dev.focusos.config.Prefs
import dev.focusos.core.AppPolicy
import dev.focusos.core.Mode
import dev.focusos.policy.EditResult
import dev.focusos.session.CancelResult
import dev.focusos.session.SessionSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/*
 * The seams between the UI and whatever enforces or stores things. The UI depends only on these,
 * so a later restriction engine or AI gateway can replace an implementation without touching screens.
 */

/** Pending loosening changes, temporary allowances and the change log. */
interface RestrictionPolicyRepository {
    fun observePending(): Flow<List<PendingChangeEntity>>
    fun observeLog(): Flow<List<ChangeLogEntity>>
    fun observeExtraTime(): Flow<List<TempAllowanceEntity>>
    suspend fun grantExtraTime(packageName: String, label: String, dayStartMs: Long, extraMs: Long)
    suspend fun cancelPending(packageName: String, label: String)
}

interface ApplicationPolicyRepository {
    fun observeApps(): Flow<List<AppPolicy>>
    fun observeInstalls(): Flow<List<InstallEventEntity>>
    suspend fun syncInstalledApps()
    suspend fun applyEdit(old: AppPolicy, new: AppPolicy, cfg: Prefs, locked: Boolean): EditResult
    suspend fun resetToDefaults()
}

interface StudySessionRepository {
    fun observeSessions(): Flow<List<SessionEntity>>
    fun observeStats(): Flow<List<SessionStatsEntity>>
    suspend fun start(mode: Mode, minutes: Int): String?
    suspend fun tick(): SessionSnapshot?
    suspend fun requestCancel()
    suspend fun withdrawCancel()
    suspend fun cancel(recoveryAuthorized: Boolean): CancelResult
    suspend fun startBreak()
    suspend fun endBreak()
    suspend fun deleteHistory()
}

/** AI settings live in preferences; the future Study AI Gateway plugs in here. */
interface AIConfigurationRepository {
    val preferences: StateFlow<Prefs>
    /** false until a content-aware gateway exists. The UI reads this instead of assuming. */
    val gatewayAvailable: Boolean get() = false
}

interface YouTubeConfigurationRepository {
    fun observeChannels(): Flow<List<ChannelEntity>>
    suspend fun upsert(channel: ChannelEntity)
    suspend fun delete(key: String)
    /** false until a dedicated educational player exists. */
    val playerAvailable: Boolean get() = false
}

interface AdministratorSecurityRepository {
    val record: StateFlow<AdminRecord>
    suspend fun create(pin: String, confirm: String): Pair<AuthResult, String?>
    suspend fun verify(pin: String): AuthResult
    suspend fun change(current: String, pin: String, confirm: String): AuthResult
    suspend fun recover(code: String, pin: String, confirm: String): AuthResult
    suspend fun remove(current: String): AuthResult
}

data class DeviceStatus(
    val usage: Boolean, val accessibility: Boolean, val notifications: Boolean, val battery: Boolean,
    val accessibilityConnected: Boolean, val serviceRunning: Boolean,
)

interface DevicePermissionRepository {
    fun read(): DeviceStatus
}
