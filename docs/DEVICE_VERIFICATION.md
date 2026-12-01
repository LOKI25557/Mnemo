# Mnemo Physical Device Verification Report

**Reference Target Device:** `RMX3998` (Android 16 / API 36, `arm64-v8a`, `1080x2400` @ `480` dpi, ~139 MB free RAM under OS)

## 1. Current Build & Manifest Audit (Verified 2026-12-01)
- **Offline Debug APK (`com.mnemo.app.offline.debug`)**:
  - Artifact: `C:\Users\nikhi\AppData\Local\MnemoBuild\app\outputs\apk\offline\debug\app-offline-debug.apk` (`131,735,122` bytes / `125.63 MB`).
  - Merged `AndroidManifest.xml` inspection confirmed **ZERO `android.permission.INTERNET`** and **ZERO `ACCESS_NETWORK_STATE`** declarations.
- **Hybrid Debug APK (`com.mnemo.app.hybrid.debug`)**:
  - Artifact: `C:\Users\nikhi\AppData\Local\MnemoBuild\app\outputs\apk\hybrid\debug\app-hybrid-debug.apk` (`182,452,999` bytes / `174.00 MB`).
- **ADB Attachment Status at Release Time**: `adb devices -l` reported **no device currently attached**. Therefore, on-device installation, `connectedDebugAndroidTest`, and live screenshot inspection of the new Light Theme build are **pending USB phone attachment**.

## 2. Historical Baseline Device Verification (`RMX3998` Prior Session)
The following checks passed on physical hardware `RMX3998` (`Serial: DAE6Y9PNCQWSG67T`) on the preceding baseline before the Light Theme + Dual Memory upgrade:
- `:core:database:connectedDebugAndroidTest` (`SqlCipherEncryptionTest`): **9 / 9 PASSED**
- `:app:connectedOfflineDebugAndroidTest` (`MnemoUiFlowTest`): **1 / 1 PASSED**
- Live `dumpsys meminfo com.mnemo.app.hybrid.debug`: `172,034 KB` Total PSS
- Live Vosk speech recognition + offline TTS response verified; live WhatsApp notification capture & SQLCipher DB storage verified.

## 3. Next Device Verification Checklist (Once `RMX3998` Connected via USB)
1. Install both APKs (`adb install -r`) for `app-offline-debug.apk` and `app-hybrid-debug.apk`.
2. Execute `.\gradlew.bat :core:database:connectedDebugAndroidTest :app:connectedOfflineDebugAndroidTest`.
3. Visually verify the **Mnemo Light Theme** tabs, General vs Private Vault biometric lock/unlock, Storage & Privacy Dashboard, Result Cards, reactive waveform, and floating bubble auto-listen via ADB screencap.
