import axios, { AxiosError, InternalAxiosRequestConfig } from "axios";
import type { AuthResponse, Role } from "../types";


/** What auth-service really sends for login and refresh. */
export interface AuthApiResponse {
  accessToken: string;
  expiresIn: number;
  user: { id: string; email: string; name: string; roles: Role[] };
}

/** Reshape it into the form the UI uses (fullName, expiresInSeconds). */
export const toAuthResponse = (d: AuthApiResponse): AuthResponse => ({
  accessToken: d.accessToken,
  expiresInSeconds: d.expiresIn,
  user: { id: d.user.id, email: d.user.email, fullName: d.user.name, roles: d.user.roles },
});

/**
 * HTTP layer.
 *  - The access token lives ONLY in this variable (memory): JavaScript on another page or a stolen localStorage cannot hold it.
 *  - The refresh token is an HttpOnly cookie that JavaScript cannot read; the browser sends it to /api/auth/refresh.
 *  - When a call answers 401 the session is refreshed ONCE and the call is repeated.
 */
let accessToken: string | null = null;
type SessionListener = (auth: AuthResponse | null) => void;
let listener: SessionListener = () => { };

export const setAccessToken = (token: string | null): void => {
  accessToken = token;
};

/** AuthContext registers here to learn when the session was renewed or lost. */
export const setSessionListener = (l: SessionListener): void => {
  listener = l;
};

export const http = axios.create({ baseURL: "/api", withCredentials: true, timeout: 20_000 });

http.interceptors.request.use((config) => {
  if (accessToken) {
    config.headers.set("Authorization", `Bearer ${accessToken}`);
  }
  return config;
});

/**
 * Single flight: if several calls need a refresh at the same moment (or React StrictMode runs an effect twice), they all
 * share ONE request. Two parallel refreshes would use the same cookie, and the server treats reuse of a refresh token as theft.
 */
let inflight: Promise<AuthResponse | null> | null = null;

export function refreshSession(): Promise<AuthResponse | null> {
  if (!inflight) {
    inflight = axios
      .post<AuthApiResponse>("/api/auth/refresh", null, {
        withCredentials: true,
        headers: { "X-Requested-With": "XMLHttpRequest" },   // a cross-site form cannot send this header (CSRF protection)
      })
      .then((r) => {
        const a = toAuthResponse(r.data);
        accessToken = a.accessToken;
        listener(a);
        return a;
      })
      .catch(() => {
        accessToken = null;
        listener(null);
        return null;
      })
      .finally(() => {
        inflight = null;
      });
  }
  return inflight;
}

type RetriableConfig = InternalAxiosRequestConfig & { _retried?: boolean };

http.interceptors.response.use(
  (response) => response,
  async (error: AxiosError) => {
    const original = error.config as RetriableConfig | undefined;
    const url = original?.url ?? "";
    const isAuthCall = url.startsWith("/auth/");
    if (error.response?.status === 401 && original && !original._retried && !isAuthCall) {
      original._retried = true;
      const session = await refreshSession();
      if (session) {
        original.headers.set("Authorization", `Bearer ${session.accessToken}`);
        return http(original);
      }
    }
    return Promise.reject(error);
  },
);

/** A backend error in one simple shape for the UI. */
export interface ApiProblem {
  status: number;
  code: string;
  message: string;
  fields?: Record<string, string>;
}

export function toProblem(e: unknown): ApiProblem {
  if (axios.isAxiosError(e)) {
    if (e.response) {
      const body = e.response.data as { detail?: string; code?: string; fields?: Record<string, string> } | undefined;
      return {
        status: e.response.status,
        code: body?.code ?? "ERROR",
        message: body?.detail ?? "Something went wrong. Please try again.",
        fields: body?.fields ?? {},
      };
    }
    return { status: 0, code: "NETWORK", message: "Cannot reach the server. Check your connection and try again." };
  }
  return { status: 0, code: "UNKNOWN", message: e instanceof Error ? e.message : "Unexpected error" };
}
