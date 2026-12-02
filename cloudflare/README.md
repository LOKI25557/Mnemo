# Mnemo Cloudflare Zero-Plaintext Free-Tier Archive API (`mnemo-cloud-api`)

100% Free-Tier **Cloudflare Workers + D1** archive & real-time telemetry backend (zero paid R2 subscription required) that keeps Confidential, Contact, Call Log, Email, Media, and Private Vault records strictly local.

## Resources & Bindings
- **Worker:** `mnemo-cloud-api` (`https://mnemo-cloud-api.lokeshgowdads88.workers.dev`)
- **D1 Database:** `mnemo-metadata` (`707c521f-b279-4b55-8c8d-9adab76f956a`, binding `MEMORY_DB`)
  - Stores encrypted AES-256-GCM payloads as SQLite `BLOB` (`<= 256 KB` per record, `25 MB` per-user quota, `400 MB` DB safety cap below Cloudflare's `500 MB` free limit) inside `encrypted_archives` alongside minimal non-plaintext metadata (`memory_id`, `owner_id`, `nonce`, `encryption_version`, `checksum`, `payload_size`, `archived_at`, `created_at`, `updated_at`).

## Setup & Deployment (Wrangler v4)
```bash
cd cloudflare
npm install
npx wrangler d1 migrations apply mnemo-metadata --remote
npx wrangler secret put SESSION_SECRET
npx wrangler secret put OWNER_ID_SALT
npx wrangler secret put GOOGLE_WEB_CLIENT_ID
npm run deploy
```

## Local Verification
```bash
npm run typecheck
npm test
npx wrangler d1 migrations apply mnemo-metadata --local
```
