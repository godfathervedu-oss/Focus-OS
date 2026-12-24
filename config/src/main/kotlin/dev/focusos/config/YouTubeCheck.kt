package dev.focusos.config

import dev.focusos.guards.ChannelUrlParser

enum class VideoState(val title: String, val detail: String) {
    APPROVED_CHANNEL("Approved channel", "This channel is on your list."),
    UNAPPROVED_CHANNEL("Not approved", "This channel or playlist is not on your list."),
    APPROVED_PLAYLIST("Approved playlist", "This playlist is on your list."),
    SHORTS_BLOCKED("Shorts blocked", "Shorts are never part of the study environment."),
    UNAVAILABLE("Study video unavailable", "Single videos need the study player, which is not built yet."),
    ACCOUNT_INCOMPLETE("Account setup incomplete", "Add the Google account you study with."),
    UNRECOGNISED("Link not recognised", "Paste a channel, playlist or video link from youtube.com."),
}

object YouTubeCheck {
    fun classify(input: String, approvedKeys: Set<String>): VideoState {
        val s = input.trim().lowercase()
        val youtube = Regex("""^(https?://)?(www\.|m\.)?(youtube\.com|youtu\.be)/.*""").matches(s)
        if (youtube && "/shorts/" in s) return VideoState.SHORTS_BLOCKED
        val ref = ChannelUrlParser.parse(input.trim())
        if (ref != null) return when {
            ref.key !in approvedKeys -> VideoState.UNAPPROVED_CHANNEL
            "/playlist" in s -> VideoState.APPROVED_PLAYLIST
            else -> VideoState.APPROVED_CHANNEL
        }
        return if (youtube && ("watch?v=" in s || "youtu.be/" in s)) VideoState.UNAVAILABLE else VideoState.UNRECOGNISED
    }
}
