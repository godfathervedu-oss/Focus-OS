package dev.focusos.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.focusos.FocusApp
import dev.focusos.R
import dev.focusos.config.AiCatalog
import dev.focusos.core.GuardType
import dev.focusos.engine.Notifier
import dev.focusos.engine.Platform
import dev.focusos.engine.Verdicts
import dev.focusos.guards.*
import dev.focusos.policy.Verdict
import dev.focusos.usage.WarningPlanner

/**
 * Detects the foreground app and enforces the PolicyEngine's verdict: send the user Home and show a limit-reached screen.
 * In Study Mode it additionally runs the YouTube / browser guards. It never reads message text, typed text or passwords:
 * only the foreground package, tab labels, view-id suffixes, a fixed keyword list and the browser address-bar domain.
 */
class FocusAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var app: FocusApp
    private var overlay: BlockOverlay? = null
    private var currentPkg: String? = null
    private var lastGuardEvalAt = 0L
    private var lastGuardActionAt = 0L
    private var guardStrikes = 0
    private val warned = HashMap<String, MutableSet<Long>>()

    private val tick = object : Runnable {
        override fun run() {
            runCatching { periodic() }
            handler.postDelayed(this, 2000)
        }
    }

    override fun onServiceConnected() {
        app = application as FocusApp
        app.accessibilityConnected = true
        overlay = BlockOverlay(this)
        EnforcementService.start(this)
        handler.removeCallbacks(tick); handler.post(tick)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        e ?: return
        if (!::app.isInitialized) return
        val pkg = e.packageName?.toString() ?: return
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (app.enforcer.isManaged(pkg)) { currentPkg = pkg; enforce(pkg) }
                else if (app.enforcer.isHome(pkg)) currentPkg = null
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> if (pkg == currentPkg) guard(pkg)
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        handler.removeCallbacks(tick); overlay?.dismiss()
        if (::app.isInitialized) app.accessibilityConnected = false
        return super.onUnbind(intent)
    }

    private fun periodic() {
        val pkg = currentPkg ?: return
        if (!Platform.isInteractive(this)) return
        enforce(pkg)
    }

    private fun enforce(pkg: String) {
        val v = app.enforcer.evaluate(pkg, foregroundNow = true) ?: return
        if (v.decision.verdict == Verdict.BLOCK) { block(pkg, v); return }
        if (v.decision.verdict == Verdict.ALLOW_TIMED) warn(pkg, v)
        guard(pkg, v)
    }

    private fun block(pkg: String, v: Verdicts) {
        app.enforcer.recordBlocked(pkg, v.decision.reason.name)
        val (title, body) = app.enforcer.messageFor(v)
        currentPkg = null
        performGlobalAction(GLOBAL_ACTION_HOME)
        handler.postDelayed({ overlay?.show(title, body) }, 200)
    }

    private fun warn(pkg: String, v: Verdicts) {
        if (!app.settings.cfg.value.warningsEnabled) return
        val rem = v.decision.remainingMs ?: return
        val sent = warned.getOrPut("$pkg|${v.scopeKey}") { HashSet() }
        val due = WarningPlanner.due(rem, sent, listOf(app.settings.cfg.value.warnMin * 60_000L, 60_000L))
        if (due.isEmpty()) return
        sent += due
        val mins = (due.min() / 60_000).toInt()
        Notifier.alert(this, 4000 + (pkg.hashCode() and 0xFFF), "${v.label}: $mins min left", "Your ${if (v.mode.isStudy) "study allowance" else "daily limit"} is almost used up.")
    }

    // ----- Study-mode guards (YouTube, browsers) -----
    private fun guard(pkg: String, known: Verdicts? = null) {
        val now = System.currentTimeMillis()
        if (now - lastGuardEvalAt < 500) return
        val v = known ?: app.enforcer.evaluate(pkg, foregroundNow = true) ?: return
        if (!v.mode.isStudy || v.decision.verdict == Verdict.BLOCK) return
        lastGuardEvalAt = now
        val cfg = app.settings.cfg.value
        when (v.decision.guard) {
            GuardType.YOUTUBE -> {
                val root = rootInActiveWindow ?: return
                val s = collectSignals(root)
                app.guardDiag = s
                val viol = YouTubeGuardRules.evaluate(s, YouTubeGuardConfig(cfg.ytBlockShorts, cfg.ytBlockHome, cfg.ytBlockTrending, cfg.ytBlockAccountSwitch)) ?: return
                guardAct(pkg, "YouTube: ${viol.name.lowercase().replace('_', ' ')} blocked", redirectToLibrary = viol == Violation.SHORTS || viol == Violation.HOME_FEED, root = root)
            }
            GuardType.BROWSER -> {
                if (!cfg.browserGuard) return
                val root = rootInActiveWindow ?: return
                val host = readBrowserHost(pkg, root) ?: return
                val rules = DomainRules(BrowserRules.parseList(cfg.browserAllow), BrowserRules.parseList((AiCatalog.blockedDomains(cfg) + cfg.browserBlock).joinToString("\n")))
                if (!BrowserRules.isAllowed(host, rules)) guardAct(pkg, "$host isn't on your Study allow-list", false, root)
            }
            else -> {}
        }
    }

    private fun guardAct(pkg: String, message: String, redirectToLibrary: Boolean, root: AccessibilityNodeInfo) {
        val now = System.currentTimeMillis()
        guardStrikes = if (now - lastGuardActionAt < 4000) guardStrikes + 1 else 1
        lastGuardActionAt = now
        app.enforcer.recordBlocked(pkg, "GUARD")
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        when {
            guardStrikes >= 3 -> { performGlobalAction(GLOBAL_ACTION_HOME); currentPkg = null; guardStrikes = 0 }
            redirectToLibrary && clickByText(root, "Library") -> {}
            else -> performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    private fun clickByText(root: AccessibilityNodeInfo, text: String): Boolean {
        for (n in root.findAccessibilityNodeInfosByText(text)) {
            var c: AccessibilityNodeInfo? = n
            var hops = 0
            while (c != null && !c.isClickable && hops < 4) { c = c.parent; hops++ }
            if (c != null && c.isClickable && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return false
    }

    /** Only tab labels, view-id suffixes and a fixed keyword set are ever kept. Everything else is discarded immediately. */
    private fun collectSignals(root: AccessibilityNodeInfo): ScreenSignals {
        val ids = HashSet<String>(); val kws = HashSet<String>()
        var tab: String? = null
        var count = 0
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 30 || count > 600) return
            count++
            if (!n.isVisibleToUser) return
            n.viewIdResourceName?.let { ids += it.substringAfter(":id/").lowercase() }
            val label = (n.contentDescription ?: n.text)?.toString()?.trim()?.lowercase()?.substringBefore(',')
            if (label != null && label.length <= 40) {
                if (n.isSelected && label in YouTubeGuardRules.TAB_LABELS) tab = label
                if (label in YouTubeGuardRules.KEYWORDS) kws += label
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        return ScreenSignals(tab, ids, kws)
    }

    private fun readBrowserHost(pkg: String, root: AccessibilityNodeInfo): String? {
        val candidates = listOf("$pkg:id/url_bar", "$pkg:id/location_bar_edit_text", "$pkg:id/mozac_browser_toolbar_url_view")
        for (id in candidates) {
            val node = root.findAccessibilityNodeInfosByViewId(id).firstOrNull() ?: continue
            return BrowserRules.extractHost(node.text?.toString() ?: continue)   // search text / placeholders → null
        }
        return null
    }
}

/** Limit-reached / blocked screen drawn as an accessibility overlay (needs no extra permission). Auto-dismisses. */
class BlockOverlay(private val ctx: Context) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null

    fun show(title: String, body: String) {
        dismiss()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK); setPadding(72, 72, 72, 72)
            addView(TextView(ctx).apply { text = title; textSize = 28f; typeface = ctx.resources.getFont(R.font.plex_semibold); setTextColor(Color.WHITE); gravity = Gravity.CENTER })
            addView(TextView(ctx).apply { text = body; textSize = 16f; typeface = ctx.resources.getFont(R.font.plex_regular); setTextColor(Color.parseColor("#9C9C9C")); gravity = Gravity.CENTER; setPadding(0, 32, 0, 48) })
            addView(Button(ctx).apply {
                text = "OK"; isAllCaps = false; textSize = 16f; typeface = ctx.resources.getFont(R.font.plex_medium)
                setTextColor(Color.BLACK); stateListAnimator = null; minWidth = 400
                background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = 32f }
                setOnClickListener { dismiss() }
            })
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT,
        )
        runCatching { wm.addView(root, lp); view = root }
        handler.postDelayed({ dismiss() }, 6000)
    }

    fun dismiss() {
        handler.removeCallbacksAndMessages(null)
        view?.let { v -> runCatching { wm.removeView(v) } }
        view = null
    }
}
