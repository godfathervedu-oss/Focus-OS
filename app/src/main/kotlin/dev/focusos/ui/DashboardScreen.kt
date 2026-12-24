package dev.focusos.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.core.Mode
import dev.focusos.policy.LimitEditEngine
import dev.focusos.policy.PolicyContext
import dev.focusos.policy.PolicyEngine
import dev.focusos.policy.Verdict
import dev.focusos.session.SessionEngine
import dev.focusos.session.SessionStatus
import java.text.DateFormat
import java.util.Date

@Composable
fun DashboardScreen(vm: FocusViewModel, onOpenStudy: () -> Unit, onOpenSettings: () -> Unit) {
    val apps by vm.apps.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val clock by vm.clock.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val perms by vm.perms.collectAsStateWithLifecycle()
    val own = LocalContext.current.packageName
    val s = session
    val active = s != null && s.status == SessionStatus.ACTIVE && SessionEngine.remainingMs(s, clock) > 0
    val total = usage.today.filterKeys { it != own }.values.sum()
    val byPkg = apps.associateBy { it.packageName }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Dashboard", style = MaterialTheme.typography.headlineMedium) }

        if (!perms.accessibility || !usage.hasAccess) item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Enforcement is not fully on", style = MaterialTheme.typography.titleMedium)
                    Text(buildString {
                        if (!perms.accessibility) append("Accessibility service is off, so nothing can be blocked. ")
                        if (!usage.hasAccess) append("Usage access is off, so time can't be measured.")
                    })
                    Button(onClick = onOpenSettings) { Text("Fix in Settings") }
                }
            }
        }

        item {
            if (active && s != null) {
                val rem = SessionEngine.remainingMs(s, clock)
                val ctx = PolicyContext(s.mode, sessionUsageMs = usage.session)
                val decisions = apps.map { PolicyEngine.decide(it.packageName, it, ctx) }
                val allowed = decisions.count { it.verdict != Verdict.BLOCK }
                Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (s.mode == Mode.STUDY_MAXIMUM) "MAXIMUM STUDY SESSION" else "STUDY SESSION", style = MaterialTheme.typography.labelLarge)
                        Text(fmtHms(rem), fontSize = 56.sp, style = MaterialTheme.typography.displayMedium)
                        LinearProgressIndicator(progress = { SessionEngine.consumedMs(s, clock).toFloat() / s.durationMs }, Modifier.fillMaxWidth())
                        Text("$allowed apps allowed · ${decisions.size - allowed} restricted · ${usage.attempts} blocked attempts today")
                        Text("WhatsApp and essential apps stay available.")
                        Button(onClick = onOpenStudy) { Text("Open session") }
                    }
                }
            } else {
                Card(shape = RoundedCornerShape(28.dp)) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("NORMAL MODE", style = MaterialTheme.typography.labelLarge)
                        Text("Phone use: ${fmtMin(total)} today", style = MaterialTheme.typography.headlineSmall)
                        Text("${usage.attempts} blocked attempts today", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = onOpenStudy, modifier = Modifier.fillMaxWidth()) { Text("Start Study", fontSize = 18.sp) }
                    }
                }
            }
        }

        val top = usage.today.filterKeys { it != own }.entries.sortedByDescending { it.value }.take(8)
        if (top.isNotEmpty()) item {
            SectionCard("Today's apps") {
                top.forEach { (pkg, used) ->
                    val p = byPkg[pkg]
                    val limit = p?.takeIf { LimitEditEngine.normalLimitMs(it) != Long.MAX_VALUE }?.let { LimitEditEngine.normalLimitMs(it) }
                    UsageBar(p?.label ?: pkg, pkg, used, limit)
                }
            }
        }

        val pendingApps = apps.count { !it.classified }
        if (pendingApps > 0) item {
            SectionCard("Needs review") { Text("$pendingApps new or unreviewed apps are blocked in Study Mode until you approve them (Apps tab).") }
        }

        if (sessions.isNotEmpty()) item {
            val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            SectionCard("Study history") {
                sessions.take(5).forEach {
                    Text("${fmt.format(Date(it.startWallMs))} · ${it.durationMs / 60_000} min · ${if (it.mode == Mode.STUDY_MAXIMUM) "Maximum" else "Standard"} · ${it.status.name.lowercase()}")
                }
            }
        }
    }
}
