# Mnemo — Private On-Device AI Assistant for Android

[![Android CI](https://github.com/LOKI25557/Mnemo/actions/workflows/android-build.yml/badge.svg)](https://github.com/LOKI25557/Mnemo/actions/workflows/android-build.yml)
[![Platform](https://img.shields.io/badge/Platform-Android%20(API%2026%2B)-green.svg)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.0-blue.svg)](https://kotlinlang.org)
[![Offline-First](https://img.shields.io/badge/Privacy-100%25%20Offline-brightgreen.svg)](docs/PRIVACY_SECURITY.md)

**Mnemo** is an offline-first, privacy-focused personal AI assistant for Android. It operates entirely on-device, enabling users to interact with their own authorized personal information through natural language and voice commands without transmitting personal data to the cloud.

---

## 1. Core Objectives & Privacy Principles

- **Offline-First Operation**: Runs 100% locally. Does not require or declare the Android `INTERNET` permission.
- **Zero Cloud APIs**: No Firebase, Supabase, Google Analytics, or external cloud LLM services.
- **Encrypted Local Storage**: Transparent 256-bit AES page encryption at rest via SQLCipher 4.6.1.
- **Hardware Root of Trust**: Cryptographic master keys are generated and protected by the hardware-backed Android Keystore.
- **Source-Linked Answers**: Every answer is verified with traceable on-device **Source References** pointing to the original local item.
- **User Sovereignty**: User-controlled retention and instantaneous multi-layer secure wipe with cryptographic erasure.

---

## 2. Technology Stack

| Area | Technology |
|---|---|
| **Language** | Kotlin 2.2.0 |
| **Platform** | Android (minSdk 26, compileSdk 35, targetSdk 35) |
| **UI** | Jetpack Compose + Material 3 |
| **Architecture** | Clean Architecture + MVVM + Modular Multi-Project |
| **Dependency Injection** | Inversion of Control via Clean Service Container (`AppContainer`) |
| **Asynchronous I/O** | Kotlin Coroutines & Flow/StateFlow |
| **Local Database** | SQLite via Room + Genuine SQLCipher 4.6.1 at-rest encryption |
| **Search Engine** | SQLite FTS4 Full-Text Search |
| **Hardware Security** | Android Keystore System (AES-256 GCM) |
| **Biometrics** | AndroidX BiometricPrompt |
| **Background Processing** | Android WorkManager |
| **Testing** | JUnit 4, Coroutines Test, Espresso, AndroidX Test Runner |
| **Build System** | Gradle 9.1.0 (Kotlin DSL) + Version Catalog (`libs.versions.toml`) |

---

## 3. Four-Member Team Ownership

| Developer | Role | Assigned Modules & Scope |
|---|---|---|
| **AI Lead** | AI & Intelligence Lead (Mnemo Intelligence) | `:intelligence` (Intent parser, relationship mapping, tool registry, semantic vector search, retrieval orchestrator, benchmarks) |
| **Pravee** | Android UI & Application Experience Lead | `:app` (Jetpack Compose UI, Navigation, MainActivity, floating bubble overlay, voice UI, answer cards) |
| **Dadu** | Android System Connectors Lead | `:connectors` (Contacts Provider, Calendar Provider, Notification listener, Files, Installed apps, permission adapters) |
| **Nikhi** | Database & Security Lead | `:core:database`, `:core:security` (Room database, SQLCipher integration, DAOs, crash-safe migration, Keystore, BiometricPrompt, audit logging, secure wipe) |

For detailed responsibilities, see [docs/MODULE_OWNERSHIP.md](docs/MODULE_OWNERSHIP.md).

---

## 4. Repository Structure

```text
Mnemo/
├── app/                        <- Application module (Pravee)
│   ├── src/main/java/com/mnemo/app/
│   │   ├── MainActivity.kt     <- Compose host activity
│   │   ├── MnemoApplication.kt <- App entry point
│   │   ├── di/                 <- AppContainer (DI)
│   │   ├── navigation/         <- NavHost and Routes
│   │   ├── ui/                 <- Home, Diagnostics, Theme
│   │   └── feature/            <- Feature package placeholders
│   ├── res/                    <- App resources, launcher icons
│   └── AndroidManifest.xml     <- Zero network permissions
│
├── core/
│   ├── model/                  <- Shared domain contracts (All Members)
│   │   ├── DataSourceType.kt
│   │   ├── MemoryItem.kt
│   │   ├── AssistantCommand.kt
│   │   ├── AssistantResult.kt
│   │   └── interfaces/         <- Connector, repository, and tool contracts
│   ├── database/               <- Storage layer (Nikhi)
│   │   ├── MnemoDatabase.kt    <- SQLCipher 4.6.1 Room database with wiping lock
│   │   ├── migration/          <- DatabasePlaintextMigrator with crash recovery journal
│   │   ├── security/           <- KeystoreDatabaseEncryptionKeyProvider (MNEMO_KEY_V1)
│   │   ├── entity/             <- Room entities (MemoryEntity, AuditLogEntity, FtsMemoryEntity)
│   │   └── dao/                <- Room DAOs
│   └── security/               <- Security & Crypto layer (Nikhi)
│       ├── AndroidKeyStoreProvider.kt <- AES-256 GCM hardware-backed master key
│       ├── MnemoBiometricManager.kt
│       ├── LocalAuditLogger.kt
│       └── SecureEraserImpl.kt <- Multi-layer cryptographic erasure
│
├── intelligence/               <- Mnemo Intelligence & Tool Router
│   ├── intent/                 <- RuleBasedCommandParser
│   ├── router/                 <- ToolRouter, ToolRegistry
│   ├── tools/                  <- FindContactTool, CallContactTool, CreateCalendarEventTool, SearchEmailsTool, FindPhotosTool, etc.
│   └── retrieval/              <- RetrievalOrchestrator & Semantic Vectors
│
├── connectors/                 <- Android System Connectors (Dadu)
│   ├── contacts/               <- AndroidContactsConnector
│   ├── calendar/               <- AndroidCalendarConnector
│   ├── notifications/          <- AndroidNotificationConnector
│   ├── files/                  <- AndroidFilesConnector
│   └── installedapps/          <- AndroidInstalledAppsConnector
│
├── docs/                       <- Complete Architectural Documentation
│   ├── ARCHITECTURE.md
│   ├── DATABASE_SCHEMA.md
│   ├── API_CONTRACTS.md
│   ├── MODULE_OWNERSHIP.md
│   ├── SETUP_GUIDE.md
│   ├── TESTING.md
│   └── PRIVACY_SECURITY.md
│
├── tools/                      <- Evaluation & Benchmarking Harness
├── gradle/
│   ├── libs.versions.toml      <- Centralized version catalog
│   └── wrapper/                <- Gradle 9.1.0 wrapper
├── .github/workflows/          <- GitHub Actions CI build & verification
├── .gitignore
├── build.gradle.kts
├── settings.gradle.kts
└── gradlew.bat
```

---

## 5. Getting Started

### 1. Clone the repository

```powershell
git clone https://github.com/LOKI25557/Mnemo.git
cd Mnemo
```

### 2. Configure SDK Path

Ensure `local.properties` contains your Android SDK location:
```properties
sdk.dir=C\:\\Users\\<YourUsername>\\AppData\\Local\\Android\\Sdk
```

### 3. Build & Run Tests

```powershell
# Run unit tests across all modules
.\gradlew.bat test

# Build debug APK
.\gradlew.bat assembleDebug

# Build instrumentation test APK
.\gradlew.bat :core:database:assembleDebugAndroidTest
```

---

## 6. Git Branching Strategy

```text
main           (Production Releases)
  ▲
develop        (Active Integration Branch)
  ▲
  ├── feature/intelligence-core  (AI Lead)
  ├── feature/pravee-ui          (Pravee)
  ├── feature/dadu-connectors    (Dadu)
  └── feature/nikhi-storage      (Nikhi)
```

1. Branch from `develop`.
2. Commit only within your assigned module or package.
3. Verify tests with `.\gradlew.bat test` locally.
4. Submit PR to `develop`. CI automatically validates that no `INTERNET` permission exists.

---

## 7. Current Implementation Status

- [x] Multi-module Gradle build (6 modules) + Dual Flavors (`offline` zero-INTERNET vs `hybrid`).
- [x] Shared data contracts layer in `:core:model` (`MemoryItem`, `TemporaryMemoryRecord`, `PrivateVaultRecord`, `PrivacyShieldPolicy`, `FutureCloudArchiveRepository`, `EmailConnector`, `MediaConnector`).
- [x] `MnemoPrivacyShield` enforcing rule, context-aware regex, Luhn card validation, high-risk source detection, taint propagation, prompt-injection neutralization, and critical secret discarding.
- [x] Dual SQLCipher 4.6.1 databases with distinct Android Keystore AES-256-GCM keys: `mnemo_local.db` and `mnemo_private_vault.db`.
- [x] Disabled future cloud archive scaffold.
- [x] Expanded connectors & intelligence: relationship synonyms + `RelationshipMappingRepository`, safe `Intent.ACTION_DIAL` prefilled calling, calendar month boundaries, notification filtering, hybrid-only Gmail PKCE OAuth (`gmail.readonly`), `MediaStore` Gallery/Album search, app launcher, and Calendar event creation.
- [x] Offline Vosk STT + Android TTS + reactive `MnemoReactiveWaveform` + Floating Bubble auto-listen + ElevenLabs TTS/ConvAI & opt-in Scribe STT (`/v1/stt`) with strict `VoicePrivacyGateway` & `MnemoClientTool` local-only isolation.
- [x] Crisp **Mnemo Light Theme** Compose UI (`#F6F8FC` / `#FFFFFF` / `#5271E8` / `#58C6E7` / `#A99AF5`), General vs Private Vault segmented tabs with Biometric unlock, Storage & Privacy Dashboard, Gmail OAuth setup card, and interactive Result Cards.
- [x] All Gradle module unit test suites + JVM benchmarks (`ScaleBenchmarkTest`) + FastAPI proxy unit tests verified passing.

---

## 8. Verified Hardware Status & Next Steps

- Installed rebuilt `offlineDebug` and `hybridDebug` APKs on physical device `RMX3998` (Android 16) via `adb install -r` (`Success`).
- Passed on-device `:core:database:connectedDebugAndroidTest` (`SqlCipherEncryptionTest` **9/9**) and `:app:connectedOfflineDebugAndroidTest` (`MnemoUiFlowTest` **1/1**).
- Provision optional user Google Cloud OAuth 2.0 Client ID and ElevenLabs runtime API credentials if testing live Gmail sync or live ElevenLabs cloud voice audio on device.

## 7. Current Implementation Status (Full Dual-Memory, Privacy Shield & Light Theme Release)

- [x] Multi-module Gradle build (6 modules) + Dual Flavors (`offline` zero-INTERNET vs `hybrid`).
- [x] Shared data contracts layer in `:core:model` (`MemoryItem`, `TemporaryMemoryRecord`, `PrivateVaultRecord`, `PrivacyShieldPolicy`, `FutureCloudArchiveRepository`, `EmailConnector`, `MediaConnector`).
- [x] `MnemoPrivacyShield` enforcing rule, context-aware regex, Luhn card validation, high-risk source detection, taint propagation, prompt-injection neutralization, and critical secret discarding (OTPs/PINs/CVVs/passwords/tokens).
- [x] Dual SQLCipher 4.6.1 databases with distinct Android Keystore AES-256-GCM keys: `mnemo_local.db` (Room v3 Temporary General Memory + FTS4 + content-hash deduplication) and `mnemo_private_vault.db` (permanently local Private Memory Vault + `VaultLockManager` auto-lock + `FLAG_SECURE` + backup exclusion).
- [x] **Cloudflare Zero-Plaintext Free-Tier Archive (`cloudflare/`)**: Client-side Keystore AES-256-GCM E2EE (`MemoryEncryptionManager`), strict pre-upload privacy + media/256KB guardrail (`CloudArchivePolicy`), Cloudflare Worker (`mnemo-cloud-api` live on `workers.dev`), D1 (`mnemo-metadata` `encrypted_archives` `BLOB` storage with `25 MB` free quota), WorkManager periodic sync (`24h` default / `1h-24h` + `Sync Now`), read-back verification + `7d` retention pruning, and `Cloud & Storage` dashboard UI (`Hybrid` flavor only; `Offline` stays 100% network-free).
- [x] **Real-Time Application Observability Dashboard**: Offline-first SQLCipher telemetry queue (`ObservabilityManager`), automatic monotonic instrumentation across app flows, 15s foreground heartbeat, local offline Observability screen (`Settings → Application Observability Dashboard`), and live dark-themed Cloudflare `/dashboard`.
- [x] Expanded connectors & intelligence: relationship synonyms + `RelationshipMappingRepository` (`Dad/Appa`, `Mom/Amma`, distinct `Dadu`), Indian-English phonetic speech correction, safe `Intent.ACTION_DIAL`, Gmail PKCE OAuth (`gmail.readonly`), `MediaStore` Gallery/Album search, app launcher, multi-source similar search, and Calendar event creation.
- [x] Offline Vosk STT + Android TTS + reactive `MnemoReactiveWaveform` + Floating Bubble auto-listen + ElevenLabs TTS/ConvAI & opt-in Scribe STT (`/v1/stt`) with strict `VoicePrivacyGateway`.
- [x] Crisp **Mnemo Light Theme** Compose UI (`#F6F8FC` / `#FFFFFF` / `#5271E8` / `#58C6E7` / `#A99AF5`), General vs Private Vault segmented tabs with Biometric unlock, Storage & Cloud Dashboard, Gmail OAuth setup card, and interactive Result Cards.
- [x] Documentation suite: see [CLOUDFLARE_INTEGRATION.md](docs/CLOUDFLARE_INTEGRATION.md), [CLOUD_ARCHITECTURE.md](docs/CLOUD_ARCHITECTURE.md), [PRIVACY_SECURITY.md](docs/PRIVACY_SECURITY.md), and [DATABASE_SCHEMA.md](docs/DATABASE_SCHEMA.md).

---
