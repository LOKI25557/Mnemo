# Mnemo — Final Project Implementation Report

## 1. Executive Summary
Mnemo ("Loki") is a privacy-first, offline-capable personal memory assistant engineered across 6 Gradle modules (`:app`, `:core:model`, `:core:database`, `:core:security`, `:connectors`, `:intelligence`) plus a standalone authenticated Python FastAPI token/TTS proxy (`backend/elevenlabs_proxy`). Two separate APK variants are built cleanly:
- **Offline (`offline`)**: Zero `INTERNET` permission in merged manifest; strictly local Vosk STT, SQLCipher + FTS4 + local semantic vectors, and Android Offline TTS.
- **Hybrid (`hybrid`)**: Preserves complete offline functionality while adding explicit-consent ElevenLabs TTS and real-time ElevenLabs Conversational AI (`io.elevenlabs:elevenlabs-android:0.13.1`, agent `agent_2701m8r6p4gae8xa1ksabq0nnktd`, client tool `ask_mnemo`).

## 2. Key Architectural Additions
- **Database & Security (`:core:database`, `:core:security`)**: Upgraded `MnemoDatabase` to version 2 (`MIGRATION_1_2`) adding `reminders`, `memory_embeddings`, and `connector_settings`; wired `RoomMemoryRepository` to SQLite FTS4 (`searchFts` with sanitized prefix queries) and `MetadataJsonSerializer`; implemented `PersistentAuditLogger` and real AndroidX `BiometricPrompt` lock verification.
- **Connectors & Ingestion (`:connectors`, `:intelligence`, `:app`)**: Upgraded `AndroidCalendarConnector` (`CalendarContract.Instances`), `AndroidNotificationConnector` (DB persistence hooks, allow/denylist, OTP/banking filter, SHA-256 deduplication), `AndroidFilesConnector` (SAF document/folder indexing + PDFBox text extraction), `AndroidInstalledAppsConnector` (fuzzy matching), `WhatsAppChatParser` + `WhatsAppArchiveManager` + Share-to-Mnemo intake, and real WorkManager workers (`IndexSyncWorker`, `ReminderCheckWorker`, `MnemoBootReceiver`).
- **Intelligence & Reminders (`:intelligence`)**: Added `ConversationContextManager`, `RelativeDateParser`, `LocalEmbeddingEngine` + `EmbeddingIndexManager` hybrid retrieval, `CommitmentExtractor` (`PROPOSED` approval workflow), `DailyBriefGenerator`, `ReminderScheduler`, `LocalLlmCapabilityEvaluator`, and universal `ConnectorRegistry`/`ConnectorManager`.
- **UI/UX Redesign (`:app`)**: Built an Obsidian-Charcoal & Radiant-Violet/Lavender Material 3 5-tab interface (`Home` bento dashboard, `Assistant` grounded chat & voice, `Memories` vault + SAF/WhatsApp import, `Activity` daily brief & reminders, `Settings` -> `DataSources`, `VoiceSettings`, `PrivacyCenter`) plus `OnboardingScreen` with just-in-time permissions.

## 3. Remaining Prerequisites for External Cloud Services
- Enabling cloud ElevenLabs TTS or private Conversational AI agents requires user runtime consent in `Settings -> Voice & ElevenLabs` and running `backend/elevenlabs_proxy` (or supplying a runtime token/key inside encrypted device storage).
- Optional Google OAuth integrations remain explicitly labeled `Not Configured` until OAuth 2.0 client IDs are provisioned.
