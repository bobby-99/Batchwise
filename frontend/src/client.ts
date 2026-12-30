import type { components } from "./api";
import { QueryClient } from "@tanstack/react-query";
export type Schema = components["schemas"];
export const cache = new QueryClient({
  defaultOptions: {
    queries: { retry: false, refetchOnWindowFocus: false, staleTime: 30000 },
    mutations: { retry: false },
  },
});
export class Failure extends Error {
  constructor(
    public code: number,
    detail?: string,
    public response?: unknown,
  ) {
    super(
      (
        {
          401: "Please sign in again.",
          403: "Your role cannot perform this action.",
          404: "This record is unavailable.",
          429: "Request limit reached. Try later or contact the operator if the example store is full.",
          502: "Server unavailable. Try again in a moment.",
          503: "Server starting. Please retry shortly.",
        } as Record<number, string>
      )[code] ||
        detail ||
        "The request could not be completed.",
    );
  }
}
export async function request<T>(
  path: string,
  options: RequestInit = {},
  token?: string,
  status?: (code: number) => void,
): Promise<T> {
  const headers = new Headers(options.headers);
  if (token) headers.set("Authorization", "Bearer " + token);
  if (options.body) headers.set("Content-Type", "application/json");
  const res = await fetch("/api" + path, {
    ...options,
    headers,
    credentials: "same-origin",
    signal: AbortSignal.timeout(150000),
  });
  status?.(res.status);
  if (res.status === 204) return undefined as T;
  const json = await res.json().catch(() => null);
  if (!res.ok || !json) throw new Failure(res.status, json?.detail, json);
  return json;
}
export function auth<T>(command: string, body?: unknown) {
  return navigator.locks.request("batchwise-cookie", async () => {
    const { token } = await request<Schema["Csrf"]>("/auth/csrf");
    return request<T>("/auth/" + command, {
      method: "POST",
      headers: { "X-XSRF-TOKEN": token },
      body: JSON.stringify(body),
    });
  });
}
let access = "";
let pending: Promise<void> | undefined;
const currentUser = () => sessionStorage.getItem("actor");
export async function login(credentials: Schema["Login"] | "BUYER" | "SELLER") {
  const result =
    typeof credentials === "string"
      ? await auth<Schema["Access"]>("demo/" + credentials)
      : await auth<Schema["Access"]>("login", credentials);
  const me = await request<Schema["Actor"]>("/me", {}, result.accessToken);
  cache.clear();
  access = result.accessToken;
  sessionStorage.setItem("actor", me.user);
  return me;
}
export async function logout() {
  await auth("logout");
  access = "";
  sessionStorage.removeItem("actor");
  cache.clear();
}
async function renew() {
  const result = await auth<Schema["Access"]>("refresh");
  const me = await request<Schema["Actor"]>("/me", {}, result.accessToken);
  if (me.user !== currentUser()) throw new Failure(401);
  access = result.accessToken;
}
function refresh() {
  if (!currentUser()) throw new Failure(401);
  return (pending ??= renew().finally(() => {
    pending = undefined;
  }));
}
export async function api<T>(path: string, options: RequestInit = {}) {
  if (!access) await refresh();
  const sent = access;
  try {
    return await request<T>(path, options, sent);
  } catch (e) {
    if (!(e instanceof Failure) || e.code !== 401) throw e;
    if (sent === access) await refresh();
    return request<T>(path, options, access);
  }
}
export async function list<T>(path: string) {
  const rows: T[] = [];
  for (let page = 0; ; page++) {
    const chunk = await api<T[]>(
      path + (path.includes("?") ? "&" : "?") + "size=100&page=" + page,
    );
    rows.push(...chunk);
    if (chunk.length < 100) return rows;
  }
}
export const short = (id?: string | null) =>
  id?.slice(0, 8).toUpperCase() || "—";
export const when = (value?: string | null) =>
  value
    ? new Date(value).toLocaleString("en-IN", {
        timeZone: "Asia/Kolkata",
        dateStyle: "medium",
        timeStyle: "short",
      }) + " IST"
    : "—";
export const state = (value: string) =>
  value.toLowerCase().replaceAll("_", " ");
