export type D1SyncStatus = "PENDING" | "COMMITTED" | "FAILED";

export interface EncryptedArchiveRow {
  memory_id: string;
  owner_id: string;
  encrypted_payload: Uint8Array | ArrayBuffer | number[];
  nonce: string;
  encryption_version: number;
  checksum: string;
  payload_size: number;
  idempotency_key: string | null;
  sync_status: D1SyncStatus;
  archived_at: number;
  created_at: number;
  updated_at: number;
}

export type EncryptedArchiveSummaryRow = Omit<EncryptedArchiveRow, "encrypted_payload">;

export interface UserQuotaRow {
  owner_id: string;
  used_bytes: number;
  quota_bytes: number;
  record_count: number;
  updated_at: number;
}

export interface ArchiveUploadPayload {
  memoryId: string;
  ciphertextBase64: string;
  nonce: string;
  ciphertextChecksum: string;
  encryptionVersion: number;
  idempotencyKey?: string;
  clientCreatedAt?: number;
}

export interface BatchArchiveUploadRequest {
  items: ArchiveUploadPayload[];
}

export interface ArchiveSummaryDto {
  memoryId: string;
  objectKey: string;
  storageEngine: "cloudflare-d1";
  nonce: string;
  ciphertextSize: number;
  ciphertextChecksum: string;
  encryptionVersion: number;
  archivedAt: number;
  syncStatus: D1SyncStatus;
  createdAt: number;
  updatedAt: number;
}

export interface ArchiveDownloadDto extends ArchiveSummaryDto {
  ciphertextBase64: string;
}
