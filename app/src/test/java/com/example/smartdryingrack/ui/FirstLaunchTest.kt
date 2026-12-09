package com.example.smartdryingrack.ui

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

/** A brand-new install, with no saved rack and onboarding not done. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = SmartDryingRackApp::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstLaunchTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun firstLaunchOpensWelcomeAndIHaveARackGoesToSetup() {
        compose.onNodeWithText("Get Started").assertIsDisplayed()
        compose.onNodeWithText("Home").assertDoesNotExist()
        compose.onNodeWithText("I already have a rack").performClick()
        compose.onNodeWithText("Step 1 of 4 · Bluetooth").assertExists()
        // Back from the first setup step returns to the welcome screen.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Get Started").assertIsDisplayed()
    }

    @Test fun finishingSetupIsRemembered() {
        compose.onNodeWithText("I already have a rack").performClick()
        compose.onNodeWithText("Set up later").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Home").assertIsSelected()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Get Started").assertDoesNotExist()
        compose.onNodeWithContentDescription("Home").assertIsSelected()
    }
}
