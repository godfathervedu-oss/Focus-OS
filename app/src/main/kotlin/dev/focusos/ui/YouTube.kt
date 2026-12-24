package dev.focusos.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.focusos.config.VideoState
import dev.focusos.config.YouTubeCheck

@Composable
fun YouTubeScreen(vm: FocusViewModel, back: () -> Unit, open: (String) -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val diag by vm.diag.collectAsStateWithLifecycle()
    var link by remember { mutableStateOf("") }
    var accounts by remember(p.ytAccounts) { mutableStateOf(p.ytAccounts) }

    Page("YouTube study control", back) {
        Note("The official YouTube app cannot be fully controlled. FOCUS OS can notice some screens and step back from them during study, and YouTube updates can break this.")
        Line("Study environment", "Check how a link would be treated", tag = "row_env", onClick = { open("youtube/environment") })

        Heading("Restrictions in the official app")
        Toggle("Block Shorts", "Best effort", p.ytBlockShorts) { v -> vm.change { it.copy(ytBlockShorts = v) } }
        Toggle("Block Home recommendations", "Best effort", p.ytBlockHome) { v -> vm.change { it.copy(ytBlockHome = v) } }
        Toggle("Block Trending and Explore", "Best effort", p.ytBlockTrending) { v -> vm.change { it.copy(ytBlockTrending = v) } }
        Toggle("Block account switching", "Best effort, not guaranteed", p.ytBlockAccountSwitch) { v -> vm.change { it.copy(ytBlockAccountSwitch = v) } }
        Toggle("Restrict search and general browsing", "Saved for the study player", p.ytRestrictSearch) { v -> vm.change { it.copy(ytRestrictSearch = v) } }

        Heading("Approved channels and playlists")
        NotYet("The list is used by the link checker. It does not filter videos inside the official app.")
        OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth().testTag("channel_input"), singleLine = true,
            label = { Text("Channel or playlist link") }, placeholder = { Text("youtube.com/@channel") })
        SecondaryButton("Add to approved list", enabled = link.isNotBlank()) { vm.addChannel(link) { link = "" } }
        if (channels.isEmpty()) Note("Nothing approved yet.")
        channels.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Toggle(c.title, c.url, c.enabled) { vm.toggleChannel(c) } }
                TextButton(onClick = { vm.removeChannel(c) }) { Text("Remove") }
            }
        }

        Heading("Study video types")
        Toggle("Lectures", null, p.ytLectures) { v -> vm.change { it.copy(ytLectures = v) } }
        Toggle("One-shot revision videos", null, p.ytOneShots) { v -> vm.change { it.copy(ytOneShots = v) } }
        NotYet("Video types will apply in the dedicated study player.")

        Heading("Approved Google accounts")
        OutlinedTextField(accounts, { accounts = it }, Modifier.fillMaxWidth(), label = { Text("One email per line") }, minLines = 2)
        SecondaryButton("Save accounts", enabled = accounts != p.ytAccounts) { vm.change { it.copy(ytAccounts = accounts) } }
        Note("A note for you only. FOCUS OS never signs in and never asks for a password.")

        Heading("Detector diagnostics")
        val d = diag
        if (d == null) Note("Nothing seen yet. Start a study session and open YouTube.")
        else Note("Tab: ${d.selectedTab ?: "none"}. Keywords: ${d.keywords.joinToString().ifEmpty { "none" }}. View IDs: ${d.viewIds.sorted().take(14).joinToString()}")
    }
}

@Composable
fun YouTubeEnvironmentScreen(vm: FocusViewModel, back: () -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    var link by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<VideoState?>(null) }
    val tones = LocalTones.current
    fun color(s: VideoState) = when (s) {
        VideoState.APPROVED_CHANNEL, VideoState.APPROVED_PLAYLIST -> tones.ok
        VideoState.UNAPPROVED_CHANNEL, VideoState.SHORTS_BLOCKED -> tones.danger
        else -> tones.warn
    }
    Page("Study environment", back) {
        Banner("The study video player is not built yet", "This screen checks links against your list. It does not play video.", tones.warn)
        if (p.ytAccounts.isBlank()) Banner(VideoState.ACCOUNT_INCOMPLETE.title, VideoState.ACCOUNT_INCOMPLETE.detail, tones.warn)
        OutlinedTextField(link, { link = it; result = null }, Modifier.fillMaxWidth().testTag("env_input"), singleLine = true, label = { Text("YouTube link") })
        PrimaryButton("Check link", enabled = link.isNotBlank(), tag = "env_check") {
            result = YouTubeCheck.classify(link, channels.filter { it.enabled }.map { it.channelKey }.toSet())
        }
        result?.let { Banner(it.title, it.detail, color(it)) }
        Heading("What each result means")
        VideoState.values().forEach { Line(it.title, it.detail) }
    }
}
