package com.mnemo.app.di

import android.content.Context
import com.mnemo.app.BuildConfig
import com.mnemo.app.feature.bubble.BubbleOverlayController
import com.mnemo.app.feature.bubble.DefaultBubbleOverlayController
import com.mnemo.app.feature.bubble.OverlayPermissionManager
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.provider.ConversationalAgentBridge
import com.mnemo.app.feature.voice.provider.FlavorVoiceDependencies
import com.mnemo.app.feature.voice.provider.FlavorVoiceProviderFactory
import com.mnemo.app.feature.voice.provider.HybridSpeechRouter
import com.mnemo.app.feature.voice.provider.NetworkAvailabilityMonitor
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoicePrivacyGateway
import com.mnemo.app.feature.voice.stt.VoskModelLoader
import com.mnemo.app.feature.voice.stt.VoskSpeechRecognizer
import com.mnemo.app.feature.voice.tts.OfflineTtsManager
import com.mnemo.connectors.adapter.PermissionAdapter
import com.mnemo.connectors.calendar.AndroidCalendarConnector
import com.mnemo.connectors.calls.AndroidCallLogConnector
import com.mnemo.connectors.contacts.AndroidContactsConnector
import com.mnemo.connectors.files.AndroidFilesConnector
import com.mnemo.connectors.installedapps.AndroidInstalledAppsConnector
import com.mnemo.connectors.notifications.AndroidNotificationConnector
import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.repository.RoomMemoryRepository
import com.mnemo.core.database.security.DatabaseEncryptionKeyProvider
import com.mnemo.core.database.security.KeystoreDatabaseEncryptionKeyProvider
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.connector.CallLogConnector
import com.mnemo.core.model.connector.ContactsConnector
import com.mnemo.core.model.connector.FilesConnector
import com.mnemo.core.model.connector.InstalledAppsConnector
import com.mnemo.core.model.connector.NotificationsConnector
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.security.AuditLogger
import com.mnemo.core.model.security.BiometricAuthManager
import com.mnemo.core.model.security.KeyStoreProvider
import com.mnemo.core.model.security.SecureEraser
import com.mnemo.core.security.AndroidKeyStoreProvider
import com.mnemo.core.security.LocalAuditLogger
import com.mnemo.core.security.MnemoBiometricManager
import com.mnemo.core.security.PermissionStateHelper
import com.mnemo.core.security.SecureEraserImpl
import com.mnemo.intelligence.AssistantEngine
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.retrieval.RetrievalOrchestrator
import com.mnemo.intelligence.router.DefaultToolRouter
import com.mnemo.intelligence.router.ToolRegistry
import com.mnemo.intelligence.router.ToolRouter
import com.mnemo.intelligence.tools.FindContactTool
import com.mnemo.intelligence.tools.FindFilesTool
import com.mnemo.intelligence.tools.OpenAppTool
import com.mnemo.intelligence.tools.SearchMessagesTool
import com.mnemo.intelligence.tools.UpcomingEventsTool
import com.mnemo.intelligence.tools.ViewCallHistoryTool

/**
 * Dependency injection container for Mnemo.
 * Supplies singletons and instantiated dependencies across presentation and feature layers.
 * Follows Clean Architecture and inversion of control principles.
 */
class AppContainer(val context: Context) {

    // 2. Security Layer (Nikhi)
    val keyStoreProvider: KeyStoreProvider by lazy {
        AndroidKeyStoreProvider()
    }

    val databaseKeyProvider: DatabaseEncryptionKeyProvider by lazy {
        KeystoreDatabaseEncryptionKeyProvider(context, keyStoreProvider)
    }

    // 1. Database & Storage Layer (Nikhi)
    val database: MnemoDatabase by lazy {
        MnemoDatabase.getInstance(context, databaseKeyProvider)
    }

    val memoryRepository: MemoryRepository by lazy {
        RoomMemoryRepository(database.memoryDao())
    }

    val biometricAuthManager: BiometricAuthManager by lazy {
        MnemoBiometricManager(context)
    }

    val auditLogger: AuditLogger by lazy {
        LocalAuditLogger()
    }

    val secureEraser: SecureEraser by lazy {
        SecureEraserImpl(
            context = context,
            memoryRepository = memoryRepository,
            keyStoreProvider = keyStoreProvider,
            startWipeCoordinator = { MnemoDatabase.startWipe() },
            onBeforeWipe = { MnemoDatabase.closeInstance() },
            finishWipeCoordinator = { MnemoDatabase.finishWipe() }
        )
    }

    val permissionHelper: PermissionStateHelper by lazy {
        PermissionStateHelper(context)
    }

    // 3. System Connectors (Dadu)
    val contactsConnector: ContactsConnector by lazy {
        AndroidContactsConnector(context)
    }

    val callLogConnector: CallLogConnector by lazy {
        AndroidCallLogConnector(context)
    }

    val calendarConnector: CalendarConnector by lazy {
        AndroidCalendarConnector(context)
    }

    val notificationsConnector: NotificationsConnector by lazy {
        AndroidNotificationConnector(context)
    }

    val filesConnector: FilesConnector by lazy {
        AndroidFilesConnector(context)
    }

    val installedAppsConnector: InstalledAppsConnector by lazy {
        AndroidInstalledAppsConnector(context)
    }

    val permissionAdapter: PermissionAdapter by lazy {
        PermissionAdapter(context)
    }

    // 4. Intelligence & Tools Layer (Loki)
    val commandParser: RuleBasedCommandParser by lazy {
        RuleBasedCommandParser()
    }

    val toolRegistry: ToolRegistry by lazy {
        ToolRegistry().apply {
            register(FindContactTool(contactsConnector))
            register(ViewCallHistoryTool(callLogConnector))
            register(UpcomingEventsTool(calendarConnector))
            register(OpenAppTool(installedAppsConnector))
            register(SearchMessagesTool(notificationsConnector))
            register(FindFilesTool(filesConnector))
        }
    }

    val toolRouter: ToolRouter by lazy {
        DefaultToolRouter(toolRegistry)
    }

    val retrievalOrchestrator: RetrievalOrchestrator by lazy {
        RetrievalOrchestrator(
            memoryRepository = memoryRepository,
            parser = commandParser,
            router = toolRouter
        )
    }

    val assistantEngine: AssistantEngine by lazy {
        AssistantEngine(commandParser, toolRouter, retrievalOrchestrator)
    }

    // 5. Voice Subsystem (Offline Vosk/TTS + Optional Hybrid ElevenLabs TTS & ConvAI)
    val voiceConsentManager: VoiceConsentManager by lazy {
        VoiceConsentManager(context)
    }

    val voicePrivacyGateway: VoicePrivacyGateway by lazy {
        VoicePrivacyGateway()
    }

    val voskModelLoader: VoskModelLoader by lazy {
        VoskModelLoader(context)
    }

    val offlineTtsManager: OfflineTtsManager by lazy {
        OfflineTtsManager(context)
    }

    private val flavorVoiceDependencies: FlavorVoiceDependencies by lazy {
        FlavorVoiceProviderFactory().createDependencies(
            context = context,
            consentManager = voiceConsentManager,
            privacyGateway = voicePrivacyGateway,
            offlineTtsManager = offlineTtsManager,
            assistantEngine = assistantEngine,
            voiceManagerProvider = { voiceManager }
        )
    }

    val networkAvailabilityMonitor: NetworkAvailabilityMonitor by lazy {
        flavorVoiceDependencies.networkMonitor
    }

    val conversationalAgentBridge: ConversationalAgentBridge by lazy {
        flavorVoiceDependencies.conversationalAgentBridge
    }

    val hybridSpeechRouter: HybridSpeechRouter by lazy {
        HybridSpeechRouter(
            offlineSpeaker = offlineTtsManager,
            cloudSpeaker = flavorVoiceDependencies.cloudSpeaker,
            consentManager = voiceConsentManager,
            networkMonitor = networkAvailabilityMonitor,
            privacyGateway = voicePrivacyGateway,
            isHybridFlavor = BuildConfig.IS_HYBRID_FLAVOR
        )
    }

    val voiceManager: VoiceManager by lazy {
        VoiceManager(
            context = context,
            modelLoader = voskModelLoader,
            recognizer = VoskSpeechRecognizer(context, voskModelLoader),
            speaker = hybridSpeechRouter,
            assistantEngine = assistantEngine
        )
    }

    // 6. Floating Assistant Overlay (Loki)
    val overlayPermissionManager: OverlayPermissionManager by lazy {
        OverlayPermissionManager(context)
    }

    val bubbleOverlayController: BubbleOverlayController by lazy {
        DefaultBubbleOverlayController(context, overlayPermissionManager)
    }
}
