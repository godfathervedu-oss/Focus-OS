package dev.focusos.guards

// ---------- Channel / playlist URL parsing ----------
sealed interface ChannelRef {
    val key: String
    data class Handle(val handle: String) : ChannelRef { override val key get() = "handle:$handle" }
    data class Id(val id: String) : ChannelRef { override val key get() = "id:$id" }
    data class Playlist(val id: String) : ChannelRef { override val key get() = "playlist:$id" }
}

object ChannelUrlParser {
    private val HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com")
    private val HANDLE = Regex("^@[A-Za-z0-9._-]{3,30}$")
    private val CHANNEL_ID = Regex("^UC[A-Za-z0-9_-]{22}$")
    private val LIST_ID = Regex("^[A-Za-z0-9_-]{10,64}$")

    fun parse(input: String): ChannelRef? {
        val s = input.trim()
        if (s.isEmpty()) return null
        if (HANDLE.matches(s)) return ChannelRef.Handle(s.lowercase())
        if (CHANNEL_ID.matches(s)) return ChannelRef.Id(s)
        val noScheme = s.removePrefix("https://").removePrefix("http://")
        val host = noScheme.substringBefore('/').substringBefore('?').lowercase()
        if (host !in HOSTS) return null
        val rest = noScheme.substring(host.length)
        val path = rest.substringBefore('?').substringBefore('#').trim('/')
        val query = if (rest.contains('?')) rest.substringAfter('?').substringBefore('#') else ""
        val segs = path.split('/').filter { it.isNotEmpty() }
        if (segs.isEmpty()) return null
        val first = segs[0]
        if (first.startsWith("@") && HANDLE.matches(first)) return ChannelRef.Handle(first.lowercase())
        if (first == "channel" && segs.size >= 2 && CHANNEL_ID.matches(segs[1])) return ChannelRef.Id(segs[1])
        if (first == "playlist") {
            val id = query.split('&').firstOrNull { it.startsWith("list=") }?.removePrefix("list=")
            if (id != null && LIST_ID.matches(id)) return ChannelRef.Playlist(id)
        }
        return null   // watch URLs, /shorts/, /c/ legacy names etc. are rejected on purpose
    }
}

// ---------- YouTube app guard (best effort, signals come from the AccessibilityService) ----------
/** Only these kinds of data are ever extracted from the YouTube screen: tab labels, view-id suffixes, fixed keywords. */
data class ScreenSignals(val selectedTab: String?, val viewIds: Set<String>, val keywords: Set<String>)

data class YouTubeGuardConfig(
    val blockShorts: Boolean = true, val blockHome: Boolean = true,
    val blockTrending: Boolean = true, val blockAccountSwitch: Boolean = true,
)

enum class Violation { SHORTS, HOME_FEED, TRENDING, ACCOUNT_SWITCH }

object YouTubeGuardRules {
    val TAB_LABELS = setOf("home", "shorts", "subscriptions", "library")
    val KEYWORDS = setOf("trending", "explore", "switch account", "add account", "manage accounts")
    // NOTE: label/id strings are from observation of YouTube and change between versions. Verify on-device with the
    // diagnostics panel; each rule can be switched off individually.

    fun evaluate(s: ScreenSignals, cfg: YouTubeGuardConfig): Violation? {
        if (cfg.blockAccountSwitch && s.keywords.any { it == "switch account" || it == "add account" || it == "manage accounts" })
            return Violation.ACCOUNT_SWITCH
        if (cfg.blockShorts && (s.selectedTab == "shorts" || s.viewIds.any { it.startsWith("reel_") || it.contains("shorts_") }))
            return Violation.SHORTS
        if (cfg.blockTrending && ("trending" in s.keywords || s.viewIds.any { it.contains("trending") }))
            return Violation.TRENDING
        val watching = s.viewIds.any { it.startsWith("watch_") || it.contains("watch_while") }
        if (cfg.blockHome && s.selectedTab == "home" && !watching) return Violation.HOME_FEED
        return null
    }
}

// ---------- Browser domain rules ----------
data class DomainRules(val allow: List<String>, val block: List<String>)

object BrowserRules {
    fun parseList(text: String): List<String> =
        text.split('\n', ',', ' ', ';').map { normalizeHost(it) }.filter { it.isNotEmpty() }.distinct()

    fun normalizeHost(s: String): String =
        s.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')

    /** Returns the host if the address-bar text is a URL/host; null for search text, placeholders or empty. */
    fun extractHost(urlBarText: String): String? {
        val t = urlBarText.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        val h = t.lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        if (!h.contains('.') || !h.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        return h
    }

    private fun matches(host: String, domain: String) = host == domain || host.endsWith(".$domain")

    /** Block list always wins; a non-empty allow list means "only these". */
    fun isAllowed(host: String, rules: DomainRules): Boolean {
        val h = normalizeHost(host)
        if (rules.block.any { matches(h, it) }) return false
        return rules.allow.isEmpty() || rules.allow.any { matches(h, it) }
    }
}
