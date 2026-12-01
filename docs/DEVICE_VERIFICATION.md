# Mnemo Physical Device Verification Report

**Target Device:** `RMX3998` (`RMX3998IN`, Serial: `DAE6Y9PNCQWSG67T`)  
**OS / ABI:** Android 16 (API 36), `arm64-v8a`, `1080x2400` @ `480` dpi  

## 1. Installed & Verified Builds (2026-12-01)
- **`com.mnemo.app.offline.debug`**:
  - Artifact: `C:\Users\nikhi\AppData\Local\MnemoBuild\app\outputs\apk\offline\debug\app-offline-debug.apk`
  - Merged `AndroidManifest.xml` verified **ZERO `android.permission.INTERNET`** and **ZERO `ACCESS_NETWORK_STATE`** declarations.
  - Installed on `RMX3998` via `adb install -r` → **`Success`**.
- **`com.mnemo.app.hybrid.debug`**:
  - Artifact: `C:\Users\nikhi\AppData\Local\MnemoBuild\app\outputs\apk\hybrid\debug\app-hybrid-debug.apk`
  - Installed on `RMX3998` via `adb install -r` → **`Success`**, launched `com.mnemo.app.hybrid.debug/com.mnemo.app.MainActivity`.

## 2. Automated On-Device Test Suites Executed on Current Build (`RMX3998 - 16`)
1. `.\gradlew.bat :core:database:connectedDebugAndroidTest --console=plain` (`SqlCipherEncryptionTest`)
   - **9 / 9 PASSED** (`0 failed, 0 skipped`) on `RMX3998 - 16` after updating `DatabasePlaintextMigrator` for Room v3 (`relationship_mappings`, `person_album_mappings`, v3 indexes).
2. `.\gradlew.bat :app:connectedOfflineDebugAndroidTest --console=plain` (`MnemoUiFlowTest`)
   - **1 / 1 PASSED** (`0 failed, 0 skipped`) on `RMX3998 - 16` verifying Light Theme onboarding navigation across Home, Dual Memory (`Memories`), `Activity`, `Settings`, and `Privacy Center`.

## 3. Live Hardware Metrics & Security Behavior on `RMX3998`
- **Memory Footprint (`dumpsys meminfo com.mnemo.app.hybrid.debug`)**: `TOTAL PSS: 181,527 KB` (`TOTAL RSS: 316,420 KB`).
- **`FLAG_SECURE` Screenshot Protection**: Confirmed active on hardware (`adb shell screencap` captured blocked dark surface while foregrounded with `flagSecureEnabled = true`).
- **Pending Interactive Manual Scenarios**: Live ElevenLabs ConvAI audio session and live Gmail PKCE OAuth sign-in await user runtime OAuth Client ID / ElevenLabs credentials.
