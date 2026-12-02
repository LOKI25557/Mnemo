import type { Env, GoogleJwk, GoogleJwkSet, RequestDeps } from "../types/env.ts";
import { ApiError } from "./validation.ts";

const GOOGLE_JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
const ALLOWED_ISSUERS = new Set(["https://accounts.google.com", "accounts.google.com"]);

let jwksCache: { fetchedAtMs: number; keys: GoogleJwk[] } | null = null;
const JWKS_CACHE_TTL_MS = 5 * 60 * 1000;

interface GoogleIdTokenHeader {
  alg?: string;
  kid?: string;
  typ?: string;
}

export interface VerifiedGoogleClaims {
  sub: string;
  aud: string;
  iss: string;
  exp: number;
  emailVerified?: boolean;
}

export interface MnemoSessionClaims {
  ownerId: string;
  iat: number;
  exp: number;
  typ: "mnemo_worker_session";
}

function base64UrlToUint8Array(segment: string): Uint8Array {
  const padded = segment.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - (segment.length % 4)) % 4);
  const bin = atob(padded);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) {
    out[i] = bin.charCodeAt(i);
  }
  return out;
}

function uint8ArrayToBase64Url(bytes: Uint8Array): string {
  let bin = "";
  for (let i = 0; i < bytes.length; i++) {
    bin += String.fromCharCode(bytes[i]);
  }
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function jsonToBase64Url(obj: unknown): string {
  return uint8ArrayToBase64Url(new TextEncoder().encode(JSON.stringify(obj)));
}

function decodeJwtPart<T>(segment: string): T {
  try {
    const bytes = base64UrlToUint8Array(segment);
    return JSON.parse(new TextDecoder("utf-8", { fatal: true, ignoreBOM: false }).decode(bytes)) as T;
  } catch {
    throw new ApiError(401, "INVALID_TOKEN", "Malformed JWT token encoding.");
  }
}

async function loadGoogleJwks(deps: RequestDeps, nowMs: number, forceRefresh = false): Promise<GoogleJwk[]> {
  if (!forceRefresh && jwksCache && nowMs - jwksCache.fetchedAtMs < JWKS_CACHE_TTL_MS) {
    return jwksCache.keys;
  }
  const jwkSet: GoogleJwkSet = deps.fetchGoogleJwks
    ? await deps.fetchGoogleJwks()
    : await fetch(GOOGLE_JWKS_URL).then(async (res) => {
        if (!res.ok) {
          throw new ApiError(503, "AUTH_PROVIDER_UNAVAILABLE", "Unable to fetch Google signing keys.");
        }
        return (await res.json()) as GoogleJwkSet;
      });
  if (!Array.isArray(jwkSet.keys) || jwkSet.keys.length === 0) {
    throw new ApiError(503, "AUTH_PROVIDER_UNAVAILABLE", "Google signing keyset is empty.");
  }
  jwksCache = { fetchedAtMs: nowMs, keys: jwkSet.keys };
  return jwkSet.keys;
}

export async function verifyGoogleIdToken(
  idToken: string,
  env: Env,
  deps: RequestDeps = {}
): Promise<VerifiedGoogleClaims> {
  const expectedAudience = (env.GOOGLE_WEB_CLIENT_ID ?? "").trim();
  if (!expectedAudience) {
    throw new ApiError(503, "AUTH_NOT_CONFIGURED", "GOOGLE_WEB_CLIENT_ID is not configured on Worker.");
  }

  const parts = idToken.trim().split(".");
  if (parts.length !== 3) {
    throw new ApiError(401, "INVALID_ID_TOKEN", "Google ID token must contain three JWT segments.");
  }

  const [headerSeg, payloadSeg, sigSeg] = parts;
  const header = decodeJwtPart<GoogleIdTokenHeader>(headerSeg);
  if (header.alg !== "RS256" || !header.kid) {
    throw new ApiError(401, "INVALID_ID_TOKEN", "Google ID token must be signed with RS256 and include kid.");
  }

  const nowMs = (deps.nowMs ?? Date.now)();
  let keys = await loadGoogleJwks(deps, nowMs, false);
  let jwk = keys.find((k) => k.kid === header.kid && k.kty === "RSA");
  if (!jwk) {
    keys = await loadGoogleJwks(deps, nowMs, true);
    jwk = keys.find((k) => k.kid === header.kid && k.kty === "RSA");
  }
  if (!jwk) {
    throw new ApiError(401, "UNKNOWN_KEY_ID", "Google ID token signing key could not be matched.");
  }

  const publicKey = await crypto.subtle.importKey(
    "jwk",
    { kty: "RSA", n: jwk.n, e: jwk.e, alg: "RS256", ext: true },
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"]
  );

  const signingInput = new TextEncoder().encode(`${headerSeg}.${payloadSeg}`);
  const signature = base64UrlToUint8Array(sigSeg);

  const validSig = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5",
    publicKey,
    signature as unknown as BufferSource,
    signingInput as unknown as BufferSource
  );
  if (!validSig) {
    throw new ApiError(401, "INVALID_SIGNATURE", "Google ID token signature verification failed.");
  }

  const payload = decodeJwtPart<Record<string, unknown>>(payloadSeg);
  const iss = typeof payload.iss === "string" ? payload.iss : "";
  const aud = typeof payload.aud === "string" ? payload.aud : "";
  const sub = typeof payload.sub === "string" ? payload.sub.trim() : "";
  const exp = typeof payload.exp === "number" ? payload.exp : 0;

  if (!ALLOWED_ISSUERS.has(iss)) {
    throw new ApiError(401, "INVALID_ISSUER", "Google ID token issuer check failed.");
  }
  if (aud !== expectedAudience) {
    throw new ApiError(401, "INVALID_AUDIENCE", "Google ID token audience does not match GOOGLE_WEB_CLIENT_ID.");
  }
  if (!sub) {
    throw new ApiError(401, "MISSING_SUBJECT", "Google ID token lacks subject claim.");
  }
  const nowSec = Math.floor(nowMs / 1000);
  if (exp <= nowSec - 30) {
    throw new ApiError(401, "TOKEN_EXPIRED", "Google ID token has expired.");
  }

  return {
    sub,
    aud,
    iss,
    exp,
    emailVerified: payload.email_verified === true
  };
}

export async function deriveOpaqueOwnerId(googleSub: string, env: Env): Promise<string> {
  const salt = (env.OWNER_ID_SALT ?? "").trim();
  if (salt.length < 16) {
    throw new ApiError(503, "AUTH_NOT_CONFIGURED", "OWNER_ID_SALT secret is not configured cleanly.");
  }
  const input = new TextEncoder().encode(`${salt}:mnemo-v1:${googleSub}`);
  const digest = await crypto.subtle.digest("SHA-256", input as unknown as BufferSource);
  const hex = Array.from(new Uint8Array(digest.slice(0, 16)))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
  return `acct_${hex}`;
}

async function importSessionHmacKey(secret: string): Promise<CryptoKey> {
  if (secret.trim().length < 16) {
    throw new ApiError(503, "AUTH_NOT_CONFIGURED", "SESSION_SECRET is not configured cleanly.");
  }
  const keyBytes = new TextEncoder().encode(secret.trim());
  return crypto.subtle.importKey(
    "raw",
    keyBytes as unknown as BufferSource,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign", "verify"]
  );
}

export async function issueWorkerSessionToken(
  ownerId: string,
  env: Env,
  deps: RequestDeps = {}
): Promise<{ token: string; issuedAt: number; expiresAt: number }> {
  const nowSec = Math.floor((deps.nowMs ?? Date.now)() / 1000);
  const ttlSec = Math.max(300, Math.min(86400, Number(env.SESSION_TTL_SECONDS ?? "3600") || 3600));
  const expSec = nowSec + ttlSec;

  const headerSeg = jsonToBase64Url({ alg: "HS256", typ: "JWT" });
  const claims: MnemoSessionClaims = {
    ownerId,
    iat: nowSec,
    exp: expSec,
    typ: "mnemo_worker_session"
  };
  const payloadSeg = jsonToBase64Url(claims);

  const key = await importSessionHmacKey(env.SESSION_SECRET ?? "");
  const signingInput = new TextEncoder().encode(`${headerSeg}.${payloadSeg}`);
  const sigBuf = await crypto.subtle.sign("HMAC", key, signingInput as unknown as BufferSource);
  const sigSeg = uint8ArrayToBase64Url(new Uint8Array(sigBuf));

  return {
    token: `${headerSeg}.${payloadSeg}.${sigSeg}`,
    issuedAt: nowSec * 1000,
    expiresAt: expSec * 1000
  };
}

export async function verifyWorkerSessionToken(
  token: string,
  env: Env,
  deps: RequestDeps = {}
): Promise<MnemoSessionClaims> {
  const parts = token.trim().split(".");
  if (parts.length !== 3) {
    throw new ApiError(401, "INVALID_SESSION", "Bearer session token is malformed.");
  }
  const [headerSeg, payloadSeg, sigSeg] = parts;
  const header = decodeJwtPart<{ alg?: string; typ?: string }>(headerSeg);
  if (header.alg !== "HS256") {
    throw new ApiError(401, "INVALID_SESSION", "Unsupported session token algorithm.");
  }

  const key = await importSessionHmacKey(env.SESSION_SECRET ?? "");
  const signingInput = new TextEncoder().encode(`${headerSeg}.${payloadSeg}`);
  const signature = base64UrlToUint8Array(sigSeg);

  const valid = await crypto.subtle.verify(
    "HMAC",
    key,
    signature as unknown as BufferSource,
    signingInput as unknown as BufferSource
  );
  if (!valid) {
    throw new ApiError(401, "INVALID_SESSION", "Session signature check failed.");
  }

  const claims = decodeJwtPart<MnemoSessionClaims>(payloadSeg);
  if (claims.typ !== "mnemo_worker_session" || !/^acct_[a-f0-9]{32}$/.test(claims.ownerId)) {
    throw new ApiError(401, "INVALID_SESSION", "Session claims are invalid.");
  }
  const nowSec = Math.floor((deps.nowMs ?? Date.now)() / 1000);
  if (claims.exp <= nowSec) {
    throw new ApiError(401, "SESSION_EXPIRED", "Worker session has expired; re-authenticate with Google ID token.");
  }
  return claims;
}

export function resetJwksCacheForTests(): void {
  jwksCache = null;
}
