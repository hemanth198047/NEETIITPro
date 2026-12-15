import AsyncStorage from "@react-native-async-storage/async-storage";
import * as Crypto from "expo-crypto";
import { api, ApiError, fetchRaw, uuid } from "./api";

/**
 * Offline store. Rules (docs/OFFLINE.md): downloads are verified against the manifest hash; they expire after the server's validity window;
 * answers made offline are queued with an id and sent later; the SERVER scores them. Tests are never available offline.
 */
export interface ManifestItem { type: "LESSON" | "QUESTIONS"; id: string; sha256: string; bytes: number; version?: number; count?: number }
export interface Manifest { generatedAt: string; validUntil: string; lite: boolean; items: ManifestItem[]; policy: string; downloadedAt?: string }
export interface OfflineQuestion { id: string; version: number; qtype: "SINGLE" | "MULTI" | "NUMERIC"; stem: string; options?: { id: string; text: string; whyWrong?: string }[]; answerKey: any; hints: string[]; solution: string; difficulty: number; expectedTimeSec: number; conceptCode: string; subject: string }
export interface SyncEvent { type: "PRACTICE_ANSWER"; clientEventId: string; questionId: string; questionVersion: number; answer: any; answeredAt: string; confidence?: string | null; hintsUsed: number; timeMs: number }

const K = { manifest: "offline:manifest", queue: "offline:queue", rejected: "offline:rejected", done: "offline:done", item: (t: string, id: string) => `offline:item:${t}:${id}`, hash: (t: string, id: string) => `offline:hash:${t}:${id}` };
const read = async <T,>(k: string, d: T): Promise<T> => { try { const v = await AsyncStorage.getItem(k); return v ? (JSON.parse(v) as T) : d; } catch { return d; } };

export async function loadManifest(): Promise<Manifest | null> { return read<Manifest | null>(K.manifest, null); }
export const isExpired = (m: Manifest | null) => !m || Date.now() > Date.parse(m.validUntil);

export async function refreshDownloads(lite: boolean, onProgress?: (done: number, total: number) => void): Promise<{ downloaded: number; kept: number; failed: number; manifest: Manifest }> {
  const mr = await fetchRaw(`/offline/manifest${lite ? "?lite=1" : ""}`);
  if (mr.code !== 200) throw new ApiError(mr.code, "Could not get the download list.");
  const manifest: Manifest = JSON.parse(mr.text);
  let downloaded = 0, kept = 0, failed = 0, i = 0;
  const old = await loadManifest();
  for (const it of manifest.items) {
    onProgress?.(i++, manifest.items.length);
    if ((await AsyncStorage.getItem(K.hash(it.type, it.id))) === it.sha256) { kept++; continue; } // resumable: only what is missing or changed
    try {
      const r = await fetchRaw(`/offline/items/${it.type.toLowerCase()}/${encodeURIComponent(it.id)}${lite ? "?lite=1" : ""}`);
      const digest = await Crypto.digestStringAsync(Crypto.CryptoDigestAlgorithm.SHA256, r.text);
      if (r.code !== 200 || digest !== it.sha256) { failed++; continue; } // corrupted or changed mid-download: do not keep it
      await AsyncStorage.multiSet([[K.item(it.type, it.id), r.text], [K.hash(it.type, it.id), it.sha256]]); downloaded++;
    } catch { failed++; }
  }
  for (const o of old?.items ?? []) if (!manifest.items.some((n) => n.type === o.type && n.id === o.id)) await AsyncStorage.multiRemove([K.item(o.type, o.id), K.hash(o.type, o.id)]);
  manifest.downloadedAt = new Date().toISOString();
  if (failed === 0) await AsyncStorage.setItem(K.manifest, JSON.stringify(manifest)); // a partial refresh keeps the old validity window
  onProgress?.(manifest.items.length, manifest.items.length);
  return { downloaded, kept, failed, manifest };
}

export async function storedLessons(): Promise<any[]> {
  const m = await loadManifest(); if (!m || isExpired(m)) return [];
  const out: any[] = [];
  for (const it of m.items) if (it.type === "LESSON") { const raw = await AsyncStorage.getItem(K.item("LESSON", it.id)); if (raw) out.push(JSON.parse(raw)); }
  return out;
}
export async function storedLesson(id: string): Promise<any | null> { return (await storedLessons()).find((l) => l.id === id) ?? null; }
export async function storedQuestions(): Promise<OfflineQuestion[]> {
  const m = await loadManifest(); if (!m || isExpired(m)) return [];
  const out: OfflineQuestion[] = [];
  for (const it of m.items) if (it.type === "QUESTIONS") { const raw = await AsyncStorage.getItem(K.item("QUESTIONS", it.id)); if (raw) out.push(...(JSON.parse(raw).questions as OfflineQuestion[])); }
  return out;
}

/** Instant, provisional feedback only. The server rescoring is the one that counts. */
export function localCorrect(q: OfflineQuestion, answer: any): boolean {
  if (q.qtype === "NUMERIC") {
    const v = Number(answer?.value), key = Number(q.answerKey.value); if (!Number.isFinite(v)) return false;
    const tol = q.answerKey.absTol != null ? Number(q.answerKey.absTol) : q.answerKey.relTol != null ? Math.abs(key) * Number(q.answerKey.relTol) : 0;
    return Math.abs(v - key) <= tol + 1e-9;
  }
  const a = [...(answer?.selected ?? [])].sort().join(","), k = [...(q.answerKey.correct ?? [])].sort().join(",");
  return a === k;
}

export async function doneIds(): Promise<Set<string>> { return new Set(await read<string[]>(K.done, [])); }
export async function recordAnswer(q: OfflineQuestion, answer: any, confidence: string | null, hintsUsed: number, timeMs: number) {
  const queue = await read<SyncEvent[]>(K.queue, []);
  queue.push({ type: "PRACTICE_ANSWER", clientEventId: uuid(), questionId: q.id, questionVersion: q.version, answer, answeredAt: new Date().toISOString(), confidence, hintsUsed, timeMs });
  await AsyncStorage.setItem(K.queue, JSON.stringify(queue));
  const done = await doneIds(); done.add(q.id); await AsyncStorage.setItem(K.done, JSON.stringify([...done]));
}
export async function queueLength(): Promise<number> { return (await read<SyncEvent[]>(K.queue, [])).length; }
export async function rejectedLog(): Promise<{ questionId: string; reason: string }[]> { return read(K.rejected, []); }

/** Sends queued answers in batches. Per-event results decide what leaves the queue; a network failure leaves everything in place. */
export async function flushQueue(): Promise<{ applied: number; duplicates: number; rejected: number; remaining: number; offline?: boolean }> {
  let applied = 0, duplicates = 0, rejected = 0;
  while (true) {
    const queue = await read<SyncEvent[]>(K.queue, []); if (queue.length === 0) break;
    const batch = queue.slice(0, 100);
    let res: any;
    try { res = await api("POST", "/offline/sync", { events: batch }); } catch (e) { if (e instanceof ApiError && e.status === 0) return { applied, duplicates, rejected, remaining: queue.length, offline: true }; throw e; }
    const log = await read<{ questionId: string; reason: string }[]>(K.rejected, []);
    res.results.forEach((r: any, i: number) => { if (r.status === "REJECTED") { rejected++; log.push({ questionId: batch[i].questionId, reason: r.reason }); } else if (r.status === "APPLIED") applied++; else duplicates++; });
    await AsyncStorage.multiSet([[K.queue, JSON.stringify(queue.slice(batch.length))], [K.rejected, JSON.stringify(log.slice(-50))]]);
  }
  return { applied, duplicates, rejected, remaining: 0 };
}
