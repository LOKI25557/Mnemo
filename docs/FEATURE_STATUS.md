# Mnemo Feature Status Matrix

| Feature Area | Classification | Verification Evidence |
|---|---|---|
| Unified **Mnemo** Branding & Identity | **Verified** | Zero `Loki` source/UI matches via repository scan (`git grep`) + commit `3dbccce` |
| Dual SQLCipher Databases (`mnemo_local.db` v3 + `mnemo_private_vault.db`) | **Verified** | `DualMemoryArchitectureTest` + `:core:database:testDebugUnitTest` passed |
| `MnemoPrivacyShield` (Secret Discard, Luhn, Taint, Prompt Injection Filter) | **Verified** | `MnemoPrivacyShieldTest` + `:core:security:testDebugUnitTest` passed |
| `DisabledCloudArchiveRepository` ("Not configured — coming in a future update.") | **Verified** | `DualMemoryArchitectureTest` confirms `uploadBatch` never marks `SYNCED` |
| Vault Lock Auto-Timeout, `FLAG_SECURE`, & Android Backup Exclusion | **Verified** | `VaultLockManager`, `MainActivity`, `data_extraction_rules.xml`, `:app` unit tests |
| Relationship Synonyms, Safe `ACTION_DIAL` Calling & Multi-Number Prompt | **Verified** | `ConnectorsPhase3Test`, `Phase3IntelligenceToolsTest` |
| Calendar-Month Dates, Notification Spam Filtering, Gallery Albums, App Launch, Event Creation | **Verified** | `:connectors:testDebugUnitTest` + `:intelligence:testDebugUnitTest` passed |
| Read-Only Gmail PKCE OAuth (`gmail.readonly`) & Offline Flavor Isolation | **Verified (Code & Unit) / Runtime OAuth Pending Client ID** | Compiles cleanly in both flavors (`OfflineUnavailableEmailConnector` vs `AndroidGmailConnector`); live OAuth sign-in awaits user Client ID |
| Offline Vosk STT, Android TTS, Reactive Waveform, Tap-Bubble Auto-Listen | **Verified** | `VoiceManager`, `MnemoReactiveWaveform`, `MnemoFloatingService`, `:app` unit tests |
| ElevenLabs Strict Privacy Gateway, Local Handoff Client Tool & Scribe STT + Proxy | **Verified (Unit) / Cloud Audio Pending Credentials** | `VoicePrivacyAndRoutingTest`, `MnemoClientToolTest`, `7/7` Python FastAPI unit tests passed |
| Crisp **Mnemo Light Theme** 5-Tab UI, Dual Vault Tabs, Result Cards & Storage Dashboard | **Verified (Compiled & Unit Tested) / Device Visual Re-Verify Pending USB** | `c299f2b` compiled cleanly for `offlineDebug` & `hybridDebug` |
| 1,000 & 10,000 Synthetic Scale Benchmarks | **Verified** | `ScaleBenchmarkTest` passed (`1k` ingest `109.27 ms` / semantic `21.71 ms`; `10k` ingest `266.57 ms` / semantic `13.24 ms`) |
| APK Packaging & Zero-`INTERNET` Offline Manifest Audit | **Verified** | `app-offline-debug.apk` (`125.63 MB`, zero `INTERNET` in merged manifest); `app-hybrid-debug.apk` (`174.00 MB`) |
| Physical Device Execution (`RMX3998`) | **Prior Baseline Verified / Current Release Pending USB** | Prior baseline passed `9/9` `SqlCipherEncryptionTest` + `1/1` `MnemoUiFlowTest`; re-install & instrumentation pending USB attachment |
