package dev.focusos

import android.app.Application
import androidx.room.Room
import dev.focusos.data.AppRepository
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

    // v2 schema replaces v1 (which only held app classifications): v1 data is dropped once and re-seeded on first launch.
    val database: FocusDatabase by lazy {
        Room.databaseBuilder(this, FocusDatabase::class.java, "focusos.db").fallbackToDestructiveMigration().build()
    }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    val repository: AppRepository by lazy { AppRepository(this, database.dao()) }
    val sessionController: SessionController by lazy { SessionController(this) }
    val enforcer: Enforcer by lazy { Enforcer(this) }

    /** Last YouTube screen signals (tab labels / view-id suffixes / fixed keywords only) for the diagnostics panel. */
    @Volatile var guardDiag: ScreenSignals? = null
}
