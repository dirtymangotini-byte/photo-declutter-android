package com.mangotini.declutter

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.After
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On Android 14 and newer, "Select photos" gives partial access. The app must say so
 * plainly and offer a way to pick more photos through the system UI.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 34)
class PartialAccessTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun shell(command: String) {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        runCatching {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        }.onFailure { runCatching { descriptor.close() } }
        SystemClock.sleep(200)
    }

    @Test
    fun partialAccessIsExplainedAndSelectMoreOpensSystemUi() {
        assumeTrue("Partial photo access starts on Android 14", Build.VERSION.SDK_INT >= 34)
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val pkg = target.packageName

        // Leave only the partial-access grant: no full photo permission.
        shell("pm revoke $pkg ${Manifest.permission.READ_MEDIA_IMAGES}")
        shell("pm revoke $pkg android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        shell("pm grant $pkg android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        SystemClock.sleep(500)

        scenario = ActivityScenario.launch(MainActivity::class.java)
        composeRule.waitUntil(40_000) {
            composeRule.onAllNodesWithTag("select_more").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("You shared only some photos").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Photo Declutter can check only the photos you selected. Other photos on this phone are not included.",
        ).assertIsDisplayed()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        composeRule.onNodeWithTag("select_more").performClick()

        // The system photo picker or its permission prompt must come to the front.
        val deadline = SystemClock.uptimeMillis() + 15_000
        var systemUiShown = false
        while (SystemClock.uptimeMillis() < deadline) {
            val current = runCatching { device.currentPackageName }.getOrNull()
            if (!current.isNullOrBlank() && current != pkg) {
                systemUiShown = true
                break
            }
            SystemClock.sleep(250)
        }
        assertTrue("Tapping Select more photos should open system picker UI", systemUiShown)
        assertNotEquals(pkg, device.currentPackageName)
        runCatching { device.pressBack() }
        SystemClock.sleep(500)
        // Close cleanly. The picker and permission dialog are system UI, not test-owned.
        scenario?.close()
    }
}
