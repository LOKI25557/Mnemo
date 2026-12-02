package com.mnemo.app.feature.voice

import com.mnemo.app.feature.chat.ChatViewModel
import com.mnemo.app.feature.chat.ChatViewModelTest
import com.mnemo.app.feature.voice.provider.NetworkAvailabilityMonitor
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.app.feature.voice.provider.VoicePrivacyGateway
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.ContactsConnector
import com.mnemo.core.model.connector.InstalledAppsConnector
import com.mnemo.core.model.vault.PersonAlbumMapping
import com.mnemo.core.model.vault.RelationshipMapping
import com.mnemo.core.model.vault.RelationshipMappingRepository
import com.mnemo.intelligence.AssistantEngine
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.retrieval.RetrievalOrchestrator
import com.mnemo.intelligence.router.DefaultToolRouter
import com.mnemo.intelligence.router.ToolRegistry
import com.mnemo.intelligence.tools.CallContactTool
import com.mnemo.intelligence.tools.FindContactTool
import com.mnemo.intelligence.tools.OpenAppTool
import com.mnemo.intelligence.voice.ContextualSpeechCorrector
import com.mnemo.intelligence.voice.ContextualVocabularyBuilder
import com.mnemo.intelligence.voice.CorrectionDecisionKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineSpeechPipelineIntegrationTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun offlinePrivacyGatewayBlocksAllCloudCallsWhenOfflineFlavorOrDisconnected() {
        val consent = VoiceConsentManager(context = null, prefs = null).apply {
            setVoiceMode(VoiceMode.ENHANCED_ELEVENLABS)
            setCloudSttConsent(true)
            setCloudTtsConsent(true)
        }
        val gateway = VoicePrivacyGateway()

        val sttOfflineBuild = gateway.evaluateForCloudStt(consent.state.value, isNetworkAvailable = true, isHybridFlavor = false)
        assertTrue(sttOfflineBuild is com.mnemo.app.feature.voice.provider.PrivacyDecision.Blocked)

        val sttAirplane = gateway.evaluateForCloudStt(consent.state.value, isNetworkAvailable = false, isHybridFlavor = true)
        assertTrue(sttAirplane is com.mnemo.app.feature.voice.provider.PrivacyDecision.Blocked)
    }

    @Test
    fun hybridModeShiftsToOfflineLabelOnNetworkDisconnect() = runTest {
        val repo = ChatViewModelTest.FakeMemoryRepository()
        val parser = RuleBasedCommandParser()
        val registry = ToolRegistry()
        val engine = AssistantEngine(parser, DefaultToolRouter(registry), RetrievalOrchestrator(repo, parser))
        val consent = VoiceConsentManager(context = null, prefs = null).apply {
            setVoiceMode(VoiceMode.CONVERSATIONAL_AGENT)
            setConvAiConsent(true)
        }
        val onlineFlow = MutableStateFlow(true)
        val fakeNetwork = object : NetworkAvailabilityMonitor {
            override fun isNetworkAvailable() = onlineFlow.value
            override fun observeNetworkAvailable(): StateFlow<Boolean> = onlineFlow
        }

        val vm = ChatViewModel(
            assistantEngine = engine,
            memoryRepository = repo,
            voiceConsentManager = consent,
            networkAvailabilityMonitor = fakeNetwork
        )
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isCloudVoiceActive)

        onlineFlow.value = false
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isCloudVoiceActive)
        assertEquals("Offline Voice (No Internet)", vm.uiState.value.voiceModeLabel)
    }

    @Test
    fun callDaduAndOpenWhatsAppFlowSafelyViaDialerAndLauncherWithoutAutoPlacingUncertainCalls() = runTest {
        var dialedNumber: String? = null
        var openedPackage: String? = null
        val contacts = object : ContactsConnector {
            override suspend fun hasPermission() = true
            override suspend fun searchContacts(query: String): List<MemoryItem> {
                return if (query.contains("dadu", ignoreCase = true) || query.contains("the do", ignoreCase = true)) {
                    listOf(
                        MemoryItem(
                            id = "contact_dadu",
                            sourceType = DataSourceType.CONTACT,
                            title = "Dadu",
                            content = "Phone: +919876543210",
                            personName = "Dadu",
                            metadata = mapOf("primaryPhone" to "+919876543210", "matchScore" to "0.950", "contactId" to "dadu")
                        )
                    )
                } else emptyList()
            }
            override suspend fun getContactById(id: String) = null
            override suspend fun listAllContacts(limit: Int) = searchContacts("dadu")
            override suspend fun placeCall(phoneNumber: String): Boolean {
                dialedNumber = phoneNumber
                return true
            }
        }
        val apps = object : InstalledAppsConnector {
            override suspend fun getInstalledApps() = listOf(
                MemoryItem("com.whatsapp", DataSourceType.INSTALLED_APP, "WhatsApp", "Installed application: WhatsApp")
            )
            override suspend fun findAppByName(appName: String) = null
            override suspend fun findMatchingApps(appName: String, limit: Int) =
                if (appName.contains("whatsapp", ignoreCase = true)) getInstalledApps() else emptyList()
            override suspend fun openApp(packageName: String): Boolean {
                openedPackage = packageName
                return true
            }
        }
        val learned = mutableListOf<RelationshipMapping>()
        val relRepo = object : RelationshipMappingRepository {
            override suspend fun upsertRelationship(mapping: RelationshipMapping) {
                learned.add(mapping)
            }
            override suspend fun findByAlias(alias: String, accountId: String) =
                learned.firstOrNull { it.alias.equals(alias, ignoreCase = true) && it.accountId == accountId }
            override suspend fun getAllRelationships(accountId: String) = learned.toList()
            override suspend fun getAliasesForContact(contactId: String, accountId: String) = learned.toList()
            override suspend fun renameAlias(oldAlias: String, newAlias: String, accountId: String) = false
            override suspend fun deleteRelationship(alias: String, accountId: String) = false
            override suspend fun resetRelationships(accountId: String) = 0
            override suspend fun incrementUsage(alias: String, accountId: String) {}
            override suspend fun upsertPersonAlbum(mapping: PersonAlbumMapping) {}
            override suspend fun findAlbumsForAlias(alias: String) = emptyList<PersonAlbumMapping>()
            override suspend fun getAllPersonAlbums() = emptyList<PersonAlbumMapping>()
            override suspend fun deletePersonAlbum(alias: String, albumName: String) = false
        }

        val repo = ChatViewModelTest.FakeMemoryRepository()
        val parser = RuleBasedCommandParser()
        val registry = ToolRegistry().apply {
            register(CallContactTool(contacts))
            register(FindContactTool(contacts))
            register(OpenAppTool(apps))
        }
        val engine = AssistantEngine(parser, DefaultToolRouter(registry), RetrievalOrchestrator(repo, parser))
        val vocabBuilder = ContextualVocabularyBuilder(contacts, apps, relRepo, repo)
        val corrector = ContextualSpeechCorrector(parser)

        val vocab = vocabBuilder.getSnapshot()
        val callCorrection = corrector.correct("Call the do", vocab)
        assertEquals(CorrectionDecisionKind.AUTO_APPLIED, callCorrection.decision)

        val callResult: AssistantResult = engine.processQuery(callCorrection.correctedTranscript)
        assertTrue(callResult.isSuccess)
        assertEquals("+919876543210", dialedNumber)

        val appCorrection = corrector.correct("Open what's up", vocab)
        val appResult = engine.processQuery(appCorrection.correctedTranscript)
        assertTrue(appResult.isSuccess)
        assertEquals("com.whatsapp", openedPackage)
    }
}
