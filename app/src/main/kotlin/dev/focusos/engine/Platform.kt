package dev.focusos.engine

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.focusos.MainActivity
import dev.focusos.session.Clock
import dev.focusos.usage.EventKind
import dev.focusos.usage.UsageEvent

object Platform {
    fun clock(ctx: Context): Clock {
        val boot = try { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT) } catch (e: Exception) { 0 }
        return Clock(System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot)
    }

    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
    }

    fun isAccessibilityEnabled(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.split(':').any {
            ComponentName.unflattenFromString(it)?.let { c -> c.packageName == ctx.packageName } == true
        }
    }

    fun notificationsEnabled(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    fun ignoringBatteryOptimizations(ctx: Context) =
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

    fun isInteractive(ctx: Context) = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    /** Packages that must never be blocked and that are resolved at runtime: current launcher, dialer, keyboards. */
    @Suppress("DEPRECATION")
    fun dynamicCritical(ctx: Context): Pair<Set<String>, String?> {
        val set = HashSet<String>()
        val home = ctx.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
        home?.let { set += it }
        runCatching { (ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).defaultDialerPackage?.let { set += it } }
        runCatching { (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.forEach { set += it.packageName } }
        return set to home
    }
}

object UsageReader {
    fun events(ctx: Context, startMs: Long, endMs: Long): List<UsageEvent> {
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val q = usm.queryEvents(startMs, endMs)
        val out = ArrayList<UsageEvent>()
        val e = UsageEvents.Event()
        while (q.hasNextEvent()) {
            q.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> out += UsageEvent(e.timeStamp, EventKind.RESUMED, e.packageName, e.className ?: "")
                UsageEvents.Event.ACTIVITY_PAUSED -> out += UsageEvent(e.timeStamp, EventKind.PAUSED, e.packageName, e.className ?: "")
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> out += UsageEvent(e.timeStamp, EventKind.SCREEN_OFF)
            }
        }
        return out
    }
}

object Notifier {
    const val CH_SESSION = "session"
    const val CH_ALERTS = "alerts"
    const val FG_ID = 1001

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_SESSION, "Session & status", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERTS, "Warnings & alerts", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun open(ctx: Context) = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    fun foreground(ctx: Context, text: String, countdownEndWallMs: Long?): Notification {
        val b = NotificationCompat.Builder(ctx, CH_SESSION)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock).setContentTitle("FOCUS OS").setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(ctx))
        if (countdownEndWallMs != null) b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(countdownEndWallMs).setShowWhen(true)
        return b.build()
    }

    fun alert(ctx: Context, id: Int, title: String, text: String) {
        if (!Platform.notificationsEnabled(ctx)) return
        val n = NotificationCompat.Builder(ctx, CH_ALERTS).setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(title).setContentText(text).setAutoCancel(true).setContentIntent(open(ctx)).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }
}
