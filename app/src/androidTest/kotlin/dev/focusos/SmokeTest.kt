package dev.focusos

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Run one method per process (see ci/emulator.sh): a_ sets everything up, b_ checks it survived a restart,
 * c_ walks the tabs on a small screen.
 */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun shot(name: String) {
        ui.waitForIdle()
        Thread.sleep(600)
        val dir = File(instrumentation.targetContext.filesDir, "shots").apply { mkdirs() }
        instrumentation.uiAutomation.takeScreenshot()?.let { b -> File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun exists(m: SemanticsMatcher) = ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(m: SemanticsMatcher) = ui.waitUntil(15_000) { exists(m) }

    /** Clicks through semantics so a passing snackbar can never swallow the tap. */
    private fun click(m: SemanticsMatcher, scroll: Boolean = false) {
        waitFor(m)
        val node = ui.onNode(m)
        if (scroll) node.performScrollTo()
        node.performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
    }
    private fun tap(tag: String, scroll: Boolean = false) = click(hasTestTag(tag), scroll)
    private fun row(tag: String) = tap(tag, scroll = true)
    private fun type(tag: String, text: String) {
        waitFor(hasTestTag(tag))
        ui.onNodeWithTag(tag).performScrollTo().performTextReplacement(text)
    }
    private fun back() = tap("back", scroll = true)
    private fun title(text: String) {
        waitFor(hasTestTag("title") and hasText(text, substring = true))
    }

    @Test fun a_onboardingAndScreens() {
        title("Welcome to FOCUS OS")
        type("name", "Student")
        shot("01_onboarding_welcome")
        listOf("Your daily targets", "Sessions and schedule", "AI during study", "Your apps", "Staying in touch",
            "YouTube for study", "Limits and restrictions", "Parent protection").forEachIndexed { i, t ->
            tap("next"); title(t); shot("02_onboarding_${i + 2}")
        }
        type("setup_pin", "2580"); type("setup_pin_again", "2580"); tap("save_pin", scroll = true)
        waitFor(hasTestTag("recovery_ok")); shot("03_recovery_code"); tap("recovery_ok")
        tap("next"); title("Permissions checklist"); shot("04_permissions")
        tap("next")   // finish with every permission still pending

        title("Student")
        waitFor(hasText("Restrictions are not enforced"))
        shot("10_home")
        for ((tag, name) in listOf("nav_study" to "Study", "nav_apps" to "Apps", "nav_rules" to "Rules", "nav_stats" to "Statistics", "nav_settings" to "Settings")) {
            tap(tag); title(name); shot("11_$tag")
        }

        tap("nav_apps"); waitFor(hasTestTag("app_row"))
        ui.onAllNodesWithTag("app_row")[0].performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle(); shot("12_app_detail")

        tap("nav_rules"); title("Rules")
        row("row_study"); title("Study Mode"); shot("20_study_config"); back()
        row("row_normal"); title("Normal Mode"); shot("21_normal_mode"); back()
        row("row_youtube"); title("YouTube study control"); shot("22_youtube"); row("row_env"); title("Study environment")
        type("env_input", "https://youtube.com/shorts/abc"); tap("env_check", scroll = true); shot("23_youtube_env"); back(); back()
        row("row_comm"); title("Communication"); shot("24_communication"); back()
        row("row_device"); title("Device control"); shot("25_device"); back()

        row("row_admin"); title("Administrator protection"); shot("26_admin")
        type("pin_current", "2580"); type("pin_new", "1357"); type("pin_again", "1357"); tap("change_pin", scroll = true)
        waitFor(hasText("PIN changed.")); back()

        // A loosening change must ask for the (new) PIN, reject a wrong one, then apply.
        row("row_ai"); title("AI control"); shot("27_ai")
        click(hasContentDescription("Increase Time across approved services"), scroll = true)
        waitFor(hasTestTag("gate_pin"))
        ui.onNodeWithTag("gate_pin").performTextInput("2580"); tap("gate_ok")
        waitFor(hasText("Wrong PIN", substring = true)); shot("28_pin_gate")
        ui.onNodeWithTag("gate_pin").performTextInput("1357"); tap("gate_ok")
        waitFor(hasText("50 min"))
        row("row_gateway"); title("Study AI Gateway"); shot("29_gateway")

        tap("nav_home"); tap("quick_start", scroll = true)
        tap("nav_study"); waitFor(hasTestTag("session_timer")); shot("30_session")
        tap("nav_home"); shot("31_home_study")
        tap("nav_study"); tap("end_session", scroll = true)   // 60 s cooldown starts; the session is still running
        waitFor(hasText("Ending in", substring = true))
        click(hasText("Keep studying"), scroll = true)
        waitFor(hasTestTag("end_session"))
    }

    @Test fun b_persistsAcrossRestartAndLightTheme() {
        title("Student")   // onboarding did not reappear and the name was kept
        tap("nav_study"); waitFor(hasTestTag("session_timer"))   // the running session was restored
        tap("nav_rules"); row("row_ai"); waitFor(hasText("50 min"))
        tap("nav_stats"); click(hasTestTag("stats_History")); waitFor(hasText("Active", substring = true)); shot("39_history")
        tap("nav_settings"); row("set_settings/appearance"); tap("theme_Light", scroll = true); shot("40_light_appearance")
        for (tag in listOf("nav_home", "nav_apps", "nav_rules", "nav_stats")) { tap(tag); shot("41_light_$tag") }
        tap("nav_settings")
    }

    @Test fun c_smallScreen() {
        title("Student")
        for (tag in listOf("nav_home", "nav_study", "nav_apps", "nav_rules", "nav_stats", "nav_settings")) { tap(tag); shot("50_small_$tag") }
    }
}
