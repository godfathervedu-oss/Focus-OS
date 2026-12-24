package dev.focusos.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date

private fun open(ctx: Context, i: Intent) { runCatching { ctx.startActivity(i) } }

@Composable
fun SettingsScreen(vm: FocusViewModel) {
    val ctx = LocalContext.current
    val cfg by vm.cfg.collectAsStateWithLifecycle()
    val perms by vm.perms.collectAsStateWithLifecycle()
    val locked by vm.locked.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val log by vm.log.collectAsStateWithLifecycle()
    val installs by vm.installs.collectAsStateWithLifecycle()
    val en = !locked
    val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_LONG).show()
    var pin by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings & Recovery", style = MaterialTheme.typography.headlineMedium)
        if (locked) LockedBanner()

        SectionCard("Permissions") {
            PermRow("Usage access", perms.usage, "Measures time per app") { open(ctx, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            PermRow("Accessibility service", perms.accessibility, "Detects and blocks apps") { open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            PermRow("Notifications", perms.notifications, "Warnings and session alerts") { open(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }
            PermRow("Battery: unrestricted", perms.battery, "Keeps the service alive on Samsung") { open(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            Text("Samsung / Android 13+: if the Accessibility toggle is greyed out, open App info → ⋮ (top right) → “Allow restricted settings”, then try again. Also set Settings → Battery → Background usage limits → Never sleeping apps → add FOCUS OS.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }) { Text("Open App info") }
        }

        SectionCard("Normal Mode") {
            MinutesField("Daily reset hour (0–23)", cfg.resetHour, en, Modifier.fillMaxWidth()) { v -> vm.updateCfg { it.copy(resetHour = v.coerceIn(0, 23)) } }
            MinutesField("Cooldown (minutes) before a limit increase takes effect; 0 = instant", cfg.looseningCooldownMin, en, Modifier.fillMaxWidth()) { v -> vm.updateCfg { it.copy(looseningCooldownMin = v) } }
            SwitchRow("Warning notifications (5 min and 1 min left)", cfg.warningsEnabled, en) { v -> vm.updateCfg { it.copy(warningsEnabled = v) } }
        }

        SectionCard("Study Mode") {
            MinutesField("Standard: seconds to wait before ending early", cfg.standardCancelWaitSec, en, Modifier.fillMaxWidth()) { v -> vm.updateCfg { it.copy(standardCancelWaitSec = v) } }
            MinutesField("Maximum: minutes to wait for emergency release", cfg.maxEmergencyWaitMin, en, Modifier.fillMaxWidth()) { v -> vm.updateCfg { it.copy(maxEmergencyWaitMin = v.coerceAtLeast(1)) } }
            SwitchRow("Block the Settings app in Maximum mode", cfg.lockSettingsInMax, en, "Also stops you revoking the Accessibility service mid-session.") { v -> vm.updateCfg { it.copy(lockSettingsInMax = v) } }
        }

        SectionCard("Browser guard (Study Mode)") {
            SwitchRow("Enforce website allow-list in Chrome / Samsung Internet / others", cfg.browserGuard, en, "Reads only the domain in the address bar. Best effort; searching on an allowed search site is allowed.") { v -> vm.updateCfg { it.copy(browserGuard = v) } }
            OutlinedTextField(value = cfg.browserAllow, onValueChange = { v -> vm.updateCfg { it.copy(browserAllow = v) } }, enabled = en, modifier = Modifier.fillMaxWidth(),
                label = { Text("Allowed domains (one per line; empty = allow all)") }, minLines = 3)
            OutlinedTextField(value = cfg.browserBlock, onValueChange = { v -> vm.updateCfg { it.copy(browserBlock = v) } }, enabled = en, modifier = Modifier.fillMaxWidth(),
                label = { Text("Always blocked domains") }, minLines = 2)
        }

        SectionCard("Recovery") {
            Text(if (cfg.pinHash.isEmpty()) "No recovery PIN set." else "A recovery PIN is set.")
            Text("The PIN lets a parent or trusted person end a Maximum session immediately. Give it to them and don't keep it yourself. Only a salted hash is stored.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val kb = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
            OutlinedTextField(value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(12) }, label = { Text("New PIN (4–12 digits)") }, singleLine = true, enabled = en, visualTransformation = PasswordVisualTransformation(), keyboardOptions = kb, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = pin2, onValueChange = { pin2 = it.filter(Char::isDigit).take(12) }, label = { Text("Repeat PIN") }, singleLine = true, enabled = en, visualTransformation = PasswordVisualTransformation(), keyboardOptions = kb, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = en, onClick = { vm.setPin(pin, pin2) { toast(it) }; pin = ""; pin2 = "" }) { Text("Save PIN") }
                if (cfg.pinHash.isNotEmpty()) OutlinedButton(enabled = en, onClick = { vm.clearPin { toast(it) } }) { Text("Remove") }
            }
            HorizontalDivider()
            Text("Other ways out: Standard sessions end after the wait above; Maximum sessions end by themselves, by the emergency wait, or with the PIN. Revoking the Accessibility service in Android Settings always works when no Maximum session is running. Emergency calls are never blocked.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled = en, onClick = { confirmReset = true }) { Text("Reset all app policies to defaults") }
        }

        if (pending.isNotEmpty()) SectionCard("Scheduled (cooldown) changes") {
            pending.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${p.policy.label}: applies ${fmt.format(Date(p.applyAtMs))}", Modifier.weight(1f))
                    TextButton(enabled = en, onClick = { vm.cancelPending(p) }) { Text("Cancel") }
                }
            }
        }

        SectionCard("Change log") {
            if (log.isEmpty()) Text("No changes yet.")
            log.take(25).forEach { Text("${fmt.format(Date(it.timeMs))} · ${it.summary} (${it.outcome.lowercase()})", style = MaterialTheme.typography.bodySmall) }
        }

        SectionCard("Install history") {
            if (installs.isEmpty()) Text("No installs seen since FOCUS OS started watching.")
            installs.take(25).forEach { Text("${fmt.format(Date(it.timeMs))} · ${it.kind.lowercase()} · ${it.label}", style = MaterialTheme.typography.bodySmall) }
            Text("New apps start unreviewed and are blocked in Study Mode until you approve them in the Apps tab.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionCard("Privacy") {
            Text("Everything stays on this phone. The app has no internet permission. It never reads messages, passwords or typed text, and stores no screen content. The accessibility service only sees which app is open and, inside YouTube and browsers, tab names, view IDs and the address-bar domain.")
        }
    }

    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, title = { Text("Reset all policies?") },
        text = { Text("Every limit and classification you changed is replaced by the suggested defaults. This is recorded in the change log.") },
        confirmButton = { Button(onClick = { confirmReset = false; vm.resetPolicies { toast(it) } }) { Text("Reset") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
    )
}

@Composable
private fun PermRow(name: String, ok: Boolean, why: String, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("$name: ${if (ok) "ON ✓" else "OFF"}", color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!ok) Button(onClick = onFix) { Text("Fix") }
    }
}
