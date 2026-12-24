package dev.focusos.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.lifecycle.compose.collectAsStateWithLifecycle

fun openSettings(ctx: Context, action: String, forThisApp: Boolean = false) {
    val i = Intent(action)
    if (forThisApp) i.data = Uri.parse("package:${ctx.packageName}")
    runCatching { ctx.startActivity(i) }.onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
}

private data class Permission(val name: String, val granted: Boolean, val why: String, val steps: String, val request: () -> Unit)

/** Used by onboarding and device control: state comes from Android; every request is explained first. */
@Composable
fun PermissionList(vm: FocusViewModel) {
    val ctx = LocalContext.current
    val d by vm.device.collectAsStateWithLifecycle()
    var explain by remember { mutableStateOf<Permission?>(null) }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // Android stops showing the prompt after a refusal; the settings page is the fallback.
        if (!ok) runCatching { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }
    }
    val list = listOf(
        Permission("Usage access", d.usage, "Measures time spent in each app, so limits and study totals work.",
            "Find FOCUS OS in the list and allow usage access.") { openSettings(ctx, Settings.ACTION_USAGE_ACCESS_SETTINGS) },
        Permission("Accessibility", d.accessibility, "Sees which app is open, so blocked apps can be closed. In YouTube and browsers it also reads tab names, view IDs and the site address. It never reads messages or typed text.",
            "Open Installed apps, choose FOCUS OS and switch it on. If greyed out: App info, the ⋮ menu, Allow restricted settings.") { openSettings(ctx, Settings.ACTION_ACCESSIBILITY_SETTINGS) },
        Permission("Notifications", d.notifications, "Session countdown, limit warnings and reminders.", "Allow notifications for FOCUS OS.") {
            if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
            else openSettings(ctx, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)
        },
        Permission("Battery optimisation off", d.battery, "Stops the phone from shutting down the session timer and blocking.",
            "Set FOCUS OS to Unrestricted or Don't optimise. On Samsung, also add it to Never sleeping apps.") { openSettings(ctx, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) },
    )
    list.forEach { x ->
        Line(x.name, x.why, value = if (x.granted) "Granted" else "Pending",
            valueColor = if (x.granted) LocalTones.current.ok else LocalTones.current.warn, tag = "perm_${x.name}",
            onClick = {
                // Turning protection on is free; revisiting a granted permission (to switch it off) needs the PIN.
                if (x.granted) vm.protect("Manage the ${x.name} permission.") { x.request() } else explain = x
            })
    }
    explain?.let { x ->
        AlertDialog(
            onDismissRequest = { explain = null }, title = { Text(x.name) },
            text = { Text("${x.why}\n\n${x.steps}") },
            confirmButton = { TextButton(onClick = { explain = null; x.request() }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { explain = null }) { Text("Not now") } },
        )
    }
}

@Composable
fun DeviceScreen(vm: FocusViewModel, back: () -> Unit) {
    val ctx = LocalContext.current
    val p by vm.prefs.collectAsStateWithLifecycle()
    val d by vm.device.collectAsStateWithLifecycle()
    Page("Device control", back) {
        Heading("Permissions")
        PermissionList(vm)
        SecondaryButton("Open app info") { vm.protect("Open app settings.") { openSettings(ctx, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) } }

        Heading("Display")
        Toggle("Grayscale during Study Mode", "Your preference", p.grayscale) { v -> vm.change { it.copy(grayscale = v) } }
        NotYet("Android does not let ordinary apps switch grayscale. Turn it on yourself under Accessibility, colour correction.")
        SecondaryButton("Open accessibility settings") { vm.protect("Open accessibility settings.") { openSettings(ctx, Settings.ACTION_ACCESSIBILITY_SETTINGS) } }
        Line("Restore previous display", "Nothing to restore: this app has not changed your display", value = "Not needed")

        Heading("Notifications during study")
        NotYet("Silencing other apps is not implemented, so no Do Not Disturb access is requested.")

        Heading("Background")
        Line("Blocking service", value = if (d.accessibilityConnected) "Running" else "Not running")
        Line("Session and timer service", value = if (d.serviceRunning) "Running" else "Not running")
        Line("Restart after reboot", "Registered. Verify once on your phone.", value = "On")
        Line("Display over other apps", "The block screen uses Accessibility instead", value = "Not needed")
    }
}

@Composable
fun AdminScreen(vm: FocusViewModel, back: () -> Unit) {
    val admin by vm.admin.collectAsStateWithLifecycle()
    var current by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var forgot by remember { mutableStateOf(false) }
    fun clear() { current = ""; pin = ""; again = ""; code = "" }

    Page("Administrator protection", back) {
        if (!admin.hasPin) PinSetup(vm)
        else if (!forgot) {
            Status("PIN is set", LocalTones.current.ok)
            Heading("Change PIN")
            PinField(current, "Current PIN", "pin_current") { current = it }
            PinField(pin, "New PIN", "pin_new") { pin = it }
            PinField(again, "Repeat new PIN", "pin_again") { again = it }
            PrimaryButton("Change PIN", enabled = current.length >= 4 && pin.length >= 4 && again.length >= 4, tag = "change_pin") {
                vm.changePin(current, pin, again) { ok -> if (ok) clear() else current = "" }
            }
            SecondaryButton("Remove PIN", enabled = current.length >= 4) { vm.removePin(current) { clear() } }
            TextButton(onClick = { clear(); forgot = true }) { Text("Forgot the PIN?") }
        } else {
            Heading("Reset with recovery code")
            OutlinedTextField(code, { code = it.take(20) }, Modifier.fillMaxWidth().testTag("recovery_code"), singleLine = true,
                label = { Text("Recovery code") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
            PinField(pin, "New PIN", "pin_new") { pin = it }
            PinField(again, "Repeat new PIN", "pin_again") { again = it }
            PrimaryButton("Reset PIN", enabled = code.isNotBlank() && pin.length >= 4 && again.length >= 4) {
                vm.recoverPin(code, pin, again) { ok -> if (ok) { clear(); forgot = false } }
            }
            TextButton(onClick = { clear(); forgot = false }) { Text("Back") }
        }
        Note("Five wrong tries start a short lockout that doubles, up to 15 minutes. Only salted hashes are stored.")

        Heading("What the PIN protects")
        listOf("Ending a Maximum session early", "Any change that gives more access", "Extra time and reset of policies",
            "Administrator settings and granted permissions", "Deleting study history").forEach { Note("• $it", MaterialTheme.colorScheme.onSurface) }

        Heading("Uninstall protection")
        Line("Prevent uninstalling", "Needs device-owner management, planned for later", value = "Not available")
        Note("The PIN protects screens inside this app only. It cannot stop uninstalling, safe mode or clearing app data from Android.", LocalTones.current.warn)
    }
}

@Composable
fun PinSetup(vm: FocusViewModel) {
    var pin by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var recovery by remember { mutableStateOf<String?>(null) }
    val admin by vm.admin.collectAsStateWithLifecycle()

    if (!admin.hasPin) {
        Note("Let a parent or trusted person choose this PIN.", MaterialTheme.colorScheme.onSurface)
        PinField(pin, "New PIN (4 to 12 digits)", "setup_pin") { pin = it; error = "" }
        PinField(again, "Repeat PIN", "setup_pin_again") { again = it; error = "" }
        if (error.isNotEmpty()) Note(error, MaterialTheme.colorScheme.error)
        PrimaryButton("Save PIN", enabled = pin.length >= 4 && again.length >= 4, tag = "save_pin") {
            vm.createPin(pin, again) { e, c -> if (e != null) error = e else { recovery = c; pin = ""; again = "" } }
        }
    } else Status("PIN is set", LocalTones.current.ok)

    recovery?.let { c ->
        AlertDialog(
            onDismissRequest = {}, title = { Text("Write down the recovery code") },
            text = { Text("$c\n\nIt resets a forgotten PIN and is shown only now. Give it to the same trusted person.", Modifier.testTag("recovery_text")) },
            confirmButton = { TextButton(modifier = Modifier.testTag("recovery_ok"), onClick = { recovery = null }) { Text("I've written it down") } },
        )
    }
}
