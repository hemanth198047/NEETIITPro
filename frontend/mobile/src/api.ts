import * as SecureStore from "expo-secure-store";
import { createClient, type DeletePath, type GetPath, type Method, type PostPath, type PutPath, type WithQuery } from "./api.gen";

// Android emulator reaches the host machine at 10.0.2.2. Override with EXPO_PUBLIC_API_URL for a device on your LAN.
const BASE = (process.env.EXPO_PUBLIC_API_URL ?? "http://10.0.2.2:8080") + "/api/v1";
const KEY = "neetiitpro_token";
let token: string | null = null;

export class ApiError extends Error { constructor(public status: number, message: string, public code = "ERROR") { super(message); } }

export async function loadToken() { token = await SecureStore.getItemAsync(KEY); return token; }
export async function setToken(t: string | null) { token = t; if (t) await SecureStore.setItemAsync(KEY, t); else await SecureStore.deleteItemAsync(KEY); }

/** Every call is checked against the contract at compile time (api.gen.ts, generated from packages/contracts/openapi.json). */
export function api<T = any>(method: "GET", path: WithQuery<GetPath>): Promise<T>;
export function api<T = any>(method: "POST", path: WithQuery<PostPath>, body?: unknown): Promise<T>;
export function api<T = any>(method: "PUT", path: WithQuery<PutPath>, body?: unknown): Promise<T>;
export function api<T = any>(method: "DELETE", path: WithQuery<DeletePath>, body?: unknown): Promise<T>;
export async function api<T = any>(method: Method, path: string, body?: unknown): Promise<T> {
  let res: Response;
  try {
    res = await fetch(BASE + path, { method, headers: { "Content-Type": "application/json", "X-NeetIITPro-Client": "mobile", ...(token ? { Authorization: `Bearer ${token}` } : {}) }, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch { throw new ApiError(0, "Can't reach the server. Check your connection."); }
  const text = await res.text(); const data = text ? JSON.parse(text) : {};
  if (!res.ok) throw new ApiError(res.status, data.message ?? `Request failed (${res.status})`, data.error ?? "ERROR");
  return data as T;
}
export const uuid = () => "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => { const r = (Math.random() * 16) | 0; return (c === "x" ? r : (r & 3) | 8).toString(16); });

/** Raw response text, so a downloaded item can be hashed exactly as the server hashed it. */
export async function fetchRaw(path: WithQuery<GetPath>): Promise<{ code: number; text: string }> {
  let res: Response;
  try { res = await fetch(BASE + path, { headers: { "X-NeetIITPro-Client": "mobile", ...(token ? { Authorization: `Bearer ${token}` } : {}) } }); }
  catch { throw new ApiError(0, "Can't reach the server. Check your connection."); }
  return { code: res.status, text: await res.text() };
}

/** One named function per route, e.g. client.getLessonsId({ id }). */
export const client = createClient(api as (m: Method, p: string, b?: unknown) => Promise<any>);
