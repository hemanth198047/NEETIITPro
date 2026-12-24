// Thin typed client for the NEETIITPro API. Web uses the HttpOnly session cookie; no token is stored in JS.
// Paths are checked against the contract at compile time (api.gen.ts, generated from packages/contracts/openapi.json).
import { createClient, type DeletePath, type GetPath, type Method, type PostPath, type PutPath, type WithQuery } from "./api.gen";
export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string, public requestId?: string) { super(message); }
}

export async function api<T = any>(method: Method, path: string, body?: unknown): Promise<T> {
  let res: Response;
  try {
    res = await fetch(`/api/v1${path}`, {
      method,
      credentials: "same-origin",
      headers: body === undefined ? {} : { "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new ApiError(0, "NETWORK", "Can't reach the server. Check your connection and try again.");
  }
  const text = await res.text();
  const data = text ? JSON.parse(text) : {};
  if (!res.ok) throw new ApiError(res.status, data.error ?? "ERROR", data.message ?? `Request failed (${res.status})`, data.requestId);
  return data as T;
}

export const get = <T = any>(p: WithQuery<GetPath>) => api<T>("GET", p);
export const post = <T = any>(p: WithQuery<PostPath>, b: unknown = {}) => api<T>("POST", p, b);
export const put = <T = any>(p: WithQuery<PutPath>, b: unknown = {}) => api<T>("PUT", p, b);
// a JSON content type is required on every non-GET request (CSRF defence), so DELETE sends an empty JSON body
export const del = <T = any>(p: WithQuery<DeletePath>) => api<T>("DELETE", p, {});
/** One named function per route, e.g. client.getLessonsId({ id }). */
export const client = createClient(api);

export function uuid(): string {
  return crypto.randomUUID ? crypto.randomUUID() :
    "10000000-1000-4000-8000-100000000000".replace(/[018]/g, (c) => (+c ^ (crypto.getRandomValues(new Uint8Array(1))[0] & (15 >> (+c / 4)))).toString(16));
}

export const SUBJECT_NAME: Record<string, string> = { PHYSICS: "Physics", CHEMISTRY: "Chemistry", BIOLOGY: "Biology", BOTANY: "Botany", ZOOLOGY: "Zoology", MATHEMATICS: "Mathematics" };
export const ROLE_NAME: Record<string, string> = {
  STUDENT: "Student", PARENT: "Parent", TEACHER: "Teacher", CONTENT_AUTHOR: "Content author", CONTENT_REVIEWER: "Subject reviewer",
  CONTENT_APPROVER: "Approver", INSTITUTE_ADMIN: "Institute admin", PLATFORM_ADMIN: "Platform admin",
};
