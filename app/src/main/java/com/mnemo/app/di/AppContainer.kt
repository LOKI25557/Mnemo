package com.mnemo.app.di

import android.content.Context
import com.mnemo.app.BuildConfig
import com.mnemo.app.background.workers.CloudSyncScheduler
import com.mnemo.app.feature.bubble.BubbleOverlayController
import com.mnemo.app.feature.bubble.DefaultBubbleOverlayController
import com.mnemo.app.feature.bubble.OverlayPermissionManager
import com.mnemo.app.feature.cloud.CloudArchiveBridge
import com.mnemo.app.feature.cloud.FlavorCloudArchiveFactory
import com.mnemo.app.feature.observability.FlavorTelemetryTransportFactory
import com.mnemo.app.feature.observability.ObservabilityManager
import com.mnemo.app.feature.gmail.FlavorEmailConnectorFactory
import com.mnemo.app.feature.settings.AppPreferencesManager
import com.mnemo.app.feature.voice.core.VoiceManager
import com.mnemo.app.feature.voice.provider.ConversationalAgentBridge
import com.mnemo.app.feature.voice.provider.FlavorVoiceDependencies
import com.mnemo.app.feature.voice.provider.FlavorVoiceProviderFactory
import com.mnemo.app.feature.voice.provider.HybridSpeechRouter
import com.mnemo.app.feature.voice.provider.HybridSttRouter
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
import com.mnemo.connectors.media.AndroidMediaConnector
import com.mnemo.connectors.notifications.AndroidNotificationConnector
import com.mnemo.core.model.MemoryItem
import com.mnemo.app.background.ingestion.MemoryIngestionPipeline
import com.mnemo.app.background.ingestion.SharedImportCoordinator
import com.mnemo.app.background.ingestion.WhatsAppArchiveManager
import com.mnemo.app.background.reminders.ReminderScheduler
import com.mnemo.connectors.framework.ConnectorManager
import com.mnemo.connectors.framework.ConnectorRegistry
import com.mnemo.connectors.framework.DefaultConnectorRegistrar
import com.mnemo.connectors.framework.StoredConnectorConfig
import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.PrivateVaultDatabase
import com.mnemo.core.database.entity.ConnectorSettingEntity
import com.mnemo.core.database.repository.RoomArchiveMetadataRepository
import com.mnemo.core.database.repository.RoomEmbeddingRepository
import com.mnemo.core.database.repository.RoomMemoryRepository
import com.mnemo.core.database.repository.RoomPrivateVaultRepository
import com.mnemo.core.database.repository.RoomRelationshipMappingRepository
import com.mnemo.core.database.repository.RoomReminderRepository
import com.mnemo.core.database.security.DatabaseEncryptionKeyProvider
import com.mnemo.core.database.security.KeystoreDatabaseEncryptionKeyProvider
import com.mnemo.core.database.security.PersistentAuditLogger
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.ReminderStatus
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.cloud.FutureCloudArchiveRepository
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.connector.CallLogConnector
import com.mnemo.core.model.connector.ContactsConnector
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.connector.FilesConnector
import com.mnemo.core.model.connector.InstalledAppsConnector
import com.mnemo.core.model.connector.MediaConnector
import com.mnemo.core.model.connector.NotificationsConnector
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.repository.ReminderRepository
import com.mnemo.core.model.security.AuditLogger
import com.mnemo.core.model.security.BiometricAuthManager
import com.mnemo.core.model.security.KeyStoreProvider
import com.mnemo.core.model.security.SecureEraser
import com.mnemo.core.model.vault.PrivateVaultRepository
import com.mnemo.core.model.vault.RelationshipMappingRepository
import com.mnemo.core.security.AndroidKeyStoreProvider
import com.mnemo.core.security.MnemoBiometricManager
import com.mnemo.core.security.MnemoPrivacyShield
import com.mnemo.core.security.PermissionStateHelper
import com.mnemo.core.security.SecureEraserImpl
import com.mnemo.core.security.VaultLockManager
import com.mnemo.intelligence.AssistantEngine
import com.mnemo.intelligence.context.ConversationContextManager
import com.mnemo.intelligence.context.RelativeDateParser
import com.mnemo.intelligence.intent.RuleBasedCommandParser
import com.mnemo.intelligence.reminders.CommitmentExtractor
import com.mnemo.intelligence.reminders.DailyBriefGenerator
import com.mnemo.intelligence.retrieval.RetrievalOrchestrator
import com.mnemo.intelligence.router.DefaultToolRouter
import com.mnemo.intelligence.router.ToolRegistry
import com.mnemo.intelligence.router.ToolRouter
import com.mnemo.intelligence.semantic.EmbeddingIndexManager
import com.mnemo.intelligence.semantic.LocalEmbeddingEngine
import com.mnemo.intelligence.tools.CallContactTool
import com.mnemo.intelligence.tools.CreateCalendarEventTool
import com.mnemo.intelligence.tools.FindContactTool
import com.mnemo.intelligence.tools.FindFilesTool
import com.mnemo.intelligence.tools.FindPhotosTool
import com.mnemo.intelligence.tools.OpenAppTool
import com.mnemo.intelligence.tools.SearchEmailsTool
import com.mnemo.intelligence.tools.SearchMessagesTool
import com.mnemo.intelligence.tools.UpcomingEventsTool
import com.mnemo.intelligence.tools.ViewCallHistoryTool
import com.mnemo.intelligence.voice.ContextualSpeechCorrector
import com.mnemo.intelligence.voice.ContextualVocabularyBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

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

    val privateVaultKeyProvider: DatabaseEncryptionKeyProvider by lazy {
        KeystoreDatabaseEncryptionKeyProvider(
            context = context,
            keyStoreProvider = keyStoreProvider,
            keyFileName = KeystoreDatabaseEncryptionKeyProvider.PRIVATE_VAULT_KEY_FILE_NAME,
            keyAlias = KeyStoreProvider.PRIVATE_VAULT_KEY_ALIAS
        )
    }

    val privacyShield: MnemoPrivacyShield by lazy {
        MnemoPrivacyShield { appPreferencesManager.state.value.excludedNotificationPackages }
    }

    val vaultLockManager: VaultLockManager by lazy {
        VaultLockManager(
            initialLocked = appPreferencesManager.state.value.isBiometricLockEnabled,
            initialTimeoutMs = appPreferencesManager.state.value.vaultAutoLockTimeoutMs
        )
    }

    // 1. Database & Dual Memory Vault Layer
    val database: MnemoDatabase by lazy {
        MnemoDatabase.getInstance(context, databaseKeyProvider)
    }

    val privateVaultDatabase: PrivateVaultDatabase by lazy {
        PrivateVaultDatabase.getInstance(context, privateVaultKeyProvider)
    }

    val memoryRepository: MemoryRepository by lazy {
        RoomMemoryRepository(database.memoryDao())
    }

    val archiveMetadataRepository: RoomArchiveMetadataRepository by lazy {
        RoomArchiveMetadataRepository(database.archiveMetadataDao())
    }

    val privateVaultRepository: PrivateVaultRepository by lazy {
        RoomPrivateVaultRepository(privateVaultDatabase.privateVaultDao())
    }

    val relationshipMappingRepository: RelationshipMappingRepository by lazy {
        RoomRelationshipMappingRepository(database.relationshipMappingDao())
    }

    val cloudSyncScheduler: CloudSyncScheduler by lazy {
        CloudSyncScheduler(context)
    }

    val observabilityManager: ObservabilityManager by lazy {
        ObservabilityManager(
            context = context,
            telemetryDao = database.telemetryEventDao(),
            preferencesManager = appPreferencesManager,
            workerUrlProvider = { cloudArchiveBridge.getWorkerBaseUrl() },
            transport = FlavorTelemetryTransportFactory.create(),
            cloudSummaryProvider = {
                val acct = cloudArchiveBridge.accountStatus.value
                val prefs = appPreferencesManager.state.value
                val usage = cloudArchiveBridge.getStorageUsage()
                val totalMem = runCatching { database.memoryDao().count() }.getOrDefault(0)
                val cloudEligible = runCatching { database.memoryDao().countCloudApproved() }.getOrDefault(0)
                val waitingRetention = runCatching { database.memoryDao().countWaitingRetention() }.getOrDefault(0)
                val vaultCnt = runCatching { privateVaultDatabase.privateVaultDao().count() }.getOrDefault(0)
                val localOnly = (totalMem - cloudEligible).coerceAtLeast(0) + vaultCnt
                val syncStatusLabel = when {
                    usage.pendingCount > 0 && prefs.lastCloudSyncMessage.contains("failed", ignoreCase = true) ->
                        "Synchronization failed"
                    usage.lastSyncAtMs != null && usage.pendingCount == 0 ->
                        "Synchronization completed"
                    usage.pendingCount > 0 ->
                        "${usage.pendingCount} pending upload(s)"
                    else -> "Ready"
                }
                com.mnemo.app.feature.observability.ObservabilityCloudSummary(
                    isHybridBuild = BuildConfig.IS_HYBRID_FLAVOR,
                    isSignedIn = acct.isSignedIn,
                    accountEmail = acct.email,
                    isArchivingEnabled = prefs.isCloudArchivingEnabled,
                    syncStatusLabel = syncStatusLabel,
                    lastSyncAtMs = usage.lastSyncAtMs,
                    lastSyncMessage = prefs.lastCloudSyncMessage,
                    pendingMemoryUploads = usage.pendingCount,
                    archivedMemoriesCount = usage.archivedCount,
                    cloudUsedBytes = usage.usedBytes,
                    cloudQuotaBytes = usage.quotaBytes,
                    localOnlyCount = localOnly,
                    cloudEligibleCount = cloudEligible,
                    waitingRetentionCount = waitingRetention,
                    blockedUploadAttempts = cloudArchiveBridge.blockedUploadAttemptsCount(),
                    retentionDays = prefs.dataRetentionDays,
                    nextScheduledCheckMs = usage.nextSyncEstimateMs,
                    isCloudObservabilityEnabled = prefs.isCloudObservabilityEnabled,
                    encryptionActive = true
                )
            },
            onSyncNowProvider = {
                val res = cloudArchiveBridge.syncAndApplyRetention()
                res.message
            }
        ).also { mgr ->
            com.mnemo.core.model.telemetry.MnemoTelemetry.sink = mgr
        }
    }

    val cloudArchiveBridge: CloudArchiveBridge by lazy {
        FlavorCloudArchiveFactory.create(
            context = context,
            keyStoreProvider = keyStoreProvider,
            privacyShield = privacyShield,
            database = database,
            memoryRepository = memoryRepository as RoomMemoryRepository,
            archiveMetadataRepository = archiveMetadataRepository,
            embeddingRepository = embeddingRepository,
            preferencesManager = appPreferencesManager,
            auditLogger = auditLogger
        )
    }

    // Cloudflare Workers + D1 archive repository in Hybrid flavor; Offline flavor stays strictly disabled
    val futureCloudArchiveRepository: FutureCloudArchiveRepository by lazy {
        cloudArchiveBridge.archiveRepository
    }

    val reminderRepository: ReminderRepository by lazy {
        RoomReminderRepository(database.reminderDao())
    }

    val embeddingRepository: EmbeddingRepository by lazy {
        RoomEmbeddingRepository(database.memoryEmbeddingDao())
    }

    val biometricAuthManager: BiometricAuthManager by lazy {
        MnemoBiometricManager(context)
    }

    val auditLogger: AuditLogger by lazy {
        PersistentAuditLogger(database.auditLogDao())
    }

    val secureEraser: SecureEraser by lazy {
        SecureEraserImpl(
            context = context,
            memoryRepository = memoryRepository,
            keyStoreProvider = keyStoreProvider,
            startWipeCoordinator = {
                MnemoDatabase.startWipe() && PrivateVaultDatabase.startWipe()
            },
            onBeforeWipe = {
                MnemoDatabase.closeInstance()
                PrivateVaultDatabase.closeInstance()
            },
            finishWipeCoordinator = {
                PrivateVaultDatabase.finishWipe()
                MnemoDatabase.finishWipe()
            },
            onWipeAdditionalStores = {
                privateVaultRepository.deleteAll()
                database.relationshipMappingDao().deleteAllRelationships()
                database.relationshipMappingDao().deleteAllPersonAlbums()
                reminderRepository.deleteAll()
                embeddingRepository.deleteAll()
                database.archiveMetadataDao().deleteAll()
                database.telemetryEventDao().deleteAll()
                database.connectorSettingDao().deleteAll()
                database.auditLogDao().deleteAll()
                emailConnector.disconnect()
                cloudArchiveBridge.disconnectAccount()
                cloudSyncScheduler.cancelAll()
                voiceConsentManager.clearCloudActivityLog()
                voiceConsentManager.clearCredentials()
            }
        )
    }

    val permissionHelper: PermissionStateHelper by lazy {
        PermissionStateHelper(context)
    }

    // 3. System Connectors
    val contactsConnector: ContactsConnector by lazy {
        AndroidContactsConnector(context, relationshipMappingRepository)
    }

    val callLogConnector: CallLogConnector by lazy {
        AndroidCallLogConnector(context)
    }

    val calendarConnector: CalendarConnector by lazy {
        AndroidCalendarConnector(context)
    }

    val mediaConnector: MediaConnector by lazy {
        AndroidMediaConnector(context, relationshipMappingRepository)
    }

    val emailConnector: EmailConnector by lazy {
        FlavorEmailConnectorFactory.create(context, keyStoreProvider)
    }

    val notificationsConnector: NotificationsConnector by lazy {
        AndroidNotificationConnector(
            context = context,
            onPersistMemory = { item ->
                memoryIngestionPipeline.ingestItems(
                    items = listOf(item),
                    sourceType = DataSourceType.MESSAGE,
                    action = "NOTIFICATION_INGEST"
                )
            },
            onLoadPersisted = { limit ->
                val general = memoryRepository.getBySource(DataSourceType.MESSAGE, limit)
                    .filter { it.metadata["origin"] == "notification" }
                val privateMsgs = if (!vaultLockManager.evaluateAutoLock()) {
                    privateVaultRepository.getAll(limit)
                        .filter { it.sourceType == DataSourceType.MESSAGE }
                        .map { rec ->
                            com.mnemo.core.model.MemoryItem(
                                id = rec.id,
                                sourceType = rec.sourceType,
                                title = rec.title,
                                content = rec.content,
                                personName = rec.personName,
                                timestamp = rec.createdAt,
                                sourceUri = rec.sourceUri,
                                metadata = rec.metadata
                            )
                        }
                } else emptyList()
                (general + privateMsgs).distinctBy { it.id }.sortedByDescending { it.timestamp }.take(limit)
            },
            onSearchPersisted = { query ->
                val general = memoryRepository.search(query, 50)
                    .filter { it.sourceType == DataSourceType.MESSAGE && it.metadata["origin"] == "notification" }
                val privateMsgs = if (!vaultLockManager.evaluateAutoLock()) {
                    privateVaultRepository.search(query, 30)
                        .filter { it.sourceType == DataSourceType.MESSAGE }
                        .map { rec ->
                            com.mnemo.core.model.MemoryItem(
                                id = rec.id,
                                sourceType = rec.sourceType,
                                title = rec.title,
                                content = rec.content,
                                personName = rec.personName,
                                timestamp = rec.createdAt,
                                sourceUri = rec.sourceUri,
                                metadata = rec.metadata
                            )
                        }
                } else emptyList()
                (general + privateMsgs).distinctBy { it.id }.sortedByDescending { it.timestamp }
            },
            onDeletePersisted = { memoryRepository.deleteByMetadata("origin", "notification") },
            onDeletePersistedById = { id ->
                val g = memoryRepository.deleteById(id)
                val p = privateVaultRepository.deleteById(id)
                g || p
            }
        )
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

    val connectorRegistry: ConnectorRegistry by lazy {
        ConnectorRegistry().also { registry ->
            DefaultConnectorRegistrar.registerAll(
                registry = registry,
                contactsConnector = contactsConnector,
                calendarConnector = calendarConnector,
                callLogConnector = callLogConnector,
                notificationsConnector = notificationsConnector,
                filesConnector = filesConnector,
                installedAppsConnector = installedAppsConnector,
                mediaConnector = mediaConnector,
                emailConnector = emailConnector
            )
        }
    }

    val connectorManager: ConnectorManager by lazy {
        ConnectorManager(
            registry = connectorRegistry,
            loadStoredConfig = { id ->
                database.connectorSettingDao().getById(id)?.let { entity ->
                    StoredConnectorConfig(
                        connectorId = entity.connectorId,
                        enabled = entity.enabled,
                        lastSyncAt = entity.lastSyncAt,
                        lastError = entity.lastError
                    )
                }
            },
            saveStoredConfig = { cfg ->
                val existing = database.connectorSettingDao().getById(cfg.connectorId)
                database.connectorSettingDao().upsert(
                    (existing ?: ConnectorSettingEntity(connectorId = cfg.connectorId)).copy(
                        enabled = cfg.enabled,
                        lastSyncAt = cfg.lastSyncAt,
                        lastError = cfg.lastError
                    )
                )
            },
            countIndexedForSource = { sourceType ->
                memoryRepository.getBySource(sourceType, limit = 5000).size
            },
            onSyncRequested = {
                memoryIngestionPipeline.runPeriodicSync()
            }
        )
    }

    val sharedImportCoordinator: SharedImportCoordinator by lazy {
        SharedImportCoordinator()
    }

    val reminderScheduler: ReminderScheduler by lazy {
        ReminderScheduler(context, reminderRepository)
    }

    val localEmbeddingEngine: LocalEmbeddingEngine by lazy {
        LocalEmbeddingEngine()
    }

    val embeddingIndexManager: EmbeddingIndexManager by lazy {
        EmbeddingIndexManager(memoryRepository, embeddingRepository, localEmbeddingEngine)
    }

    val relativeDateParser: RelativeDateParser by lazy {
        RelativeDateParser()
    }

    val conversationContextManager: ConversationContextManager by lazy {
        ConversationContextManager()
    }

    val commitmentExtractor: CommitmentExtractor by lazy {
        CommitmentExtractor(relativeDateParser)
    }

    val dailyBriefGenerator: DailyBriefGenerator by lazy {
        DailyBriefGenerator(
            memoryRepository = memoryRepository,
            reminderRepository = reminderRepository,
            calendarConnector = calendarConnector,
            notificationsConnector = notificationsConnector,
            commitmentExtractor = commitmentExtractor
        )
    }

    val memoryIngestionPipeline: MemoryIngestionPipeline by lazy {
        MemoryIngestionPipeline(
            context = context,
            memoryRepository = memoryRepository,
            privateVaultRepository = privateVaultRepository,
            privacyShield = privacyShield,
            embeddingRepository = embeddingRepository,
            connectorSettingDao = database.connectorSettingDao(),
            contactsConnector = contactsConnector,
            calendarConnector = calendarConnector,
            callLogConnector = callLogConnector,
            filesConnector = filesConnector,
            emailConnector = emailConnector,
            auditLogger = auditLogger,
            onItemsIndexed = { items ->
                embeddingIndexManager.indexBatch(items)
                commitmentExtractor.scanAndPropose(items, reminderRepository)
            }
        )
    }

    val whatsAppArchiveManager: WhatsAppArchiveManager by lazy {
        WhatsAppArchiveManager(
            context = context,
            memoryRepository = memoryRepository,
            embeddingRepository = embeddingRepository,
            auditLogger = auditLogger,
            onItemsIngested = { items ->
                embeddingIndexManager.indexBatch(items)
                commitmentExtractor.scanAndPropose(items, reminderRepository)
            }
        )
    }

    // 4. Intelligence & Tools Layer (Mnemo)
    val commandParser: RuleBasedCommandParser by lazy {
        RuleBasedCommandParser()
    }

    val toolRegistry: ToolRegistry by lazy {
        ToolRegistry().apply {
            register(FindContactTool(contactsConnector))
            register(CallContactTool(contactsConnector))
            register(ViewCallHistoryTool(callLogConnector))
            register(UpcomingEventsTool(calendarConnector, relativeDateParser))
            register(CreateCalendarEventTool(calendarConnector))
            register(OpenAppTool(installedAppsConnector))
            register(
                SearchMessagesTool(
                    notificationsConnector = notificationsConnector,
                    dateParser = relativeDateParser,
                    memoryRepository = memoryRepository,
                    privateMessagesProvider = { limit ->
                        if (!vaultLockManager.evaluateAutoLock()) {
                            privateVaultRepository.getAll(limit)
                                .filter { it.sourceType == DataSourceType.MESSAGE }
                                .map { rec ->
                                    com.mnemo.core.model.MemoryItem(
                                        id = rec.id,
                                        sourceType = rec.sourceType,
                                        title = rec.title,
                                        content = rec.content,
                                        personName = rec.personName,
                                        timestamp = rec.createdAt,
                                        sourceUri = rec.sourceUri,
                                        metadata = rec.metadata
                                    )
                                }
                        } else emptyList()
                    }
                )
            )
            register(SearchEmailsTool(emailConnector, relativeDateParser))
            register(FindPhotosTool(mediaConnector, relativeDateParser))
            register(FindFilesTool(filesConnector, memoryRepository))
        }
    }

    val toolRouter: ToolRouter by lazy {
        DefaultToolRouter(toolRegistry)
    }

    val retrievalOrchestrator: RetrievalOrchestrator by lazy {
        RetrievalOrchestrator(
            memoryRepository = memoryRepository,
            parser = commandParser,
            router = toolRouter,
            embeddingIndexManager = embeddingIndexManager,
            dateParser = relativeDateParser,
            multiSourceSearchProvider = { query, keywords ->
                searchAllSourcesForSimilar(query, keywords)
            },
            archiveSearchProvider = { query, keywords ->
                val out = cloudArchiveBridge.searchAndRetrieveArchived(query, keywords)
                out.decryptedItems to out.offlineArchivedNotices
            },
            archiveByDateRangeProvider = { startMs, endMs ->
                val out = cloudArchiveBridge.searchAndRetrieveArchivedByDateRange(startMs, endMs)
                out.decryptedItems to out.offlineArchivedNotices
            }
        )
    }

    private suspend fun searchAllSourcesForSimilar(
        query: String,
        keywords: List<String>
    ): List<MemoryItem> {
        val collected = LinkedHashMap<String, MemoryItem>()
        val terms = (listOf(query) + keywords).filter { it.isNotBlank() }.distinct().take(4)

        fun addItems(items: List<MemoryItem>) {
            items.forEach { collected.putIfAbsent(it.id, it) }
        }

        // 1. Contacts (fuzzy + nicknames + relationship aliases)
        if (runCatching { contactsConnector.hasPermission() }.getOrDefault(false)) {
            for (term in terms.take(2)) {
                addItems(runCatching { contactsConnector.searchContacts(term) }.getOrDefault(emptyList()).take(6))
            }
        }

        // 2. Unlocked Encrypted Private Vault (messages, notes, confidential records)
        if (!vaultLockManager.evaluateAutoLock()) {
            val vaultMatches = runCatching {
                privateVaultRepository.search(query, 20) +
                    keywords.take(3).flatMap { tok -> privateVaultRepository.search(tok, 10) }
            }.getOrDefault(emptyList())
            addItems(
                vaultMatches.distinctBy { it.id }.take(8).map { rec ->
                    MemoryItem(
                        id = rec.id,
                        sourceType = rec.sourceType,
                        title = rec.title,
                        content = rec.content,
                        personName = rec.personName,
                        timestamp = rec.createdAt,
                        sourceUri = rec.sourceUri,
                        metadata = rec.metadata
                    )
                }
            )
        }

        // 3. Call History
        if (runCatching { callLogConnector.hasPermission() }.getOrDefault(false)) {
            addItems(runCatching { callLogConnector.getCallsForContact(query, 6) }.getOrDefault(emptyList()))
        }

        // 4. Captured Notifications & WhatsApp Messages
        if (runCatching { notificationsConnector.hasPermission() }.getOrDefault(false)) {
            addItems(runCatching { notificationsConnector.searchMessages(query) }.getOrDefault(emptyList()).take(6))
        }

        // 5. Files & PDFs
        addItems(runCatching { filesConnector.searchFiles(query, null) }.getOrDefault(emptyList()).take(6))

        // 6. Calendar Events (-60 days to +365 days)
        if (runCatching { calendarConnector.hasPermission() }.getOrDefault(false)) {
            val now = System.currentTimeMillis()
            val events = runCatching {
                calendarConnector.getEvents(now - 60L * 24 * 3600_000L, now + 365L * 24 * 3600_000L)
            }.getOrDefault(emptyList())
            addItems(
                events.filter { ev ->
                    terms.any { t -> ev.title.contains(t, ignoreCase = true) || ev.content.contains(t, ignoreCase = true) }
                }.take(5)
            )
        }

        // 7. Photo Albums / Gallery
        if (runCatching { mediaConnector.hasPermission() }.getOrDefault(false)) {
            addItems(runCatching { mediaConnector.searchMedia(query, null, null, 5) }.getOrDefault(emptyList()))
        }

        // 8. Authorized Gmail Emails (hybrid only; no-op in offline build)
        if (emailConnector.isAvailableInBuild() && runCatching { emailConnector.isAuthorized() }.getOrDefault(false)) {
            val mails = runCatching {
                emailConnector.searchEmails(
                    com.mnemo.core.model.connector.EmailSearchQuery(text = query, maxResults = 6)
                )
            }.getOrDefault(emptyList())
            addItems(mails.map { it.toMemoryItem() })
        }

        // 9. Installed Applications
        addItems(runCatching { installedAppsConnector.findMatchingApps(query, limit = 4) }.getOrDefault(emptyList()))

        return collected.values.toList()
    }

    val assistantEngine: AssistantEngine by lazy {
        AssistantEngine(
            parser = commandParser,
            router = toolRouter,
            retrievalOrchestrator = retrievalOrchestrator,
            contextManager = conversationContextManager,
            userNicknameProvider = { appPreferencesManager.state.value.userNickname },
            onDailyBriefRequested = { dailyBriefGenerator.generateAssistantResult() },
            onCommitmentsRequested = { personFilter ->
                val recent = memoryRepository.getAll(limit = 100)
                commitmentExtractor.scanAndPropose(recent, reminderRepository)
                val commitments = reminderRepository.getAll()
                    .filter { it.status == ReminderStatus.PROPOSED || it.status == ReminderStatus.PENDING }
                    .filter { rem ->
                        personFilter.isNullOrBlank() ||
                            rem.personName?.contains(personFilter, ignoreCase = true) == true ||
                            rem.title.contains(personFilter, ignoreCase = true) ||
                            rem.notes.contains(personFilter, ignoreCase = true)
                    }
                if (commitments.isEmpty()) {
                    AssistantResult.success("No matching commitments or reminders found.")
                } else {
                    val text = commitments.take(6).joinToString("\n") { rem ->
                        val statusTag = if (rem.status == ReminderStatus.PROPOSED) "Suggested" else "Active"
                        "• [$statusTag] ${rem.title}"
                    }
                    AssistantResult.success(
                        message = "Commitments & Reminders (${commitments.size}):\n\n$text",
                        sources = commitments.take(6).map {
                            SourceReference(
                                sourceType = DataSourceType.FILE,
                                title = it.title,
                                sourceUri = it.sourceUri.ifBlank { "reminder://${it.id}" },
                                snippet = it.notes
                            )
                        }
                    )
                }
            }
        )
    }

    // 5. Voice Subsystem (Offline Vosk/TTS + Optional Hybrid ElevenLabs TTS & ConvAI)
    val voiceConsentManager: VoiceConsentManager by lazy {
        VoiceConsentManager(context)
    }

    val appPreferencesManager: AppPreferencesManager by lazy {
        AppPreferencesManager(context)
    }

    val voicePrivacyGateway: VoicePrivacyGateway by lazy {
        VoicePrivacyGateway(privacyShield)
    }

    val audioLevelMeter: com.mnemo.app.feature.voice.core.AudioLevelMeter by lazy {
        com.mnemo.app.feature.voice.core.AudioLevelMeter()
    }

    val voskModelLoader: VoskModelLoader by lazy {
        VoskModelLoader(context)
    }

    val voskSpeechRecognizer: VoskSpeechRecognizer by lazy {
        VoskSpeechRecognizer(context, voskModelLoader, audioLevelMeter)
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
            audioLevelMeter = audioLevelMeter,
            voiceManagerProvider = { voiceManager }
        )
    }

    val networkAvailabilityMonitor: NetworkAvailabilityMonitor by lazy {
        flavorVoiceDependencies.networkMonitor
    }

    val conversationalAgentBridge: ConversationalAgentBridge by lazy {
        flavorVoiceDependencies.conversationalAgentBridge
    }

    val hybridSttRouter: HybridSttRouter by lazy {
        HybridSttRouter(
            offlineRecognizer = voskSpeechRecognizer,
            cloudRecognizer = flavorVoiceDependencies.cloudRecognizer,
            consentManager = voiceConsentManager,
            networkMonitor = networkAvailabilityMonitor,
            privacyGateway = voicePrivacyGateway,
            isHybridFlavor = BuildConfig.IS_HYBRID_FLAVOR,
            platformRecognizer = flavorVoiceDependencies.platformRecognizer
        )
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
            recognizer = hybridSttRouter,
            speaker = hybridSpeechRouter,
            assistantEngine = assistantEngine,
            audioLevelMeter = audioLevelMeter
        )
    }

    val contextualVocabularyBuilder: ContextualVocabularyBuilder by lazy {
        ContextualVocabularyBuilder(
            contactsConnector = contactsConnector,
            appsConnector = installedAppsConnector,
            relationshipRepository = relationshipMappingRepository,
            memoryRepository = memoryRepository,
            extraContactNamesProvider = {
                listOfNotNull(appPreferencesManager.state.value.userNickname.takeIf { it.isNotBlank() })
            }
        )
    }

    private val containerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _isOnlineAssistantEnabled = MutableStateFlow(false)
    val isOnlineAssistantEnabled: StateFlow<Boolean> = _isOnlineAssistantEnabled.asStateFlow()

    val isNetworkConnected: StateFlow<Boolean> by lazy {
        networkAvailabilityMonitor.observeNetworkAvailable()
    }

    /**
     * Automatically syncs Mnemo's merged Online/Offline switch with live internet connectivity
     * (unless manually switched offline by the user), providing instant fallback when offline.
     */
    fun startConnectivityModeSync() {
        containerScope.launch {
            combine(
                networkAvailabilityMonitor.observeNetworkAvailable(),
                appPreferencesManager.state
            ) { hasInternet, prefs ->
                BuildConfig.IS_HYBRID_FLAVOR && hasInternet && !prefs.isManualOfflineOverride
            }.collect { shouldBeOnline ->
                val changed = _isOnlineAssistantEnabled.value != shouldBeOnline
                _isOnlineAssistantEnabled.value = shouldBeOnline
                if (shouldBeOnline) {
                    if (changed || voiceConsentManager.state.value.voiceMode == com.mnemo.app.feature.voice.provider.VoiceMode.PRIVATE_OFFLINE) {
                        voiceConsentManager.enableElevenLabsFirst(
                            com.mnemo.app.feature.voice.provider.VoiceMode.ENHANCED_ELEVENLABS
                        )
                        voiceConsentManager.setConvAiConsent(true)
                    }
                } else {
                    if (voiceConsentManager.state.value.voiceMode != com.mnemo.app.feature.voice.provider.VoiceMode.PRIVATE_OFFLINE) {
                        voiceConsentManager.switchToOfflineVoice()
                    }
                    val connState = conversationalAgentBridge.sessionState.value.connectionState
                    if (connState != com.mnemo.app.feature.voice.provider.ConversationalConnectionState.DISCONNECTED) {
                        conversationalAgentBridge.endSession()
                    }
                }
            }
        }
    }

    fun setOnlineAssistantMode(online: Boolean): Boolean {
        if (!BuildConfig.IS_HYBRID_FLAVOR) {
            appPreferencesManager.setManualOfflineOverride(true)
            _isOnlineAssistantEnabled.value = false
            voiceConsentManager.switchToOfflineVoice()
            return false
        }
        val hasInternet = networkAvailabilityMonitor.isNetworkAvailable()
        if (online && !hasInternet) {
            appPreferencesManager.setManualOfflineOverride(false)
            _isOnlineAssistantEnabled.value = false
            voiceConsentManager.switchToOfflineVoice()
            return false
        }
        appPreferencesManager.setManualOfflineOverride(!online)
        _isOnlineAssistantEnabled.value = online
        if (online) {
            voiceConsentManager.enableElevenLabsFirst(
                com.mnemo.app.feature.voice.provider.VoiceMode.ENHANCED_ELEVENLABS
            )
            voiceConsentManager.setConvAiConsent(true)
        } else {
            voiceConsentManager.switchToOfflineVoice()
            containerScope.launch {
                val connState = conversationalAgentBridge.sessionState.value.connectionState
                if (connState != com.mnemo.app.feature.voice.provider.ConversationalConnectionState.DISCONNECTED) {
                    conversationalAgentBridge.endSession()
                }
            }
        }
        return online
    }

    val contextualSpeechCorrector: ContextualSpeechCorrector by lazy {
        ContextualSpeechCorrector(commandParser = commandParser)
    }

    fun activeSpeechAccountId(): String =
        cloudArchiveBridge.activeAccountId()

    // 6. Floating Assistant Overlay (Mnemo)
    val overlayPermissionManager: OverlayPermissionManager by lazy {
        OverlayPermissionManager(context)
    }

    val bubbleOverlayController: BubbleOverlayController by lazy {
        DefaultBubbleOverlayController(context, overlayPermissionManager)
    }
}
