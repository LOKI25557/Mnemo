import type { Env, RequestDeps } from "../types/env.ts";
import { deriveOpaqueOwnerId, issueWorkerSessionToken, verifyGoogleIdToken } from "../security/auth.ts";
import { ApiError, jsonResponse, readBoundedJson } from "../security/validation.ts";

export async function handleCreateSession(
  request: Request,
  env: Env,
  deps: RequestDeps = {}
): Promise<Response> {
  const body = await readBoundedJson(request, 16 * 1024);
  if (!body || typeof body !== "object" || Array.isArray(body)) {
    throw new ApiError(400, "INVALID_BODY", "Expected JSON object with idToken.");
  }
  const idToken = (body as Record<string, unknown>).idToken;
  if (typeof idToken !== "string" || idToken.trim().length < 20) {
    throw new ApiError(400, "MISSING_ID_TOKEN", "A valid Google idToken is required.");
  }

  const verified = await verifyGoogleIdToken(idToken, env, deps);
  const ownerId = await deriveOpaqueOwnerId(verified.sub, env);
  const session = await issueWorkerSessionToken(ownerId, env, deps);

  return jsonResponse({
    ownerId,
    sessionToken: session.token,
    issuedAt: session.issuedAt,
    expiresAt: session.expiresAt
  });
}
