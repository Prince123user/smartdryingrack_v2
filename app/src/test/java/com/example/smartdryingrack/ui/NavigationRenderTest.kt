package com.example.smartdryingrack.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import com.example.smartdryingrack.core.designsystem.SmartDryingRackTheme
import com.example.smartdryingrack.data.repository.TemperaturePoint
import com.example.smartdryingrack.feature.history.HistoryScreen
import com.example.smartdryingrack.feature.history.HistoryUiState
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.smartdryingrack.MainActivity
import com.example.smartdryingrack.SmartDryingRackApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = SmartDryingRackApp::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationRenderTest {
    val compose = createAndroidComposeRule<MainActivity>()
    // Existing users: onboarding already done before the activity starts.
    @get:Rule val rules: org.junit.rules.RuleChain = org.junit.rules.RuleChain.outerRule(OnboardingDone).around(compose)

    private fun capture(name: String, heading: String = "Smart Drying Rack") {
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNode(hasText(heading) and !hasClickAction()).assertIsDisplayed()
        println("$name header bounds: " + compose.onNode(hasText(heading) and !hasClickAction()).fetchSemanticsNode().boundsInRoot)
        // Draw the actual activity into a native Android canvas. PixelCopy callbacks are not
        // driven by Robolectric's paused main looper, so Compose captureToImage would time out.
        val image = compose.runOnIdle {
            val root = compose.activity.window.decorView
            check(root.width > 0 && root.height > 0)
            Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        }
        val output = File("build/outputs/ui-screenshots/$name.png")
        checkNotNull(output.parentFile).mkdirs()
        output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        check(output.length() > 1000) { "Screenshot was not written." }
    }

    @Test fun appLaunchesAndEveryPrimaryNavigationRenders() {
        compose.onNodeWithText("Set up your rack’s Wi-Fi connection").assertExists()
        compose.onNodeWithContentDescription("Illustration of a motorized drying rack with hanging laundry").assertExists()
        capture("01-home")
        compose.onNodeWithText("Control").performClick()
        compose.onNodeWithText("Extend").assertExists()
        capture("02-control", "Control")
        compose.onNode(hasContentDescription("Alerts") and hasClickAction()).performClick()
        compose.onNodeWithText("No new alerts").assertExists()
        compose.onNodeWithText("All activity").performScrollTo().performClick()
        compose.onNode(hasText("All activity") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("All alerts").performScrollTo().performClick()
        capture("03-alerts", "Alerts")
        compose.onNode(hasContentDescription("History") and hasClickAction()).performClick()
        compose.onNodeWithText("Waiting for temperature history").assertExists()
        compose.onNodeWithText("Week").performClick()
        compose.onNodeWithText("Today").performClick()
        capture("04-history", "History")
        // The bell opens the one Alerts inbox; there is no separate notifications screen.
        compose.onNodeWithContentDescription("Notifications").performClick()
        compose.onNode(hasContentDescription("Alerts") and hasClickAction()).assertIsSelected()
        compose.onNodeWithText("No new alerts").assertExists()
        compose.onNodeWithContentDescription("Home").assertHasClickAction().performClick()
        compose.onNodeWithText("Set up your rack’s Wi-Fi connection").assertExists()
        // The connection chip is always in the top bar and opens device settings.
        compose.onNodeWithContentDescription("Connection: Offline. Opens device settings.").performClick()
        compose.onNodeWithText("Rack connection").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNode(hasText("Device Settings") and hasClickAction()).assertExists()
        capture("06-settings", "Settings")
        compose.onNode(hasText("Appearance") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Midnight cyan").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(hasText("Device Settings") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Rack connection").assertExists()
        capture("14-device-settings", "Device Settings")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(hasText("Notification Settings") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Background monitoring").assertExists()
        capture("15-notification-settings", "Notification Settings")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(hasText("Automation") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Rain sensor calibration").assertExists()
        capture("16-automation-settings", "Automation")
        compose.onNodeWithContentDescription("Back").performClick()
    }
    @Test fun optionalOnboardingStillReachesHome() {
        compose.runOnUiThread {
            compose.activity.setContent {
                com.example.smartdryingrack.core.navigation.SmartDryingRackRoot(startDestination = "welcome")
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Get Started").fetchSemanticsNodes().isNotEmpty() }
        capture("10-introduction", "SMART\nDRYING RACK")
        compose.onNodeWithText("Get Started").performClick()
        compose.onNodeWithText("Smart Monitoring").assertIsDisplayed()
        compose.onNodeWithText("Illustrative readings").assertExists()
        compose.onNodeWithText("Home").assertDoesNotExist()
        capture("11-monitoring", "Smart Monitoring")
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Rain Protection").assertIsDisplayed()
        // Back on the second page returns to the first page of the introduction.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Smart Monitoring").assertIsDisplayed()
        compose.onNodeWithText("Next").performClick()
        capture("12-rain-protection", "Rain Protection")
        compose.onNodeWithText("Continue").performClick()
        compose.onNodeWithText("Step 1 of 4 · Bluetooth").assertExists()
        compose.onNodeWithText("Allow Bluetooth").assertExists()
        capture("13-setup-bluetooth", "Set up your rack")
        compose.onNodeWithText("Connect by Wi-Fi address instead").performScrollTo().performClick()
        compose.onNodeWithText("Rack connection").assertExists()
        compose.onNodeWithText("Set up later").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Home").assertIsSelected()
        compose.onNodeWithText("Set up your rack’s Wi-Fi connection").assertExists()
        // Onboarding is gone from the back stack: Back on Home leaves the app.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { check(compose.activity.isFinishing) { "Back from Home returned into onboarding." } }
    }

    @Test fun tabsAndSettingsLoopRepeatedlyFromHome() {
        fun tab(label: String) = compose.onNode(hasContentDescription(label) and hasClickAction())
        fun assertTab(label: String) {
            tab(label).assertIsSelected()
            when (label) {
                "Home" -> compose.onNodeWithText("Set up your rack’s Wi-Fi connection").assertExists()
                "Control" -> compose.onNodeWithText("Extend").assertExists()
                "Alerts" -> compose.onNodeWithText("No new alerts").assertExists()
                "History" -> compose.onNodeWithText("Waiting for temperature history").assertExists()
            }
        }
        assertTab("Home")
        compose.onNodeWithText("Get Started").assertDoesNotExist()
        repeat(5) {
            listOf("Control", "Home", "Alerts", "Control", "Home", "History").forEach { label ->
                tab(label).performClick()
                assertTab(label)
            }
            compose.onNodeWithText("Week").performClick()
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.onNode(hasText("Device Settings") and hasClickAction()).assertExists()
            compose.onNodeWithContentDescription("Back").performClick()
            assertTab("History")
            // Settings also exposes the tabs, including a direct return to History.
            compose.onNodeWithContentDescription("Settings").performClick()
            tab("History").performClick()
            assertTab("History")
            compose.onNodeWithContentDescription("Notifications").performClick()
            assertTab("Alerts")
            tab("History").performClick()
            assertTab("History")
            tab("Home").performClick()
            assertTab("Home")
            tab("Control").performClick()
            assertTab("Control")
            compose.waitForIdle()
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            assertTab("Home")
        }
        // Every ordered pair of primary destinations remains reachable.
        repeat(2) {
            listOf("Home", "Control", "Alerts", "History").forEach { source ->
                listOf("Home", "Control", "Alerts", "History").forEach { target ->
                    tab(source).performClick()
                    assertTab(source)
                    tab(target).performClick()
                    assertTab(target)
                }
            }
        }
    }

    @Test fun buzzerSwitchSendsRequestedSettingAndWaitsForDeviceConfirmation() {
        val actions = org.mockito.Mockito.mock(com.example.smartdryingrack.feature.control.ControlActions::class.java)
        compose.runOnUiThread {
            compose.activity.setContent {
                SmartDryingRackTheme {
                    Surface {
                        Column {
                            Text("Smart Drying Rack")
                            Text("Render test · connected buzzer fixture")
                            com.example.smartdryingrack.feature.control.ControlScreen(
                                com.example.smartdryingrack.feature.control.ControlUiState(
                                    connection = com.example.smartdryingrack.domain.model.ConnectionState.ONLINE,
                                    rackState = com.example.smartdryingrack.domain.model.RackState.EXTENDED,
                                    buzzerEnabled = true), actions)
                        }
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Buzzer").performScrollTo().assertIsEnabled().assertIsOn().performClick()
        org.mockito.Mockito.verify(actions).setBuzzerEnabled(false)
        // The native switch still shows the confirmed device value until the controller acknowledges it.
        compose.onNodeWithContentDescription("Buzzer").assertIsOn()
    }

    @Test fun homeAutoSwitchChangesModeInsteadOfOnlyOpeningControls() {
        var requestedAuto: Boolean? = null
        compose.runOnUiThread {
            compose.activity.setContent {
                SmartDryingRackTheme {
                    Surface {
                        com.example.smartdryingrack.feature.home.HomeScreen(
                            com.example.smartdryingrack.feature.home.HomeUiState(),
                            onControl = { error("Auto toggle should not navigate instead of changing mode") },
                            onAutoModeChange = { requestedAuto = it })
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Auto mode OFF").performScrollTo().performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals(true, requestedAuto) }
    }

    @Test fun largeTextLightDashboardKeepsConnectionActionAccessible() {
        var connectTapped = false
        compose.runOnUiThread {
            compose.activity.setContent {
                val density = androidx.compose.ui.platform.LocalDensity.current
                val configuration = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current).apply { fontScale = 1.6f }
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1.6f),
                    androidx.compose.ui.platform.LocalConfiguration provides configuration
                ) {
                    SmartDryingRackTheme(darkTheme = false) {
                        Surface {
                            Column {
                                Text("Smart Drying Rack")
                                com.example.smartdryingrack.feature.home.HomeScreen(
                                    com.example.smartdryingrack.feature.home.HomeUiState(),
                                    onConnect = { connectTapped = true })
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Connect rack").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { check(connectTapped) }
        // Offline, Connect is the one main action; Retract is not offered as a dead button.
        compose.onNodeWithText("Retract rack").assertDoesNotExist()
        capture("09-large-text-light-dashboard")
    }

    @Test fun adaptiveLauncherIconRendersArtwork() {
        val drawable = compose.activity.getDrawable(com.example.smartdryingrack.R.mipmap.ic_launcher)
        check(drawable is android.graphics.drawable.AdaptiveIconDrawable)
        checkNotNull(drawable.monochrome)
        val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 192, 192)
        drawable.draw(Canvas(bitmap))
        val output = File("build/outputs/ui-screenshots/08-launcher-icon.png")
        checkNotNull(output.parentFile).mkdirs()
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val colors = mutableSetOf<Int>()
        for (x in 48 until 144) for (y in 48 until 144) colors.add(bitmap.getPixel(x, y))
        check(colors.size > 100) { "Icon foreground artwork did not render." }
    }

    @Test fun temperatureChartRendersWithExplicitTestFixture() {
        val now = System.currentTimeMillis()
        val fixture = listOf(TemperaturePoint(now - 600000, 30f), TemperaturePoint(now - 300000, 31f), TemperaturePoint(now, 32f))
        compose.runOnUiThread {
            compose.activity.setContent {
                SmartDryingRackTheme {
                    Surface {
                        Column {
                            Text("Smart Drying Rack")
                            Text("Render test · synthetic chart fixture")
                            HistoryScreen(HistoryUiState(temperatures = fixture))
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("32.0°C · latest reading").assertExists()
        capture("07-history-test-fixture")
    }
    @Test fun houseLightsReturnsToHomeOrControlAndTabsKeepLooping() {
        fun tab(label: String) = compose.onNode(hasContentDescription(label) and hasClickAction())
        repeat(3) {
            listOf("Home", "Control").forEach { source ->
                tab(source).performClick()
                compose.onNode(hasText("House Lights") and hasClickAction()).performScrollTo().performClick()
                compose.onNodeWithText("Six independent dimmable LEDs").assertExists()
                compose.onNodeWithText("Connection settings").performScrollTo().performClick()
                compose.onNodeWithText("Rack connection").assertExists()
                compose.onNodeWithContentDescription("Back").performClick()
                compose.onNodeWithText("Six independent dimmable LEDs").assertExists()
                compose.onNodeWithContentDescription("Front power").assertIsNotEnabled()
                compose.onNodeWithContentDescription("Back").performClick()
                tab(source).assertIsSelected()
                compose.onNode(hasText("House Lights") and hasClickAction()).performScrollTo().performClick()
                tab("History").performClick()
                compose.onNodeWithText("Waiting for temperature history").assertExists()
                compose.onNodeWithContentDescription("Settings").performClick()
                tab("History").performClick(); tab("Home").performClick()
                compose.onNodeWithText("Set up your rack’s Wi-Fi connection").assertExists()
            }
        }
    }

    private fun showControl(state: com.example.smartdryingrack.feature.control.ControlUiState,
                            actions: com.example.smartdryingrack.feature.control.ControlActions) {
        compose.runOnUiThread {
            compose.activity.setContent {
                SmartDryingRackTheme { Surface { com.example.smartdryingrack.feature.control.ControlScreen(state, actions) } }
            }
        }
    }
    private val onlineExtended = com.example.smartdryingrack.feature.control.ControlUiState(
        connection = com.example.smartdryingrack.domain.model.ConnectionState.ONLINE,
        rackState = com.example.smartdryingrack.domain.model.RackState.RETRACTED,
        availability = com.example.smartdryingrack.domain.model.computeAvailability(
            com.example.smartdryingrack.domain.model.RackState.RETRACTED, com.example.smartdryingrack.domain.model.RackMode.MANUAL,
            com.example.smartdryingrack.domain.model.ConnectionState.ONLINE))

    @Test fun emergencyStopIsVisibleWithoutScrolling() {
        val actions = org.mockito.Mockito.mock(com.example.smartdryingrack.feature.control.ControlActions::class.java)
        showControl(onlineExtended, actions)
        compose.onNodeWithText("EMERGENCY STOP").assertIsDisplayed().performClick()
        org.mockito.Mockito.verify(actions).emergencyStop()
        // Still visible with the content scrolled all the way down.
        compose.onNodeWithText("Schedule").performScrollTo()
        compose.onNodeWithText("EMERGENCY STOP").assertIsDisplayed()
    }

    @Test fun refusalReasonIsShownUnderTheMovementButtons() {
        val actions = org.mockito.Mockito.mock(com.example.smartdryingrack.feature.control.ControlActions::class.java)
        showControl(onlineExtended.copy(rejection = com.example.smartdryingrack.domain.model.RejectReason.DEVICE_REFUSED,
            refusal = "The rack is already retracted"), actions)
        val reason = compose.onNodeWithText("The rack is already retracted").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val retract = compose.onNodeWithText("Retract").fetchSemanticsNode().boundsInRoot
        val lights = compose.onNodeWithText("House Lights").fetchSemanticsNode().boundsInRoot
        check(reason.top > retract.bottom && reason.top < lights.top) { "Refusal is not directly under the movement buttons." }
    }

    @Test fun extendingInManualWhileRainIsLikelyAsksFirst() {
        val actions = org.mockito.Mockito.mock(com.example.smartdryingrack.feature.control.ControlActions::class.java)
        showControl(onlineExtended.copy(rainWarning = com.example.smartdryingrack.feature.control.RainWarning(false, 80)), actions)
        compose.onNodeWithText("Rain is forecast (80%).").assertExists()
        compose.onNodeWithText("Extend").performClick()
        compose.onNodeWithText("Extend in the rain?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        org.mockito.Mockito.verify(actions, org.mockito.Mockito.never()).send(com.example.smartdryingrack.domain.model.RackAction.EXTEND)
        compose.onNodeWithText("Extend").performClick()
        compose.onNodeWithText("Extend anyway").performClick()
        org.mockito.Mockito.verify(actions).send(com.example.smartdryingrack.domain.model.RackAction.EXTEND)
        capture("19-control-rain-confirm", "Rain is forecast (80%).")
    }

    @Test fun controlAtDoubleFontSizeKeepsStopAndMovementReachable() {
        val actions = org.mockito.Mockito.mock(com.example.smartdryingrack.feature.control.ControlActions::class.java)
        compose.runOnUiThread {
            compose.activity.setContent {
                val density = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 2f)) {
                    SmartDryingRackTheme { Surface { com.example.smartdryingrack.feature.control.ControlScreen(onlineExtended, actions) } }
                }
            }
        }
        capture("21-control-font-2x", "Rack retracted")
        compose.onNodeWithText("EMERGENCY STOP").assertIsDisplayed()
        compose.onNodeWithText("Extend").performScrollTo().assertIsDisplayed().performClick()
        org.mockito.Mockito.verify(actions).send(com.example.smartdryingrack.domain.model.RackAction.EXTEND)
        // The rack's own controls keep at least a 48 dp touch target. (Material chips and
        // buttons enforce theirs with minimumInteractiveComponentSize.)
        val minPx = 48f * compose.activity.resources.displayMetrics.density - 0.5f
        listOf(hasText("EMERGENCY STOP"), hasText("Extend"), hasText("Retract"), hasContentDescription("Buzzer")).forEach { matcher ->
            val node = compose.onNode(matcher and hasClickAction(), useUnmergedTree = false).fetchSemanticsNode()
            check(node.size.height >= minPx) { "Touch target too small: ${node.size} < $minPx for ${node.config}" }
        }
    }
}

/** Marks onboarding as done, as for anyone who set up the app before this screen existed. */
object OnboardingDone : org.junit.rules.ExternalResource() {
    override fun before() {
        androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("rack_settings", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("onboardingCompleted", true).commit()
    }
}
