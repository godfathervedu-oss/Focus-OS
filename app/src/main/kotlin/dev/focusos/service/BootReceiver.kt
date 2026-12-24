package dev.focusos.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** After a reboot: restart the service; it immediately ticks the persisted session (reboot recovery). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) EnforcementService.start(context)
    }
}
