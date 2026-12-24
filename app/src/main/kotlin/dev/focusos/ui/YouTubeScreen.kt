package dev.focusos.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun YouTubeScreen(vm: FocusViewModel) {
    val cfg by vm.cfg.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val diag by vm.diag.collectAsStateWithLifecycle()
    val locked by vm.locked.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var input by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("YouTube Guard", style = MaterialTheme.typography.headlineMedium)
        if (locked) LockedBanner()
        SectionCard("What this can and can't do") {
            Text("During Study Mode, while the official YouTube app is open, FOCUS OS watches navigation tab names and screen IDs (nothing else) and, when it sees a switched-on rule below, sends you to Library or Back. This is best effort: YouTube changes its app often, and it cannot guarantee account isolation or filter videos by channel.", style = MaterialTheme.typography.bodyMedium)
            Text("Approved channels are saved for the dedicated Study player (planned; needs the YouTube Data API), not enforced inside the official app.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionCard("Rules (Study Mode only)") {
            SwitchRow("Block Shorts", cfg.ytBlockShorts, !locked) { v -> vm.updateCfg { it.copy(ytBlockShorts = v) } }
            SwitchRow("Block Home recommendations", cfg.ytBlockHome, !locked, "Turn off if it interrupts videos you opened from Search.") { v -> vm.updateCfg { it.copy(ytBlockHome = v) } }
            SwitchRow("Block Trending / Explore", cfg.ytBlockTrending, !locked) { v -> vm.updateCfg { it.copy(ytBlockTrending = v) } }
            SwitchRow("Block account switching", cfg.ytBlockAccountSwitch, !locked, "Detects the switch-account screen and backs out. Not guaranteed.") { v -> vm.updateCfg { it.copy(ytBlockAccountSwitch = v) } }
        }
        SectionCard("Approved channels & playlists") {
            OutlinedTextField(value = input, onValueChange = { input = it }, singleLine = true, enabled = !locked, modifier = Modifier.fillMaxWidth(),
                label = { Text("Channel or playlist link") }, placeholder = { Text("youtube.com/@channel") })
            Button(enabled = !locked && input.isNotBlank(), onClick = { vm.addChannel(input) { m -> Toast.makeText(ctx, m, Toast.LENGTH_LONG).show(); if (m.startsWith("Added")) input = "" } }) { Text("Add") }
            if (channels.isEmpty()) Text("None yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            channels.forEach { c ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(c.title); Text(c.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                    Switch(checked = c.enabled, enabled = !locked, onCheckedChange = { vm.toggleChannel(c) })
                    TextButton(enabled = !locked, onClick = { vm.removeChannel(c) }) { Text("Remove") }
                }
            }
        }
        SectionCard("Diagnostics (last YouTube screen seen)") {
            val d = diag
            if (d == null) Text("Nothing captured yet. Start a Study session and open YouTube.")
            else {
                Text("Selected tab: ${d.selectedTab ?: "—"}")
                Text("Keywords: ${d.keywords.joinToString().ifEmpty { "—" }}")
                Text("View IDs: ${d.viewIds.sorted().take(14).joinToString().ifEmpty { "—" }}", style = MaterialTheme.typography.bodySmall)
            }
            Text("If Shorts or Home aren't caught, send me these values: the rules use them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
