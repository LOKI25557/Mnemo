# Mnemo Physical Device Verification Report

**Target Device:** `RMX3998` (`RMX3998IN`, Serial: `DAE6Y9PNCQWSG67T`)  
**OS / ABI:** Android 16 (API 36), `arm64-v8a`, `1080x2400` @ `480` dpi  

## 1. Installed & Verified Builds (2026-12-02)
- **`com.mnemo.app.offline.debug`**:
  - Artifact: `apk/Mnemo-offline-debug.apk` (`126.04 MB`, built at `2026-12-02T04:22:31`)
  - Device copy: `/sdcard/Download/Mnemo-offline-debug.apk`
  - Package permissions verified on `RMX3998`: `RECORD_AUDIO=granted`, `READ_CONTACTS=granted`, `QUERY_ALL_PACKAGES=granted`, `SYSTEM_ALERT_WINDOW=granted`, and **ZERO `android.permission.INTERNET`**.
  - Installed on `RMX3998` via `adb install -r -g` → **`Success`**, launched `com.mnemo.app.offline.debug`.
- **`com.mnemo.app.hybrid.debug`**:
  - Artifact: `apk/Mnemo-hybrid-debug.apk` (`175.24 MB`, built at `2026-12-02T04:22:32`)
  - Device copy: `/sdcard/Download/Mnemo-hybrid-debug.apk`
  - Installed on `RMX3998` via `adb install -r -g` → **`Success`**.

## 2. Automated On-Device & Unit Test Suites Verified on Current Workspace
1. `.\gradlew.bat :core:database:connectedDebugAndroidTest --console=plain` (`SqlCipherEncryptionTest`)
   - **9 / 9 PASSED** (`0 failed, 0 skipped`) on `RMX3998 - 16`.
2. `.\gradlew.bat :app:connectedOfflineDebugAndroidTest --console=plain` (`MnemoUiFlowTest`)
   - **1 / 1 PASSED** (`0 failed, 0 skipped`) on `RMX3998 - 16`.
3. **Automated Unit Verification (`2026-12-02`, 253 / 253 PASSED, 0 failed, 0 skipped):**
   - `:core:model:test`: **7 / 7 PASSED**
   - `:core:database:testDebugUnitTest`: **39 / 39 PASSED**
   - `:connectors:testDebugUnitTest`: **10 / 10 PASSED**
   - `:intelligence:testDebugUnitTest`: **78 / 78 PASSED** (includes `ContextualSpeechCorrectorTest`, `FindContactToolTest`, `FindFilesToolTest`, `RetrievalOrchestratorTest`, `RuleBasedCommandParserTest`)
   - `:app:testOfflineDebugUnitTest`: **58 / 58 PASSED** (includes `OfflineSpeechPipelineIntegrationTest`, `VoicePrivacyAndRoutingTest`, `VoiceManagerTest`)
   - `:app:testHybridDebugUnitTest`: **61 / 61 PASSED**

## 3. Live Hardware Metrics & Security Behavior on `RMX3998`
- **Memory Footprint (`dumpsys meminfo com.mnemo.app.offline.debug`, `2026-12-02`):** `TOTAL PSS: 258,341 KB` (`Native Heap: 121,660 KB`, `Dalvik Heap: 6,888 KB`, `TOTAL RSS: 353,008 KB`).
- **Memory Footprint (`dumpsys meminfo com.mnemo.app.hybrid.debug`, `2026-12-01`):** `TOTAL PSS: 181,527 KB` (`TOTAL RSS: 316,420 KB`).
- **`FLAG_SECURE` Screenshot Protection**: Confirmed active on hardware (`adb shell screencap` captured blocked dark surface while foregrounded with `flagSecureEnabled = true`).
- **Pending Interactive Manual Microphone & Airplane-Mode Verification on `RMX3998`:**
  - Airplane mode is currently `0` (`OFF`) via `adb shell settings get global airplane_mode_on`. Live spoken voice sessions in Airplane Mode & floating bubble (e.g., `"Call Dadu"`, `"Get Dadu's number"`, `"Call Amma"`, `"Call Appa"`, `"Open WhatsApp"`, `"Open Instagram"`, `"Open Gmail"`, `"Open PhonePe"`, `"Show my upcoming events"`, `"Find my project document"`, `"Show yesterday's notifications"`, `"Get Dad's messages from last month"`) require interactive spoken input by the user on the phone microphone.
  - Live ElevenLabs ConvAI audio session & Gmail PKCE OAuth verification require user runtime credentials and interactive voice/browser input.
