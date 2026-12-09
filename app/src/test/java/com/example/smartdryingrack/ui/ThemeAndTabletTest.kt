package com.example.smartdryingrack.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.smartdryingrack.MainActivity
import com.example.smartdryingrack.SmartDryingRackApp
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Saves a screenshot of the whole activity to build/outputs/ui-screenshots. */
internal fun saveScreenshot(compose: androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, MainActivity>, name: String) {
    compose.mainClock.advanceTimeBy(500)
    compose.waitForIdle()
    val image = compose.runOnIdle {
        val root = compose.activity.window.decorView
        Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }
    val output = File("build/outputs/ui-screenshots/$name.png")
    checkNotNull(output.parentFile).mkdirs()
    output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = SmartDryingRackApp::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LightThemeScreensTest {
    val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(OnboardingDone).around(compose)

    @Test fun mainScreensRenderInTheLightTheme() {
        fun tab(label: String) = compose.onNode(hasContentDescription(label) and hasClickAction())
        // Switch to the light theme the way a user does, through Settings > Appearance.
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNode(hasText("Appearance") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Dark theme") and isToggleable()).assertIsOn().performClick().assertIsOff()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Light theme").assertExists()
        tab("Home").performClick()
        compose.onNodeWithText("Connect rack").assertExists()
        saveScreenshot(compose, "30-light-home")
        tab("Control").performClick()
        compose.onNodeWithText("EMERGENCY STOP").assertIsDisplayed()
        saveScreenshot(compose, "31-light-control")
        tab("Alerts").performClick()
        compose.onNodeWithText("No new alerts").assertExists()
        saveScreenshot(compose, "32-light-alerts")
        tab("History").performClick()
        saveScreenshot(compose, "33-light-history")
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNode(hasText("Device Settings") and hasClickAction()).assertExists()
        saveScreenshot(compose, "34-light-settings")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = SmartDryingRackApp::class, qualifiers = "w1024dp-h768dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletLayoutTest {
    val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(OnboardingDone).around(compose)

    @Test fun homeAndControlUseTwoColumnsOnATablet() {
        // Readings sit beside the rack picture instead of below it.
        val connection = compose.onNodeWithText("Set up your rack’s Wi-Fi connection").fetchSemanticsNode().boundsInRoot
        val conditions = compose.onNodeWithText("Drying conditions").fetchSemanticsNode().boundsInRoot
        check(conditions.left > connection.right) { "Home is not two columns: $connection vs $conditions" }
        saveScreenshot(compose, "40-tablet-home")
        compose.onNode(hasContentDescription("Control") and hasClickAction()).performClick()
        val mode = compose.onNodeWithText("Manual").fetchSemanticsNode().boundsInRoot
        val extend = compose.onNodeWithText("Extend").fetchSemanticsNode().boundsInRoot
        check(extend.left > mode.right) { "Control is not two columns: $mode vs $extend" }
        compose.onNodeWithText("EMERGENCY STOP").assertIsDisplayed()
        saveScreenshot(compose, "41-tablet-control")
    }
}
