package dev.focusos.service

import android.content.Context
import dev.focusos.FocusApp
import dev.focusos.config.Accountability
import dev.focusos.config.TargetState
import dev.focusos.engine.Notifier
import dev.focusos.usage.DayWindow
import kotlinx.coroutines.flow.first
import java.time.LocalTime
import java.time.ZoneId

/** One gentle reminder a day, after the planned finish time, if the minimum is not met. Never locks anything. */
object StudyReminder {
    suspend fun check(app: FocusApp) {
        val p = app.settings.cfg.value
        val now = LocalTime.now()
        if (!p.onboarded || !p.missedReminder || now.hour * 60 + now.minute < p.studyEndMin) return
        val day = DayWindow.dayStartMs(System.currentTimeMillis(), p.resetHour * 60, ZoneId.systemDefault())
        val file = app.getSharedPreferences("focusos_reminder", Context.MODE_PRIVATE)
        if (file.getLong("day", 0) == day) return
        val stats = app.sessionController.observeStats().first().associateBy { it.sessionId }
        val self = app.sessionController.observeSessions().first().filter { it.startWallMs >= day }.sumOf {
            val s = stats[it.id]
            (it.consumedMs - (s?.breakMs ?: 0) - (s?.aiMs ?: 0) - (s?.commMs ?: 0)).coerceAtLeast(0)
        }
        if (Accountability.state(self, p, dayOver = true) != TargetState.MISSED) return
        file.edit().putLong("day", day).apply()
        Notifier.alert(app, 2002, "Today's self-study target isn't met yet", "${self / 60_000} of ${p.selfMinMin} minutes. A short session still counts.")
    }
}
