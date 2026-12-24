package dev.focusos.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.focusos.FocusApp
import dev.focusos.engine.Notifier
import dev.focusos.engine.Platform
import dev.focusos.session.SessionEngine
import dev.focusos.session.SessionStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service: shows the Study countdown, checkpoints the session every 15 s (reboot/crash recovery),
 * applies cooldown-finished policy changes and watches for installs/updates/removals.
 * Android/Samsung may still kill it; the system re-binds the enabled AccessibilityService, MainActivity restarts this one.
 */
class EnforcementService : Service() {
    private var loop: Job? = null
    private var receiverRegistered = false

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            val kind = when (intent.action) {
                Intent.ACTION_PACKAGE_ADDED -> "INSTALLED"
                Intent.ACTION_PACKAGE_REPLACED -> "UPDATED"
                Intent.ACTION_PACKAGE_REMOVED -> if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return else "REMOVED"
                else -> return
            }
            val app = application as FocusApp
            app.appScope.launch {
                app.repository.onPackageEvent(pkg, kind)
                if (kind == "INSTALLED") Notifier.alert(app, 3000 + (pkg.hashCode() and 0xFFF), "New app installed", "$pkg needs review. It is blocked in Study Mode until you approve it.")
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate(); Notifier.ensureChannels(this) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        val app = application as FocusApp
        val n = Notifier.foreground(this, "FOCUS OS is active (Normal Mode)", null)
        if (Build.VERSION.SDK_INT >= 34) ServiceCompat.startForeground(this, Notifier.FG_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(Notifier.FG_ID, n)

        if (!receiverRegistered) {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
            ContextCompat.registerReceiver(this, packageReceiver, f, ContextCompat.RECEIVER_EXPORTED)
            receiverRegistered = true
        }

        if (loop?.isActive != true) {
            loop = app.appScope.launch {
                runCatching { app.repository.syncInstalledApps() }          // catches installs that happened while we were dead
                while (isActive) {
                    runCatching {
                        val snap = app.sessionController.tick()
                        val locked = !SessionEngine.canEditPolicies(snap, Platform.clock(app))
                        app.repository.applyDuePending(locked)
                        runCatching { StudyReminder.check(app) }
                        val active = snap != null && snap.status == SessionStatus.ACTIVE
                        val note = if (active) {
                            val rem = SessionEngine.remainingMs(snap!!, Platform.clock(app))
                            Notifier.foreground(this@EnforcementService, "Study session · ${if (snap.mode.name.endsWith("MAXIMUM")) "Maximum" else "Standard"}", System.currentTimeMillis() + rem)
                        } else Notifier.foreground(this@EnforcementService, "FOCUS OS is active (Normal Mode)", null)
                        (getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager).notify(Notifier.FG_ID, note)
                    }
                    delay(15_000)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        loop?.cancel()
        if (receiverRegistered) runCatching { unregisterReceiver(packageReceiver) }
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false
            private set

        fun start(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, EnforcementService::class.java)) }
        }
    }
}
