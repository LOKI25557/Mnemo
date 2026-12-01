# Mnemo Feature Status Matrix

| Feature Area | Classification | Verification Evidence |
|---|---|---|
| SQLCipher 256-bit Encryption + Keystore Envelope | **Verified** | `SqlCipherEncryptionTest` (9/9 passed on `RMX3998`) + `DatabasePlaintextMigratorTest` |
| Room v2 Schema (Memories, FTS4, Reminders, Embeddings, Connector Settings) | **Verified** | `:core:database` KAPT schema compilation + `MetadataJsonSerializerAndFtsTest` |
| Offline Vosk STT + Android Offline TTS + `VoiceManager` | **Verified** | 33 tests in `VoiceManagerTest` + live speech capture/playback on `RMX3998` |
| ElevenLabs TTS + ConvAI (`ask_mnemo`) + FastAPI Proxy + `VoicePrivacyGateway` | **Code & Unit Verified / Cloud Audio Pending** | 12 unit tests (`VoicePrivacyAndRoutingTest`), 3 tool tests (`MnemoClientToolTest`), 6 FastAPI Python tests; cloud voice playback requires runtime consent/API credentials |
| Flavor Separation (`offline` vs `hybrid`) | **Verified** | Merged manifest inspection confirms zero `INTERNET` permission in `offlineDebug` |
| Android Connectors (Contacts, Calendar Instances, Call Log, Apps, Notifications, SAF PDF/TXT) | **Verified** | Live contact & notification recall on `RMX3998`, `:connectors` unit tests |
| WhatsApp Chat Importer + Share-to-Mnemo + WorkManager Sync & Reminder Workers | **Verified** | `WhatsAppChatParserTest`, `MemoryIngestionPipelineTest` |
| Multi-turn Context, Relative Dates, Local Semantic Vector Search & Commitments/Daily Brief | **Verified** | `AdvancedIntelligenceAndRemindersTest`, `RuleBasedCommandParserTest`, `RetrievalOrchestratorTest` |
| Optional Local GGUF/MediaPipe SLM | **Hardware Evaluative Hook Only** | `LocalLlmCapabilityEvaluator` checks device RAM/storage; multi-GB SLM intentionally unbundled (`RMX3998` free RAM ~139 MB) |
| Optional Google Cloud OAuth Connectors (Gmail / Drive) | **Unconfigured Scaffold** | Shown honestly as `Not Configured` in `DataSourcesScreen` pending user OAuth client credentials |
| Obsidian-Violet Material 3 5-Tab UI, Biometric Lock & Onboarding | **Verified** | `MnemoUiFlowTest` on `RMX3998` + live ADB screenshots of Home, Assistant, Memories, Activity, Settings |
