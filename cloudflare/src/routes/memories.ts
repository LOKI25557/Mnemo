import type { Env } from "../types/env.ts";
import { ArchiveService } from "../services/archiveService.ts";
import { ApiError, jsonResponse, readBoundedJson } from "../security/validation.ts";

export async function handleArchiveSingle(
  request: Request,
  ownerId: string,
  service: ArchiveService,
  env: Env
): Promise<Response> {
  const maxBytes = Number(env.MAX_SINGLE_ARCHIVE_BYTES ?? "262144") || 262144;
  const maxBodyBytes = Math.ceil((maxBytes * 4) / 3) + 16 * 1024;
  const body = await readBoundedJson(request, maxBodyBytes);
  const result = await service.archiveSingle(ownerId, body);
  return jsonResponse(result, result.deduplicated ? 200 : 201);
}

export async function handleArchiveBatch(
  request: Request,
  ownerId: string,
  service: ArchiveService,
  env: Env
): Promise<Response> {
  const maxBatchItems = Math.max(1, Math.min(25, Number(env.MAX_BATCH_ARCHIVE_ITEMS ?? "20") || 20));
  const body = await readBoundedJson(request, 2 * 1024 * 1024);
  if (!body || typeof body !== "object" || Array.isArray(body)) {
    throw new ApiError(400, "INVALID_BODY", "Expected JSON object with items array.");
  }
  const rawItems = (body as Record<string, unknown>).items;
  if (!Array.isArray(rawItems) || rawItems.length === 0) {
    throw new ApiError(400, "EMPTY_BATCH", "Batch items array must contain at least one archive record.");
  }
  if (rawItems.length > maxBatchItems) {
    throw new ApiError(413, "BATCH_TOO_LARGE", `Batch size exceeds maximum limit of ${maxBatchItems} records.`);
  }

  const results: Array<{
    memoryId: string;
    status: "UPLOADED" | "DEDUPLICATED" | "FAILED";
    errorCode?: string;
    item?: unknown;
  }> = [];

  for (const rawItem of rawItems) {
    if (request.signal.aborted) {
      throw new ApiError(499, "CLIENT_CANCELLED", "Batch upload aborted by client.");
    }
    const candidateId =
      rawItem && typeof rawItem === "object" && !Array.isArray(rawItem) && typeof (rawItem as Record<string, unknown>).memoryId === "string"
        ? ((rawItem as Record<string, unknown>).memoryId as string)
        : "unknown";
    try {
      const res = await service.archiveSingle(ownerId, rawItem);
      results.push({
        memoryId: res.item.memoryId,
        status: res.deduplicated ? "DEDUPLICATED" : "UPLOADED",
        item: res.item
      });
    } catch (err) {
      const code = err instanceof ApiError ? err.code : "ITEM_FAILED";
      results.push({
        memoryId: candidateId,
        status: "FAILED",
        errorCode: code
      });
    }
  }

  const uploadedCount = results.filter((r) => r.status === "UPLOADED" || r.status === "DEDUPLICATED").length;
  const failedCount = results.length - uploadedCount;
  return jsonResponse({
    attemptedCount: results.length,
    uploadedCount,
    failedCount,
    results
  });
}

export async function handleListArchives(
  url: URL,
  ownerId: string,
  service: ArchiveService
): Promise<Response> {
  const limit = Number(url.searchParams.get("limit") ?? "25") || 25;
  const offset = Number(url.searchParams.get("offset") ?? "0") || 0;
  const afterRaw = url.searchParams.get("archivedAfter");
  const archivedAfter = afterRaw !== null ? Number(afterRaw) || 0 : undefined;

  const page = await service.listArchives(ownerId, limit, offset, archivedAfter);
  return jsonResponse(page);
}

export async function handleGetArchive(
  memoryId: string,
  ownerId: string,
  service: ArchiveService
): Promise<Response> {
  const dto = await service.getArchive(ownerId, memoryId);
  return jsonResponse(dto);
}

export async function handleDeleteArchive(
  memoryId: string,
  ownerId: string,
  service: ArchiveService
): Promise<Response> {
  await service.deleteArchive(ownerId, memoryId);
  return jsonResponse({ deleted: true, memoryId });
}
