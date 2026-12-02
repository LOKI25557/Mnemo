import type { Env } from "../types/env.ts";
import { ApiError } from "../security/validation.ts";

export interface TelemetryEventInput {
  eventId: string;
  deviceId: string;
  sessionId: string;
  operationName: string;
  eventType: "HTTP_REQUEST" | "LOCAL_OPERATION";
  startedAt: number;
  completedAt: number;
  durationMs: number;
  success: boolean;
  httpStatus?: number | null;
  errorCategory?: string;
  networkStatus?: string;
  appFlavor?: string;
}

export interface TelemetryEventRow {
  event_id: string;
  device_id: string;
  session_id: string;
  operation_name: string;
  event_type: "HTTP_REQUEST" | "LOCAL_OPERATION";
  started_at: number;
  completed_at: number;
  duration_ms: number;
  success: number;
  http_status: number | null;
  error_category: string;
  network_status: string;
  app_flavor: string;
  received_at: number;
}

export interface DeviceHeartbeatRow {
  device_id: string;
  session_id: string;
  app_flavor: string;
  network_status: string;
  last_seen_at: number;
}

const SAFE_TOKEN_RE = /^[A-Za-z0-9_.:-]{4,96}$/;
const TELEMETRY_FORBIDDEN_FIELDS = new Set([
  "title",
  "content",
  "plaintext",
  "transcript",
  "query",
  "password",
  "token",
  "accesstoken",
  "idtoken",
  "apikey",
  "email",
  "phone",
  "body",
  "audio"
]);

export function parseWindowMs(rawWindow: string | null): { label: string; windowMs: number; bucketMs: number } {
  switch ((rawWindow ?? "15m").toLowerCase()) {
    case "1m":
      return { label: "1m", windowMs: 60_000, bucketMs: 5_000 };
    case "5m":
      return { label: "5m", windowMs: 5 * 60_000, bucketMs: 15_000 };
    case "1h":
      return { label: "1h", windowMs: 60 * 60_000, bucketMs: 180_000 };
    case "24h":
      return { label: "24h", windowMs: 24 * 60 * 60_000, bucketMs: 60 * 60_000 };
    case "15m":
    default:
      return { label: "15m", windowMs: 15 * 60_000, bucketMs: 60_000 };
  }
}

export class ObservabilityService {
  private readonly env: Env;
  private readonly nowMs: () => number;

  constructor(env: Env, nowMs: () => number = Date.now) {
    this.env = env;
    this.nowMs = nowMs;
  }

  private sanitizeIdentifier(raw: unknown, field: string): string {
    if (typeof raw !== "string") {
      throw new ApiError(400, "INVALID_TELEMETRY", `${field} must be a non-empty string.`);
    }
    const clean = raw.trim();
    if (!SAFE_TOKEN_RE.test(clean)) {
      throw new ApiError(400, "INVALID_TELEMETRY", `${field} contains invalid characters.`);
    }
    return clean;
  }

  private rejectSensitiveTelemetryKeys(obj: Record<string, unknown>): void {
    for (const k of Object.keys(obj)) {
      if (TELEMETRY_FORBIDDEN_FIELDS.has(k.toLowerCase())) {
        throw new ApiError(400, "TELEMETRY_PRIVACY_VIOLATION", `Sensitive field '${k}' is forbidden in telemetry.`);
      }
    }
  }

  private validateEvent(raw: unknown): TelemetryEventInput | null {
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
      throw new ApiError(400, "INVALID_TELEMETRY", "Each telemetry event must be a JSON object.");
    }
    const obj = raw as Record<string, unknown>;
    this.rejectSensitiveTelemetryKeys(obj);

    const eventId = this.sanitizeIdentifier(obj.eventId, "eventId");
    // Strip persistent user/device/session identifiers to strictly preserve anonymity
    const deviceId = "anon_aggregate";
    const sessionId = "agg_session";
    const operationName = this.sanitizeIdentifier(obj.operationName, "operationName").toUpperCase();

    // Never allow recursive telemetry or observability polling events into business traffic
    if (
      operationName.startsWith("TELEMETRY_") ||
      operationName.startsWith("OBSERVABILITY_") ||
      operationName === "HEARTBEAT"
    ) {
      return null;
    }

    const eventTypeRaw = typeof obj.eventType === "string" ? obj.eventType.trim().toUpperCase() : "";
    if (eventTypeRaw !== "HTTP_REQUEST" && eventTypeRaw !== "LOCAL_OPERATION") {
      throw new ApiError(400, "INVALID_TELEMETRY", "eventType must be HTTP_REQUEST or LOCAL_OPERATION.");
    }

    const now = this.nowMs();
    const rawCompleted = Number(obj.completedAt ?? now);
    const rawStarted = Number(obj.startedAt ?? rawCompleted);
    const bucketMs = 300_000;
    const completedAt = Math.floor(rawCompleted / bucketMs) * bucketMs;
    const startedAt = Math.floor(rawStarted / bucketMs) * bucketMs;
    const durationMs = Math.max(0, Math.min(3_600_000, Math.round(Number(obj.durationMs ?? 0))));
    if (!Number.isFinite(completedAt) || !Number.isFinite(startedAt) || !Number.isFinite(durationMs)) {
      throw new ApiError(400, "INVALID_TELEMETRY", "Timestamps and durationMs must be finite numbers.");
    }

    const success = Boolean(obj.success);
    const httpStatusRaw = obj.httpStatus;
    const httpStatus =
      httpStatusRaw === null || httpStatusRaw === undefined
        ? null
        : Math.max(100, Math.min(599, Math.floor(Number(httpStatusRaw) || 0))) || null;

    const ALLOWED_ERROR_CATEGORIES = new Set([
      "NONE",
      "HTTP_4XX",
      "HTTP_5XX",
      "TIMEOUT",
      "NETWORK_ERROR",
      "AUTH_ERROR",
      "CRYPTO_ERROR",
      "OPERATION_ERROR",
      "HTTP_503",
      "HTTP_401"
    ]);
    const rawErr =
      typeof obj.errorCategory === "string" ? obj.errorCategory.trim().toUpperCase() : "NONE";
    const errorCategory = ALLOWED_ERROR_CATEGORIES.has(rawErr) ? rawErr : success ? "NONE" : "OPERATION_ERROR";

    const networkStatus = "AGGREGATE";

    const appFlavor =
      typeof obj.appFlavor === "string" && obj.appFlavor.trim().toLowerCase() === "offline"
        ? "offline"
        : "hybrid";

    return {
      eventId,
      deviceId,
      sessionId,
      operationName,
      eventType: eventTypeRaw,
      startedAt: Math.floor(startedAt),
      completedAt: Math.floor(completedAt),
      durationMs,
      success,
      httpStatus,
      errorCategory,
      networkStatus,
      appFlavor
    };
  }

  async ingestEvents(rawBody: unknown): Promise<{ accepted: number; ignored: number }> {
    if (!rawBody || typeof rawBody !== "object" || Array.isArray(rawBody)) {
      throw new ApiError(400, "INVALID_BODY", "Expected JSON object with events array.");
    }
    const obj = rawBody as Record<string, unknown>;
    const rawEvents = obj.events;
    if (!Array.isArray(rawEvents)) {
      throw new ApiError(400, "INVALID_TELEMETRY", "events array is required.");
    }
    if (rawEvents.length > 100) {
      throw new ApiError(413, "BATCH_TOO_LARGE", "Maximum 100 telemetry events per upload.");
    }

    const receivedAt = this.nowMs();
    let accepted = 0;
    let ignored = 0;

    for (const rawEv of rawEvents) {
      const ev = this.validateEvent(rawEv);
      if (!ev) {
        ignored++;
        continue;
      }
      await this.env.MEMORY_DB.prepare(
        `INSERT OR IGNORE INTO telemetry_events (
           event_id, device_id, session_id, operation_name, event_type,
           started_at, completed_at, duration_ms, success, http_status,
           error_category, network_status, app_flavor, received_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      )
        .bind(
          ev.eventId,
          ev.deviceId,
          ev.sessionId,
          ev.operationName,
          ev.eventType,
          ev.startedAt,
          ev.completedAt,
          ev.durationMs,
          ev.success ? 1 : 0,
          ev.httpStatus,
          ev.errorCategory ?? "NONE",
          ev.networkStatus ?? "UNKNOWN",
          ev.appFlavor ?? "hybrid",
          receivedAt
        )
        .run();
      accepted++;
    }

    return { accepted, ignored };
  }

  async recordHeartbeat(rawBody: unknown): Promise<{ activeDevicesCount: number; recordedAt: number }> {
    if (!rawBody || typeof rawBody !== "object" || Array.isArray(rawBody)) {
      throw new ApiError(400, "INVALID_BODY", "Expected heartbeat JSON object.");
    }
    const obj = rawBody as Record<string, unknown>;
    this.rejectSensitiveTelemetryKeys(obj);

    // Strip persistent user/device/session identifiers to strictly preserve anonymity
    this.sanitizeIdentifier(obj.deviceId, "deviceId");
    this.sanitizeIdentifier(obj.sessionId, "sessionId");
    const deviceId = "anon_aggregate";
    const sessionId = "agg_session";
    const appFlavor = typeof obj.appFlavor === "string" && obj.appFlavor.toLowerCase() === "offline" ? "offline" : "hybrid";
    const networkStatus = "AGGREGATE";

    const now = this.nowMs();
    const bucketMs = 300_000;
    const coarseNow = Math.floor(now / bucketMs) * bucketMs;
    const activeCutoff = Math.floor((now - 60_000) / bucketMs) * bucketMs;
    await this.env.MEMORY_DB.prepare(
      `INSERT INTO device_heartbeats (device_id, session_id, app_flavor, network_status, last_seen_at)
       VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(device_id) DO UPDATE SET
         session_id = excluded.session_id,
         app_flavor = excluded.app_flavor,
         network_status = excluded.network_status,
         last_seen_at = excluded.last_seen_at`
    )
      .bind(deviceId, sessionId, appFlavor, networkStatus, coarseNow)
      .run();

    const activeRow = await this.env.MEMORY_DB.prepare(
      `SELECT COUNT(*) AS cnt FROM device_heartbeats WHERE last_seen_at >= ?`
    )
      .bind(activeCutoff)
      .first<{ cnt: number }>();

    return {
      activeDevicesCount: Number(activeRow?.cnt ?? 0),
      recordedAt: coarseNow
    };
  }

  async getMetrics(windowParam: string | null): Promise<{
    window: string;
    hasData: boolean;
    generatedAt: number;
    requestsPerMinute: number;
    allOperationsPerMinute: number;
    totalRequests: number;
    successfulRequests: number;
    failedRequests: number;
    errorRatePercent: number;
    avgLatencyMs: number | null;
    p95LatencyMs: number | null;
    httpTotalRequests: number;
    httpSuccessfulRequests: number;
    httpFailedRequests: number;
    httpErrorRatePercent: number;
    httpAvgLatencyMs: number | null;
    httpP95LatencyMs: number | null;
    localOperationsCount: number;
    activeDevicesCount: number;
    cloudSyncStatus: {
      syncedEvents: number;
      failedSyncEvents: number;
      lastSyncAt: number | null;
      archivedObjectsTotal: number;
      archivedBytesTotal: number;
    };
    operationsBreakdown: Array<{
      operationName: string;
      eventType: "HTTP_REQUEST" | "LOCAL_OPERATION";
      totalCount: number;
      successCount: number;
      failedCount: number;
      avgLatencyMs: number;
    }>;
  }> {
    const now = this.nowMs();
    const { label, windowMs } = parseWindowMs(windowParam);
    const privacyBucketMs = 300_000;
    const cutoff = Math.floor((now - windowMs) / privacyBucketMs) * privacyBucketMs;
    const oneMinuteCutoff = Math.floor((now - 60_000) / privacyBucketMs) * privacyBucketMs;

    const { results } = await this.env.MEMORY_DB.prepare(
      `SELECT * FROM telemetry_events WHERE completed_at >= ? ORDER BY completed_at DESC`
    )
      .bind(cutoff)
      .all<TelemetryEventRow>();

    const events = results ?? [];
    const activeRow = await this.env.MEMORY_DB.prepare(
      `SELECT COUNT(*) AS cnt FROM device_heartbeats WHERE last_seen_at >= ?`
    )
      .bind(oneMinuteCutoff)
      .first<{ cnt: number }>();
    const activeDevicesCount = Number(activeRow?.cnt ?? 0);

    const archiveAgg = await this.env.MEMORY_DB.prepare(
      `SELECT COUNT(*) AS cnt, COALESCE(SUM(payload_size), 0) AS total_bytes
       FROM encrypted_archives WHERE sync_status = 'COMMITTED'`
    )
      .first<{ cnt: number; total_bytes: number }>();

    const totalRequests = events.length;
    const successfulRequests = events.filter((e) => e.success === 1).length;
    const failedRequests = totalRequests - successfulRequests;
    const errorRatePercent = totalRequests > 0 ? Number(((failedRequests / totalRequests) * 100).toFixed(2)) : 0;

    const httpEvents = events.filter((e) => e.event_type === "HTTP_REQUEST");
    const httpTotalRequests = httpEvents.length;
    const httpSuccessfulRequests = httpEvents.filter((e) => e.success === 1).length;
    const httpFailedRequests = httpTotalRequests - httpSuccessfulRequests;
    const httpErrorRatePercent =
      httpTotalRequests > 0 ? Number(((httpFailedRequests / httpTotalRequests) * 100).toFixed(2)) : 0;

    const localOperationsCount = totalRequests - httpTotalRequests;

    // Requests per minute over the actual trailing 60s if window >= 1m, normalized strictly by real counts
    const httpInLastMin = httpEvents.filter((e) => e.completed_at >= oneMinuteCutoff).length;
    const opsInLastMin = events.filter((e) => e.completed_at >= oneMinuteCutoff).length;

    const allDurations = events.map((e) => e.duration_ms).sort((a, b) => a - b);
    const httpDurations = httpEvents.map((e) => e.duration_ms).sort((a, b) => a - b);

    const avgLatencyMs =
      allDurations.length > 0
        ? Number((allDurations.reduce((a, b) => a + b, 0) / allDurations.length).toFixed(1))
        : null;
    const p95LatencyMs = computeP95(allDurations);

    const httpAvgLatencyMs =
      httpDurations.length > 0
        ? Number((httpDurations.reduce((a, b) => a + b, 0) / httpDurations.length).toFixed(1))
        : null;
    const httpP95LatencyMs = computeP95(httpDurations);

    const grouped = new Map<
      string,
      {
        operationName: string;
        eventType: "HTTP_REQUEST" | "LOCAL_OPERATION";
        totalCount: number;
        successCount: number;
        failedCount: number;
        durationSum: number;
      }
    >();
    for (const ev of events) {
      const key = `${ev.operation_name}|${ev.event_type}`;
      const existing = grouped.get(key) ?? {
        operationName: ev.operation_name,
        eventType: ev.event_type,
        totalCount: 0,
        successCount: 0,
        failedCount: 0,
        durationSum: 0
      };
      existing.totalCount += 1;
      if (ev.success === 1) existing.successCount += 1;
      else existing.failedCount += 1;
      existing.durationSum += ev.duration_ms;
      grouped.set(key, existing);
    }

    const syncEvents = events.filter((e) => e.operation_name === "CLOUD_SYNC");
    const lastSyncAt = syncEvents.length > 0 ? Math.max(...syncEvents.map((e) => e.completed_at)) : null;

    return {
      window: label,
      hasData: totalRequests > 0,
      generatedAt: now,
      requestsPerMinute: httpInLastMin,
      allOperationsPerMinute: opsInLastMin,
      totalRequests,
      successfulRequests,
      failedRequests,
      errorRatePercent,
      avgLatencyMs,
      p95LatencyMs,
      httpTotalRequests,
      httpSuccessfulRequests,
      httpFailedRequests,
      httpErrorRatePercent,
      httpAvgLatencyMs,
      httpP95LatencyMs,
      localOperationsCount,
      activeDevicesCount,
      cloudSyncStatus: {
        syncedEvents: syncEvents.filter((e) => e.success === 1).length,
        failedSyncEvents: syncEvents.filter((e) => e.success === 0).length,
        lastSyncAt,
        archivedObjectsTotal: Number(archiveAgg?.cnt ?? 0),
        archivedBytesTotal: Number(archiveAgg?.total_bytes ?? 0)
      },
      operationsBreakdown: Array.from(grouped.values())
        .map((g) => ({
          operationName: g.operationName,
          eventType: g.eventType,
          totalCount: g.totalCount,
          successCount: g.successCount,
          failedCount: g.failedCount,
          avgLatencyMs: Number((g.durationSum / g.totalCount).toFixed(1))
        }))
        .sort((a, b) => b.totalCount - a.totalCount)
    };
  }

  async getLogs(windowParam: string | null, limit: number): Promise<{
    window: string;
    logs: Array<{
      eventId: string;
      deviceId: string;
      operationName: string;
      eventType: "HTTP_REQUEST" | "LOCAL_OPERATION";
      completedAt: number;
      durationMs: number;
      success: boolean;
      httpStatus: number | null;
      errorCategory: string;
      networkStatus: string;
      appFlavor: string;
    }>;
  }> {
    const now = this.nowMs();
    const { label, windowMs } = parseWindowMs(windowParam);
    const cutoff = Math.floor((now - windowMs) / 300_000) * 300_000;
    const safeLimit = Math.max(1, Math.min(200, limit));

    const { results } = await this.env.MEMORY_DB.prepare(
      `SELECT * FROM telemetry_events WHERE completed_at >= ? ORDER BY completed_at DESC LIMIT ?`
    )
      .bind(cutoff, safeLimit)
      .all<TelemetryEventRow>();

    return {
      window: label,
      logs: (results ?? []).map((r) => ({
        eventId: r.event_id,
        deviceId: "anon",
        operationName: r.operation_name,
        eventType: r.event_type,
        completedAt: r.completed_at,
        durationMs: r.duration_ms,
        success: r.success === 1,
        httpStatus: r.http_status,
        errorCategory: r.error_category,
        networkStatus: "AGGREGATE",
        appFlavor: r.app_flavor
      }))
    };
  }

  async getTimeseries(windowParam: string | null): Promise<{
    window: string;
    bucketMs: number;
    hasData: boolean;
    series: Array<{
      bucketStartMs: number;
      httpRequests: number;
      localOperations: number;
      successCount: number;
      failedCount: number;
      avgLatencyMs: number | null;
    }>;
  }> {
    const now = this.nowMs();
    const { label, windowMs, bucketMs } = parseWindowMs(windowParam);
    const cutoff = Math.floor((now - windowMs) / 300_000) * 300_000;

    const { results } = await this.env.MEMORY_DB.prepare(
      `SELECT * FROM telemetry_events WHERE completed_at >= ? ORDER BY completed_at ASC`
    )
      .bind(cutoff)
      .all<TelemetryEventRow>();

    const events = results ?? [];
    const startAligned = Math.floor(cutoff / bucketMs) * bucketMs;
    const endAligned = Math.floor(now / bucketMs) * bucketMs;

    const buckets = new Map<
      number,
      { httpRequests: number; localOperations: number; successCount: number; failedCount: number; durationSum: number; totalCount: number }
    >();

    for (let ts = startAligned; ts <= endAligned; ts += bucketMs) {
      buckets.set(ts, { httpRequests: 0, localOperations: 0, successCount: 0, failedCount: 0, durationSum: 0, totalCount: 0 });
    }

    for (const ev of events) {
      const bTs = Math.floor(ev.completed_at / bucketMs) * bucketMs;
      const bucket = buckets.get(bTs) ?? {
        httpRequests: 0,
        localOperations: 0,
        successCount: 0,
        failedCount: 0,
        durationSum: 0,
        totalCount: 0
      };
      if (ev.event_type === "HTTP_REQUEST") bucket.httpRequests += 1;
      else bucket.localOperations += 1;
      if (ev.success === 1) bucket.successCount += 1;
      else bucket.failedCount += 1;
      bucket.durationSum += ev.duration_ms;
      bucket.totalCount += 1;
      buckets.set(bTs, bucket);
    }

    const series = Array.from(buckets.entries())
      .sort((a, b) => a[0] - b[0])
      .map(([bucketStartMs, b]) => ({
        bucketStartMs,
        httpRequests: b.httpRequests,
        localOperations: b.localOperations,
        successCount: b.successCount,
        failedCount: b.failedCount,
        avgLatencyMs: b.totalCount > 0 ? Number((b.durationSum / b.totalCount).toFixed(1)) : null
      }));

    return {
      window: label,
      bucketMs,
      hasData: events.length > 0,
      series
    };
  }
}

function computeP95(sortedAsc: number[]): number | null {
  if (sortedAsc.length === 0) return null;
  const rankIndex = Math.min(sortedAsc.length - 1, Math.max(0, Math.ceil(0.95 * sortedAsc.length) - 1));
  return sortedAsc[rankIndex];
}
