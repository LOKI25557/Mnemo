import type { Env } from "../types/env.ts";
import { ObservabilityService } from "../services/observabilityService.ts";
import { renderObservabilityDashboardHtml } from "../dashboard/html.ts";
import { ApiError, jsonResponse, readBoundedJson, SECURITY_HEADERS } from "../security/validation.ts";

function checkTelemetryKeyIfConfigured(request: Request, env: Env): void {
  const configured = (env.TELEMETRY_INGEST_KEY ?? "").trim();
  if (!configured) return;
  const supplied =
    (request.headers.get("X-Mnemo-Telemetry-Key") ?? "").trim() ||
    (request.headers.get("Authorization")?.replace(/^Bearer\s+/i, "") ?? "").trim();
  if (supplied !== configured) {
    throw new ApiError(401, "UNAUTHORIZED_TELEMETRY", "Invalid or missing telemetry key.");
  }
}

function checkDashboardAccessIfConfigured(request: Request, url: URL, env: Env): void {
  const token = (env.OBSERVABILITY_DASHBOARD_TOKEN ?? "").trim();
  if (!token) return;
  const supplied =
    (url.searchParams.get("token") ?? "").trim() ||
    (request.headers.get("Authorization")?.replace(/^Bearer\s+/i, "") ?? "").trim();
  if (supplied !== token) {
    throw new ApiError(401, "UNAUTHORIZED_DASHBOARD", "Dashboard access token required.");
  }
}

export async function handleIngestTelemetryEvents(
  request: Request,
  env: Env,
  service: ObservabilityService
): Promise<Response> {
  checkTelemetryKeyIfConfigured(request, env);
  const body = await readBoundedJson(request, 256 * 1024);
  const result = await service.ingestEvents(body);
  return jsonResponse(result, 202);
}

export async function handleTelemetryHeartbeat(
  request: Request,
  env: Env,
  service: ObservabilityService
): Promise<Response> {
  checkTelemetryKeyIfConfigured(request, env);
  const body = await readBoundedJson(request, 8 * 1024);
  const result = await service.recordHeartbeat(body);
  return jsonResponse(result, 200);
}

export async function handleGetObservabilityMetrics(
  request: Request,
  url: URL,
  env: Env,
  service: ObservabilityService
): Promise<Response> {
  checkDashboardAccessIfConfigured(request, url, env);
  const windowParam = url.searchParams.get("window");
  return jsonResponse(await service.getMetrics(windowParam));
}

export async function handleGetObservabilityLogs(
  request: Request,
  url: URL,
  env: Env,
  service: ObservabilityService
): Promise<Response> {
  checkDashboardAccessIfConfigured(request, url, env);
  const windowParam = url.searchParams.get("window");
  const limit = Number(url.searchParams.get("limit") ?? "50") || 50;
  return jsonResponse(await service.getLogs(windowParam, limit));
}

export async function handleGetObservabilityTimeseries(
  request: Request,
  url: URL,
  env: Env,
  service: ObservabilityService
): Promise<Response> {
  checkDashboardAccessIfConfigured(request, url, env);
  const windowParam = url.searchParams.get("window");
  return jsonResponse(await service.getTimeseries(windowParam));
}

export function handleServeDashboard(request: Request, url: URL, env: Env): Response {
  checkDashboardAccessIfConfigured(request, url, env);
  return new Response(renderObservabilityDashboardHtml(), {
    status: 200,
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      ...SECURITY_HEADERS
    }
  });
}
