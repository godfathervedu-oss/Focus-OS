package dev.focusos

import android.app.Application
import androidx.room.Room
import dev.focusos.data.AIConfigurationRepository
import dev.focusos.data.AdminStore
import dev.focusos.data.AppRepository
import dev.focusos.data.DevicePermissionRepository
import dev.focusos.data.DeviceStatus
import dev.focusos.data.MIGRATION_2_3
import dev.focusos.engine.Platform
import dev.focusos.service.EnforcementService
import dev.focusos.data.FocusDatabase
import dev.focusos.data.SettingsStore
import dev.focusos.engine.Enforcer
import dev.focusos.engine.SessionController
import dev.focusos.guards.ScreenSignals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class FocusApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // v1 only held re-discoverable classifications; from v2 on, data is migrated.
    val database: FocusDatabase by lazy {
        Room.databaseBuilder(this, FocusDatabase::class.java, "focusos.db")
            .addMigrations(MIGRATION_2_3).fallbackToDestructiveMigrationFrom(1).build()
    }
    val settings: SettingsStore by lazy { SettingsStore(this, appScope) }
    val admin: AdminStore by lazy { AdminStore(this) }
    val aiConfig: AIConfigurationRepository by lazy {
        object : AIConfigurationRepository { override val preferences get() = settings.cfg }
    }
    val devicePermissions = object : DevicePermissionRepository {
        override fun read() = DeviceStatus(
            Platform.hasUsageAccess(this@FocusApp), Platform.isAccessibilityEnabled(this@FocusApp),
            Platform.notificationsEnabled(this@FocusApp), Platform.ignoringBatteryOptimizations(this@FocusApp),
            accessibilityConnected, EnforcementService.running,
        )
    }
    /** Set by the accessibility service itself: the only proof that blocking can actually happen. */
    @Volatile var accessibilityConnected = false
    val repository: AppRepository by lazy { AppRepository(this, database.dao()) { settings.cfg.value.approvedAi } }
    val sessionController: SessionController by lazy { SessionController(this) }
    val enforcer: Enforcer by lazy { Enforcer(this) }

    /** Last YouTube screen signals (tab labels / view-id suffixes / fixed keywords only) for the diagnostics panel. */
    @Volatile var guardDiag: ScreenSignals? = null
}
