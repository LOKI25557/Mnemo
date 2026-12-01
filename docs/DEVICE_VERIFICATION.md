# Mnemo Physical Device Verification Report

**Target Device:** `RMX3998` (Serial: `DAE6Y9PNCQWSG67T`)  
**OS / ABI:** Android 16 (API 36), `arm64-v8a`, `1080x2400` @ `480` dpi  
**Hardware Envelope:** 7.4 GB total RAM (~139 MB free available under active OS), 7.5 GB free `/data` storage  

## Built Artifacts
- `C:\Users\nikhi\AppData\Local\MnemoBuild\app\outputs\apk\offline\debug\app-offline-debug.apk` (`com.mnemo.app.offline.debug`, `131,516,903` bytes prior to final `HomeScreen` 2-string polish) — **ZERO `INTERNET` permission** verified in merged `AndroidManifest.xml`.
- `C:\Users\nikhi\AppData\Local\MnemoBuild\app\outputs\apk\hybrid\debug\app-hybrid-debug.apk` (`com.mnemo.app.hybrid.debug`, `182,233,847` bytes prior to final `HomeScreen` 2-string polish).

## On-Device Verification Results (`RMX3998`)
1. `:core:database:connectedDebugAndroidTest` (`SqlCipherEncryptionTest`)
   - **9 / 9 PASSED** (`0 failed, 0 skipped`) on `RMX3998 - 16`.
2. `:app:connectedOfflineDebugAndroidTest` (`MnemoUiFlowTest`)
   - Passed **1 / 1** on the initial Obsidian UI install; on a subsequent re-run before USB disconnect, failed with cross-fade wait timing (`AssertionError` at `MnemoUiFlowTest.kt:39`), updated to use `waitUntil` in `MnemoUiFlowTest.kt`, and then failed device lookup when `RMX3998` disconnected from USB (`No connected devices!`). Re-run once USB is reconnected.
3. Live Runtime Observations on `RMX3998` (prior to USB disconnect at 15:17):
   - Installed both `com.mnemo.app.offline.debug` and `com.mnemo.app.hybrid.debug` via `adb install -r` (includes Obsidian-Violet UI, `ContactNameMatcher`, and `"Call <name>"` `CallContactTool`).
   - `dumpsys meminfo com.mnemo.app.hybrid.debug`: `172,034 KB` Total PSS.
   - Live Vosk speech recognition + offline TTS tested with `"mums number"` -> matched 2 device contacts with grounded source cards.
   - Live notification listener captured a WhatsApp notification and persisted it into SQLCipher (`10 Encrypted Memories` visible on dashboard).
   - Live ElevenLabs ConvAI audio session requires runtime consent + network/credentials testing by the user.
