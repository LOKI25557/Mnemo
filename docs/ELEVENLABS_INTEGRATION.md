# Mnemo – ElevenLabs Conversational AI & Voice Architecture

## Overview
Mnemo uses a dual-flavor architecture to guarantee strict privacy separation while delivering real-time conversational AI and natural voice synthesis when explicitly enabled:

- **`offline` flavor (`com.mnemo.app.offline.debug`)**: Strictly zero `android.permission.INTERNET` or `ACCESS_NETWORK_STATE` in merged `AndroidManifest.xml`, and excludes the `io.elevenlabs:elevenlabs-android` SDK dependency at compile time. Runs local Vosk STT (`vosk-model-small-en-us-0.15`) -> Mnemo `AssistantEngine` -> Android Offline TTS.
- **`hybrid` flavor (`com.mnemo.app.hybrid.debug`)**: Includes `io.elevenlabs:elevenlabs-android:0.13.1` alongside the full local Vosk/TTS pipeline, enabling:
  1. `PRIVATE_OFFLINE` (Default — 100% local Vosk STT + local Android TTS)
  2. `ENHANCED_ELEVENLABS` (Vosk STT or opt-in ElevenLabs Scribe STT + Mnemo Intelligence + ElevenLabs natural TTS with automatic offline TTS fallback)
  3. `CONVERSATIONAL_AGENT` (Real-time ElevenLabs Conversational AI WebRTC voice session invoking the local `ask_mnemo` client tool under strict privacy gating)

## Reactive Voice UI & Floating Bubble Experience
- **`VoiceManager.audioLevel: StateFlow<Float>`**: Emits real-time smoothed microphone RMS energy levels (`0f..1f`) during Vosk and speech capture and active speaking amplitude envelopes.
- **`MnemoReactiveWaveform`**: Multi-layer Jetpack Compose `Canvas` ribbon wave rendered in `#58C6E7` (Cyan), `#5271E8` (Blue), `#A99AF5` (Lavender), and `#EC4899` (Rose accent) inside `HomeScreen`, `ChatScreen`, and `FloatingAssistantView`.
- **Floating Bubble Auto-Listen (`MnemoFloatingService`)**: Tapping the floating Mnemo bubble calls `expandPanel(autoStartVoice = true)` and launches voice capture automatically (gracefully displaying a non-blocking status hint if Android 14+ foreground-service microphone restrictions prevent background capture).

## Agent, STT & Client Tool Isolation
- **Agent Name:** `Mnemo Voice Assistant`
- **Default Agent ID:** `agent_2701m8r6p4gae8xa1ksabq0nnktd` (`ElevenLabsConfig.DEFAULT_AGENT_ID`)
- **Voice Preset Default:** Eric (`cjVigY5qzO86Huf0OWal`), plus George, Rachel, Bella, Adam presets.
- **Opt-In Cloud STT (`ElevenLabsSttManager` / `HybridSttRouter`)**: Requires explicit `hasCloudSttConsent = true` in `Settings -> Voice & ElevenLabs`; automatically routes sensitive/offline/unconsented queries back to local Vosk.
- **Client Tool Name:** `ask_mnemo` (`MnemoClientTool.kt`):
  - Parameter: `query` (String, required)
  - Strict Non-Leakage Enforcement: Runs `VoicePrivacyGateway.evaluateAssistantResultForCloud(...)` powered by `MnemoPrivacyShield`. Whenever retrieved sources touch `CONTACT`, `CALL_LOG`, `MESSAGE`, `EMAIL`, `CALENDAR`, `PHOTO_ALBUM`, Private Vault content, phone numbers, emails, OTPs, payment cards, or credentials, `MnemoClientTool` triggers `onPrivateLocalHandoff` (handling the result privately inside on-device Mnemo Chat / local TTS) and returns only a redacted non-sensitive completion message to ElevenLabs.

## Security & Proxy Backend
- **No Hardcoded API Keys:** ElevenLabs API keys never appear in Kotlin/Java source, `BuildConfig`, XML, or Git.
- **FastAPI Proxy (`backend/elevenlabs_proxy/main.py`):** Authenticated service exposing `POST /v1/tts`, `POST /v1/stt` (ElevenLabs Scribe `scribe_v1` WAV multipart proxy), and `POST /v1/convai/conversation-token` with bearer token check (`hmac.compare_digest`), IP rate-limiting, request size limits, and zero payload/credential logging (`7/7` Python `unittest` cases verified passing).
- **Privacy Gateway (`VoicePrivacyGateway.kt`):** Unconditionally blocks PII, contacts, messages, emails, calendar events, photos, OTPs, banking alerts, and credentials from outbound cloud audio synthesis regardless of caller overrides.
