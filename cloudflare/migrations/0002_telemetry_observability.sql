-- Mnemo Application Observability Telemetry & Active Device Schema
-- Stores anonymous operational metadata ONLY. Zero PII, zero transcripts, zero memory contents, zero tokens.

CREATE TABLE IF NOT EXISTS telemetry_events (
    event_id TEXT PRIMARY KEY NOT NULL,
    device_id TEXT NOT NULL,
    session_id TEXT NOT NULL,
    operation_name TEXT NOT NULL,
    event_type TEXT NOT NULL CHECK (event_type IN ('HTTP_REQUEST', 'LOCAL_OPERATION')),
    started_at INTEGER NOT NULL,
    completed_at INTEGER NOT NULL,
    duration_ms INTEGER NOT NULL CHECK (duration_ms >= 0),
    success INTEGER NOT NULL CHECK (success IN (0, 1)),
    http_status INTEGER,
    error_category TEXT NOT NULL DEFAULT 'NONE',
    network_status TEXT NOT NULL DEFAULT 'UNKNOWN',
    app_flavor TEXT NOT NULL DEFAULT 'hybrid',
    received_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_telemetry_completed_at
    ON telemetry_events (completed_at DESC);

CREATE INDEX IF NOT EXISTS idx_telemetry_type_completed
    ON telemetry_events (event_type, completed_at DESC);

CREATE INDEX IF NOT EXISTS idx_telemetry_operation
    ON telemetry_events (operation_name, completed_at DESC);

CREATE TABLE IF NOT EXISTS device_heartbeats (
    device_id TEXT PRIMARY KEY NOT NULL,
    session_id TEXT NOT NULL,
    app_flavor TEXT NOT NULL DEFAULT 'hybrid',
    network_status TEXT NOT NULL DEFAULT 'UNKNOWN',
    last_seen_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_heartbeats_last_seen
    ON device_heartbeats (last_seen_at DESC);
