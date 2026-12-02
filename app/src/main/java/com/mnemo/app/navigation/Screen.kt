package com.mnemo.app.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Screen routes for Mnemo 5-tab architecture + dedicated setup/control views.
 */
sealed class Screen(val route: String) {
    object Login : Screen("login")
    object Onboarding : Screen("onboarding")
    object Home : Screen("home")
    object Chat : Screen("chat")
    object Memories : Screen("memories")
    object Activity : Screen("activity")
    object Settings : Screen("settings")
    object DataSources : Screen("data_sources")
    object PrivacyCenter : Screen("privacy_center")
    object VoiceSettings : Screen("voice_settings")
    object Diagnostics : Screen("diagnostics")
    object Observability : Screen("observability")
    object VoiceTest : Screen("voice_test")
}

/**
 * Destinations displayed in the Obsidian Bottom Navigation Bar.
 */
sealed class BottomNavItem(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    object Home : BottomNavItem(Screen.Home.route, "Home", Icons.Default.Home)
    object Chat : BottomNavItem(Screen.Chat.route, "Assistant", Icons.Default.Assistant)
    object Memories : BottomNavItem(Screen.Memories.route, "Memories", Icons.Default.Psychology)
    object Activity : BottomNavItem(Screen.Activity.route, "Activity", Icons.Default.EventNote)
    object Settings : BottomNavItem(Screen.Settings.route, "Settings", Icons.Default.Tune)

    companion object {
        val items = listOf(Home, Chat, Memories, Activity, Settings)
    }
}
