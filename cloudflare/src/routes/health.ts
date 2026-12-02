import type { Env } from "../types/env.ts";
import { jsonResponse } from "../security/validation.ts";

export async function handleHealth(env: Env): Promise<Response> {
  const maxSingleArchiveBytes = Number(env.MAX_SINGLE_ARCHIVE_BYTES ?? "262144") || 262144;
  const defaultAccountQuotaBytes = Number(env.DEFAULT_ACCOUNT_QUOTA_BYTES ?? "26214400") || 26214400;
  const started = Date.now();
  let d1Connected = false;
  let d1LatencyMs: number | null = null;
  if (env.MEMORY_DB) {
    try {
      const probe = await env.MEMORY_DB.prepare("SELECT 1 AS ok").first<{ ok: number }>();
      d1Connected = Number(probe?.ok ?? 0) === 1;
      d1LatencyMs = Math.max(0, Date.now() - started);
    } catch {
      d1Connected = false;
    }
  }
  const healthy = d1Connected;
  return jsonResponse(
    {
      status: healthy ? "ok" : "degraded",
      service: "mnemo-cloud-api",
      storageEngine: "cloudflare-d1",
      environment: env.ENVIRONMENT ?? "production",
      limits: {
        maxSingleArchiveBytes,
        defaultAccountQuotaBytes
      },
      bindings: {
        d1: Boolean(env.MEMORY_DB),
        d1Connected,
        d1LatencyMs
      }
    },
    healthy ? 200 : 503
  );
}
