const SAFE_ID_REGEX = /^[A-Za-z0-9_-]{8,96}$/;
const SHA256_HEX_REGEX = /^[a-f0-9]{64}$/;

const FORBIDDEN_PLAINTEXT_KEYS = new Set([
  "title",
  "content",
  "plaintext",
  "text",
  "body",
  "email",
  "subject",
  "personname",
  "person_name",
  "keywords",
  "description",
  "decryptionkey",
  "decryption_key",
  "key"
]);

export class ApiError extends Error {
  public readonly status: number;
  public readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

export const SECURITY_HEADERS: Record<string, string> = {
  "X-Content-Type-Options": "nosniff",
  "X-Frame-Options": "DENY",
  "Referrer-Policy": "no-referrer",
  "Cache-Control": "no-store, no-cache, must-revalidate",
  "Strict-Transport-Security": "max-age=31536000; includeSubDomains"
};

export function jsonResponse(
  body: unknown,
  status = 200,
  extraHeaders: Record<string, string> = {}
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...SECURITY_HEADERS,
      ...extraHeaders
    }
  });
}

export function errorResponse(err: unknown): Response {
  if (err instanceof ApiError) {
    return jsonResponse(
      { error: { code: err.code, message: err.message } },
      err.status
    );
  }
  return jsonResponse(
    { error: { code: "INTERNAL_ERROR", message: "Request could not be completed." } },
    500
  );
}

export function validateMemoryId(rawId: string): string {
  const id = rawId.trim();
  if (!SAFE_ID_REGEX.test(id)) {
    throw new ApiError(400, "INVALID_MEMORY_ID", "memoryId must be 8-96 characters of [A-Za-z0-9_-].");
  }
  return id;
}

export function buildOpaqueObjectKey(ownerId: string, memoryId: string): string {
  if (!/^acct_[a-f0-9]{32}$/.test(ownerId)) {
    throw new ApiError(401, "INVALID_OWNER", "Authenticated account identity is malformed.");
  }
  const safeMemoryId = validateMemoryId(memoryId);
  return `accounts/${ownerId}/memories/${safeMemoryId}.enc`;
}

export function rejectForbiddenPlaintextKeys(obj: Record<string, unknown>): void {
  for (const rawKey of Object.keys(obj)) {
    if (FORBIDDEN_PLAINTEXT_KEYS.has(rawKey.toLowerCase())) {
      throw new ApiError(
        400,
        "PLAINTEXT_FORBIDDEN",
        `Zero-plaintext policy violation: field '${rawKey}' must not be uploaded to Cloudflare.`
      );
    }
  }
}

export function normalizeSha256Hex(raw: unknown): string {
  if (typeof raw !== "string") {
    throw new ApiError(400, "INVALID_CHECKSUM", "ciphertextChecksum must be a 64-char hex SHA-256 string.");
  }
  const normalized = raw.trim().toLowerCase();
  if (!SHA256_HEX_REGEX.test(normalized)) {
    throw new ApiError(400, "INVALID_CHECKSUM", "ciphertextChecksum must be a 64-char hex SHA-256 string.");
  }
  return normalized;
}

export function decodeBase64Strict(base64: unknown): Uint8Array {
  if (typeof base64 !== "string" || base64.trim().length === 0) {
    throw new ApiError(400, "INVALID_CIPHERTEXT", "ciphertextBase64 must be a non-empty base64 string.");
  }
  const clean = base64.trim();
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(clean) || clean.length % 4 !== 0) {
    throw new ApiError(400, "INVALID_CIPHERTEXT", "ciphertextBase64 is not valid standard base64.");
  }
  try {
    const binary = atob(clean);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) {
      bytes[i] = binary.charCodeAt(i);
    }
    return bytes;
  } catch {
    throw new ApiError(400, "INVALID_CIPHERTEXT", "Failed to decode ciphertextBase64.");
  }
}

export function encodeBase64(bytes: Uint8Array): string {
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    const slice = bytes.subarray(i, Math.min(i + chunkSize, bytes.length));
    binary += String.fromCharCode(...slice);
  }
  return btoa(binary);
}

export async function sha256Hex(bytes: Uint8Array): Promise<string> {
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  const digest = await crypto.subtle.digest("SHA-256", copy.buffer);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

export async function readBoundedJson(request: Request, maxBodyBytes: number): Promise<unknown> {
  const contentLength = Number(request.headers.get("Content-Length") ?? "0");
  if (Number.isFinite(contentLength) && contentLength > maxBodyBytes) {
    throw new ApiError(413, "PAYLOAD_TOO_LARGE", `Request body exceeds maximum limit of ${maxBodyBytes} bytes.`);
  }
  const rawBuffer = await request.arrayBuffer();
  if (rawBuffer.byteLength > maxBodyBytes) {
    throw new ApiError(413, "PAYLOAD_TOO_LARGE", `Request body exceeds maximum limit of ${maxBodyBytes} bytes.`);
  }
  if (rawBuffer.byteLength === 0) {
    throw new ApiError(400, "EMPTY_BODY", "JSON request body is required.");
  }
  try {
    const text = new TextDecoder("utf-8", { fatal: true, ignoreBOM: false }).decode(rawBuffer);
    return JSON.parse(text);
  } catch {
    throw new ApiError(400, "INVALID_JSON", "Malformed JSON request body.");
  }
}
