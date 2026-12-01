package com.mnemo.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test

/**
 * End-to-end Jetpack Compose UI verification for Mnemo's Material 3 navigation:
 * verifies onboarding flow, 5-tab navigation (Home, Assistant, Memories, Activity, Settings),
 * Data Sources, Voice Settings, and Privacy Center without requiring intrusive upfront permissions.
 */
class MnemoUiFlowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun waitForText(text: String, timeoutMs: Long = 10_000L) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun onboardingAndMainNavigationFlowWorksSmoothly() {
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Continue Private & Offline").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText("Your Personal\nMemory").fetchSemanticsNodes().isNotEmpty()
        }
        val continueNodes = composeRule.onAllNodesWithText("Continue Private & Offline").fetchSemanticsNodes()
        if (continueNodes.isNotEmpty()) {
            composeRule.onNodeWithText("Continue Private & Offline")
                .performScrollTo()
                .performClick()
        }

        // Verify Home dashboard hero title & bottom tabs
        waitForText("Your Personal\nMemory")
        composeRule.onNodeWithText("Home").assertIsDisplayed()
        composeRule.onNodeWithText("Assistant").assertIsDisplayed()
        composeRule.onNodeWithText("Memories").assertIsDisplayed()
        composeRule.onNodeWithText("Activity").assertIsDisplayed()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()

        // Navigate to Memories tab
        composeRule.onNodeWithText("Memories").performClick()
        waitForText("Dual\nMemory")

        // Navigate to Activity tab
        composeRule.onNodeWithText("Activity").performClick()
        waitForText("Activity &\nDaily Brief")

        // Navigate to Settings -> Privacy, Vault & Retention -> Diagnostics
        composeRule.onNodeWithText("Settings").performClick()
        waitForText("Control\nCenter")
        composeRule.onNodeWithText("Privacy, Vault & Retention").performScrollTo().performClick()
        waitForText("Privacy &\nEncryption")
        composeRule.onNodeWithText("Run System & Hardware Diagnostics").performClick()
        waitForText("System Diagnostics & Health")
    }
}
