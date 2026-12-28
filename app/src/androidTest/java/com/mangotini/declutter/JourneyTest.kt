package com.mangotini.declutter

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class JourneyTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    companion object {
        private lateinit var appContext: Context

        @JvmStatic
        @BeforeClass
        fun seedLibrary() {
            appContext = InstrumentationRegistry.getInstrumentation().targetContext
            val count = TestLibrary.ensureSeeded(appContext)
            assertTrue("Generated library should have at least a few thousand photos, had $count", count >= 2950)
        }
    }

    @Before
    fun setUp() {
        grantFullAccess()
        composeRule.waitForIdle()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun shell(command: String) {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        runCatching {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        }.onFailure { runCatching { descriptor.close() } }
        SystemClock.sleep(150)
    }

    private fun grantFullAccess() {
        val pkg = appContext.packageName
        val permissions = mutableListOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        if (Build.VERSION.SDK_INT >= 34) permissions.add("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        permissions.forEach { shell("pm revoke $pkg $it") }
        permissions.forEach { shell("pm grant $pkg $it") }
        SystemClock.sleep(400)
    }

    private fun waitForTag(tag: String, timeoutMs: Long = 30_000) {
        composeRule.waitUntil(timeoutMs) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tagExists(tag: String): Boolean =
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun click(tag: String) {
        waitForTag(tag)
        composeRule.onNodeWithTag(tag).performClick()
    }

    private fun waitForTagGone(tag: String, timeoutMs: Long = 30_000) {
        composeRule.waitUntil(timeoutMs) { !tagExists(tag) }
    }

    private fun scanProgressChecked(): Int {
        val node = composeRule.onAllNodesWithTag("scan_progress_text").fetchSemanticsNodes().firstOrNull() ?: return 0
        val text = if (node.config.contains(SemanticsProperties.Text)) {
            node.config[SemanticsProperties.Text].joinToString("") { it.text }
        } else ""
        return Regex("Checking (\\d+) of (\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    private fun confirmSystemDeleteDialog(): Boolean {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val deadline = SystemClock.uptimeMillis() + 20_000
        while (SystemClock.uptimeMillis() < deadline) {
            val selectors = listOf(
                By.res("android", "button1"),
                By.textContains("Allow"),
                By.textContains("Delete"),
                By.text("OK"),
            )
            for (selector in selectors) {
                val node = runCatching { device.findObject(selector) }.getOrNull()
                if (node != null && runCatching { node.click() }.isSuccess) return true
            }
            SystemClock.sleep(250)
        }
        return false
    }

    @Test
    fun fullJourneyWithGeneratedLibrary() {
        // 1) First run: permission is already granted, so the scan button is shown.
        waitForTag("start_scan", 40_000)
        composeRule.onNodeWithText("Everything is checked on this phone. Nothing is uploaded.").assertIsDisplayed()

        // 2) Start, let a little progress happen, then cancel. Finished work must remain.
        click("start_scan")
        waitForTag("scan_progress_text", 30_000)
        composeRule.waitUntil(120_000) { scanProgressChecked() >= 48 }
        click("cancel_scan")
        waitForTag("start_scan", 30_000)
        composeRule.onNodeWithText("Check stopped at", substring = true).assertExists()

        // 3) Continue and wait for the generated library of 3,000 photos.
        click("start_scan")
        waitForTag("section_duplicates", 360_000)
        waitForTag("section_last_month", 10_000)
        assertTrue("scan should have covered the generated library", tagExists("section_duplicates"))

        // 4) Review last month: keep, mark, keep, undo, keep, undo, keep.
        click("section_last_month")
        waitForTag("start_deck", 10_000)
        composeRule.onNodeWithText("3 photos", substring = true).assertExists()
        click("start_deck")
        waitForTag("deck_progress", 10_000)
        composeRule.onNodeWithText("Photo 1 of 3").assertIsDisplayed()
        click("deck_keep")
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Photo 2 of 3").fetchSemanticsNodes().isNotEmpty() }
        click("deck_delete")
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Photo 3 of 3").fetchSemanticsNodes().isNotEmpty() }
        click("deck_keep")
        waitForTag("deck_undo", 10_000)
        composeRule.onNodeWithText("All done for this deck").assertIsDisplayed()
        click("deck_undo")
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Photo 3 of 3").fetchSemanticsNodes().isNotEmpty() }
        click("deck_undo")
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Photo 2 of 3").fetchSemanticsNodes().isNotEmpty() }
        click("deck_delete")
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText("Photo 3 of 3").fetchSemanticsNodes().isNotEmpty() }
        click("deck_keep")
        waitForTag("deck_undo", 10_000)
        click("back_button")
        waitForTag("start_deck", 10_000)
        click("back_button")
        waitForTag("section_duplicates", 10_000)

        // 5) Duplicates and bursts: keep the best guess, mark the rest of the first group.
        click("section_duplicates")
        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithText("Keep keeper, mark rest").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Keep keeper, mark rest")[0].performClick()
        composeRule.waitForIdle()
        waitForTag("back_button", 10_000)
        click("back_button")
        waitForTag("section_blurry", 10_000)

        // 6) Blurry section: start a deck, keep one photo, go back.
        click("section_blurry")
        waitForTag("start_deck", 10_000)
        composeRule.onNodeWithText("Worst first", substring = true).assertExists()
        click("start_deck")
        waitForTag("deck_keep", 10_000)
        click("deck_keep")
        composeRule.waitForIdle()
        click("back_button")
        waitForTag("start_deck", 10_000)
        click("back_button")
        waitForTag("section_screenshots", 10_000)

        // 7) Screenshots and chat images.
        click("section_screenshots")
        waitForTag("start_deck", 10_000)
        composeRule.onNodeWithText("4 found").assertExists()
        composeRule.onNodeWithText("Screenshots and images saved by chat apps", substring = true).assertExists()
        click("back_button")
        waitForTag("open_review", 10_000)

        // 8) Review and delete through Android's own confirmation dialog.
        click("open_review")
        waitForTag("delete_marked", 10_000)
        composeRule.onNodeWithText("Only photos on this phone can be deleted.").assertIsDisplayed()
        composeRule.onNodeWithText("Google Photos cloud items are never shown or deleted.", substring = true).assertExists()
        click("delete_marked")
        val confirmed = confirmSystemDeleteDialog()
        assertTrue("The Android system delete dialog should appear and accept the positive button", confirmed)
        composeRule.waitUntil(180_000) {
            composeRule.onAllNodesWithText("Nothing marked yet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Nothing marked yet").assertIsDisplayed()
        composeRule.onNodeWithText("Back to home").performClick()

        // 9) Settings: reminder starts off; switch on, change day, switch off again.
        waitForTag("home_settings", 20_000)
        click("home_settings")
        waitForTag("reminder_switch", 10_000)
        composeRule.onNodeWithTag("reminder_switch").assertIsOff()
        composeRule.onNodeWithText("Reminder is off.", substring = true).assertExists()
        click("reminder_switch")
        composeRule.waitUntil(10_000) {
            val config = composeRule.onNodeWithTag("reminder_switch").fetchSemanticsNode().config
            config.contains(SemanticsProperties.ToggleableState) && config[SemanticsProperties.ToggleableState] == ToggleableState.On
        }
        composeRule.onNodeWithText("Next reminder:", substring = true).assertExists()
        composeRule.onNodeWithTag("reminder_day_plus").performScrollTo().performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("reminder_day_value").fetchSemanticsNodes().any { node ->
                node.config.contains(SemanticsProperties.Text) && node.config[SemanticsProperties.Text].any { it.text == "2" }
            }
        }
        composeRule.onNodeWithTag("reminder_day_minus").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reminder_switch").performScrollTo().assertIsOn()
        composeRule.onNodeWithTag("reminder_switch").performClick()
        composeRule.waitUntil(10_000) {
            val config = composeRule.onNodeWithTag("reminder_switch").fetchSemanticsNode().config
            config.contains(SemanticsProperties.ToggleableState) && config[SemanticsProperties.ToggleableState] == ToggleableState.Off
        }
        composeRule.onNodeWithText("Reminder is off.", substring = true).assertExists()

        // 10) What's new reads the bundled CHANGELOG.md; update row is present.
        composeRule.onNodeWithTag("whats_new_row").performScrollTo().performClick()
        waitForTag("back_button", 10_000)
        composeRule.onNodeWithText("Version 1.0.0").assertIsDisplayed()
        composeRule.onNodeWithText("Swipe left to mark for delete", substring = true).assertExists()
        click("back_button")
        waitForTag("check_updates_row", 10_000)
        composeRule.onNodeWithTag("check_updates_row").performScrollTo().assertExists()
    }
}
