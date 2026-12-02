import type { Env, RequestDeps } from "./types/env.ts";
import { requireAuthenticatedOwner } from "./middleware/auth.ts";
import { enforceRateLimit } from "./middleware/rateLimit.ts";
import { handleCreateSession } from "./routes/auth.ts";
import { handleHealth } from "./routes/health.ts";
import {
  handleArchiveBatch,
  handleArchiveSingle,
  handleDeleteArchive,
  handleGetArchive,
  handleListArchives
} from "./routes/memories.ts";
import { handleStorageUsage, handleSyncStatus } from "./routes/sync.ts";
import {
  handleGetObservabilityLogs,
  handleGetObservabilityMetrics,
  handleGetObservabilityTimeseries,
  handleIngestTelemetryEvents,
  handleServeDashboard,
  handleTelemetryHeartbeat
} from "./routes/observability.ts";
import { ApiError, errorResponse } from "./security/validation.ts";
import { ArchiveService } from "./services/archiveService.ts";
import { ObservabilityService } from "./services/observabilityService.ts";

export async function handleRequest(
  request: Request,
  env: Env,
  deps: RequestDeps = {}
): Promise<Response> {
  const url = new URL(request.url);
  const path = url.pathname;
  const method = request.method.toUpperCase();
  const nowMs = (deps.nowMs ?? Date.now)();

  const maxReq = Number(env.RATE_LIMIT_MAX_REQUESTS ?? "60") || 60;
  const windowSec = Number(env.RATE_LIMIT_WINDOW_SECONDS ?? "60") || 60;

  try {
    if (method === "GET" && path === "/health") {
      return await handleHealth(env);
    }

    const observabilityService = new ObservabilityService(env, deps.nowMs ?? Date.now);

    if (method === "GET" && path === "/dashboard") {
      return handleServeDashboard(request, url, env);
    }

    if (method === "POST" && path === "/api/telemetry/events") {
      const ipKey = `telemetry:${request.headers.get("CF-Connecting-IP") ?? "local"}`;
      enforceRateLimit(ipKey, Math.max(120, maxReq * 2), windowSec, nowMs);
      return await handleIngestTelemetryEvents(request, env, observabilityService);
    }

    if (method === "POST" && path === "/api/telemetry/heartbeat") {
      const ipKey = `heartbeat:${request.headers.get("CF-Connecting-IP") ?? "local"}`;
      enforceRateLimit(ipKey, Math.max(120, maxReq * 2), windowSec, nowMs);
      return await handleTelemetryHeartbeat(request, env, observabilityService);
    }

    if (method === "GET" && path === "/api/observability/metrics") {
      return await handleGetObservabilityMetrics(request, url, env, observabilityService);
    }

    if (method === "GET" && path === "/api/observability/logs") {
      return await handleGetObservabilityLogs(request, url, env, observabilityService);
    }

    if (method === "GET" && path === "/api/observability/timeseries") {
      return await handleGetObservabilityTimeseries(request, url, env, observabilityService);
    }

    if (method === "POST" && path === "/v1/auth/session") {
      const ipKey = `auth:${request.headers.get("CF-Connecting-IP") ?? "local"}`;
      enforceRateLimit(ipKey, Math.min(20, maxReq), windowSec, nowMs);
      return await handleCreateSession(request, env, deps);
    }

    const owner = await requireAuthenticatedOwner(request, env, deps);
    enforceRateLimit(`owner:${owner.ownerId}`, maxReq, windowSec, nowMs);

    const archiveService = new ArchiveService(env, deps.nowMs ?? Date.now);

    if (method === "POST" && path === "/v1/memories/archive") {
      return await handleArchiveSingle(request, owner.ownerId, archiveService, env);
    }

    if (method === "POST" && path === "/v1/memories/archive/batch") {
      return await handleArchiveBatch(request, owner.ownerId, archiveService, env);
    }

    if (method === "GET" && path === "/v1/memories") {
      return await handleListArchives(url, owner.ownerId, archiveService);
    }

    if (path.startsWith("/v1/memories/")) {
      const rawId = decodeURIComponent(path.slice("/v1/memories/".length));
      if (!rawId || rawId.includes("/")) {
        throw new ApiError(404, "ROUTE_NOT_FOUND", "Endpoint not found.");
      }
      if (method === "GET") {
        return await handleGetArchive(rawId, owner.ownerId, archiveService);
      }
      if (method === "DELETE") {
        return await handleDeleteArchive(rawId, owner.ownerId, archiveService);
      }
    }

    if (method === "GET" && path === "/v1/sync/status") {
      return await handleSyncStatus(owner.ownerId, archiveService);
    }

    if (method === "GET" && path === "/v1/storage/usage") {
      return await handleStorageUsage(owner.ownerId, archiveService);
    }

    if (method === "GET" && path === "/v1/observability/metrics") {
      return await handleGetObservabilityMetrics(request, url, env, observabilityService);
    }

    throw new ApiError(404, "ROUTE_NOT_FOUND", `No route matching ${method} ${path}.`);
  } catch (err) {
    return errorResponse(err);
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    return handleRequest(request, env);
  }
};
