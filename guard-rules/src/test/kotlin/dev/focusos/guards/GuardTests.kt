package dev.focusos.guards

import kotlin.system.exitProcess

private var failures = 0
private var passes = 0
private fun test(name: String, body: () -> Unit) {
    try { body(); passes++; println("PASS  $name") } catch (t: Throwable) { failures++; println("FAIL  $name -> ${t.message}") }
}
private fun eq(a: Any?, b: Any?, msg: String = "") { if (a != b) error("expected <$b> but was <$a> $msg") }
private const val UC = "UCabcdefghijklmnopqrstuv"   // UC + 22 chars

fun main() {
    test("channel URLs: handle forms") {
        eq(ChannelUrlParser.parse("https://www.youtube.com/@PhysicsWallah"), ChannelRef.Handle("@physicswallah"))
        eq(ChannelUrlParser.parse("youtube.com/@Khan_Academy/videos"), ChannelRef.Handle("@khan_academy"))
        eq(ChannelUrlParser.parse("@veritasium"), ChannelRef.Handle("@veritasium"))
        eq(ChannelUrlParser.parse("https://m.youtube.com/@3blue1brown?si=abc"), ChannelRef.Handle("@3blue1brown"))
    }
    test("channel URLs: channel id and playlist") {
        eq(ChannelUrlParser.parse("https://youtube.com/channel/$UC"), ChannelRef.Id(UC))
        eq(ChannelUrlParser.parse(UC), ChannelRef.Id(UC))
        eq(ChannelUrlParser.parse("https://www.youtube.com/playlist?list=PLabcdefghijk123&si=x"), ChannelRef.Playlist("PLabcdefghijk123"))
    }
    test("channel URLs: rejects videos, shorts, other hosts, junk") {
        for (bad in listOf("https://www.youtube.com/watch?v=abc123", "https://youtube.com/shorts/abc", "https://evil.com/@physicswallah",
            "https://youtube.com.evil.com/@abc123", "", "  ", "hello world", "https://www.youtube.com/", "https://youtube.com/channel/UCshort"))
            eq(ChannelUrlParser.parse(bad), null, bad)
    }
    test("channel keys are stable and distinct per type") {
        eq(ChannelRef.Handle("@a").key, "handle:@a"); eq(ChannelRef.Playlist("PL1").key, "playlist:PL1")
    }

    val cfg = YouTubeGuardConfig()
    fun sig(tab: String? = null, ids: Set<String> = emptySet(), kw: Set<String> = emptySet()) = ScreenSignals(tab, ids, kw)
    test("YT guard: Shorts tab and Shorts player are caught") {
        eq(YouTubeGuardRules.evaluate(sig(tab = "shorts"), cfg), Violation.SHORTS)
        eq(YouTubeGuardRules.evaluate(sig(tab = "library", ids = setOf("reel_player_page_container")), cfg), Violation.SHORTS)
    }
    test("YT guard: Home feed caught, but not while a video is playing") {
        eq(YouTubeGuardRules.evaluate(sig(tab = "home"), cfg), Violation.HOME_FEED)
        eq(YouTubeGuardRules.evaluate(sig(tab = "home", ids = setOf("watch_while_layout")), cfg), null)
    }
    test("YT guard: trending and account switching") {
        eq(YouTubeGuardRules.evaluate(sig(tab = "library", kw = setOf("trending")), cfg), Violation.TRENDING)
        eq(YouTubeGuardRules.evaluate(sig(kw = setOf("switch account")), cfg), Violation.ACCOUNT_SWITCH)
        eq(YouTubeGuardRules.evaluate(sig(tab = "shorts", kw = setOf("add account")), cfg), Violation.ACCOUNT_SWITCH, "account switching has priority")
    }
    test("YT guard: Library / Subscriptions / search screens are allowed") {
        eq(YouTubeGuardRules.evaluate(sig(tab = "library"), cfg), null)
        eq(YouTubeGuardRules.evaluate(sig(tab = "subscriptions"), cfg), null)
        eq(YouTubeGuardRules.evaluate(sig(), cfg), null)
    }
    test("YT guard: every rule can be switched off") {
        val off = YouTubeGuardConfig(false, false, false, false)
        eq(YouTubeGuardRules.evaluate(sig(tab = "shorts", kw = setOf("trending", "switch account")), off), null)
        eq(YouTubeGuardRules.evaluate(sig(tab = "home"), YouTubeGuardConfig(blockHome = false)), null)
    }

    val rules = DomainRules(allow = BrowserRules.parseList("wikipedia.org, NCERT.nic.in\nhttps://www.khanacademy.org/math"), block = listOf("reddit.com"))
    test("browser: list parsing normalises") {
        eq(rules.allow, listOf("wikipedia.org", "ncert.nic.in", "khanacademy.org"))
    }
    test("browser: allow list incl. subdomains, everything else blocked") {
        eq(BrowserRules.isAllowed("en.wikipedia.org", rules), true)
        eq(BrowserRules.isAllowed("wikipedia.org", rules), true)
        eq(BrowserRules.isAllowed("notwikipedia.org", rules), false)
        eq(BrowserRules.isAllowed("wikipedia.org.evil.com", rules), false)
        eq(BrowserRules.isAllowed("instagram.com", rules), false)
    }
    test("browser: block list wins; empty allow list = blocklist-only") {
        eq(BrowserRules.isAllowed("old.reddit.com", DomainRules(listOf("reddit.com"), listOf("reddit.com"))), false)
        eq(BrowserRules.isAllowed("anything.com", DomainRules(emptyList(), listOf("reddit.com"))), true)
        eq(BrowserRules.isAllowed("www.reddit.com", DomainRules(emptyList(), listOf("reddit.com"))), false)
    }
    test("browser: host extraction from address-bar text") {
        eq(BrowserRules.extractHost("https://en.wikipedia.org/wiki/Physics"), "en.wikipedia.org")
        eq(BrowserRules.extractHost("www.google.com/search?q=newton"), "google.com")
        eq(BrowserRules.extractHost("example.com:8080/x"), "example.com")
        eq(BrowserRules.extractHost("how to solve integrals"), null, "search text")
        eq(BrowserRules.extractHost("Search or type URL"), null)
        eq(BrowserRules.extractHost(""), null)
        eq(BrowserRules.extractHost("localhost"), null)
    }
    println("\n$passes passed, $failures failed"); if (failures > 0) exitProcess(1)
}
