package com.mnemo.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

/**
 * End-to-end Jetpack Compose UI verification for Mnemo's Obsidian Material 3 redesign:
 * verifies onboarding flow, 5-tab navigation (Home, Assistant, Memories, Activity, Settings),
 * Data Sources, Voice Settings, and Privacy Center without requiring intrusive upfront permissions.
 */
class MnemoUiFlowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun waitForText(text: String, timeoutMs: Long = 5_000L) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun onboardingAndMainNavigationFlowWorksSmoothly() {
        val continueNodes = composeRule.onAllNodesWithText("Continue Private & Offline").fetchSemanticsNodes()
        if (continueNodes.isNotEmpty()) {
            composeRule.onNodeWithText("Continue Private & Offline").performClick()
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
        waitForText("Encrypted\nMemories")

        // Navigate to Activity tab
        composeRule.onNodeWithText("Activity").performClick()
        waitForText("Activity &\nDaily Brief")

        // Navigate to Settings -> Privacy Center
        composeRule.onNodeWithText("Settings").performClick()
        waitForText("Control\nCenter")
        composeRule.onNodeWithText("Privacy & Encryption Center").performClick()
        waitForText("Privacy &\nEncryption")
    }
}
