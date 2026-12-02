-- Mnemo 100% Free-Tier Cloudflare D1 Encrypted Archive Migration
-- Replaces Cloudflare R2 storage cleanly by keeping AES-256-GCM encrypted ciphertexts
-- as bounded SQLite BLOBs (<= 256 KB per record) strictly isolated per opaque owner_id.

CREATE TABLE IF NOT EXISTS encrypted_archives (
    memory_id TEXT NOT NULL,
    owner_id TEXT NOT NULL,
    encrypted_payload BLOB NOT NULL,
    nonce TEXT NOT NULL,
    encryption_version INTEGER NOT NULL DEFAULT 1,
    checksum TEXT NOT NULL,
    payload_size INTEGER NOT NULL CHECK (payload_size > 0 AND payload_size <= 262144),
    idempotency_key TEXT,
    sync_status TEXT NOT NULL DEFAULT 'COMMITTED' CHECK (sync_status IN ('PENDING', 'COMMITTED', 'FAILED')),
    archived_at INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    PRIMARY KEY (owner_id, memory_id)
);

CREATE INDEX IF NOT EXISTS idx_encrypted_archives_owner_archived
    ON encrypted_archives (owner_id, archived_at DESC);

CREATE INDEX IF NOT EXISTS idx_encrypted_archives_owner_updated
    ON encrypted_archives (owner_id, updated_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS idx_encrypted_archives_owner_idempotency
    ON encrypted_archives (owner_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
