# Mnemo Physical Device Verification Report

**Target Device:** `RMX3998` (Serial: `DAE6Y9PNCQWSG67T`)  
**OS / ABI:** Android 16 (API 36), `arm64-v8a`, `1080x2400` @ `480` dpi  
**Hardware Envelope:** 7.4 GB total RAM (~139 MB free available under active OS), 7.5 GB free `/data` storage  

## Installed & Verified Builds
- `com.mnemo.app.offline.debug` (`C:\Users\nikhi\AppData\Local\MnemoBuild\app\outputs\apk\offline\debug\app-offline-debug.apk`, `131,591,013` bytes) — **ZERO `INTERNET` permission** verified in merged `AndroidManifest.xml`; installed via `adb install -r` (`Success`).
- `com.mnemo.app.hybrid.debug` (`C:\Users\nikhi\AppData\Local\MnemoBuild\app\outputs\apk\hybrid\debug\app-hybrid-debug.apk`, `182,307,965` bytes) — installed via `adb install -r` (`Success`) and launched on `RMX3998`.

## Automated On-Device Test Suites Executed on `RMX3998`
1. `.\gradlew.bat :core:database:connectedDebugAndroidTest` (`SqlCipherEncryptionTest`)
   - **9 / 9 PASSED** (`0 failed, 0 skipped`) on `RMX3998 - 16`.
2. `.\gradlew.bat :app:connectedOfflineDebugAndroidTest` (`MnemoUiFlowTest`)
   - **1 / 1 PASSED** (`0 failed, 0 skipped`) on `RMX3998 - 16` after the `waitUntil` navigation check update.

## Live Runtime Observations on `RMX3998`
- **Memory Footprint (`dumpsys meminfo com.mnemo.app.hybrid.debug`):** `172,034 KB` Total PSS.
- **Offline Vosk Voice + TTS:** Verified live spoken queries (`"mums number"`) resolving contacts cleanly with offline Android TTS output.
- **Notification Listener + Encrypted Vault:** Real WhatsApp notification captured, filtered, and persisted into encrypted Room DB (`All [10]` memories on dashboard).
- **Obsidian-Violet Material 3 UI:** Verified via on-device Compose UI test and ADB screenshots with clean `"Tasks & Reminders"` layout.
- **Pending Live Cloud Voice Interaction:** ElevenLabs ConvAI SDK session (`ask_mnemo`) awaits interactive network/consent/mic testing by the user in `Settings -> Voice & ElevenLabs Agent`.
