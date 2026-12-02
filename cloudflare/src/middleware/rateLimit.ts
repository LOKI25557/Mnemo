import { ApiError } from "../security/validation.ts";

interface BucketEntry {
  count: number;
  resetAtMs: number;
}

const rateBuckets = new Map<string, BucketEntry>();

export function enforceRateLimit(
  bucketKey: string,
  maxRequests: number,
  windowSeconds: number,
  nowMs: number
): void {
  const limit = Math.max(10, maxRequests);
  const windowMs = Math.max(10, windowSeconds) * 1000;

  if (rateBuckets.size > 2000) {
    for (const [k, entry] of rateBuckets.entries()) {
      if (entry.resetAtMs <= nowMs) rateBuckets.delete(k);
    }
  }

  const current = rateBuckets.get(bucketKey);
  if (!current || current.resetAtMs <= nowMs) {
    rateBuckets.set(bucketKey, { count: 1, resetAtMs: nowMs + windowMs });
    return;
  }

  if (current.count >= limit) {
    throw new ApiError(
      429,
      "RATE_LIMITED",
      "Rate limit exceeded for Cloudflare free-tier protection; retry after short backoff."
    );
  }
  current.count += 1;
}

export function resetRateLimitsForTests(): void {
  rateBuckets.clear();
}
