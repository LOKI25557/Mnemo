package com.mnemo.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.mnemo.app.MnemoApplication
import com.mnemo.app.di.MnemoViewModelFactory
import com.mnemo.app.feature.chat.ChatScreen
import com.mnemo.app.feature.chat.ChatViewModel
import com.mnemo.app.feature.memory.MemoriesScreen
import com.mnemo.app.feature.memory.MemoriesViewModel
import com.mnemo.app.feature.voice.ui.VoiceTestScreen
import com.mnemo.app.feature.voice.ui.VoiceTestViewModel
import com.mnemo.app.ui.diagnostics.DiagnosticScreen
import com.mnemo.app.ui.home.HomeScreen
import com.mnemo.app.ui.home.HomeViewModel
import com.mnemo.app.ui.theme.Sky400

@Composable
fun MnemoNavHost(
    navController: NavHostController = rememberNavController()
) {
    val context = LocalContext.current
    val app = context.applicationContext as MnemoApplication
    val activity = context as? ComponentActivity
    val factory = MnemoViewModelFactory(app.container)

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val bottomNavItems = BottomNavItem.items
    val isBottomNavVisible = bottomNavItems.any { it.route == currentRoute }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (isBottomNavVisible) {
                NavigationBar {
                    bottomNavItems.forEach { item ->
                        val selected = currentRoute == item.route
                        NavigationBarItem(
                            icon = {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title
                                )
                            },
                            label = { Text(item.title) },
                            selected = selected,
                            onClick = {
                                if (currentRoute != item.route) {
                                    navController.navigate(item.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = Sky400.copy(alpha = 0.2f)
                            )
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier.padding(paddingValues)
        ) {
            composable(Screen.Home.route) {
                val homeViewModel: HomeViewModel = if (activity != null) {
                    viewModel(viewModelStoreOwner = activity, factory = factory)
                } else {
                    viewModel(factory = factory)
                }
                val homeUiState by homeViewModel.uiState.collectAsState()
                val lifecycleOwner = LocalLifecycleOwner.current

                DisposableEffect(lifecycleOwner, homeViewModel) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            homeViewModel.refreshOverlayStatus()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                HomeScreen(
                    uiState = homeUiState,
                    onNavigateToChat = {
                        navController.navigate(Screen.Chat.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onNavigateToMemories = {
                        navController.navigate(Screen.Memories.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onNavigateToDiagnostics = {
                        navController.navigate(Screen.Diagnostics.route)
                    },
                    onNavigateToVoiceTest = {
                        navController.navigate(Screen.VoiceTest.route)
                    },
                    onDeleteRecentMemory = homeViewModel::deleteMemory,
                    onToggleFloatingBubble = { enable ->
                        val success = homeViewModel.toggleFloatingBubble(enable)
                        if (!success) {
                            app.container.overlayPermissionManager.requestOverlayPermission()
                        }
                    },
                    onRequestOverlayPermission = {
                        app.container.overlayPermissionManager.requestOverlayPermission()
                    },
                    onOpenAppSettings = {
                        app.container.overlayPermissionManager.openAppSettings()
                    }
                )
            }

            composable(Screen.Chat.route) {
                val chatViewModel: ChatViewModel = if (activity != null) {
                    viewModel(viewModelStoreOwner = activity, factory = factory)
                } else {
                    viewModel(factory = factory)
                }
                val chatUiState by chatViewModel.uiState.collectAsState()

                ChatScreen(
                    uiState = chatUiState,
                    onInputTextChanged = chatViewModel::onInputTextChanged,
                    onSendMessage = { chatViewModel.sendMessage(speakResponse = false) },
                    onSaveMemory = chatViewModel::saveDirectMemory,
                    onClearChat = chatViewModel::clearChat,
                    onClearError = chatViewModel::clearError,
                    onStartVoiceListening = chatViewModel::startVoiceListening,
                    onStopVoiceListening = chatViewModel::stopVoiceListeningAndSubmit,
                    onCancelVoice = chatViewModel::cancelVoiceSession,
                    onSpeakMessage = chatViewModel::speakMessage,
                    onStopSpeaking = chatViewModel::stopSpeaking,
                    onToggleAutoSpeak = chatViewModel::setAutoSpeakEnabled,
                    onRetryLastQuery = chatViewModel::retryLastQuery,
                    onQuickQuery = chatViewModel::sendQuickQuery,
                    onStartConversationalAgent = { chatViewModel.startConversationalAgent(textOnly = false) },
                    onStopConversationalAgent = chatViewModel::stopConversationalAgent,
                    onToggleConversationalMute = chatViewModel::toggleConversationalMute,
                    onClearConversationalError = chatViewModel::clearConversationalError
                )
            }

            composable(Screen.Memories.route) {
                val memoriesViewModel: MemoriesViewModel = if (activity != null) {
                    viewModel(viewModelStoreOwner = activity, factory = factory)
                } else {
                    viewModel(factory = factory)
                }
                val memoriesUiState by memoriesViewModel.uiState.collectAsState()

                MemoriesScreen(
                    uiState = memoriesUiState,
                    onSearchQueryChanged = memoriesViewModel::onSearchQueryChanged,
                    onAddMemory = memoriesViewModel::addMemory,
                    onDeleteMemory = memoriesViewModel::deleteMemory,
                    onSeedDemoData = memoriesViewModel::seedDemoData,
                    onClearNotification = memoriesViewModel::clearNotification
                )
            }

            composable(Screen.Diagnostics.route) {
                DiagnosticScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Screen.VoiceTest.route) {
                val voiceTestViewModel: VoiceTestViewModel = if (activity != null) {
                    viewModel(viewModelStoreOwner = activity, factory = factory)
                } else {
                    viewModel(factory = factory)
                }
                val voiceUiState by voiceTestViewModel.uiState.collectAsState()

                VoiceTestScreen(
                    uiState = voiceUiState,
                    onStartListening = voiceTestViewModel::startListening,
                    onStopListening = { voiceTestViewModel.stopListening() },
                    onAskLoki = { voiceTestViewModel.askLokiWithTranscript() },
                    onToggleAutoAskLoki = voiceTestViewModel::setAutoAskLokiEnabled,
                    onInputTextChanged = voiceTestViewModel::onInputTextChanged,
                    onSpeakText = voiceTestViewModel::speakText,
                    onStopSpeaking = voiceTestViewModel::stopSpeaking,
                    onStopAll = voiceTestViewModel::stopAll,
                    onClearTranscript = voiceTestViewModel::clearTranscript,
                    onClearError = voiceTestViewModel::clearError,
                    onRefreshDiagnostics = voiceTestViewModel::refreshHardwareDiagnostics,
                    onPermissionResult = voiceTestViewModel::onPermissionResult,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
        }
    }
}
