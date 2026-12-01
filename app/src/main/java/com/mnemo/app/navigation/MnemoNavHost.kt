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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.mnemo.app.MnemoApplication
import com.mnemo.app.di.MnemoViewModelFactory
import com.mnemo.app.feature.activity.ActivityScreen
import com.mnemo.app.feature.activity.ActivityViewModel
import com.mnemo.app.feature.chat.ChatScreen
import com.mnemo.app.feature.chat.ChatViewModel
import com.mnemo.app.feature.memory.MemoriesScreen
import com.mnemo.app.feature.memory.MemoriesViewModel
import com.mnemo.app.feature.privacy.PrivacyCenterScreen
import com.mnemo.app.feature.privacy.PrivacyCenterViewModel
import com.mnemo.app.feature.settings.SettingsScreen
import com.mnemo.app.feature.sources.DataSourcesScreen
import com.mnemo.app.feature.sources.DataSourcesViewModel
import com.mnemo.app.feature.voice.ui.VoiceSettingsScreen
import com.mnemo.app.feature.voice.ui.VoiceTestScreen
import com.mnemo.app.feature.voice.ui.VoiceTestViewModel
import com.mnemo.app.ui.diagnostics.DiagnosticScreen
import com.mnemo.app.ui.home.HomeScreen
import com.mnemo.app.ui.home.HomeViewModel
import com.mnemo.app.ui.onboarding.OnboardingScreen
import com.mnemo.app.ui.theme.LavenderPastel
import com.mnemo.app.ui.theme.ObsidianSurface
import com.mnemo.app.ui.theme.VioletHero

@Composable
fun MnemoNavHost(
    navController: NavHostController = rememberNavController()
) {
    val context = LocalContext.current
    val app = context.applicationContext as MnemoApplication
    val activity = context as? ComponentActivity
    val factory = MnemoViewModelFactory(app.container)

    val prefsState by app.container.appPreferencesManager.state.collectAsStateWithLifecycle()
    val pendingShare by app.container.sharedImportCoordinator.pendingRequest.collectAsStateWithLifecycle()

    val startDest = if (prefsState.hasCompletedOnboarding) Screen.Home.route else Screen.Onboarding.route

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val bottomNavItems = BottomNavItem.items
    val isBottomNavVisible = bottomNavItems.any { it.route == currentRoute }

    // Navigate directly to Memories when user shares a .txt WhatsApp export into Mnemo
    LaunchedEffect(pendingShare) {
        if (pendingShare != null && prefsState.hasCompletedOnboarding && currentRoute != Screen.Memories.route) {
            navController.navigate(Screen.Memories.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (isBottomNavVisible) {
                NavigationBar(
                    containerColor = ObsidianSurface
                ) {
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
                                selectedIconColor = LavenderPastel,
                                selectedTextColor = LavenderPastel,
                                indicatorColor = VioletHero.copy(alpha = 0.25f)
                            )
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = startDest,
            modifier = Modifier.padding(paddingValues)
        ) {
            composable(Screen.Onboarding.route) {
                OnboardingScreen(
                    onContinueOffline = {
                        app.container.appPreferencesManager.setOnboardingCompleted(true)
                        navController.navigate(Screen.Home.route) {
                            popUpTo(Screen.Onboarding.route) { inclusive = true }
                        }
                    },
                    onConfigureVoiceAndSources = {
                        app.container.appPreferencesManager.setOnboardingCompleted(true)
                        navController.navigate(Screen.Settings.route) {
                            popUpTo(Screen.Onboarding.route) { inclusive = true }
                        }
                    },
                    onSkip = {
                        app.container.appPreferencesManager.setOnboardingCompleted(true)
                        navController.navigate(Screen.Home.route) {
                            popUpTo(Screen.Onboarding.route) { inclusive = true }
                        }
                    }
                )
            }

            composable(Screen.Home.route) {
                val homeViewModel: HomeViewModel = if (activity != null) {
                    viewModel(viewModelStoreOwner = activity, factory = factory)
                } else {
                    viewModel(factory = factory)
                }
                val homeUiState by homeViewModel.uiState.collectAsStateWithLifecycle()
                val lifecycleOwner = LocalLifecycleOwner.current

                DisposableEffect(lifecycleOwner, homeViewModel) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            homeViewModel.refreshOverlayStatus()
                            homeViewModel.refreshDashboardData()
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
                    onNavigateToDiagnostics = { navController.navigate(Screen.Diagnostics.route) },
                    onNavigateToVoiceTest = { navController.navigate(Screen.VoiceTest.route) },
                    onNavigateToActivity = {
                        navController.navigate(Screen.Activity.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onNavigateToDataSources = { navController.navigate(Screen.DataSources.route) },
                    onNavigateToPrivacy = { navController.navigate(Screen.PrivacyCenter.route) },
                    onNavigateToSettings = {
                        navController.navigate(Screen.Settings.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onNavigateToVoiceSettings = { navController.navigate(Screen.VoiceSettings.route) },
                    onSelectFilter = homeViewModel::selectFilter,
                    onToggleReminder = homeViewModel::toggleReminderCompleted,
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
                val chatUiState by chatViewModel.uiState.collectAsStateWithLifecycle()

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
                    onEnableAndStartConversationalAgent = { chatViewModel.enableAndStartConversationalAgent(textOnly = false) },
                    onStopConversationalAgent = chatViewModel::stopConversationalAgent,
                    onToggleConversationalMute = chatViewModel::toggleConversationalMute,
                    onClearConversationalError = chatViewModel::clearConversationalError,
                    onSwitchVoiceMode = chatViewModel::switchVoiceMode
                )
            }

            composable(Screen.Memories.route) {
                val memoriesViewModel: MemoriesViewModel = if (activity != null) {
                    viewModel(viewModelStoreOwner = activity, factory = factory)
                } else {
                    viewModel(factory = factory)
                }
                val memoriesUiState by memoriesViewModel.uiState.collectAsStateWithLifecycle()

                MemoriesScreen(
                    uiState = memoriesUiState,
                    onSearchQueryChanged = memoriesViewModel::onSearchQueryChanged,
                    onSourceFilterSelected = memoriesViewModel::onSourceFilterSelected,
                    onAddMemory = memoriesViewModel::addMemory,
                    onDeleteMemory = memoriesViewModel::deleteMemory,
                    onSelectVaultTab = memoriesViewModel::selectVaultTab,
                    onUnlockPrivateVault = memoriesViewModel::unlockPrivateVault,
                    onLockPrivateVault = memoriesViewModel::lockPrivateVault,
                    onDeletePrivateVaultRecord = memoriesViewModel::deletePrivateVaultRecord,
                    onToggleCloudApproval = memoriesViewModel::toggleCloudApproval,
                    onSeedDemoData = memoriesViewModel::seedDemoData,
                    onImportDocumentUri = memoriesViewModel::importSafDocument,
                    onImportFolderUri = memoriesViewModel::importSafFolder,
                    onPreviewWhatsAppUri = memoriesViewModel::previewWhatsAppUri,
                    onConfirmWhatsAppImport = memoriesViewModel::confirmPendingWhatsAppImport,
                    onDismissWhatsAppPreview = memoriesViewModel::dismissWhatsAppPreview,
                    onDeleteWhatsAppArchive = memoriesViewModel::deleteWhatsAppArchive,
                    onClearNotification = memoriesViewModel::clearNotification
                )
            }

            composable(Screen.Activity.route) {
                val activityViewModel: ActivityViewModel = if (activity != null) {
                    viewModel(viewModelStoreOwner = activity, factory = factory)
                } else {
                    viewModel(factory = factory)
                }
                val activityUiState by activityViewModel.uiState.collectAsStateWithLifecycle()

                ActivityScreen(
                    uiState = activityUiState,
                    onRefreshBrief = activityViewModel::refreshBrief,
                    onCreateReminder = activityViewModel::createReminder,
                    onApproveCommitment = activityViewModel::approveCommitment,
                    onDismissCommitment = activityViewModel::dismissCommitment,
                    onCompleteReminder = activityViewModel::completeReminder,
                    onSnoozeReminder = activityViewModel::snoozeReminder,
                    onDeleteReminder = activityViewModel::deleteReminder,
                    onClearBanner = activityViewModel::clearBanner
                )
            }

            composable(Screen.Settings.route) {
                SettingsScreen(
                    prefsState = prefsState,
                    onSetTheme = app.container.appPreferencesManager::setThemePreference,
                    onNavigateToDataSources = { navController.navigate(Screen.DataSources.route) },
                    onNavigateToVoiceSettings = { navController.navigate(Screen.VoiceSettings.route) },
                    onNavigateToPrivacyCenter = { navController.navigate(Screen.PrivacyCenter.route) },
                    onNavigateToVoiceStudio = { navController.navigate(Screen.VoiceTest.route) },
                    onNavigateToDiagnostics = { navController.navigate(Screen.Diagnostics.route) },
                    onReplayOnboarding = {
                        app.container.appPreferencesManager.setOnboardingCompleted(false)
                        navController.navigate(Screen.Onboarding.route)
                    }
                )
            }

            composable(Screen.DataSources.route) {
                val dsViewModel: DataSourcesViewModel = viewModel(factory = factory)
                val dsUiState by dsViewModel.uiState.collectAsStateWithLifecycle()
                val lifecycleOwner = LocalLifecycleOwner.current

                DisposableEffect(lifecycleOwner, dsViewModel) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            dsViewModel.refresh()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                DataSourcesScreen(
                    uiState = dsUiState,
                    onToggleConnector = dsViewModel::toggleEnabled,
                    onSyncAllNow = dsViewModel::syncAllNow,
                    onRefresh = dsViewModel::refresh,
                    onClearBanner = dsViewModel::clearBanner,
                    onNavigateBack = { navController.popBackStack() },
                    onUpdateGmailClientId = dsViewModel::updateGmailClientId,
                    onSaveGmailClientId = dsViewModel::saveGmailClientId,
                    onBuildGmailSignInIntent = dsViewModel::buildGmailSignInIntent,
                    onDisconnectGmail = dsViewModel::disconnectGmail
                )
            }

            composable(Screen.PrivacyCenter.route) {
                val privacyViewModel: PrivacyCenterViewModel = viewModel(factory = factory)
                val privacyUiState by privacyViewModel.uiState.collectAsStateWithLifecycle()

                PrivacyCenterScreen(
                    uiState = privacyUiState,
                    onToggleBiometric = privacyViewModel::toggleBiometricLock,
                    onSetRetentionDays = privacyViewModel::setRetentionDays,
                    onSetFutureCloudSyncIntervalHours = privacyViewModel::setFutureCloudSyncIntervalHours,
                    onSetVaultAutoLockTimeout = privacyViewModel::setVaultAutoLockTimeout,
                    onToggleFlagSecure = privacyViewModel::toggleFlagSecure,
                    onLockVaultNow = privacyViewModel::lockVaultNow,
                    onClearCacheNow = privacyViewModel::clearCacheNow,
                    onPruneNow = privacyViewModel::pruneExpiredMemoriesNow,
                    onDeleteSourceData = privacyViewModel::deleteSourceData,
                    onRevokeCloudVoiceConsent = privacyViewModel::revokeCloudVoiceConsent,
                    onWipeAllMemory = privacyViewModel::wipeAllEncryptedMemory,
                    onClearBanner = privacyViewModel::clearBanner,
                    onNavigateToDiagnostics = { navController.navigate(Screen.Diagnostics.route) },
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Screen.VoiceSettings.route) {
                VoiceSettingsScreen(
                    consentManager = app.container.voiceConsentManager,
                    speechRouter = app.container.hybridSpeechRouter,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Screen.Diagnostics.route) {
                val voiceState = app.container.voiceConsentManager.state.value
                DiagnosticScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToPrivacyCenter = { navController.navigate(Screen.PrivacyCenter.route) },
                    voiceModeLabel = voiceState.voiceMode.name.replace('_', ' '),
                    hasElevenLabsCredentials = voiceState.hasDirectApiKey || voiceState.proxyBaseUrl.isNotBlank()
                )
            }

            composable(Screen.VoiceTest.route) {
                val voiceTestViewModel: VoiceTestViewModel = if (activity != null) {
                    viewModel(viewModelStoreOwner = activity, factory = factory)
                } else {
                    viewModel(factory = factory)
                }
                val voiceUiState by voiceTestViewModel.uiState.collectAsStateWithLifecycle()

                VoiceTestScreen(
                    uiState = voiceUiState,
                    onStartListening = voiceTestViewModel::startListening,
                    onStopListening = { voiceTestViewModel.stopListening() },
                    onAskMnemo = { voiceTestViewModel.askMnemoWithTranscript() },
                    onToggleAutoAskMnemo = voiceTestViewModel::setAutoAskMnemoEnabled,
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
