import { ArchiveService } from "../services/archiveService.ts";
import { jsonResponse } from "../security/validation.ts";

export async function handleSyncStatus(ownerId: string, service: ArchiveService): Promise<Response> {
  const status = await service.getSyncStatus(ownerId);
  return jsonResponse(status);
}

export async function handleStorageUsage(ownerId: string, service: ArchiveService): Promise<Response> {
  const usage = await service.getStorageUsage(ownerId);
  return jsonResponse(usage);
}
