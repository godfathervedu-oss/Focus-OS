package dev.focusos.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Cfg(
    val resetHour: Int = 0,                       // usage day starts at this local hour
    val looseningCooldownMin: Int = 0,            // 0 = loosening edits apply immediately
    val standardCancelWaitSec: Int = 60,
    val maxEmergencyWaitMin: Int = 15,
    val lockSettingsInMax: Boolean = true,
    val warningsEnabled: Boolean = true,
    val ytBlockShorts: Boolean = true,
    val ytBlockHome: Boolean = true,
    val ytBlockTrending: Boolean = true,
    val ytBlockAccountSwitch: Boolean = true,
    val browserGuard: Boolean = true,
    val browserAllow: String = "wikipedia.org\nncert.nic.in\nkhanacademy.org\ngoogle.com",
    val browserBlock: String = "",
    val pinSalt: String = "",
    val pinHash: String = "",
)

/** Plain SharedPreferences: the values are small, local and non-secret (the PIN is stored only as a salted hash). */
class SettingsStore(context: Context) {
    private val p = context.getSharedPreferences("focusos_settings", Context.MODE_PRIVATE)
    private val _cfg = MutableStateFlow(load())
    val cfg: StateFlow<Cfg> = _cfg

    private fun load(): Cfg {
        val d = Cfg()
        return Cfg(
            p.getInt("resetHour", d.resetHour), p.getInt("looseningCooldownMin", d.looseningCooldownMin),
            p.getInt("standardCancelWaitSec", d.standardCancelWaitSec), p.getInt("maxEmergencyWaitMin", d.maxEmergencyWaitMin),
            p.getBoolean("lockSettingsInMax", d.lockSettingsInMax), p.getBoolean("warningsEnabled", d.warningsEnabled),
            p.getBoolean("ytBlockShorts", d.ytBlockShorts), p.getBoolean("ytBlockHome", d.ytBlockHome),
            p.getBoolean("ytBlockTrending", d.ytBlockTrending), p.getBoolean("ytBlockAccountSwitch", d.ytBlockAccountSwitch),
            p.getBoolean("browserGuard", d.browserGuard), p.getString("browserAllow", d.browserAllow) ?: d.browserAllow,
            p.getString("browserBlock", d.browserBlock) ?: d.browserBlock,
            p.getString("pinSalt", "") ?: "", p.getString("pinHash", "") ?: "",
        )
    }

    @Synchronized
    fun update(f: (Cfg) -> Cfg) {
        val c = f(_cfg.value)
        p.edit()
            .putInt("resetHour", c.resetHour.coerceIn(0, 23)).putInt("looseningCooldownMin", c.looseningCooldownMin.coerceAtLeast(0))
            .putInt("standardCancelWaitSec", c.standardCancelWaitSec.coerceAtLeast(0)).putInt("maxEmergencyWaitMin", c.maxEmergencyWaitMin.coerceAtLeast(1))
            .putBoolean("lockSettingsInMax", c.lockSettingsInMax).putBoolean("warningsEnabled", c.warningsEnabled)
            .putBoolean("ytBlockShorts", c.ytBlockShorts).putBoolean("ytBlockHome", c.ytBlockHome)
            .putBoolean("ytBlockTrending", c.ytBlockTrending).putBoolean("ytBlockAccountSwitch", c.ytBlockAccountSwitch)
            .putBoolean("browserGuard", c.browserGuard).putString("browserAllow", c.browserAllow)
            .putString("browserBlock", c.browserBlock).putString("pinSalt", c.pinSalt).putString("pinHash", c.pinHash)
            .apply()
        _cfg.value = load()
    }
}
