import type { Env } from "../types/env.ts";
import type {
  ArchiveDownloadDto,
  ArchiveSummaryDto,
  ArchiveUploadPayload,
  EncryptedArchiveRow,
  EncryptedArchiveSummaryRow,
  UserQuotaRow
} from "../types/models.ts";
import {
  ApiError,
  decodeBase64Strict,
  encodeBase64,
  normalizeSha256Hex,
  rejectForbiddenPlaintextKeys,
  sha256Hex,
  validateMemoryId
} from "../security/validation.ts";

function buildD1ObjectKey(ownerId: string, memoryId: string): string {
  return `d1://mnemo-metadata/${ownerId}/${memoryId}`;
}

function toDto(row: EncryptedArchiveSummaryRow): ArchiveSummaryDto {
  return {
    memoryId: row.memory_id,
    objectKey: buildD1ObjectKey(row.owner_id, row.memory_id),
    storageEngine: "cloudflare-d1",
    nonce: row.nonce,
    ciphertextSize: row.payload_size,
    ciphertextChecksum: row.checksum,
    encryptionVersion: row.encryption_version,
    archivedAt: row.archived_at,
    syncStatus: row.sync_status,
    createdAt: row.created_at,
    updatedAt: row.updated_at
  };
}

function toBinaryUint8Array(raw: unknown): Uint8Array {
  if (raw instanceof Uint8Array) {
    return raw;
  }
  if (raw instanceof ArrayBuffer) {
    return new Uint8Array(raw);
  }
  if (ArrayBuffer.isView(raw)) {
    return new Uint8Array(raw.buffer, raw.byteOffset, raw.byteLength);
  }
  if (Array.isArray(raw)) {
    return Uint8Array.from(raw.map((v) => Number(v) & 0xff));
  }
  throw new ApiError(500, "D1_BLOB_INVALID", "Stored encrypted payload has invalid BLOB representation.");
}

export class ArchiveService {
  private readonly env: Env;
  private readonly nowMs: () => number;

  constructor(env: Env, nowMs: () => number = Date.now) {
    this.env = env;
    this.nowMs = nowMs;
  }

  private defaultQuotaBytes(): number {
    return Math.max(64 * 1024, Number(this.env.DEFAULT_ACCOUNT_QUOTA_BYTES ?? "26214400") || 26214400);
  }

  private maxSingleBytes(): number {
    return Math.max(1024, Math.min(1048576, Number(this.env.MAX_SINGLE_ARCHIVE_BYTES ?? "262144") || 262144));
  }

  private maxDatabaseBudgetBytes(): number {
    return Math.max(1024 * 1024, Number(this.env.MAX_DATABASE_BUDGET_BYTES ?? "419430400") || 419430400);
  }

  async ensureQuotaRow(ownerId: string): Promise<UserQuotaRow> {
    const now = this.nowMs();
    const defaultQuota = this.defaultQuotaBytes();
    await this.env.MEMORY_DB.prepare(
      `INSERT OR IGNORE INTO users_quota (owner_id, used_bytes, quota_bytes, record_count, updated_at)
       VALUES (?, 0, ?, 0, ?)`
    )
      .bind(ownerId, defaultQuota, now)
      .run();

    const row = await this.env.MEMORY_DB.prepare(
      `SELECT owner_id, used_bytes, quota_bytes, record_count, updated_at
       FROM users_quota WHERE owner_id = ?`
    )
      .bind(ownerId)
      .first<UserQuotaRow>();

    if (!row) {
      throw new ApiError(500, "QUOTA_INIT_FAILED", "Unable to read account quota row.");
    }
    return row;
  }

  validateUploadPayload(raw: unknown): ArchiveUploadPayload {
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
      throw new ApiError(400, "INVALID_PAYLOAD", "Archive payload must be a JSON object.");
    }
    const obj = raw as Record<string, unknown>;
    rejectForbiddenPlaintextKeys(obj);

    const memoryId = validateMemoryId(typeof obj.memoryId === "string" ? obj.memoryId : "");
    const ciphertextBase64 = typeof obj.ciphertextBase64 === "string" ? obj.ciphertextBase64 : "";
    const rawNonce = typeof obj.nonce === "string" ? obj.nonce.trim() : "";
    if (!rawNonce || rawNonce.length > 64) {
      throw new ApiError(400, "INVALID_NONCE", "nonce must be a valid non-empty base64 AES-GCM IV.");
    }
    const decodedNonce = decodeBase64Strict(rawNonce);
    if (decodedNonce.byteLength < 8 || decodedNonce.byteLength > 32) {
      throw new ApiError(400, "INVALID_NONCE", "nonce must decode to an 8-32 byte GCM IV.");
    }

    const ciphertextChecksum = normalizeSha256Hex(obj.ciphertextChecksum);
    const encryptionVersion = Number(obj.encryptionVersion ?? 0);
    if (!Number.isInteger(encryptionVersion) || encryptionVersion < 1 || encryptionVersion > 16) {
      throw new ApiError(400, "INVALID_ENCRYPTION_VERSION", "Unsupported ciphertext encryptionVersion.");
    }
    const idempotencyKey =
      typeof obj.idempotencyKey === "string" && obj.idempotencyKey.trim().length > 0
        ? obj.idempotencyKey.trim().slice(0, 96)
        : undefined;
    const clientCreatedAt =
      typeof obj.clientCreatedAt === "number" && Number.isFinite(obj.clientCreatedAt) && obj.clientCreatedAt > 0
        ? Math.floor(obj.clientCreatedAt)
        : undefined;

    return {
      memoryId,
      ciphertextBase64,
      nonce: rawNonce,
      ciphertextChecksum,
      encryptionVersion,
      idempotencyKey,
      clientCreatedAt
    };
  }

  async archiveSingle(ownerId: string, rawPayload: unknown): Promise<{ item: ArchiveSummaryDto; deduplicated: boolean }> {
    const payload = this.validateUploadPayload(rawPayload);
    const cipherBytes = decodeBase64Strict(payload.ciphertextBase64);
    const maxBytes = this.maxSingleBytes();
    if (cipherBytes.byteLength === 0 || cipherBytes.byteLength > maxBytes) {
      throw new ApiError(
        413,
        "CIPHERTEXT_SIZE_INVALID",
        `Ciphertext payload (${cipherBytes.byteLength} bytes) exceeds free-tier D1 limit of ${maxBytes} bytes.`
      );
    }

    const actualChecksum = await sha256Hex(cipherBytes);
    if (actualChecksum !== payload.ciphertextChecksum) {
      throw new ApiError(
        422,
        "CHECKSUM_MISMATCH",
        "Ciphertext SHA-256 digest does not match declared ciphertextChecksum."
      );
    }

    // Check duplicate / idempotency before quota checks or writes
    const existingById = await this.env.MEMORY_DB.prepare(
      `SELECT memory_id, owner_id, nonce, encryption_version, checksum, payload_size,
              idempotency_key, sync_status, archived_at, created_at, updated_at
       FROM encrypted_archives WHERE owner_id = ? AND memory_id = ?`
    )
      .bind(ownerId, payload.memoryId)
      .first<EncryptedArchiveSummaryRow>();

    if (
      existingById &&
      existingById.sync_status === "COMMITTED" &&
      existingById.checksum === actualChecksum &&
      existingById.payload_size === cipherBytes.byteLength
    ) {
      return { item: toDto(existingById), deduplicated: true };
    }

    if (payload.idempotencyKey) {
      const existingByIdemp = await this.env.MEMORY_DB.prepare(
        `SELECT memory_id, owner_id, nonce, encryption_version, checksum, payload_size,
                idempotency_key, sync_status, archived_at, created_at, updated_at
         FROM encrypted_archives WHERE owner_id = ? AND idempotency_key = ?`
      )
        .bind(ownerId, payload.idempotencyKey)
        .first<EncryptedArchiveSummaryRow>();

      if (
        existingByIdemp &&
        existingByIdemp.sync_status === "COMMITTED" &&
        existingByIdemp.memory_id === payload.memoryId &&
        existingByIdemp.checksum === actualChecksum
      ) {
        return { item: toDto(existingByIdemp), deduplicated: true };
      }
    }

    const quota = await this.ensureQuotaRow(ownerId);
    const previousSize = existingById?.sync_status === "COMMITTED" ? existingById.payload_size : 0;
    const projectedOwnerBytes = quota.used_bytes - previousSize + cipherBytes.byteLength;
    if (projectedOwnerBytes > quota.quota_bytes) {
      throw new ApiError(
        507,
        "QUOTA_EXCEEDED",
        `Account D1 archive quota (${quota.quota_bytes} bytes) reached. Delete old archives or reduce payload count.`
      );
    }

    const dbTotalRow = await this.env.MEMORY_DB.prepare(
      `SELECT COALESCE(SUM(payload_size), 0) AS total_bytes FROM encrypted_archives WHERE sync_status = 'COMMITTED'`
    ).first<{ total_bytes: number }>();
    const totalDbBytes = Number(dbTotalRow?.total_bytes ?? 0);
    const maxDbBudget = this.maxDatabaseBudgetBytes();
    if (totalDbBytes - previousSize + cipherBytes.byteLength > maxDbBudget) {
      throw new ApiError(
        507,
        "D1_BUDGET_EXCEEDED",
        `D1 database budget (${maxDbBudget} bytes) reached cleanly below the 500 MB free limit.`
      );
    }

    const now = this.nowMs();
    const createdAt = payload.clientCreatedAt ?? existingById?.created_at ?? now;

    try {
      await this.env.MEMORY_DB.prepare(
        `INSERT INTO encrypted_archives (
           memory_id, owner_id, encrypted_payload, nonce, encryption_version,
           checksum, payload_size, idempotency_key, sync_status, archived_at, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'COMMITTED', ?, ?, ?)
         ON CONFLICT(owner_id, memory_id) DO UPDATE SET
           encrypted_payload = excluded.encrypted_payload,
           nonce = excluded.nonce,
           encryption_version = excluded.encryption_version,
           checksum = excluded.checksum,
           payload_size = excluded.payload_size,
           idempotency_key = excluded.idempotency_key,
           sync_status = 'COMMITTED',
           archived_at = excluded.archived_at,
           updated_at = excluded.updated_at`
      )
        .bind(
          payload.memoryId,
          ownerId,
          cipherBytes,
          payload.nonce,
          payload.encryptionVersion,
          actualChecksum,
          cipherBytes.byteLength,
          payload.idempotencyKey ?? null,
          now,
          createdAt,
          now
        )
        .run();

      // Immediate read-back BLOB checksum verification before returning COMMITTED
      const committed = await this.env.MEMORY_DB.prepare(
        `SELECT memory_id, owner_id, encrypted_payload, nonce, encryption_version, checksum,
                payload_size, idempotency_key, sync_status, archived_at, created_at, updated_at
         FROM encrypted_archives WHERE owner_id = ? AND memory_id = ?`
      )
        .bind(ownerId, payload.memoryId)
        .first<EncryptedArchiveRow>();

      if (!committed) {
        throw new Error("Committed D1 archive row missing after insert");
      }

      const storedBytes = toBinaryUint8Array(committed.encrypted_payload);
      const readBackChecksum = await sha256Hex(storedBytes);
      if (storedBytes.byteLength !== cipherBytes.byteLength || readBackChecksum !== actualChecksum) {
        throw new Error("D1 read-back BLOB checksum mismatch");
      }

      await this.recomputeOwnerQuota(ownerId, now);
      return { item: toDto(committed), deduplicated: false };
    } catch (err) {
      await this.env.MEMORY_DB.prepare(
        `UPDATE encrypted_archives SET sync_status = 'FAILED', updated_at = ?
         WHERE owner_id = ? AND memory_id = ?`
      )
        .bind(this.nowMs(), ownerId, payload.memoryId)
        .run()
        .catch(() => undefined);

      if (err instanceof ApiError) throw err;
      throw new ApiError(500, "ARCHIVE_COMMIT_FAILED", "Failed to atomically store and verify encrypted archive in D1.");
    }
  }

  async listArchives(
    ownerId: string,
    limit: number,
    offset: number,
    archivedAfter?: number
  ): Promise<{ items: ArchiveSummaryDto[]; totalCommitted: number; nextOffset: number | null }> {
    const safeLimit = Math.max(1, Math.min(100, limit));
    const safeOffset = Math.max(0, offset);
    const minArchivedAt = archivedAfter ?? 0;

    const { results } = await this.env.MEMORY_DB.prepare(
      `SELECT memory_id, owner_id, nonce, encryption_version, checksum, payload_size,
              idempotency_key, sync_status, archived_at, created_at, updated_at
       FROM encrypted_archives
       WHERE owner_id = ? AND sync_status = 'COMMITTED' AND archived_at >= ?
       ORDER BY archived_at DESC, memory_id ASC
       LIMIT ? OFFSET ?`
    )
      .bind(ownerId, minArchivedAt, safeLimit, safeOffset)
      .all<EncryptedArchiveSummaryRow>();

    const countRow = await this.env.MEMORY_DB.prepare(
      `SELECT COUNT(*) AS cnt FROM encrypted_archives
       WHERE owner_id = ? AND sync_status = 'COMMITTED' AND archived_at >= ?`
    )
      .bind(ownerId, minArchivedAt)
      .first<{ cnt: number }>();

    const totalCommitted = Number(countRow?.cnt ?? 0);
    const items = (results ?? []).map(toDto);
    const nextOffset = safeOffset + items.length < totalCommitted ? safeOffset + items.length : null;
    return { items, totalCommitted, nextOffset };
  }

  async getArchive(ownerId: string, rawMemoryId: string): Promise<ArchiveDownloadDto> {
    const memoryId = validateMemoryId(rawMemoryId);
    const row = await this.env.MEMORY_DB.prepare(
      `SELECT memory_id, owner_id, encrypted_payload, nonce, encryption_version, checksum,
              payload_size, idempotency_key, sync_status, archived_at, created_at, updated_at
       FROM encrypted_archives WHERE owner_id = ? AND memory_id = ?`
    )
      .bind(ownerId, memoryId)
      .first<EncryptedArchiveRow>();

    if (!row || row.sync_status !== "COMMITTED") {
      throw new ApiError(404, "NOT_FOUND", "Archived memory record not found for current account.");
    }

    const bytes = toBinaryUint8Array(row.encrypted_payload);
    const actualChecksum = await sha256Hex(bytes);
    if (actualChecksum !== row.checksum || bytes.byteLength !== row.payload_size) {
      throw new ApiError(500, "INTEGRITY_MISMATCH", "Stored D1 encrypted payload integrity check failed.");
    }

    return {
      ...toDto(row),
      ciphertextBase64: encodeBase64(bytes)
    };
  }

  async deleteArchive(ownerId: string, rawMemoryId: string): Promise<boolean> {
    const memoryId = validateMemoryId(rawMemoryId);
    const row = await this.env.MEMORY_DB.prepare(
      `SELECT memory_id, owner_id FROM encrypted_archives WHERE owner_id = ? AND memory_id = ?`
    )
      .bind(ownerId, memoryId)
      .first<{ memory_id: string; owner_id: string }>();

    if (!row) {
      throw new ApiError(404, "NOT_FOUND", "Archived memory record not found for current account.");
    }

    await this.env.MEMORY_DB.prepare(
      `DELETE FROM encrypted_archives WHERE owner_id = ? AND memory_id = ?`
    )
      .bind(ownerId, memoryId)
      .run();

    await this.recomputeOwnerQuota(ownerId, this.nowMs());
    return true;
  }

  async getSyncStatus(ownerId: string): Promise<{
    ownerId: string;
    committedCount: number;
    pendingCount: number;
    failedCount: number;
    lastArchivedAt: number | null;
  }> {
    const rows = await this.env.MEMORY_DB.prepare(
      `SELECT
         SUM(CASE WHEN sync_status = 'COMMITTED' THEN 1 ELSE 0 END) AS committed_cnt,
         SUM(CASE WHEN sync_status = 'PENDING' THEN 1 ELSE 0 END) AS pending_cnt,
         SUM(CASE WHEN sync_status = 'FAILED' THEN 1 ELSE 0 END) AS failed_cnt,
         MAX(CASE WHEN sync_status = 'COMMITTED' THEN archived_at ELSE NULL END) AS last_archived_at
       FROM encrypted_archives
       WHERE owner_id = ?`
    )
      .bind(ownerId)
      .first<{
        committed_cnt: number | null;
        pending_cnt: number | null;
        failed_cnt: number | null;
        last_archived_at: number | null;
      }>();

    return {
      ownerId,
      committedCount: Number(rows?.committed_cnt ?? 0),
      pendingCount: Number(rows?.pending_cnt ?? 0),
      failedCount: Number(rows?.failed_cnt ?? 0),
      lastArchivedAt: rows?.last_archived_at ?? null
    };
  }

  async getStorageUsage(ownerId: string): Promise<{
    ownerId: string;
    usedBytes: number;
    quotaBytes: number;
    recordCount: number;
    usagePercent: number;
    nearQuotaWarning: boolean;
  }> {
    const quota = await this.ensureQuotaRow(ownerId);
    const pct = quota.quota_bytes > 0 ? Math.min(100, Number(((quota.used_bytes / quota.quota_bytes) * 100).toFixed(2))) : 0;
    return {
      ownerId,
      usedBytes: quota.used_bytes,
      quotaBytes: quota.quota_bytes,
      recordCount: quota.record_count,
      usagePercent: pct,
      nearQuotaWarning: pct >= 80
    };
  }

  private async recomputeOwnerQuota(ownerId: string, now: number): Promise<void> {
    await this.ensureQuotaRow(ownerId);
    const agg = await this.env.MEMORY_DB.prepare(
      `SELECT COALESCE(SUM(payload_size), 0) AS total_bytes, COUNT(*) AS total_cnt
       FROM encrypted_archives WHERE owner_id = ? AND sync_status = 'COMMITTED'`
    )
      .bind(ownerId)
      .first<{ total_bytes: number; total_cnt: number }>();

    await this.env.MEMORY_DB.prepare(
      `UPDATE users_quota SET used_bytes = ?, record_count = ?, updated_at = ?
       WHERE owner_id = ?`
    )
      .bind(Number(agg?.total_bytes ?? 0), Number(agg?.total_cnt ?? 0), now, ownerId)
      .run();
  }
}
