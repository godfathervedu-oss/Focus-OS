package dev.focusos.core

enum class AppCategory(val display: String) {
    ESSENTIAL("Essential"),
    COMMUNICATION("Communication"),
    STUDY("Education"),
    AI_EDUCATIONAL("AI assistants"),
    AI_RESTRICTED("AI assistants (restricted)"),
    BROWSER("Browser"),
    ENTERTAINMENT("Entertainment"),
    SOCIAL("Social media"),
    GAMING("Games"),
    DEVELOPMENT("Development tools"),
    DOWNLOADS_MODDING("Downloads and modding"),
    OTHER("Other"),
}

/** DEFAULT = derive from category. The other values are explicit per-app overrides. */
enum class StudyPermission { DEFAULT, ALLOW, ALLOWANCE, BLOCK }

/** Which fine-grained guard module (Accessibility-based, best effort) applies to an allowed app. */
enum class GuardType { NONE, YOUTUBE, AI, BROWSER }

enum class Mode {
    NORMAL, STUDY_STANDARD, STUDY_MAXIMUM;
    val isStudy: Boolean get() = this != NORMAL
}

/**
 * Everything the user can configure about one app. Pure data, no Android types,
 * so the policy engine can be unit-tested on a plain JVM.
 */
data class AppPolicy(
    val packageName: String,
    val label: String = packageName,
    /** false = never reviewed by the user -> "unknown/pending" (blocked in Study Mode). */
    val classified: Boolean = false,
    val category: AppCategory = AppCategory.OTHER,
    /** Essential status is independent of category. */
    val essential: Boolean = false,
    /** If true, essential apps ignore Normal Mode daily limits. WhatsApp sets this false so an optional limit still works. */
    val essentialIgnoresNormalLimit: Boolean = true,
    /** Beats every Study Mode rule (WhatsApp). */
    val unrestrictedInStudy: Boolean = false,
    val normalLimitEnabled: Boolean = false,
    val normalDailyLimitMs: Long = 0,
    val studyPermission: StudyPermission = StudyPermission.DEFAULT,
    /** Per-session allowance, used when studyPermission == ALLOWANCE (or COMMUNICATION default). */
    val studyAllowanceMs: Long = 0,
    val guard: GuardType = GuardType.NONE,
    /** Maximum Mode override. DEFAULT = Study permission, except distracting categories are blocked. */
    val maximumPermission: StudyPermission = StudyPermission.DEFAULT,
    /** Optional user-defined grouping. Behaviour still follows [category]. */
    val customCategory: String = "",
)

/** Packages that must never be blocked (system UI, launcher, dialer, emergency, keyboard, FocusOS itself). */
object CriticalPackages {
    val DEFAULTS: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.sec.android.app.launcher",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.emergency",
        "com.samsung.android.incallui",
        "com.samsung.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.honeyboard",
        "com.google.android.inputmethod.latin",
        "com.android.packageinstaller.permission", // permission dialogs
        "dev.focusos",
    )
}
