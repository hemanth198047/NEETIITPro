import { useCallback, useEffect, useState } from "react";
import { ActivityIndicator, Pressable, ScrollView, Text, TextInput, View } from "react-native";
import { api, ApiError } from "./api";
import type { Theme } from "./tokens";

/** LRN-01/03 on the phone: the next days as suggested times around school and coaching, and the weekly timetable. Typechecked and bundled only. */
const DAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const KINDS = ["SCHOOL", "COACHING", "TRAVEL", "OTHER"] as const;
const msg = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong. Check your connection and try again.");
const Btn = ({ t, label, onPress, quiet, disabled }: { t: Theme; label: string; onPress(): void; quiet?: boolean; disabled?: boolean }) => (
  <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled} onPress={onPress}
    style={{ minHeight: 44, paddingHorizontal: 12, justifyContent: "center", borderRadius: 6, marginRight: 6, marginBottom: 6, borderWidth: 1, borderColor: t.teal, backgroundColor: quiet ? "transparent" : t.teal, opacity: disabled ? 0.5 : 1 }}>
    <Text style={{ color: quiet ? t.teal : t.tealInk, fontWeight: "600" }}>{label}</Text></Pressable>);

export function CalendarScreen({ t }: { t: Theme }) {
  const [cal, setCal] = useState<any>(null); const [tt, setTt] = useState<any>(null); const [err, setErr] = useState(""); const [busy, setBusy] = useState(false);
  const [f, setF] = useState({ dayOfWeek: 1, start: "08:00", end: "14:00", kind: "SCHOOL" as (typeof KINDS)[number], label: "" });
  const load = useCallback(() => { setErr(""); api<any>("GET", "/plan/calendar?days=7").then(setCal).catch((e) => setErr(msg(e))); api<any>("GET", "/me/timetable").then(setTt).catch((e) => setErr(msg(e))); }, []);
  useEffect(() => { load(); }, [load]);
  const act = async (fn: () => Promise<unknown>) => { setBusy(true); setErr(""); try { await fn(); load(); } catch (e) { setErr(msg(e)); } setBusy(false); };
  const input = { borderWidth: 1, borderColor: t.ink2, borderRadius: 6, padding: 10, minHeight: 44, color: t.ink, backgroundColor: t.surface, marginBottom: 8, fontSize: 16 } as const;
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }} keyboardShouldPersistTaps="handled">
      <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 24, fontWeight: "700", marginBottom: 8 }}>Calendar</Text>
      {err ? <Text style={{ color: t.bad, marginBottom: 8 }}>{err}</Text> : null}
      {!cal ? <ActivityIndicator accessibilityLabel="Loading" color={t.teal} /> : <>
        <Text style={{ color: t.ink2, marginBottom: 8 }}>{cal.note}</Text>
        {cal.days.map((d: any) => (
          <View key={d.date} style={{ borderWidth: 1, borderColor: t.rule, borderRadius: 6, padding: 10, marginBottom: 10, backgroundColor: t.surface }}>
            <Text accessibilityRole="header" style={{ color: t.ink, fontWeight: "700", fontSize: 16 }}>{new Date(d.date + "T00:00:00").toLocaleDateString("en-IN", { weekday: "long", day: "numeric", month: "short" })}{d.forecast ? " (forecast)" : ""}</Text>
            <Text style={{ color: t.ink2, marginBottom: 4 }}>Study hours {d.studyFrom}–{d.studyTo} · {d.freeMinutes} free minutes</Text>
            {[...d.busy.map((b: any) => ({ ...b, busy: true })), ...d.slots].sort((a: any, b: any) => a.start.localeCompare(b.start)).map((x: any, i: number) => (
              <Text key={i} style={{ color: x.busy ? t.ink2 : t.ink, paddingVertical: 2 }}>{x.start}–{x.end}  {x.busy ? `${x.label} (busy)` : x.title}{x.pinned ? " · pinned" : ""}</Text>))}
            {d.unscheduled.length ? <Text style={{ color: t.ink2 }}>No free time left for: {d.unscheduled.map((u: any) => u.title).join("; ")}</Text> : null}
          </View>))}
      </>}
      <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 19, fontWeight: "700", marginTop: 8, marginBottom: 6 }}>Weekly timetable</Text>
      <Text style={{ color: t.ink2, marginBottom: 6 }}>School, coaching and travel hours. The plan fits the time that is left.</Text>
      <View style={{ flexDirection: "row", flexWrap: "wrap" }} accessibilityRole="radiogroup" accessibilityLabel="Day">{DAYS.map((d, i) => <Btn key={d} t={t} quiet={f.dayOfWeek !== i + 1} label={d} onPress={() => setF({ ...f, dayOfWeek: i + 1 })} />)}</View>
      <View style={{ flexDirection: "row", flexWrap: "wrap" }} accessibilityRole="radiogroup" accessibilityLabel="Kind">{KINDS.map((k) => <Btn key={k} t={t} quiet={f.kind !== k} label={k.charAt(0) + k.slice(1).toLowerCase()} onPress={() => setF({ ...f, kind: k })} />)}</View>
      <TextInput accessibilityLabel="From, as HH:MM" placeholder="From (HH:MM)" value={f.start} onChangeText={(v) => setF({ ...f, start: v })} style={input} />
      <TextInput accessibilityLabel="To, as HH:MM" placeholder="To (HH:MM)" value={f.end} onChangeText={(v) => setF({ ...f, end: v })} style={input} />
      <TextInput accessibilityLabel="Label" placeholder="Label, e.g. School" value={f.label} maxLength={60} onChangeText={(v) => setF({ ...f, label: v })} style={input} />
      <Btn t={t} label="Add to my week" disabled={busy || !f.label.trim() || !/^\d{2}:\d{2}$/.test(f.start) || !/^\d{2}:\d{2}$/.test(f.end)} onPress={() => act(async () => { await api("POST", "/me/timetable", f); setF({ ...f, label: "" }); })} />
      {tt?.timetable.map((r: any) => (
        <View key={r.id} style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", borderBottomWidth: 1, borderColor: t.rule, paddingVertical: 6 }}>
          <Text style={{ color: t.ink, flex: 1 }}>{DAYS[r.dayOfWeek - 1]} {r.start}–{r.end}: {r.label} ({r.kind.toLowerCase()})</Text>
          <Btn t={t} quiet label="Delete" disabled={busy} onPress={() => act(() => api("DELETE", `/me/timetable/${r.id}`))} />
        </View>))}
    </ScrollView>
  );
}
