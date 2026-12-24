package dev.focusos.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.*

private enum class Dest(val route: String, val label: String, val icon: ImageVector) {
    Dashboard("dashboard", "Home", Icons.Filled.Home),
    Apps("apps", "Apps", Icons.AutoMirrored.Filled.List),
    Study("study", "Study", Icons.Filled.Lock),
    YouTube("youtube", "YouTube", Icons.Filled.PlayArrow),
    Stats("stats", "Stats", Icons.Filled.Info),
    Settings("settings", "Settings", Icons.Filled.Settings),
}

private fun NavHostController.go(route: String) = navigate(route) {
    popUpTo(graph.startDestinationId) { saveState = true }; launchSingleTop = true; restoreState = true
}

@Composable
fun FocusRoot(vm: FocusViewModel = viewModel()) {
    val nav = rememberNavController()
    val current = nav.currentBackStackEntryAsState().value?.destination?.route
    Scaffold(bottomBar = {
        NavigationBar {
            Dest.values().forEach { d ->
                NavigationBarItem(selected = current == d.route, onClick = { nav.go(d.route) },
                    icon = { Icon(d.icon, contentDescription = d.label) }, label = { Text(d.label) })
            }
        }
    }) { pad ->
        NavHost(nav, startDestination = Dest.Dashboard.route, modifier = Modifier.padding(pad)) {
            composable(Dest.Dashboard.route) { DashboardScreen(vm, onOpenStudy = { nav.go(Dest.Study.route) }, onOpenSettings = { nav.go(Dest.Settings.route) }) }
            composable(Dest.Apps.route) { AppsScreen(vm) }
            composable(Dest.Study.route) { StudyScreen(vm) }
            composable(Dest.YouTube.route) { YouTubeScreen(vm) }
            composable(Dest.Stats.route) { StatsScreen(vm) }
            composable(Dest.Settings.route) { SettingsScreen(vm) }
        }
    }
}
