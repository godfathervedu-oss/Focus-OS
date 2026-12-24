package dev.focusos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import dev.focusos.config.ThemeChoice
import androidx.compose.foundation.isSystemInDarkTheme
import kotlinx.coroutines.launch

private enum class Tab(val route: String, val label: String) {
    HOME("home", "Home"), STUDY("study", "Study"), APPS("apps", "Apps"), RULES("rules", "Rules"), STATS("stats", "Stats"), SETTINGS("settings", "Settings");
    val icon get() = when (this) {
        HOME -> FocusIcons.Home; STUDY -> FocusIcons.Study; APPS -> FocusIcons.Apps
        RULES -> FocusIcons.Rules; STATS -> FocusIcons.Stats; SETTINGS -> FocusIcons.Settings
    }
}

fun NavHostController.tab(route: String) = navigate(route) {
    popUpTo(graph.startDestinationId) { saveState = true }; launchSingleTop = true; restoreState = true
}
fun NavHostController.open(route: String) = navigate(route) { launchSingleTop = true }

@Composable
fun FocusRoot(vm: FocusViewModel) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val dark = when (prefs.theme) { ThemeChoice.DARK -> true; ThemeChoice.LIGHT -> false; ThemeChoice.SYSTEM -> isSystemInDarkTheme() }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
    }
    FocusTheme(prefs.theme) {
        val snack = remember { SnackbarHostState() }
        val message by vm.message.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        LaunchedEffect(message) { message?.let { vm.messageShown(); snack.currentSnackbarData?.dismiss(); scope.launch { snack.showSnackbar(it) } } }
        val nav = rememberNavController()
        val entry by nav.currentBackStackEntryAsState()
        val route = entry?.destination?.route ?: "home"

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snack) },
            bottomBar = { if (prefs.onboarded) BottomBar(route) { nav.tab(it) } },
        ) { pad ->
            Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding()) {
                if (!prefs.onboarded) Onboarding(vm) else AppNav(vm, nav)
            }
        }
        PinGate(vm)
    }
}

@Composable
private fun BottomBar(route: String, onSelect: (String) -> Unit) {
    // Sub-screens highlight the tab they belong to.
    val current = when (route.substringBefore('/')) {
        "app" -> "apps"
        "ai", "youtube", "communication", "device", "admin" -> "rules"
        "settings" -> "settings"
        else -> route.substringBefore('/')
    }
    Column(Modifier.background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
        Rule()
        Row(Modifier.fillMaxWidth()) {
            Tab.values().forEach { t ->
                val on = current == t.route
                val tint = if (on) MaterialTheme.colorScheme.onSurface else LocalTones.current.muted
                Column(
                    Modifier.weight(1f).selectable(on, role = Role.Tab) { onSelect(t.route) }.testTag("nav_${t.route}").heightIn(min = 60.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(24.dp, 2.dp).background(if (on) tint else Color.Transparent))
                    Spacer(Modifier.height(8.dp))
                    Icon(t.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    Text(t.label, color = tint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip, softWrap = false,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun AppNav(vm: FocusViewModel, nav: NavHostController) {
    val back: () -> Unit = { nav.popBackStack() }
    val open: (String) -> Unit = { nav.open(it) }
    NavHost(nav, startDestination = "home") {
        composable("home") { HomeScreen(vm, { nav.tab(it) }, open) }
        composable("study") { StudyScreen(vm, open) }
        composable("apps") { AppsScreen(vm, open) }
        composable("app/{pkg}") { AppDetailScreen(vm, it.arguments?.getString("pkg").orEmpty(), back) }
        composable("rules") { RulesScreen(vm, open) }
        composable("rules/study") { StudyConfigScreen(vm, back, open) }
        composable("rules/normal") { NormalModeScreen(vm, back, open) }
        composable("ai") { AiScreen(vm, back, open) }
        composable("ai/gateway") { GatewayScreen(vm, back) }
        composable("youtube") { YouTubeScreen(vm, back, open) }
        composable("youtube/environment") { YouTubeEnvironmentScreen(vm, back) }
        composable("communication") { CommunicationScreen(vm, back, open) }
        composable("device") { DeviceScreen(vm, back) }
        composable("admin") { AdminScreen(vm, back) }
        composable("stats") { StatsScreen(vm) }
        composable("settings") { SettingsScreen(open) }
        composable("settings/appearance") { AppearanceScreen(vm, back) }
        composable("settings/schedule") { ScheduleScreen(vm, back) }
        composable("settings/battery") { BatteryScreen(vm, back) }
        composable("settings/privacy") { PrivacyScreen(back) }
        composable("settings/data") { DataScreen(vm, back) }
        composable("settings/about") { AboutScreen(back) }
    }
}

@Composable
private fun PinGate(vm: FocusViewModel) {
    val gate by vm.gate.collectAsStateWithLifecycle()
    val g = gate ?: return
    var pin by remember(g) { mutableStateOf("") }
    var error by remember(g) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = vm::dismissGate,
        title = { Text("Administrator PIN") },
        text = {
            Column {
                Text(g.reason, style = MaterialTheme.typography.bodyMedium)
                PinField(pin, "PIN", "gate_pin") { pin = it; error = "" }
                if (error.isNotEmpty()) Note(error, MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(enabled = pin.length >= 4, modifier = Modifier.testTag("gate_ok"), onClick = { vm.enterGatePin(pin) { error = it }; pin = "" }) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = vm::dismissGate) { Text("Cancel") } },
    )
}
