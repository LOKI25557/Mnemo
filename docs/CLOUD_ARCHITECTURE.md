# Mnemo Cloud Architecture (Free-Tier Cloudflare Workers + D1 + WorkManager + Telemetry)

## Architecture Overview
```
Android (Hybrid)                                      Cloudflare Edge (`mnemo-cloud-api`)
────────────────                                      ───────────────────────────────────
Private Vault (mnemo_private_vault.db) ──X NEVER ──►  (Strictly isolated locally on device)
Temporary Memory (mnemo_local.db v6)
  ├─ CloudArchivePolicy + MnemoPrivacyShield (<= 256 KB, zero media/PII)
  ├─ MemoryEncryptionManager (Keystore AES-256-GCM) ─► POST /v1/memories/archive/batch
  │                                                      └─ D1 (`encrypted_archives` BLOB + nonce + checksum)
  ├─ Read-back SHA-256 + Local Decrypt Verification ◄─ GET /v1/memories/:id
  ├─ CloudSyncWorker (24h default / 1h-24h, 7d local retention)
  ├─ Local Archive Index (`archive_metadata` table)
  │     └─ Offline search without sending queries ─────► GET /v1/memories/:id (only if pruned)
  └─ ObservabilityManager (`telemetry_events` queue) ─► POST /api/telemetry/events & /heartbeat
                                                         └─ D1 (`telemetry_events`, `device_heartbeats`)
                                                         └─ GET /dashboard (Live Web UI, 2s poll)
```

## Retrieval Priority Order
1. Live Authorized Local Connectors (Contacts, Calls, Messages, Files, Calendar, Photos, Gmail, Apps).
2. Encrypted Local Private Memory Vault (`mnemo_private_vault.db`).
3. Temporary Local Memory (`mnemo_local.db`).
4. Local Compact Archive Index (`archive_metadata` inside encrypted `mnemo_local.db`).
5. On-demand download of ONLY matching pruned record IDs from Cloudflare D1 (`GET /v1/memories/:id`), SHA-256 integrity verification, and local AES-256-GCM decryption.
6. Offline fallback: surfaces local archive metadata provenance when internet is unavailable without blocking local search.

## Migration Note
No AWS or paid R2 resources are used or required. `CloudflareArchiveRepository` (`hybrid`) runs entirely on Cloudflare Workers + D1 free-tier allowances, while `DisabledCloudArchiveRepository` preserves 100% network-free operation in `offline` builds.
