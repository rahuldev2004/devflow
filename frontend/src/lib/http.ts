import axios, { AxiosError, type AxiosInstance, type InternalAxiosRequestConfig } from 'axios';

import type { ApiErrorBody } from '../types/api';

/**
 * The single HTTP client, its JWT handling, and one error type for everything
 * that can go wrong.
 *
 * Every failure that leaves this module is an {@link ApiError}. That is the point
 * of the response interceptor: without it each caller re-derives "was this a 404,
 * a validation failure, or is the backend simply not running" from an
 * `AxiosError`, and they all get it slightly differently.
 */

const TOKEN_KEY = 'devflow.token';

/**
 * The token lives in `localStorage`.
 *
 * The honest trade-off: this is readable by any script on the origin, so a
 * cross-site-scripting bug becomes a stolen session. An httpOnly cookie would
 * not be - but it needs the API on the same site, CSRF protection on every
 * mutation, and it cannot be sent from a native client. The backend issues a
 * bearer token (`AuthResponse.token`), and a bearer token has to be held
 * somewhere the browser can read. `sessionStorage` would narrow the window to a
 * single tab at the cost of signing the user out on every reload.
 */
export function readToken(): string | null {
  try {
    return window.localStorage.getItem(TOKEN_KEY);
  } catch {
    // Safari in private mode, and any browser with storage disabled. The app
    // still works; the session just does not survive a reload.
    return null;
  }
}

export function writeToken(token: string | null): void {
  try {
    if (token) {
      window.localStorage.setItem(TOKEN_KEY, token);
    } else {
      window.localStorage.removeItem(TOKEN_KEY);
    }
  } catch {
    /* see readToken */
  }
}

/** A failed request, with the backend's own message where there is one. */
export class ApiError extends Error {
  /** HTTP status, or 0 when the request never reached the server. */
  readonly status: number;
  /** Per-field validation messages from `ErrorResponse.details`. */
  readonly details: string[];
  /** True when the backend was unreachable - a different problem from a 4xx. */
  readonly isNetwork: boolean;

  constructor(message: string, status: number, details: string[] = [], isNetwork = false) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.details = details;
    this.isNetwork = isNetwork;
  }

  /** True for the statuses where retrying the same request could succeed. */
  get isRetryable(): boolean {
    return this.isNetwork || this.status === 429 || this.status >= 500;
  }
}

const NETWORK_MESSAGE =
  'Cannot reach the DevFlow API. Is the backend running on port 8080?';

function toApiError(error: unknown): ApiError {
  if (error instanceof ApiError) {
    return error;
  }
  if (!(error instanceof AxiosError)) {
    return new ApiError(error instanceof Error ? error.message : 'Unexpected error', 0);
  }
  if (!error.response) {
    // No response at all: connection refused, DNS, CORS, or the timeout below.
    // Worth naming explicitly - "Network Error" sends people looking at their
    // own code when the answer is that the API is not up.
    const timedOut = error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT';
    return new ApiError(
      timedOut ? 'The request took too long and was abandoned.' : NETWORK_MESSAGE,
      0,
      [],
      true,
    );
  }

  const { status, data } = error.response;
  const body = (typeof data === 'object' && data !== null ? data : {}) as Partial<ApiErrorBody>;
  return new ApiError(
    body.message ?? body.error ?? fallbackMessage(status),
    status,
    Array.isArray(body.details) ? body.details : [],
  );
}

function fallbackMessage(status: number): string {
  if (status === 401) return 'Your session has expired. Please sign in again.';
  if (status === 403) return 'Your role does not permit this action.';
  if (status === 404) return 'Not found.';
  if (status === 429) return 'Too many requests. Please slow down.';
  if (status >= 500) return 'The server ran into a problem. Please try again.';
  return `Request failed with status ${status}`;
}

export const http: AxiosInstance = axios.create({
  // Relative by default, so the Vite dev proxy handles it and the browser only
  // ever talks to one origin. See vite.config.ts.
  baseURL: import.meta.env.VITE_API_BASE_URL ?? '/api',
  timeout: 30_000,
  headers: { 'Content-Type': 'application/json' },
});

http.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = readToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

/* --- Session expiry ------------------------------------------------------- */

type UnauthorizedListener = () => void;
const unauthorizedListeners = new Set<UnauthorizedListener>();

/**
 * Registers a callback for "the token we were sending is no longer accepted".
 *
 * `AuthContext` is the only subscriber. The indirection exists because this
 * module cannot import React state and must not know about routing, but a 401 on
 * any of forty queries has to sign the user out exactly once.
 *
 * Returns an unsubscribe function, for the effect cleanup.
 */
export function onUnauthorized(listener: UnauthorizedListener): () => void {
  unauthorizedListeners.add(listener);
  return () => unauthorizedListeners.delete(listener);
}

/**
 * Login, registration and the OAuth exchange answer 401 for a wrong credential.
 * That is a form error, not an expired session, and treating it as one would
 * clear the token of whoever is already signed in - and bounce them to a login
 * screen mid-typing.
 */
function isCredentialCheck(url: string | undefined): boolean {
  return url?.includes('/auth/') ?? false;
}

http.interceptors.response.use(
  (response) => response,
  (error: unknown) => {
    const apiError = toApiError(error);
    const url = error instanceof AxiosError ? error.config?.url : undefined;

    if (apiError.status === 401 && !isCredentialCheck(url)) {
      writeToken(null);
      unauthorizedListeners.forEach((listener) => listener());
    }

    return Promise.reject(apiError);
  },
);
