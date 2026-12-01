# Mnemo Light Theme UI & Structured Result Cards

## 1. Color Tokens (`Color.kt` & `Theme.kt`)
- **Canvas Background:** `#F6F8FC` (`MnemoCanvasLight`)
- **Primary Cards:** `#FFFFFF` (`MnemoSurfaceLight`) with `1.dp` hairline `#E5EAF2` (`MnemoBorderLight`)
- **Brand Primary Blue:** `#5271E8` (`MnemoBluePrimary`) / Deep `#1F3B9C`
- **Reactive Voice Cyan & Lavender:** `#58C6E7` (`MnemoCyanAccent`) & `#A99AF5` (`MnemoLavenderAccent`)
- **Typography Ink:** `#172033` primary, `#697386` secondary

## 2. Key Implemented Views
- **Home Bento Dashboard (`HomeScreen`)**: Greeting header, Reminders/Daily Brief Bento cards, Dual-Memory & Data Sources summary card (`General` count + `Vault` lock count), live `MnemoReactiveWaveform` voice bar, floating bubble toggle, and recent memories.
- **Assistant Chat (`ChatScreen` & `MessageBubble`)**: Reactive multi-layer waveform during voice listening, **Privacy Shield** secret rejection messages, and interactive **Structured Result Cards**:
  - **Contact Card**: Open Dialer (`ACTION_DIAL`) + Copy phone
  - **Email Card**: Subject/sender/date, full-message toggle, Open in Gmail
  - **Photo Album Card**: Async sampled `content://` thumbnail preview + Open in Gallery
  - **Calendar Card**: Date/time/location + Open Calendar
  - **Installed App & Document Cards**: Direct system launch/view actions
- **Dual Memories Screen (`MemoriesScreen`)**: Segmented tabs for **General (Temporary)** (with SyncState pills & `"Approve for Future Cloud"` toggle) and **Private Vault 🔒** (gated by `BiometricPrompt` + `"Lock Vault"` button).
- **Storage & Privacy Dashboard (`PrivacyCenterScreen`)**: Measured disk metrics bars (`DatabaseStorageMetrics`), cache cleaner, retention & future sync cadence (`"Not configured — coming in a future update."`), Vault Auto-Lock timeout selector, and `FLAG_SECURE` screen-capture shield toggle.
