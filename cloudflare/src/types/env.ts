export interface Env {
  MEMORY_DB: D1Database;
  ENVIRONMENT?: string;
  GOOGLE_WEB_CLIENT_ID?: string;
  DEFAULT_ACCOUNT_QUOTA_BYTES?: string;
  MAX_DATABASE_BUDGET_BYTES?: string;
  MAX_SINGLE_ARCHIVE_BYTES?: string;
  MAX_BATCH_ARCHIVE_ITEMS?: string;
  RATE_LIMIT_MAX_REQUESTS?: string;
  RATE_LIMIT_WINDOW_SECONDS?: string;
  SESSION_TTL_SECONDS?: string;
  SESSION_SECRET?: string;
  OWNER_ID_SALT?: string;
  TELEMETRY_INGEST_KEY?: string;
  OBSERVABILITY_DASHBOARD_TOKEN?: string;
}

export interface AuthenticatedContext {
  ownerId: string;
  sessionIssuedAt: number;
  sessionExpiresAt: number;
}

export interface RequestDeps {
  fetchGoogleJwks?: () => Promise<GoogleJwkSet>;
  nowMs?: () => number;
}

export interface GoogleJwk {
  kid: string;
  kty: string;
  alg?: string;
  use?: string;
  n: string;
  e: string;
}

export interface GoogleJwkSet {
  keys: GoogleJwk[];
}
