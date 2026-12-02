import type { AuthenticatedContext, Env, RequestDeps } from "../types/env.ts";
import { verifyWorkerSessionToken } from "../security/auth.ts";
import { ApiError } from "../security/validation.ts";

export async function requireAuthenticatedOwner(
  request: Request,
  env: Env,
  deps: RequestDeps = {}
): Promise<AuthenticatedContext> {
  const authHeader = request.headers.get("Authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) {
    throw new ApiError(401, "UNAUTHORIZED", "Missing Bearer session token.");
  }
  const token = authHeader.slice("Bearer ".length).trim();
  if (!token) {
    throw new ApiError(401, "UNAUTHORIZED", "Empty Bearer session token.");
  }
  const claims = await verifyWorkerSessionToken(token, env, deps);
  return {
    ownerId: claims.ownerId,
    sessionIssuedAt: claims.iat * 1000,
    sessionExpiresAt: claims.exp * 1000
  };
}
