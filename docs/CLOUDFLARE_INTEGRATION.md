# Mnemo — Free-Tier Cloudflare Workers + D1 Cloud Integration & Live Observability

Mnemo uses **100% Free-Tier Cloudflare Workers + D1** (zero R2 payment-card requirement) in the **Hybrid** Android flavor while preserving a **zero-network Offline** flavor.

## 1. Cloudflare Stack & Resources
- **Worker Name & URL:** `mnemo-cloud-api` (`https://mnemo-cloud-api.lokeshgowdads88.workers.dev`)
- **D1 Database:** `mnemo-metadata` (`707c521f-b279-4b55-8c8d-9adab76f956a`, `MEMORY_DB` binding)
  - `migrations/0001_initial_archive_metadata.sql`: `users_quota`, legacy `archive_metadata`
  - `migrations/0002_telemetry_observability.sql`: `telemetry_events`, `device_heartbeats`
  - `migrations/0003_d1_only_encrypted_archives.sql`: `encrypted_archives` (`memory_id`, `owner_id`, `encrypted_payload BLOB`, `nonce`, `encryption_version`, `checksum`, `payload_size`, `idempotency_key`, `sync_status`, `archived_at`, `created_at`, `updated_at`, composite PK `(owner_id, memory_id)`)

## 2. Free-Tier Quotas & Storage Guardrails
- **Single Record Payload Cap:** `256 KB` (`262,144` bytes ciphertext `BLOB`).
- **Default Per-Account Quota:** `25 MB` (`26,214,400` bytes).
- **Database Ceiling Guardrail:** `400 MB` (`419,430,400` bytes, well under D1's `500 MB` free database cap).
- **Pre-Upload Exclusions:** Confidential data, Private Vault items, contacts, Gmail, OTPs, passwords, call logs, messages, unknown-classification records, and binary media (videos, audio, photos/images) NEVER leave the device.
- **Retention Pruning Safety:** Recent approved items stay local for 7 days (`1d/7d/30d` configurable) and are pruned locally ONLY after D1 commit, immediate SHA-256 + local decryption read-back verification, and retention expiry.

## 3. Client-Side Encryption & Device Loss Implications
- Eligible records (`DataSourceType.FILE` text/notes explicitly approved by user and cleared by `MnemoPrivacyShield` + `CloudArchivePolicy`) are serialized and encrypted on-device via `MemoryEncryptionManager` using **AES-256-GCM** with hardware-backed **Android Keystore** (`KeyStoreProvider.CLOUD_ARCHIVE_KEY_ALIAS`), a random 12-byte IV (`nonce`), AAD binding (`mnemo-archive-v1|memoryId|ownerAccountKey`), and SHA-256 ciphertext integrity verification.
- **No decryption keys or Keystore key material ever leave the device.**
- **Device Loss / App Uninstallation:** Uninstalling Mnemo or factory-resetting the phone destroys the Android Keystore key (`CLOUD_ARCHIVE_KEY_ALIAS`), making D1 encrypted BLOBs permanently unrecoverable by design.

## 4. REST Endpoints (`mnemo-cloud-api`)
| Endpoint | Auth | Purpose |
|---|---|---|
| `GET /health` | Public | Sanitized health, storage engine (`cloudflare-d1`), limits, and D1 binding probe |
| `POST /v1/auth/session` | Google ID Token (`RS256`) | Verifies `iss`, `aud`, `exp`, derives opaque `acct_<hash>`, returns signed session JWT |
| `POST /v1/memories/archive` | Bearer Session | Stores single encrypted `BLOB` + `nonce` + metadata in D1 `encrypted_archives` with SHA-256 read-back verification |
| `POST /v1/memories/archive/batch` | Bearer Session | Bounded batch upload (`<= 20` items / `<= 256 KB` per record) |
| `GET /v1/memories` | Bearer Session | Paginated metadata list scoped strictly by `owner_id` (excludes BLOBs for low D1 read cost) |
| `GET /v1/memories/:id` | Bearer Session | Reads D1 `encrypted_payload` `BLOB`, verifies SHA-256 checksum, returns Base64 payload + `nonce` |
| `DELETE /v1/memories/:id` | Bearer Session | Deletes row from D1 `encrypted_archives` and updates `users_quota` |
| `GET /v1/sync/status` | Bearer Session | Returns committed/pending/failed archive counts |
| `GET /v1/storage/usage` | Bearer Session | Returns used bytes vs configurable `25 MB` free-tier quota |
| `POST /api/telemetry/events` | Telemetry Key (opt) | Deduplicated batch ingest of anonymous operational telemetry |
| `POST /api/telemetry/heartbeat` | Telemetry Key (opt) | Registers foreground active devices (`60s` active TTL, `15s` client heartbeat) |
| `GET /api/observability/metrics` | Dashboard Token (opt) | Real aggregated RPM, Total, Success, Failed, Error %, Avg, P95, Active Devices |
| `GET /api/observability/logs` | Dashboard Token (opt) | Recent activity & failure logs |
| `GET /api/observability/timeseries` | Dashboard Token (opt) | Time-bucketed real traffic, outcome, and latency trend |
| `GET /dashboard` | Dashboard Token (opt) | Live dark-themed web observability dashboard (`MNEMO OBSERVABILITY`) |

## 5. Deployment & Local Testing
```bash
cd cloudflare
npm install
npm run typecheck
npm test
npx wrangler d1 migrations apply mnemo-metadata --local

# Live Cloudflare setup & deploy
npx wrangler d1 migrations apply mnemo-metadata --remote
npx wrangler deploy
```
