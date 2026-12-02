import assert from "node:assert/strict";
import { beforeEach, describe, it } from "node:test";
import { handleRequest } from "../src/index.ts";
import { resetRateLimitsForTests } from "../src/middleware/rateLimit.ts";
import { resetJwksCacheForTests } from "../src/security/auth.ts";
import { encodeBase64, sha256Hex } from "../src/security/validation.ts";
import type { Env, GoogleJwk } from "../src/types/env.ts";
import type { EncryptedArchiveRow, UserQuotaRow } from "../src/types/models.ts";
import type { DeviceHeartbeatRow, TelemetryEventRow } from "../src/services/observabilityService.ts";

class InMemoryD1Database {
  public readonly quotas = new Map<string, UserQuotaRow>();
  public readonly archives = new Map<string, EncryptedArchiveRow>();
  public readonly telemetry = new Map<string, TelemetryEventRow>();
  public readonly heartbeats = new Map<string, DeviceHeartbeatRow>();

  prepare(query: string): D1PreparedStatement {
    const db = this;
    const normalized = query.replace(/\s+/g, " ").trim();
    const stmt = {
      params: [] as unknown[],
      bind(...args: unknown[]) {
        stmt.params = args;
        return stmt;
      },
      async run() {
        const p = stmt.params;
        if (normalized.startsWith("INSERT OR IGNORE INTO users_quota")) {
          const [owner_id, quota_bytes, updated_at] = p as [string, number, number];
          if (!db.quotas.has(owner_id)) {
            db.quotas.set(owner_id, { owner_id, used_bytes: 0, quota_bytes, record_count: 0, updated_at });
          }
        } else if (normalized.startsWith("INSERT OR IGNORE INTO telemetry_events")) {
          const [
            event_id,
            device_id,
            session_id,
            operation_name,
            event_type,
            started_at,
            completed_at,
            duration_ms,
            success,
            http_status,
            error_category,
            network_status,
            app_flavor,
            received_at
          ] = p as [
            string,
            string,
            string,
            string,
            "HTTP_REQUEST" | "LOCAL_OPERATION",
            number,
            number,
            number,
            number,
            number | null,
            string,
            string,
            string,
            number
          ];
          if (!db.telemetry.has(event_id)) {
            db.telemetry.set(event_id, {
              event_id,
              device_id,
              session_id,
              operation_name,
              event_type,
              started_at,
              completed_at,
              duration_ms,
              success,
              http_status,
              error_category,
              network_status,
              app_flavor,
              received_at
            });
          }
        } else if (normalized.startsWith("INSERT INTO device_heartbeats")) {
          const [device_id, session_id, app_flavor, network_status, last_seen_at] = p as [
            string,
            string,
            string,
            string,
            number
          ];
          db.heartbeats.set(device_id, { device_id, session_id, app_flavor, network_status, last_seen_at });
        } else if (normalized.startsWith("INSERT INTO encrypted_archives")) {
          const [
            memory_id,
            owner_id,
            encrypted_payload,
            nonce,
            encryption_version,
            checksum,
            payload_size,
            idempotency_key,
            archived_at,
            created_at,
            updated_at
          ] = p as [
            string,
            string,
            Uint8Array,
            string,
            number,
            string,
            number,
            string | null,
            number,
            number,
            number
          ];
          const k = `${owner_id}:${memory_id}`;
          const prev = db.archives.get(k);
          db.archives.set(k, {
            memory_id,
            owner_id,
            encrypted_payload: new Uint8Array(encrypted_payload),
            nonce,
            encryption_version,
            checksum,
            payload_size,
            idempotency_key,
            sync_status: "COMMITTED",
            archived_at,
            created_at: prev?.created_at ?? created_at,
            updated_at
          });
        } else if (normalized.startsWith("UPDATE encrypted_archives SET sync_status =")) {
          const match = normalized.match(/sync_status = '([A-Z]+)'/);
          const status = (match?.[1] ?? "FAILED") as "PENDING" | "COMMITTED" | "FAILED";
          const [updated_at, owner_id, memory_id] = p as [number, string, string];
          const row = db.archives.get(`${owner_id}:${memory_id}`);
          if (row) {
            row.sync_status = status;
            row.updated_at = updated_at;
          }
        } else if (normalized.startsWith("UPDATE users_quota SET used_bytes")) {
          const [used_bytes, record_count, updated_at, owner_id] = p as [number, number, number, string];
          const q = db.quotas.get(owner_id);
          if (q) {
            q.used_bytes = used_bytes;
            q.record_count = record_count;
            q.updated_at = updated_at;
          }
        } else if (normalized.startsWith("DELETE FROM encrypted_archives")) {
          const [owner_id, memory_id] = p as [string, string];
          db.archives.delete(`${owner_id}:${memory_id}`);
        }
        return { success: true };
      },
      async first<T>() {
        const res = await stmt.all<T>();
        return res.results[0] ?? null;
      },
      async all<T>() {
        const p = stmt.params;
        if (normalized === "SELECT 1 AS ok") {
          return { results: [{ ok: 1 }] as T[] };
        }
        if (normalized.includes("FROM telemetry_events WHERE completed_at >= ? ORDER BY completed_at DESC LIMIT ?")) {
          const [cutoff, limit] = p as [number, number];
          const rows = Array.from(db.telemetry.values())
            .filter((r) => r.completed_at >= cutoff)
            .sort((a, b) => b.completed_at - a.completed_at)
            .slice(0, limit);
          return { results: rows as T[] };
        }
        if (normalized.includes("FROM telemetry_events WHERE completed_at >= ? ORDER BY completed_at DESC")) {
          const cutoff = p[0] as number;
          const rows = Array.from(db.telemetry.values())
            .filter((r) => r.completed_at >= cutoff)
            .sort((a, b) => b.completed_at - a.completed_at);
          return { results: rows as T[] };
        }
        if (normalized.includes("FROM telemetry_events WHERE completed_at >= ? ORDER BY completed_at ASC")) {
          const cutoff = p[0] as number;
          const rows = Array.from(db.telemetry.values())
            .filter((r) => r.completed_at >= cutoff)
            .sort((a, b) => a.completed_at - b.completed_at);
          return { results: rows as T[] };
        }
        if (normalized.includes("FROM device_heartbeats WHERE last_seen_at >= ?")) {
          const cutoff = p[0] as number;
          const cnt = Array.from(db.heartbeats.values()).filter((h) => h.last_seen_at >= cutoff).length;
          return { results: [{ cnt }] as T[] };
        }
        if (
          normalized.includes("SELECT COUNT(*) AS cnt, COALESCE(SUM(payload_size), 0) AS total_bytes FROM encrypted_archives")
        ) {
          const committed = Array.from(db.archives.values()).filter((r) => r.sync_status === "COMMITTED");
          return {
            results: [
              {
                cnt: committed.length,
                total_bytes: committed.reduce((acc, r) => acc + r.payload_size, 0)
              }
            ] as T[]
          };
        }
        if (normalized.includes("SELECT COALESCE(SUM(payload_size), 0) AS total_bytes FROM encrypted_archives WHERE sync_status = 'COMMITTED'")) {
          const committed = Array.from(db.archives.values()).filter((r) => r.sync_status === "COMMITTED");
          return {
            results: [{ total_bytes: committed.reduce((acc, r) => acc + r.payload_size, 0) }] as T[]
          };
        }
        if (normalized.includes("FROM users_quota WHERE owner_id = ?")) {
          const row = db.quotas.get(p[0] as string);
          return { results: (row ? [row] : []) as T[] };
        }
        if (normalized.includes("FROM encrypted_archives WHERE owner_id = ? AND memory_id = ?")) {
          const row = db.archives.get(`${p[0]}:${p[1]}`);
          return { results: (row ? [row] : []) as T[] };
        }
        if (normalized.includes("FROM encrypted_archives WHERE owner_id = ? AND idempotency_key = ?")) {
          const [owner_id, idemp] = p as [string, string];
          const found = Array.from(db.archives.values()).find(
            (r) => r.owner_id === owner_id && r.idempotency_key === idemp
          );
          return { results: (found ? [found] : []) as T[] };
        }
        if (normalized.includes("COALESCE(SUM(payload_size), 0) AS total_bytes, COUNT(*) AS total_cnt")) {
          const owner_id = p[0] as string;
          const committed = Array.from(db.archives.values()).filter(
            (r) => r.owner_id === owner_id && r.sync_status === "COMMITTED"
          );
          return {
            results: [
              {
                total_bytes: committed.reduce((acc, r) => acc + r.payload_size, 0),
                total_cnt: committed.length
              }
            ] as T[]
          };
        }
        if (normalized.includes("SUM(CASE WHEN sync_status = 'COMMITTED'")) {
          const owner_id = p[0] as string;
          const rows = Array.from(db.archives.values()).filter((r) => r.owner_id === owner_id);
          const committed = rows.filter((r) => r.sync_status === "COMMITTED");
          return {
            results: [
              {
                committed_cnt: committed.length,
                pending_cnt: rows.filter((r) => r.sync_status === "PENDING").length,
                failed_cnt: rows.filter((r) => r.sync_status === "FAILED").length,
                last_archived_at: committed.length ? Math.max(...committed.map((r) => r.archived_at)) : null
              }
            ] as T[]
          };
        }
        if (normalized.includes("SELECT COUNT(*) AS cnt FROM encrypted_archives")) {
          const [owner_id, minArchivedAt] = p as [string, number];
          const cnt = Array.from(db.archives.values()).filter(
            (r) => r.owner_id === owner_id && r.sync_status === "COMMITTED" && r.archived_at >= minArchivedAt
          ).length;
          return { results: [{ cnt }] as T[] };
        }
        if (normalized.includes("FROM encrypted_archives WHERE owner_id = ? AND sync_status = 'COMMITTED'")) {
          const [owner_id, minArchivedAt, limit, offset] = p as [string, number, number, number];
          const matching = Array.from(db.archives.values())
            .filter((r) => r.owner_id === owner_id && r.sync_status === "COMMITTED" && r.archived_at >= minArchivedAt)
            .sort((a, b) => b.archived_at - a.archived_at || a.memory_id.localeCompare(b.memory_id))
            .slice(offset, offset + limit);
          return { results: matching as T[] };
        }
        return { results: [] as T[] };
      }
    };
    return stmt as unknown as D1PreparedStatement;
  }
}

function toBase64Url(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes))
    .replace(/\+/g, "-")
    .replace(/\//g, "_")
    .replace(/=+$/, "");
}

async function createSignedGoogleIdToken(claims: Record<string, unknown>, kid = "test-key-1") {
  const pair = (await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  )) as CryptoKeyPair;
  const pubJwk = (await crypto.subtle.exportKey("jwk", pair.publicKey)) as GoogleJwk;
  pubJwk.kid = kid;
  pubJwk.kty = "RSA";
  pubJwk.alg = "RS256";

  const headerSeg = toBase64Url(new TextEncoder().encode(JSON.stringify({ alg: "RS256", typ: "JWT", kid })));
  const payloadSeg = toBase64Url(new TextEncoder().encode(JSON.stringify(claims)));
  const sigInput = new TextEncoder().encode(`${headerSeg}.${payloadSeg}`);
  const sigBuf = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", pair.privateKey, sigInput);
  const token = `${headerSeg}.${payloadSeg}.${toBase64Url(new Uint8Array(sigBuf))}`;

  return { token, jwk: pubJwk };
}

const TEST_NONCE_B64 = encodeBase64(new Uint8Array([11, 22, 33, 44, 55, 66, 77, 88, 99, 100, 111, 122]));

describe("Mnemo D1-Only Free-Tier Cloudflare Worker API", () => {
  let d1: InMemoryD1Database;
  let env: Env;
  const nowMs = 1_760_000_000_000;

  beforeEach(() => {
    resetRateLimitsForTests();
    resetJwksCacheForTests();
    d1 = new InMemoryD1Database();
    env = {
      MEMORY_DB: d1 as unknown as D1Database,
      ENVIRONMENT: "test",
      GOOGLE_WEB_CLIENT_ID: "mnemo-test-web-client.apps.googleusercontent.com",
      DEFAULT_ACCOUNT_QUOTA_BYTES: String(25 * 1024 * 1024),
      MAX_DATABASE_BUDGET_BYTES: String(400 * 1024 * 1024),
      MAX_SINGLE_ARCHIVE_BYTES: "262144",
      MAX_BATCH_ARCHIVE_ITEMS: "20",
      RATE_LIMIT_MAX_REQUESTS: "60",
      RATE_LIMIT_WINDOW_SECONDS: "60",
      SESSION_TTL_SECONDS: "3600",
      SESSION_SECRET: "test-session-secret-at-least-32-chars-long",
      OWNER_ID_SALT: "test-owner-salt-at-least-32-chars-long"
    };
  });

  async function authenticateAs(sub: string) {
    const expSec = Math.floor(nowMs / 1000) + 1800;
    const { token: idToken, jwk } = await createSignedGoogleIdToken(
      {
        iss: "https://accounts.google.com",
        aud: env.GOOGLE_WEB_CLIENT_ID,
        sub,
        exp: expSec,
        email_verified: true
      },
      `kid-${sub}`
    );
    const res = await handleRequest(
      new Request("https://mnemo.test/v1/auth/session", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ idToken })
      }),
      env,
      { fetchGoogleJwks: async () => ({ keys: [jwk] }), nowMs: () => nowMs }
    );
    assert.equal(res.status, 200);
    return (await res.json()) as { ownerId: string; sessionToken: string };
  }

  it("returns D1-only sanitized health response without secrets", async () => {
    const res = await handleRequest(new Request("https://mnemo.test/health"), env);
    assert.equal(res.status, 200);
    const json = (await res.json()) as {
      service: string;
      storageEngine: string;
      bindings: { d1: boolean; d1Connected: boolean; r2?: boolean };
    };
    assert.equal(json.service, "mnemo-cloud-api");
    assert.equal(json.storageEngine, "cloudflare-d1");
    assert.equal(json.bindings.d1, true);
    assert.equal(json.bindings.d1Connected, true);
    assert.equal("r2" in json.bindings, false);
  });

  it("rejects unauthenticated requests and wrong-audience Google ID tokens", async () => {
    const noAuth = await handleRequest(new Request("https://mnemo.test/v1/memories"), env);
    assert.equal(noAuth.status, 401);

    const { token: badAudToken, jwk } = await createSignedGoogleIdToken({
      iss: "https://accounts.google.com",
      aud: "wrong-client.apps.googleusercontent.com",
      sub: "google-sub-1",
      exp: Math.floor(nowMs / 1000) + 1800
    });
    const badRes = await handleRequest(
      new Request("https://mnemo.test/v1/auth/session", {
        method: "POST",
        body: JSON.stringify({ idToken: badAudToken })
      }),
      env,
      { fetchGoogleJwks: async () => ({ keys: [jwk] }), nowMs: () => nowMs }
    );
    assert.equal(badRes.status, 401);
  });

  it("rejects plaintext fields, missing nonce, tampered checksums, and >256KB payloads", async () => {
    const session = await authenticateAs("google-sub-user-a");
    const cipherBytes = new TextEncoder().encode("AES-GCM-CIPHERTEXT-SAMPLE");
    const validChecksum = await sha256Hex(cipherBytes);

    const plaintextAttempt = await handleRequest(
      new Request("https://mnemo.test/v1/memories/archive", {
        method: "POST",
        headers: { Authorization: `Bearer ${session.sessionToken}` },
        body: JSON.stringify({
          memoryId: "mem_note_001",
          title: "Forbidden plaintext",
          nonce: TEST_NONCE_B64,
          ciphertextBase64: encodeBase64(cipherBytes),
          ciphertextChecksum: validChecksum,
          encryptionVersion: 1
        })
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(plaintextAttempt.status, 400);

    const missingNonceAttempt = await handleRequest(
      new Request("https://mnemo.test/v1/memories/archive", {
        method: "POST",
        headers: { Authorization: `Bearer ${session.sessionToken}` },
        body: JSON.stringify({
          memoryId: "mem_note_001",
          ciphertextBase64: encodeBase64(cipherBytes),
          ciphertextChecksum: validChecksum,
          encryptionVersion: 1
        })
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(missingNonceAttempt.status, 400);

    const tamperAttempt = await handleRequest(
      new Request("https://mnemo.test/v1/memories/archive", {
        method: "POST",
        headers: { Authorization: `Bearer ${session.sessionToken}` },
        body: JSON.stringify({
          memoryId: "mem_note_001",
          nonce: TEST_NONCE_B64,
          ciphertextBase64: encodeBase64(cipherBytes),
          ciphertextChecksum: "0".repeat(64),
          encryptionVersion: 1
        })
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(tamperAttempt.status, 422);

    const oversized = new Uint8Array(262145).fill(7);
    const oversizedRes = await handleRequest(
      new Request("https://mnemo.test/v1/memories/archive", {
        method: "POST",
        headers: { Authorization: `Bearer ${session.sessionToken}` },
        body: JSON.stringify({
          memoryId: "mem_too_big",
          nonce: TEST_NONCE_B64,
          ciphertextBase64: encodeBase64(oversized),
          ciphertextChecksum: await sha256Hex(oversized),
          encryptionVersion: 1
        })
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(oversizedRes.status, 413);
    assert.equal(d1.archives.size, 0);
  });

  it("enforces per-user D1 quota and total DB ceiling cleanly", async () => {
    const tightEnv: Env = {
      ...env,
      DEFAULT_ACCOUNT_QUOTA_BYTES: String(64 * 1024),
      MAX_DATABASE_BUDGET_BYTES: String(1024 * 1024)
    };
    const user = await authenticateAs("google-sub-quota");
    const bigValid = new Uint8Array(70_000).fill(5);
    const res = await handleRequest(
      new Request("https://mnemo.test/v1/memories/archive", {
        method: "POST",
        headers: { Authorization: `Bearer ${user.sessionToken}` },
        body: JSON.stringify({
          memoryId: "mem_quota_hit",
          nonce: TEST_NONCE_B64,
          ciphertextBase64: encodeBase64(bigValid),
          ciphertextChecksum: await sha256Hex(bigValid),
          encryptionVersion: 1
        })
      }),
      tightEnv,
      { nowMs: () => nowMs }
    );
    assert.equal(res.status, 507);
  });

  it("stores encrypted BLOB in D1, prevents duplicates, enforces multi-user isolation & supports read-back/delete", async () => {
    const userA = await authenticateAs("google-sub-user-a");
    const userB = await authenticateAs("google-sub-user-b");
    assert.notEqual(userA.ownerId, userB.ownerId);

    const payloadBytes = new Uint8Array([1, 2, 3, 4, 9, 8, 7, 6, 42, 99]);
    const checksum = await sha256Hex(payloadBytes);
    const body = JSON.stringify({
      memoryId: "mem_study_001",
      nonce: TEST_NONCE_B64,
      ciphertextBase64: encodeBase64(payloadBytes),
      ciphertextChecksum: checksum,
      encryptionVersion: 1,
      idempotencyKey: "idem-study-001"
    });

    const upload1 = await handleRequest(
      new Request("https://mnemo.test/v1/memories/archive", {
        method: "POST",
        headers: { Authorization: `Bearer ${userA.sessionToken}` },
        body
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(upload1.status, 201);
    const storedRow = d1.archives.get(`${userA.ownerId}:mem_study_001`);
    assert.ok(storedRow);
    assert.equal(storedRow.nonce, TEST_NONCE_B64);

    const upload2 = await handleRequest(
      new Request("https://mnemo.test/v1/memories/archive", {
        method: "POST",
        headers: { Authorization: `Bearer ${userA.sessionToken}` },
        body
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(upload2.status, 200);
    assert.equal(((await upload2.json()) as { deduplicated: boolean }).deduplicated, true);

    const getA = await handleRequest(
      new Request("https://mnemo.test/v1/memories/mem_study_001", {
        headers: { Authorization: `Bearer ${userA.sessionToken}` }
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(getA.status, 200);
    const getJson = (await getA.json()) as {
      storageEngine: string;
      nonce: string;
      ciphertextBase64: string;
      ciphertextChecksum: string;
    };
    assert.equal(getJson.storageEngine, "cloudflare-d1");
    assert.equal(getJson.nonce, TEST_NONCE_B64);
    assert.equal(getJson.ciphertextChecksum, checksum);
    assert.equal(getJson.ciphertextBase64, encodeBase64(payloadBytes));

    const getB = await handleRequest(
      new Request("https://mnemo.test/v1/memories/mem_study_001", {
        headers: { Authorization: `Bearer ${userB.sessionToken}` }
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(getB.status, 404);

    const delB = await handleRequest(
      new Request("https://mnemo.test/v1/memories/mem_study_001", {
        method: "DELETE",
        headers: { Authorization: `Bearer ${userB.sessionToken}` }
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(delB.status, 404);

    const usageA = await handleRequest(
      new Request("https://mnemo.test/v1/storage/usage", {
        headers: { Authorization: `Bearer ${userA.sessionToken}` }
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(((await usageA.json()) as { usedBytes: number; recordCount: number }).usedBytes, payloadBytes.byteLength);

    const delA = await handleRequest(
      new Request("https://mnemo.test/v1/memories/mem_study_001", {
        method: "DELETE",
        headers: { Authorization: `Bearer ${userA.sessionToken}` }
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(delA.status, 200);
    assert.equal(d1.archives.has(`${userA.ownerId}:mem_study_001`), false);
  });

  it("handles batch uploads, path-traversal blocking and sync status", async () => {
    const session = await authenticateAs("google-sub-batch");
    const smallPayload = new TextEncoder().encode("ENCRYPTED-STUDY-NOTE-1");
    const checksum = await sha256Hex(smallPayload);

    const batchRes = await handleRequest(
      new Request("https://mnemo.test/v1/memories/archive/batch", {
        method: "POST",
        headers: { Authorization: `Bearer ${session.sessionToken}` },
        body: JSON.stringify({
          items: [
            {
              memoryId: "mem_batch_001",
              nonce: TEST_NONCE_B64,
              ciphertextBase64: encodeBase64(smallPayload),
              ciphertextChecksum: checksum,
              encryptionVersion: 1
            },
            {
              memoryId: "mem_batch_002",
              nonce: TEST_NONCE_B64,
              ciphertextBase64: encodeBase64(smallPayload),
              ciphertextChecksum: checksum,
              encryptionVersion: 1
            }
          ]
        })
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(batchRes.status, 200);
    const batchJson = (await batchRes.json()) as { uploadedCount: number; failedCount: number };
    assert.equal(batchJson.uploadedCount, 2);
    assert.equal(batchJson.failedCount, 0);

    const syncRes = await handleRequest(
      new Request("https://mnemo.test/v1/sync/status", {
        headers: { Authorization: `Bearer ${session.sessionToken}` }
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(syncRes.status, 200);
    const syncJson = (await syncRes.json()) as { committedCount: number; pendingCount: number };
    assert.equal(syncJson.committedCount, 2);
    assert.equal(syncJson.pendingCount, 0);

    const traversal = await handleRequest(
      new Request("https://mnemo.test/v1/memories/..%2Fother%2Fmem_01", {
        headers: { Authorization: `Bearer ${session.sessionToken}` }
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(traversal.status, 404);
  });

  it("handles empty telemetry cleanly, ingests deduplicated events, computes exact metrics/P95/heartbeats & serves dark dashboard", async () => {
    const emptyRes = await handleRequest(
      new Request("https://mnemo.test/api/observability/metrics?window=15m"),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(emptyRes.status, 200);
    const emptyMetrics = (await emptyRes.json()) as { hasData: boolean; totalRequests: number; activeDevicesCount: number };
    assert.equal(emptyMetrics.hasData, false);
    assert.equal(emptyMetrics.totalRequests, 0);
    assert.equal(emptyMetrics.activeDevicesCount, 0);

    const hbRes = await handleRequest(
      new Request("https://mnemo.test/api/telemetry/heartbeat", {
        method: "POST",
        body: JSON.stringify({ deviceId: "dev_anon_01", sessionId: "sess_01", appFlavor: "hybrid", networkStatus: "ONLINE_WIFI" })
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(hbRes.status, 200);
    assert.equal(((await hbRes.json()) as { activeDevicesCount: number }).activeDevicesCount, 1);

    const secretReject = await handleRequest(
      new Request("https://mnemo.test/api/telemetry/events", {
        method: "POST",
        body: JSON.stringify({
          events: [
            {
              eventId: "ev_bad",
              deviceId: "dev_anon_01",
              sessionId: "sess_01",
              operationName: "VOICE_RECORD",
              eventType: "LOCAL_OPERATION",
              startedAt: nowMs - 100,
              completedAt: nowMs,
              durationMs: 100,
              success: true,
              transcript: "Secret user phrase"
            }
          ]
        })
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(secretReject.status, 400);

    const batchEvents = [
      {
        eventId: "ev_1",
        deviceId: "dev_anon_01",
        sessionId: "sess_01",
        operationName: "ELEVENLABS_TTS",
        eventType: "HTTP_REQUEST",
        startedAt: nowMs - 5000,
        completedAt: nowMs - 4800,
        durationMs: 200,
        success: true,
        httpStatus: 200,
        networkStatus: "ONLINE_WIFI",
        appFlavor: "hybrid"
      },
      {
        eventId: "ev_2",
        deviceId: "dev_anon_01",
        sessionId: "sess_01",
        operationName: "CLOUD_SYNC",
        eventType: "HTTP_REQUEST",
        startedAt: nowMs - 3000,
        completedAt: nowMs - 2000,
        durationMs: 1000,
        success: false,
        httpStatus: 503,
        errorCategory: "HTTP_503",
        networkStatus: "ONLINE_WIFI",
        appFlavor: "hybrid"
      },
      {
        eventId: "ev_3",
        deviceId: "dev_anon_01",
        sessionId: "sess_01",
        operationName: "STT_OFFLINE_VOSK",
        eventType: "LOCAL_OPERATION",
        startedAt: nowMs - 1500,
        completedAt: nowMs - 1400,
        durationMs: 100,
        success: true,
        networkStatus: "OFFLINE",
        appFlavor: "offline"
      },
      {
        eventId: "ev_1",
        deviceId: "dev_anon_01",
        sessionId: "sess_01",
        operationName: "ELEVENLABS_TTS",
        eventType: "HTTP_REQUEST",
        startedAt: nowMs - 5000,
        completedAt: nowMs - 4800,
        durationMs: 200,
        success: true,
        httpStatus: 200,
        networkStatus: "ONLINE_WIFI",
        appFlavor: "hybrid"
      },
      {
        eventId: "ev_ignore_tele",
        deviceId: "dev_anon_01",
        sessionId: "sess_01",
        operationName: "TELEMETRY_FLUSH",
        eventType: "HTTP_REQUEST",
        startedAt: nowMs - 500,
        completedAt: nowMs - 450,
        durationMs: 50,
        success: true,
        httpStatus: 202
      }
    ];
    const ingestRes = await handleRequest(
      new Request("https://mnemo.test/api/telemetry/events", {
        method: "POST",
        body: JSON.stringify({ events: batchEvents })
      }),
      env,
      { nowMs: () => nowMs }
    );
    assert.equal(ingestRes.status, 202);
    const ingestJson = (await ingestRes.json()) as { accepted: number; ignored: number };
    assert.equal(ingestJson.ignored, 1);

    const metricsRes = await handleRequest(
      new Request("https://mnemo.test/api/observability/metrics?window=1m"),
      env,
      { nowMs: () => nowMs }
    );
    const m = (await metricsRes.json()) as {
      totalRequests: number;
      httpTotalRequests: number;
      successfulRequests: number;
      failedRequests: number;
      p95LatencyMs: number;
      activeDevicesCount: number;
      localOperationsCount: number;
    };
    assert.equal(m.totalRequests, 3);
    assert.equal(m.httpTotalRequests, 2);
    assert.equal(m.localOperationsCount, 1);
    assert.equal(m.successfulRequests, 2);
    assert.equal(m.failedRequests, 1);
    assert.equal(m.p95LatencyMs, 1000);
    assert.equal(m.activeDevicesCount, 1);

    const dashRes = await handleRequest(new Request("https://mnemo.test/dashboard"), env);
    assert.equal(dashRes.status, 200);
    const html = await dashRes.text();
    assert.match(html, /Mnemo Observability — Aggregate Intelligence/);
  });
});
