package dev.focusos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StatsScreen(vm: FocusViewModel) {
    val usage by vm.usage.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val week by vm.week.collectAsStateWithLifecycle()
    val own = LocalContext.current.packageName
    LaunchedEffect(Unit) { vm.loadWeek() }
    val byPkg = apps.associateBy { it.packageName }
    val rows = usage.today.filterKeys { it != own }.entries.sortedByDescending { it.value }.take(15)

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Statistics", style = MaterialTheme.typography.headlineMedium) }
        if (!usage.hasAccess) item { Text("Usage access is off. Grant it in Settings → Permissions to see statistics.", color = MaterialTheme.colorScheme.error) }
        item {
            SectionCard("Last 7 days (total phone use)") {
                val max = (week.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
                val day = SimpleDateFormat("EEE", Locale.getDefault())
                Row(Modifier.fillMaxWidth().height(140.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                    week.forEach { (start, ms) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                            Text(fmtMin(ms), style = MaterialTheme.typography.labelSmall)
                            Box(Modifier.fillMaxWidth().height((90f * ms / max).dp.coerceAtLeast(2.dp)).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp)))
                            Text(day.format(Date(start)), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Text("Android only keeps detailed usage events for a limited time, so older days may read low.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SectionCard("Today by app") {
                if (rows.isEmpty()) Text("No usage recorded yet.")
                rows.forEach { (pkg, ms) -> UsageBar(byPkg[pkg]?.label ?: pkg, pkg, ms, null) }
            }
        }
    }
}
