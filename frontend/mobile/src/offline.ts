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

const K = { manifest: "offline:manifest", queue: "offline:queue", rejected: "offline:rejected", done: "offline:done", excluded: "offline:excluded", lastSync: "offline:lastSync",
  item: (t: string, id: string) => `offline:item:${t}:${id}`, hash: (t: string, id: string) => `offline:hash:${t}:${id}` };
const ikey = (it: { type: string; id: string }) => `${it.type}:${it.id}`;
const read = async <T,>(k: string, d: T): Promise<T> => { try { const v = await AsyncStorage.getItem(k); return v ? (JSON.parse(v) as T) : d; } catch { return d; } };

export async function loadManifest(): Promise<Manifest | null> { return read<Manifest | null>(K.manifest, null); }
export const isExpired = (m: Manifest | null) => !m || Date.now() > Date.parse(m.validUntil);

export async function refreshDownloads(lite: boolean, onProgress?: (done: number, total: number) => void): Promise<{ downloaded: number; kept: number; failed: number; manifest: Manifest }> {
  const mr = await fetchRaw(`/offline/manifest${lite ? "?lite=1" : ""}`);
  if (mr.code !== 200) throw new ApiError(mr.code, "Could not get the download list.");
  const manifest: Manifest = JSON.parse(mr.text);
  let downloaded = 0, kept = 0, failed = 0, i = 0;
  const old = await loadManifest();
  const excluded = new Set(await read<string[]>(K.excluded, [])); // OFF-01: items the student removed stay off this phone until they ask for them again
  for (const it of manifest.items) {
    onProgress?.(i++, manifest.items.length);
    if (excluded.has(ikey(it))) { await AsyncStorage.multiRemove([K.item(it.type, it.id), K.hash(it.type, it.id)]); continue; }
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

// ------------------------------------------------------------------ OFF-01: storage screen and background sync
export interface StoredItem { type: "LESSON" | "QUESTIONS"; id: string; title: string; bytes: number; stored: boolean; excluded: boolean }
/** What is on this phone: each downloadable item, whether it is stored, its size, and whether the student removed it. */
export async function storageReport(): Promise<{ items: StoredItem[]; storedBytes: number; manifest: Manifest | null; queue: number; lastSync: { at: string; summary: string } | null }> {
  const m = await loadManifest(); const excluded = new Set(await read<string[]>(K.excluded, []));
  const items: StoredItem[] = []; let storedBytes = 0;
  for (const it of m?.items ?? []) {
    const raw = await AsyncStorage.getItem(K.item(it.type, it.id));
    let title = it.id;
    if (raw) { try { const j = JSON.parse(raw); title = it.type === "LESSON" ? j.title ?? it.id : `${(j.questions ?? []).length} practice questions${j.questions?.[0]?.subject ? " · " + j.questions[0].subject.charAt(0) + j.questions[0].subject.slice(1).toLowerCase() : ""}`; } catch { /* keep the id */ } }
    else if (it.type === "QUESTIONS") title = `${it.count ?? "?"} practice questions (${it.id})`;
    const bytes = raw ? raw.length : 0; storedBytes += bytes;
    items.push({ type: it.type, id: it.id, title, bytes: raw ? bytes : it.bytes, stored: !!raw, excluded: excluded.has(ikey(it)) });
  }
  return { items, storedBytes, manifest: m, queue: await queueLength(), lastSync: await read(K.lastSync, null) };
}
/** Removes one item from this phone and keeps it off at the next refresh. Saved answers are never touched. */
export async function removeItem(type: string, id: string) {
  const ex = new Set(await read<string[]>(K.excluded, [])); ex.add(`${type}:${id}`);
  await AsyncStorage.multiRemove([K.item(type, id), K.hash(type, id)]); await AsyncStorage.setItem(K.excluded, JSON.stringify([...ex]));
}
/** Allows a removed item again; it is downloaded at the next refresh. */
export async function restoreItem(type: string, id: string) {
  const ex = new Set(await read<string[]>(K.excluded, [])); ex.delete(`${type}:${id}`); await AsyncStorage.setItem(K.excluded, JSON.stringify([...ex]));
}
/** Deletes every download from this phone. Answers waiting to be sent are kept, so nothing the student did is lost. */
export async function clearDownloads() {
  const m = await loadManifest(); const keys: string[] = [K.manifest];
  for (const it of m?.items ?? []) keys.push(K.item(it.type, it.id), K.hash(it.type, it.id));
  await AsyncStorage.multiRemove(keys);
}
/** One sync pass, used by the background task and when the app returns to the foreground. Never throws. */
export async function syncNow(reason: "background" | "foreground" | "manual"): Promise<string> {
  let summary: string;
  try {
    if ((await queueLength()) === 0) { await AsyncStorage.setItem(K.lastSync, JSON.stringify({ at: new Date().toISOString(), summary: `${reason}: nothing to send.` })).catch(() => undefined); return "Nothing to send."; }
    const r = await flushQueue();
    summary = r.offline ? "No connection; answers are still saved on this phone." : `${r.applied} answer(s) recorded${r.duplicates ? `, ${r.duplicates} already known` : ""}${r.rejected ? `, ${r.rejected} not accepted` : ""}.`;
  } catch { summary = "The server could not be reached or refused the sync; answers are still saved."; }
  await AsyncStorage.setItem(K.lastSync, JSON.stringify({ at: new Date().toISOString(), summary: `${reason}: ${summary}` })).catch(() => undefined);
  return summary;
}
