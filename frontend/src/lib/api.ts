import type { ApiErrorPayload } from "./types";

// Empty base uses same-origin relative /api/... paths (proxied via Vercel rewrites in production).
// Local Docker Compose injects NEXT_PUBLIC_API_URL=http://localhost:8085 explicitly.
const API_BASE = (process.env.NEXT_PUBLIC_API_URL || "").replace(/\/$/, "");
const TOKEN_KEY = "ezpay_access_token";

export class ApiClientError extends Error {
  public readonly status: number;
  public readonly errorCode: string;
  public readonly traceId?: string;
  public readonly fieldErrors?: Record<string, string>;

  constructor(payload: ApiErrorPayload) {
    super(payload.message || `Request failed (${payload.status})`);
    this.status = payload.status;
    this.errorCode = payload.errorCode || "HTTP_ERROR";
    this.traceId = payload.traceId;
    this.fieldErrors = payload.fieldErrors;
  }
}

export interface ApiResult<T> {
  data: T;
  replayed: boolean;
  traceId: string | null;
  correlationId: string | null;
}

export function getStoredToken(): string | null {
  if (typeof window === "undefined") return null;
  return window.localStorage.getItem(TOKEN_KEY);
}

export function setStoredToken(token: string | null): void {
  if (typeof window === "undefined") return;
  if (token) {
    window.localStorage.setItem(TOKEN_KEY, token);
  } else {
    window.localStorage.removeItem(TOKEN_KEY);
  }
}

export async function apiRequest<T>(
  path: string,
  options: {
    method?: string;
    body?: unknown;
    idempotencyKey?: string;
    headers?: Record<string, string>;
    skipAuthRedirect?: boolean;
  } = {}
): Promise<ApiResult<T>> {
  const method = options.method || "GET";
  const headers: Record<string, string> = {
    Accept: "application/json",
    ...(options.headers || {}),
  };
  if (options.body !== undefined) {
    headers["Content-Type"] = "application/json";
  }
  if (options.idempotencyKey) {
    headers["Idempotency-Key"] = options.idempotencyKey;
  }
  const token = getStoredToken();
  if (token) {
    headers["Authorization"] = `Bearer ${token}`;
  }

  let res: Response;
  try {
    res = await fetch(`${API_BASE}${path}`, {
      method,
      headers,
      body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
      cache: "no-store",
    });
  } catch {
    throw new ApiClientError({
      status: 0,
      errorCode: "NETWORK_ERROR",
      message: "Cannot reach EZ-PAY API. Please try again shortly.",
    });
  }

  const replayed = res.headers.get("Idempotent-Replay") === "true";
  const traceId = res.headers.get("X-Trace-Id");
  const correlationId = res.headers.get("X-Correlation-Id");

  if (res.status === 401 && !options.skipAuthRedirect && typeof window !== "undefined") {
    const isAuthPage =
      window.location.pathname === "/login" || window.location.pathname === "/register";
    if (!isAuthPage) {
      setStoredToken(null);
      window.location.href = "/login?expired=1";
    }
  }

  const text = await res.text();
  if (!res.ok) {
    let parsed: ApiErrorPayload | null = null;
    try {
      parsed = text ? (JSON.parse(text) as ApiErrorPayload) : null;
    } catch {
      parsed = null;
    }
    throw new ApiClientError(
      parsed || {
        status: res.status,
        errorCode: `HTTP_${res.status}`,
        message: text || `Request failed with status ${res.status}`,
      }
    );
  }

  const data = (text ? JSON.parse(text) : undefined) as T;
  return { data, replayed, traceId, correlationId };
}

export const API_URL = API_BASE;
export const SWAGGER_URL = API_BASE ? `${API_BASE}/swagger-ui/index.html` : "/swagger-ui/index.html";
export const HEALTH_URL = API_BASE ? `${API_BASE}/actuator/health` : "/actuator/health";
