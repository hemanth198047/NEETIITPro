import { useCallback, useEffect, useState } from "react";
import { ActivityIndicator, Pressable, ScrollView, Switch, Text, TextInput, View } from "react-native";
import { api, ApiError } from "./api";
import { OfflineQuestion, doneIds, flushQueue, isExpired, loadManifest, localCorrect, queueLength, recordAnswer, refreshDownloads, rejectedLog, storedQuestions } from "./offline";
import { Settings, updateSettings } from "./settings";

export interface Theme { bg: string; surface: string; ink: string; ink2: string; rule: string; teal: string; tealInk: string; ok: string; bad: string }

function Btn({ t, label, onPress, quiet, disabled }: { t: Theme; label: string; onPress(): void; quiet?: boolean; disabled?: boolean }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityState={{ disabled: !!disabled }} disabled={disabled} onPress={onPress}
      style={{ minHeight: 48, paddingHorizontal: 16, justifyContent: "center", borderRadius: 6, borderWidth: 1, borderColor: t.teal, backgroundColor: quiet ? "transparent" : t.teal, opacity: disabled ? 0.5 : 1, marginRight: 8, marginBottom: 8 }}>
      <Text style={{ color: quiet ? t.teal : t.tealInk, fontWeight: "600", fontSize: 16 }}>{label}</Text>
    </Pressable>
  );
}
const H1 = ({ t, children }: { t: Theme; children: string }) => <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 24, fontWeight: "700", marginBottom: 8 }}>{children}</Text>;
const P = ({ t, children, muted }: { t: Theme; children: React.ReactNode; muted?: boolean }) => <Text style={{ color: muted ? t.ink2 : t.ink, fontSize: 16, lineHeight: 23, marginBottom: 8 }}>{children}</Text>;
const msg = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");

// ------------------------------------------------------------------ today's plan (online)
export function PlanScreen({ t }: { t: Theme }) {
  const [plan, setPlan] = useState<any>(null); const [err, setErr] = useState("");
  const load = useCallback(() => { setErr(""); api("GET", "/plan/today").then(setPlan).catch((e) => setErr(e instanceof ApiError && e.status === 409 ? "Set up your study profile in the web app first (profile editing is not in the mobile app yet)." : msg(e))); }, []);
  useEffect(load, [load]);
  if (err) return <ScrollView contentContainerStyle={{ padding: 16 }}><H1 t={t}>Today</H1><P t={t}>{err}</P><Btn t={t} label="Try again" onPress={load} /></ScrollView>;
  if (!plan) return <ActivityIndicator accessibilityLabel="Loading plan" color={t.teal} style={{ marginTop: 24 }} />;
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <H1 t={t}>Today</H1>
      {plan.messages.map((m: string, i: number) => <P key={i} t={t}>{m}</P>)}
      <P t={t} muted>{plan.plannedMinutes} minutes planned, plus about {plan.breakMinutes} minutes of breaks. No streaks are kept.</P>
      {plan.items.length === 0 ? <P t={t}>Nothing is planned. Pick any lesson you like.</P> : plan.items.map((it: any) => (
        <View key={it.id} style={{ borderBottomWidth: 1, borderColor: t.rule, paddingVertical: 10, opacity: it.status === "PLANNED" ? 1 : 0.6 }}>
          <Text style={{ color: t.ink, fontSize: 17, fontWeight: "600" }}>{it.title} ({it.minutes} min)</Text>
          <Text style={{ color: t.ink2 }}>{it.why}</Text>
          {it.status === "PLANNED" ? <View style={{ marginTop: 6 }}><Btn t={t} quiet label={`Mark done: ${it.title}`} onPress={async () => { try { await api("POST", `/plan/items/${it.id}/override`, { action: "DONE" }); load(); } catch (e) { setErr(msg(e)); } }} /></View>
            : <Text style={{ color: t.ink2 }}>{it.status === "DONE" ? "Done" : it.status === "SKIPPED" ? "Skipped" : "Moved"}</Text>}
        </View>))}
      <P t={t} muted>Skipping or moving an item (with a reason) is available in the web app.</P>
    </ScrollView>
  );
}

// ------------------------------------------------------------------ error notebook (online)
const CAUSES: [string, string][] = [["KNOWLEDGE_GAP", "Did not know"], ["MISCONCEPTION", "Believed something wrong"], ["CALCULATION", "Calculation slip"], ["READING", "Misread"], ["TIME_PRESSURE", "Ran out of time"], ["GUESSING", "Guessed"]];
export function NotebookScreen({ t }: { t: Theme }) {
  const [d, setD] = useState<any>(null); const [err, setErr] = useState("");
  const load = useCallback(() => { api("GET", "/notebook").then(setD).catch((e) => setErr(msg(e))); }, []);
  useEffect(load, [load]);
  if (err) return <ScrollView contentContainerStyle={{ padding: 16 }}><H1 t={t}>Error notebook</H1><P t={t}>{err}</P></ScrollView>;
  if (!d) return <ActivityIndicator accessibilityLabel="Loading notebook" color={t.teal} style={{ marginTop: 24 }} />;
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <H1 t={t}>Error notebook</H1>
      <P t={t} muted>Say why each answer went wrong. The suggestion is only a guess; your own choice is what counts.</P>
      {d.entries.length === 0 ? <P t={t}>No wrong answers yet.</P> : d.entries.map((n: any) => (
        <View key={n.id} style={{ borderBottomWidth: 1, borderColor: t.rule, paddingVertical: 10 }}>
          <Text style={{ color: t.ink, fontWeight: "600" }}>{n.conceptTitle}</Text>
          <Text style={{ color: t.ink, marginVertical: 4 }}>{n.stem}</Text>
          <Text style={{ color: t.ink2, marginBottom: 4 }}>{n.cause ? `Your cause: ${CAUSES.find((c) => c[0] === n.cause)?.[1]}` : n.suggestedCause ? `Suggested: ${CAUSES.find((c) => c[0] === n.suggestedCause)?.[1]}` : "Choose why it went wrong:"}</Text>
          <View style={{ flexDirection: "row", flexWrap: "wrap" }}>{CAUSES.map(([k, label]) => <Btn key={k} t={t} quiet={n.cause !== k} label={label} onPress={async () => { try { await api("POST", `/notebook/${n.id}`, { cause: k, note: n.note }); load(); } catch (e) { setErr(msg(e)); } }} />)}</View>
        </View>))}
    </ScrollView>
  );
}

// ------------------------------------------------------------------ offline: downloads, practice, sync
function OfflinePractice({ t, onBack }: { t: Theme; onBack(): void }) {
  const [q, setQ] = useState<OfflineQuestion | null | undefined>(undefined); const [sel, setSel] = useState<string[]>([]); const [num, setNum] = useState("");
  const [res, setRes] = useState<{ ok: boolean } | null>(null); const [t0, setT0] = useState(Date.now()); const [conf, setConf] = useState<string | null>(null);
  const next = useCallback(async () => {
    setRes(null); setSel([]); setNum(""); setConf(null);
    const [qs, done] = await Promise.all([storedQuestions(), doneIds()]);
    const left = qs.filter((x) => !done.has(x.id)).sort((a, b) => a.difficulty - b.difficulty);
    setQ(left[0] ?? null); setT0(Date.now());
  }, []);
  useEffect(() => { next(); }, [next]);
  if (q === undefined) return <ActivityIndicator accessibilityLabel="Loading" color={t.teal} style={{ marginTop: 24 }} />;
  if (q === null) return <ScrollView contentContainerStyle={{ padding: 16 }}><H1 t={t}>Offline practice</H1><P t={t}>No more downloaded questions to answer. Connect and refresh your downloads for more.</P><Btn t={t} label="Back" onPress={onBack} /></ScrollView>;
  const answer = q.qtype === "NUMERIC" ? (num.trim() ? { value: num } : null) : sel.length ? { selected: [...sel].sort() } : null;
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }} keyboardShouldPersistTaps="handled">
      <H1 t={t}>Offline practice</H1>
      <P t={t} muted>Answers are saved on this device and checked by the server when you reconnect.</P>
      <Text style={{ color: t.ink, fontSize: 17, lineHeight: 25, marginBottom: 12 }}>{q.stem}</Text>
      {q.qtype === "NUMERIC" ? <TextInput accessibilityLabel="Your answer, a number" keyboardType="numbers-and-punctuation" value={num} editable={!res} onChangeText={setNum} style={{ borderWidth: 1, borderColor: t.ink2, borderRadius: 6, padding: 12, minHeight: 48, color: t.ink, backgroundColor: t.surface, fontSize: 16, marginBottom: 12 }} />
        : (q.options ?? []).map((o) => { const on = sel.includes(o.id); const right = q.answerKey.correct?.includes(o.id);
          return <Pressable key={o.id} accessibilityRole={q.qtype === "MULTI" ? "checkbox" : "radio"} accessibilityState={{ checked: on, selected: on }} disabled={!!res} onPress={() => setSel(q.qtype === "MULTI" ? (on ? sel.filter((x) => x !== o.id) : [...sel, o.id]) : [o.id])}
            style={{ minHeight: 48, padding: 12, borderWidth: 1, borderRadius: 6, marginBottom: 8, backgroundColor: t.surface, borderColor: res ? (right ? t.ok : on ? t.bad : t.rule) : on ? t.teal : t.rule }}>
            <Text style={{ color: t.ink, fontSize: 16 }}>{on ? "● " : "○ "}{o.id}. {o.text}</Text>
            {res && !right && o.whyWrong ? <Text style={{ color: t.ink2 }}>{on ? "Your choice. " : ""}{o.whyWrong}</Text> : null}</Pressable>; })}
      {!res ? (
        <View>
          <View style={{ flexDirection: "row", flexWrap: "wrap" }}>{[["LOW", "Guessing"], ["MEDIUM", "Fairly sure"], ["HIGH", "Certain"]].map(([v, l]) => <Btn key={v} t={t} quiet={conf !== v} label={l} onPress={() => setConf(v)} />)}</View>
          <Btn t={t} label="Check answer" disabled={!answer} onPress={async () => { await recordAnswer(q, answer, conf, 0, Date.now() - t0); setRes({ ok: localCorrect(q, answer) }); }} />
        </View>
      ) : (
        <View><Text accessibilityLiveRegion="polite" style={{ color: res.ok ? t.ok : t.bad, fontWeight: "600", marginBottom: 6 }}>{res.ok ? "Looks correct." : "Not correct."} This is provisional until the server checks it.</Text>
          <P t={t}>Solution: {q.solution}</P><Btn t={t} label="Next question" onPress={next} /><Btn t={t} quiet label="Back" onPress={onBack} /></View>)}
    </ScrollView>
  );
}

export function OfflineScreen({ t, lite }: { t: Theme; lite: boolean }) {
  const [info, setInfo] = useState<{ count: number; validUntil?: string; expired: boolean; queue: number; rejected: number } | null>(null);
  const [busy, setBusy] = useState(""); const [out, setOut] = useState(""); const [practice, setPractice] = useState(false);
  const refresh = useCallback(async () => { const m = await loadManifest(); setInfo({ count: m?.items.length ?? 0, validUntil: m?.validUntil, expired: isExpired(m), queue: await queueLength(), rejected: (await rejectedLog()).length }); }, []);
  useEffect(() => { refresh(); }, [refresh]);
  if (practice) return <OfflinePractice t={t} onBack={() => { setPractice(false); refresh(); }} />;
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <H1 t={t}>Offline</H1>
      <P t={t} muted>Download lessons and practice questions to use without a connection. Tests can never be taken offline. Downloads stay valid for 14 days.</P>
      {!info ? <ActivityIndicator accessibilityLabel="Loading" color={t.teal} /> : (
        <View>
          <P t={t}>{info.count === 0 ? "Nothing downloaded yet." : `${info.count} items on this device. ${info.expired ? "They have expired: refresh them." : "Valid until " + new Date(info.validUntil!).toLocaleDateString("en-IN")}.`}{lite ? " Text-first mode is on: figures are left out." : ""}</P>
          <P t={t}>{info.queue} answer(s) waiting to be sent.{info.rejected ? ` ${info.rejected} were not accepted by the server.` : ""}</P>
        </View>)}
      {out ? <Text accessibilityLiveRegion="polite" style={{ color: t.ink, marginBottom: 8 }}>{out}</Text> : null}
      <View style={{ flexDirection: "row", flexWrap: "wrap" }}>
        <Btn t={t} label={busy === "dl" ? "Downloading…" : "Download or refresh"} disabled={!!busy} onPress={async () => { setBusy("dl"); setOut(""); try { const r = await refreshDownloads(lite, (d, n) => setOut(`Downloading ${d} of ${n}…`)); setOut(`Done: ${r.downloaded} new, ${r.kept} already up to date${r.failed ? `, ${r.failed} failed (try again; your previous downloads were kept)` : ""}.`); } catch (e) { setOut(msg(e)); } setBusy(""); refresh(); }} />
        <Btn t={t} quiet label={busy === "sync" ? "Sending…" : "Send saved answers"} disabled={!!busy || (info?.queue ?? 0) === 0} onPress={async () => { setBusy("sync"); try { const r = await flushQueue(); setOut(r.offline ? "No connection. Your answers are still saved." : `Sent: ${r.applied} recorded, ${r.duplicates} already known, ${r.rejected} not accepted.`); } catch (e) { setOut(msg(e)); } setBusy(""); refresh(); }} />
        <Btn t={t} quiet label="Practise offline" disabled={!info || info.count === 0 || info.expired} onPress={() => setPractice(true)} />
      </View>
    </ScrollView>
  );
}

// ------------------------------------------------------------------ settings
export function SettingsScreen({ t, s }: { t: Theme; s: Settings }) {
  const [prefs, setPrefs] = useState<any>(null); const [err, setErr] = useState("");
  useEffect(() => { api("GET", "/me/notification-prefs").then(setPrefs).catch((e) => setErr(msg(e))); }, []);
  const row = (label: string, value: boolean, onChange: (v: boolean) => void) => (
    <View style={{ flexDirection: "row", justifyContent: "space-between", alignItems: "center", minHeight: 52, borderBottomWidth: 1, borderColor: t.rule }}>
      <Text style={{ color: t.ink, fontSize: 16, flex: 1 }}>{label}</Text><Switch accessibilityLabel={label} value={value} onValueChange={onChange} />
    </View>);
  const save = async (patch: any) => { const next = { ...prefs, ...patch }; setPrefs(next); try { await api("PUT", "/me/notification-prefs", next); } catch (e) { setErr(msg(e)); } };
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <H1 t={t}>Settings</H1>
      {row("Text-first mode (leave out figures to save data)", s.lite, (v) => updateSettings({ lite: v }))}
      {row("Higher contrast", s.highContrast, (v) => updateSettings({ highContrast: v }))}
      <P t={t} muted>Text size follows your phone's font-size setting.</P>
      <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 19, fontWeight: "700", marginTop: 16, marginBottom: 6 }}>Reminders</Text>
      {err ? <P t={t}>{err}</P> : null}
      {prefs ? <View>{row("Revision is ready", prefs.revisionDue, (v) => save({ revisionDue: v }))}{row("A test is closing soon", prefs.testWindow, (v) => save({ testWindow: v }))}</View> : <ActivityIndicator accessibilityLabel="Loading" color={t.teal} />}
      <P t={t} muted>Push notifications are not connected to a delivery service yet, so these choices are saved but no reminder will reach this phone.</P>
    </ScrollView>
  );
}
