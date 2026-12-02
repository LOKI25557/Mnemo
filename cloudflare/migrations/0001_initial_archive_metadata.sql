-- Mnemo Cloudflare D1 Minimal Metadata Schema
-- Strictly zero plaintext titles, contents, emails, filenames, or search keywords.

CREATE TABLE IF NOT EXISTS users_quota (
    owner_id TEXT PRIMARY KEY NOT NULL,
    used_bytes INTEGER NOT NULL DEFAULT 0 CHECK (used_bytes >= 0),
    quota_bytes INTEGER NOT NULL DEFAULT 104857600 CHECK (quota_bytes > 0),
    record_count INTEGER NOT NULL DEFAULT 0 CHECK (record_count >= 0),
    updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS archive_metadata (
    memory_id TEXT NOT NULL,
    owner_id TEXT NOT NULL,
    object_key TEXT NOT NULL UNIQUE,
    ciphertext_size INTEGER NOT NULL CHECK (ciphertext_size > 0),
    ciphertext_checksum TEXT NOT NULL,
    encryption_version INTEGER NOT NULL DEFAULT 1,
    idempotency_key TEXT,
    archived_at INTEGER NOT NULL,
    sync_status TEXT NOT NULL CHECK (sync_status IN ('PENDING', 'COMMITTED', 'FAILED')),
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    PRIMARY KEY (owner_id, memory_id)
);

CREATE INDEX IF NOT EXISTS idx_archive_owner_updated
    ON archive_metadata (owner_id, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_archive_owner_archived
    ON archive_metadata (owner_id, archived_at DESC);

CREATE INDEX IF NOT EXISTS idx_archive_owner_status
    ON archive_metadata (owner_id, sync_status, updated_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS idx_archive_owner_idempotency
    ON archive_metadata (owner_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
