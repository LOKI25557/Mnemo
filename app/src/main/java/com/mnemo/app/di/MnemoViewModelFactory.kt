package com.mnemo.app.di

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.mnemo.app.feature.activity.ActivityViewModel
import com.mnemo.app.feature.chat.ChatViewModel
import com.mnemo.app.feature.memory.MemoriesViewModel
import com.mnemo.app.feature.privacy.PrivacyCenterViewModel
import com.mnemo.app.feature.sources.DataSourcesViewModel
import com.mnemo.app.feature.voice.ui.VoiceTestViewModel
import com.mnemo.app.ui.home.HomeViewModel

class MnemoViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(ChatViewModel::class.java) -> {
                ChatViewModel(
                    assistantEngine = container.assistantEngine,
                    memoryRepository = container.memoryRepository,
                    voiceManager = container.voiceManager,
                    voiceConsentManager = container.voiceConsentManager,
                    hybridSpeechRouter = container.hybridSpeechRouter,
                    conversationalAgentBridge = container.conversationalAgentBridge
                ) as T
            }
            modelClass.isAssignableFrom(MemoriesViewModel::class.java) -> {
                MemoriesViewModel(
                    memoryRepository = container.memoryRepository,
                    embeddingIndexManager = container.embeddingIndexManager,
                    embeddingRepository = container.embeddingRepository,
                    memoryIngestionPipeline = container.memoryIngestionPipeline,
                    whatsAppArchiveManager = container.whatsAppArchiveManager,
                    sharedImportCoordinator = container.sharedImportCoordinator
                ) as T
            }
            modelClass.isAssignableFrom(HomeViewModel::class.java) -> {
                HomeViewModel(
                    memoryRepository = container.memoryRepository,
                    overlayController = container.bubbleOverlayController,
                    permissionManager = container.overlayPermissionManager,
                    reminderRepository = container.reminderRepository,
                    calendarConnector = container.calendarConnector,
                    connectorManager = container.connectorManager,
                    reminderScheduler = container.reminderScheduler,
                    voiceConsentManager = container.voiceConsentManager
                ) as T
            }
            modelClass.isAssignableFrom(ActivityViewModel::class.java) -> {
                ActivityViewModel(
                    reminderRepository = container.reminderRepository,
                    reminderScheduler = container.reminderScheduler,
                    dailyBriefGenerator = container.dailyBriefGenerator
                ) as T
            }
            modelClass.isAssignableFrom(DataSourcesViewModel::class.java) -> {
                DataSourcesViewModel(
                    connectorManager = container.connectorManager
                ) as T
            }
            modelClass.isAssignableFrom(PrivacyCenterViewModel::class.java) -> {
                PrivacyCenterViewModel(
                    context = container.context,
                    memoryRepository = container.memoryRepository,
                    embeddingRepository = container.embeddingRepository,
                    auditLogger = container.auditLogger,
                    biometricAuthManager = container.biometricAuthManager,
                    keyStoreProvider = container.keyStoreProvider,
                    secureEraser = container.secureEraser,
                    voiceConsentManager = container.voiceConsentManager,
                    appPreferencesManager = container.appPreferencesManager
                ) as T
            }
            modelClass.isAssignableFrom(VoiceTestViewModel::class.java) -> {
                VoiceTestViewModel(
                    voiceManager = container.voiceManager,
                    context = container.context
                ) as T
            }
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
