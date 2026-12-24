import { StatusBar } from "expo-status-bar";
import { useEffect, useState } from "react";
import { ActivityIndicator, Pressable, SafeAreaView, ScrollView, StyleSheet, Text, TextInput, View, useColorScheme, Linking } from "react-native";
import { SvgXml } from "react-native-svg";
import { api, ApiError, loadToken, setToken, uuid } from "./src/api";
import { storedLesson, storedLessons } from "./src/offline";
import { NotebookScreen, OfflineScreen, PlanScreen, SettingsScreen } from "./src/screens";
import { loadSettings, useSettings } from "./src/settings";
import { applyBackgroundSync, syncOnForeground } from "./src/background";
import { AnnouncementsBar, BookmarkToggle, StudyScreen } from "./src/study";
import { registerForPush } from "./src/push";
import { Equation } from "./src/math";
import { TestsScreen } from "./src/tests";
import { CalendarScreen } from "./src/calendar";

import { contrast, contrastDark, dark, light, Theme } from "./src/tokens"; // ARC-03: generated from packages/design-tokens/tokens.json

function Btn({ t, label, onPress, quiet, disabled }: { t: Theme; label: string; onPress(): void; quiet?: boolean; disabled?: boolean }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityState={{ disabled: !!disabled }} disabled={disabled} onPress={onPress}
      style={{ minHeight: 48, paddingHorizontal: 16, justifyContent: "center", borderRadius: 6, borderWidth: 1, borderColor: t.teal, backgroundColor: quiet ? "transparent" : t.teal, opacity: disabled ? 0.5 : 1, marginRight: 8, marginBottom: 8 }}>
      <Text style={{ color: quiet ? t.teal : t.tealInk, fontWeight: "600", fontSize: 16 }}>{label}</Text>
    </Pressable>
  );
}

export default function App() {
  const settings = useSettings();
  const scheme = useColorScheme(); // hooks are never called conditionally
  const t = settings.highContrast ? (scheme === "dark" ? contrastDark : contrast) : scheme === "dark" ? dark : light; // high contrast now follows the dark setting, as on the web
  const [ready, setReady] = useState(false); const [authed, setAuthed] = useState(false);
  // what the account must do before anything else: change a temporary password, or (staff roles) enrol in two-step sign-in on the website
  const [gate, setGate] = useState<"ok" | "password" | "mfa" | "guardian">("ok");
  const signedIn = async () => { const me = await api<{ mustChangePassword?: boolean; mfaEnrollmentRequired?: boolean; guardianConsentRequired?: boolean }>("GET", "/me"); setGate(me.mustChangePassword ? "password" : me.mfaEnrollmentRequired ? "mfa" : me.guardianConsentRequired ? "guardian" : "ok"); setAuthed(true);
    registerForPush().then(setPushNote).catch(() => setPushNote("Could not register this phone for notifications."));
    loadSettings().then((st) => applyBackgroundSync(st.backgroundSync)).catch(() => undefined); syncOnForeground(); };
  const [pushNote, setPushNote] = useState("");
  const signOut = async () => { await api("POST", "/auth/logout").catch(() => undefined); await setToken(null); setAuthed(false); setGate("ok"); };
  const [screen, setScreen] = useState<{ name: "lessons" } | { name: "lesson"; id: string } | { name: "practice"; concept?: string; only?: string } | { name: "study" } | { name: "plan" } | { name: "notebook" } | { name: "offline" } | { name: "settings" } | { name: "notices" } | { name: "tests" } | { name: "calendar" }>({ name: "lessons" });
  useEffect(() => { loadToken().then(async (tok) => { if (tok) { try { await signedIn(); } catch { await setToken(null); } } setReady(true); }); }, []);
  if (!ready) return <SafeAreaView style={[s.fill, { backgroundColor: t.bg }]}><ActivityIndicator accessibilityLabel="Loading" color={t.teal} /></SafeAreaView>;
  return (
    <SafeAreaView style={[s.fill, { backgroundColor: t.bg }]}>
      <StatusBar style="auto" />
      {!authed ? <Login t={t} onDone={() => signedIn().catch(() => setAuthed(false))} /> : gate === "password" ? <ChangePassword t={t} onDone={() => signedIn()} onSignOut={signOut} /> : gate === "guardian" ? (
        <ScrollView contentContainerStyle={{ padding: 24 }}><Text accessibilityRole="header" style={{ color: t.ink, fontSize: 24, fontWeight: "700", marginBottom: 12 }}>A parent or guardian needs to agree first</Text>
          <Text style={{ color: t.ink, marginBottom: 12 }}>Because you are under 18 (or your date of birth has not been recorded by your institute), a parent or guardian must give consent before you use NEETIITPro.</Text>
          <Text style={{ color: t.ink, marginBottom: 16 }}>Your parent links to your account from their parent account, you approve the link on the NEETIITPro website, and they give consent under Account and privacy. If you are 18 or older, ask your institute to record your date of birth.</Text>
          <Btn t={t} label="Check again" onPress={() => signedIn().catch(() => undefined)} />
          <Btn t={t} quiet label="Sign out" onPress={signOut} /></ScrollView>
      ) : gate === "mfa" ? (
        <ScrollView contentContainerStyle={{ padding: 24 }}><Text accessibilityRole="header" style={{ color: t.ink, fontSize: 24, fontWeight: "700", marginBottom: 12 }}>Two-step sign-in needed</Text>
          <Text style={{ color: t.ink, marginBottom: 16 }}>Your role requires two-step sign-in. Set it up once on the NEETIITPro website (Account and privacy), then sign in here again.</Text>
          <Btn t={t} label="Sign out" onPress={signOut} /></ScrollView>
      ) : (
        <View style={s.fill}>
          <View style={[s.bar, { borderColor: t.rule, backgroundColor: t.surface }]}>
            <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 20, fontWeight: "700" }}>NEETIITPro</Text>
            <ScrollView horizontal showsHorizontalScrollIndicator={false} accessibilityRole="tablist">
              {([["Lessons", { name: "lessons" }], ["Practice", { name: "practice" }], ["Tests", { name: "tests" }], ["Today", { name: "plan" }], ["Calendar", { name: "calendar" }], ["Study", { name: "study" }], ["Notebook", { name: "notebook" }], ["Offline", { name: "offline" }], ["Notices", { name: "notices" }], ["Settings", { name: "settings" }]] as const).map(([l, sc]) => <Btn key={l} t={t} quiet label={l} onPress={() => setScreen(sc as any)} />)}
              <Btn t={t} quiet label="Sign out" onPress={signOut} />
            </ScrollView>
          </View>
          <AnnouncementsBar t={t} />
          {screen.name === "lessons" ? <Lessons t={t} open={(id) => setScreen({ name: "lesson", id })} /> : null}
          {screen.name === "lesson" ? <Lesson t={t} id={screen.id} lite={settings.lite} practice={(c) => setScreen({ name: "practice", concept: c })} /> : null}
          {screen.name === "plan" ? <PlanScreen t={t} /> : null}
          {screen.name === "tests" ? <TestsScreen t={t} /> : null}
          {screen.name === "calendar" ? <CalendarScreen t={t} /> : null}
          {screen.name === "notebook" ? <NotebookScreen t={t} /> : null}
          {screen.name === "offline" ? <OfflineScreen t={t} lite={settings.lite} /> : null}
          {screen.name === "settings" ? <SettingsScreen t={t} s={settings} /> : null}
          {screen.name === "notices" ? <NoticesScreen t={t} /> : null}
          {screen.name === "practice" ? <Practice key={screen.only ?? screen.concept ?? "mixed"} t={t} concept={screen.concept} only={screen.only} /> : null}
          {screen.name === "study" ? <StudyScreen t={t} practise={(id) => setScreen({ name: "practice", only: id })} openLesson={(id) => setScreen({ name: "lesson", id })} /> : null}
          {screen.name === "settings" && pushNote ? <Text style={{ color: t.ink2, padding: 16 }}>{pushNote}</Text> : null}
        </View>
      )}
    </SafeAreaView>
  );
}

function Login({ t, onDone }: { t: Theme; onDone(): void }) {
  const [email, setEmail] = useState(""); const [pw, setPw] = useState(""); const [err, setErr] = useState(""); const [busy, setBusy] = useState(false);
  const [challenge, setChallenge] = useState<string | null>(null); const [code, setCode] = useState("");
  const go = async () => {
    setBusy(true); setErr("");
    try {
      const r = await api<{ token?: string; mfaRequired?: boolean; challenge?: string }>("POST", "/auth/login", { email, password: pw });
      if (r.mfaRequired && r.challenge) { setChallenge(r.challenge); setBusy(false); return; }
      await setToken(r.token!); onDone();
    } catch (e) { setErr(e instanceof ApiError ? e.message : "Sign in failed"); setBusy(false); }
  };
  const goCode = async () => {
    setBusy(true); setErr("");
    try { const r = await api<{ token: string }>("POST", "/auth/mfa", { challenge, code: code.trim() }); await setToken(r.token); onDone(); }
    catch (e) { setErr(e instanceof ApiError ? e.message : "Sign in failed"); setBusy(false); setCode(""); if (e instanceof ApiError && (e.code === "MFA_CHALLENGE_INVALID" || e.status === 429)) setChallenge(null); }
  };
  const input = { borderWidth: 1, borderColor: t.ink2, borderRadius: 6, padding: 12, minHeight: 48, color: t.ink, backgroundColor: t.surface, marginBottom: 12, fontSize: 16 };
  return (
    <ScrollView contentContainerStyle={{ padding: 24 }} keyboardShouldPersistTaps="handled">
      <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 32, fontWeight: "700", marginBottom: 16 }}>NEETIITPro</Text>
      {challenge ? <>
        <Text style={{ color: t.ink, marginBottom: 8 }}>Enter the 6-digit code from your authenticator app, or a backup code.</Text>
        <TextInput accessibilityLabel="Code" keyboardType="number-pad" autoComplete="one-time-code" value={code} onChangeText={setCode} style={input} />
        {err ? <Text accessibilityLiveRegion="polite" style={{ color: t.bad, marginBottom: 12 }}>{err}</Text> : null}
        <Btn t={t} label={busy ? "Checking…" : "Continue"} disabled={busy || code.trim().length < 6} onPress={goCode} />
        <Btn t={t} quiet label="Start again" onPress={() => { setChallenge(null); setErr(""); setPw(""); }} />
      </> : <>
      <Text style={{ color: t.ink, marginBottom: 4 }}>Email</Text>
      <TextInput accessibilityLabel="Email" autoCapitalize="none" keyboardType="email-address" autoComplete="username" value={email} onChangeText={setEmail} style={input} />
      <Text style={{ color: t.ink, marginBottom: 4 }}>Password</Text>
      <TextInput accessibilityLabel="Password" secureTextEntry autoComplete="current-password" value={pw} onChangeText={setPw} style={input} />
      {err ? <Text accessibilityLiveRegion="polite" style={{ color: t.bad, marginBottom: 12 }}>{err}</Text> : null}
      <Btn t={t} label={busy ? "Signing in…" : "Sign in"} disabled={busy || !email || !pw} onPress={go} />
      <Text style={{ color: t.ink2, marginTop: 8 }}>Forgot your password? Reset it on the NEETIITPro website.</Text>
      </>}
    </ScrollView>
  );
}

/** Admission notices (read only). Each shows its source; the official website is always the final word. */
function NoticesScreen({ t }: { t: Theme }) {
  const [data, setData] = useState<any>(null); const [err, setErr] = useState("");
  useEffect(() => { api<any>("GET", "/notices").then(setData).catch((e) => setErr(e instanceof ApiError ? e.message : "Could not load notices")); }, []);
  if (err) return <Text style={{ color: t.bad, padding: 16 }}>{err}</Text>;
  if (!data) return <Text style={{ color: t.ink, padding: 16 }}>Loading…</Text>;
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 22, fontWeight: "700", marginBottom: 8 }}>Admission notices</Text>
      <Text style={{ color: t.ink2, marginBottom: 12 }}>{data.disclaimer}</Text>
      {data.notices.length === 0 ? <Text style={{ color: t.ink }}>No current notices.</Text> : data.notices.map((n: any) => (
        <View key={n.id} style={{ borderWidth: 1, borderColor: t.ink2, borderRadius: 8, padding: 12, marginBottom: 12 }}>
          <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 17, fontWeight: "700" }}>{n.title}</Text>
          <Text style={{ color: t.ink, marginVertical: 6 }}>{n.body}</Text>
          {n.keyDates.map((d: any, i: number) => <Text key={i} style={{ color: t.ink }}>{d.label}: {d.date}{d.passed ? " (passed)" : ` (${d.daysLeft} days left)`}</Text>)}
          <Text style={{ color: t.ink2, marginTop: 6 }}>Source: {n.sourceName}{n.officialSource ? " (official website)" : " (not official: confirm on the official site)"}{n.sourceCheckedOn ? `, checked ${n.sourceCheckedOn}` : ""}</Text>
          <Btn t={t} quiet label="Open the source" onPress={() => Linking.openURL(n.sourceUrl)} />
        </View>))}
    </ScrollView>
  );
}

function ChangePassword({ t, onDone, onSignOut }: { t: Theme; onDone(): void; onSignOut(): void }) {
  const [cur, setCur] = useState(""); const [next, setNext] = useState(""); const [err, setErr] = useState(""); const [busy, setBusy] = useState(false);
  const input = { borderWidth: 1, borderColor: t.ink2, borderRadius: 6, padding: 12, minHeight: 48, color: t.ink, backgroundColor: t.surface, marginBottom: 12, fontSize: 16 };
  const save = async () => { setBusy(true); setErr(""); try { await api("POST", "/me/password", { currentPassword: cur, newPassword: next }); onDone(); } catch (e) { setErr(e instanceof ApiError ? e.message : "Could not change the password"); setBusy(false); } };
  return (
    <ScrollView contentContainerStyle={{ padding: 24 }} keyboardShouldPersistTaps="handled">
      <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 24, fontWeight: "700", marginBottom: 12 }}>Choose a new password</Text>
      <Text style={{ color: t.ink, marginBottom: 12 }}>You signed in with a temporary password. Pick your own: at least 10 characters, with a letter and a number.</Text>
      <Text style={{ color: t.ink, marginBottom: 4 }}>Temporary password</Text>
      <TextInput accessibilityLabel="Temporary password" secureTextEntry value={cur} onChangeText={setCur} style={input} />
      <Text style={{ color: t.ink, marginBottom: 4 }}>New password</Text>
      <TextInput accessibilityLabel="New password" secureTextEntry autoComplete="new-password" value={next} onChangeText={setNext} style={input} />
      {err ? <Text accessibilityLiveRegion="polite" style={{ color: t.bad, marginBottom: 12 }}>{err}</Text> : null}
      <Btn t={t} label={busy ? "Saving…" : "Save password"} disabled={busy || !cur || next.length < 10} onPress={save} />
      <Btn t={t} quiet label="Sign out" onPress={onSignOut} />
    </ScrollView>
  );
}

function Lessons({ t, open }: { t: Theme; open(id: string): void }) {
  const [rows, setRows] = useState<any[] | null>(null); const [err, setErr] = useState("");
  const [offlineNote, setOfflineNote] = useState("");
  useEffect(() => {
    api<{ lessons: any[] }>("GET", "/lessons").then((r) => setRows(r.lessons)).catch(async (e) => {
      if (e instanceof ApiError && e.status === 0) { const l = await storedLessons(); if (l.length) { setRows(l.map((x) => ({ id: x.id, title: x.title, subject: x.subject, progress: null }))); setOfflineNote("You are offline. Showing lessons saved on this device."); return; } setErr("You are offline and nothing is downloaded yet. Open Offline to download lessons while you have a connection."); return; }
      setErr(e.message);
    });
  }, []);
  if (err) return <Text style={{ color: t.bad, padding: 16 }}>{err}</Text>;
  if (!rows) return <ActivityIndicator accessibilityLabel="Loading lessons" color={t.teal} style={{ marginTop: 24 }} />;
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <Text accessibilityRole="header" style={[s.h1, { color: t.ink }]}>Lessons</Text>
      {offlineNote ? <Text style={{ color: t.ink2, marginBottom: 8 }}>{offlineNote}</Text> : null}
      {rows.map((l) => (
        <Pressable key={l.id} accessibilityRole="button" accessibilityLabel={`${l.title}, ${l.subject.toLowerCase()}, demo content, review pending`} onPress={() => open(l.id)}
          style={{ minHeight: 56, borderBottomWidth: 1, borderColor: t.rule, paddingVertical: 12 }}>
          <Text style={{ color: t.ink, fontSize: 17, fontWeight: "600" }}>{l.title}</Text>
          <Text style={{ color: t.ink2 }}>{l.subject.charAt(0) + l.subject.slice(1).toLowerCase()}{l.progress ? ` · ${l.progress.toLowerCase().replace("_", " ")}` : ""} · Demo, review pending</Text>
        </Pressable>
      ))}
    </ScrollView>
  );
}

function Lesson({ t, id, practice, lite }: { t: Theme; id: string; practice(c: string): void; lite: boolean }) {
  const [l, setL] = useState<any>(null); const [err, setErr] = useState(""); const [recall, setRecall] = useState(""); const [res, setRes] = useState<any>(null);
  useEffect(() => {
    api("GET", `/lessons/${id}${lite ? "?lite=1" : ""}`).then(setL).catch(async (e) => {
      if (e instanceof ApiError && e.status === 0) { const off = await storedLesson(id); if (off) { setL(off); return; } setErr("You are offline and this lesson is not downloaded."); return; }
      setErr(e.message);
    });
    api("POST", `/lessons/${id}/progress`, { status: "OPENED" }).catch(() => undefined);
  }, [id, lite]);
  if (err) return <Text style={{ color: t.bad, padding: 16 }}>{err}</Text>;
  if (!l) return <ActivityIndicator accessibilityLabel="Loading lesson" color={t.teal} style={{ marginTop: 24 }} />;
  const figs = new Map<string, any>(l.figures.map((f: any) => [f.id, f]));
  const sections = l.body.sections.filter((x: any) => x.modes.includes("standard"));
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <Text accessibilityRole="header" style={[s.h1, { color: t.ink }]}>{l.title}</Text>
      <Text style={{ color: t.ink2, marginBottom: 8 }}>Demo content: a subject expert has not reviewed it yet.</Text>
      {sections.map((sec: any) => (
        <View key={sec.id}>
          <Text accessibilityRole="header" style={[s.h2, { color: t.ink }]}>{sec.title}</Text>
          {sec.blocks.map((b: any, i: number) => <Block key={i} t={t} b={b} figs={figs} />)}
        </View>
      ))}
      {l.body.recallCheck ? (
        <View style={{ marginTop: 16 }}>
          <Text accessibilityRole="header" style={[s.h2, { color: t.ink }]}>Check your recall</Text>
          <Text style={{ color: t.ink, fontSize: 16, marginBottom: 8 }}>{l.body.recallCheck.prompt}</Text>
          {l.body.recallCheck.options.map((o: any) => (
            <Pressable key={o.id} accessibilityRole="radio" accessibilityState={{ selected: recall === o.id }} disabled={!!res} onPress={() => setRecall(o.id)}
              style={{ minHeight: 48, padding: 12, borderWidth: 1, borderRadius: 6, marginBottom: 8, backgroundColor: t.surface, borderColor: res ? (o.id === res.correctOption ? t.ok : o.id === recall ? t.bad : t.rule) : recall === o.id ? t.teal : t.rule }}>
              <Text style={{ color: t.ink, fontSize: 16 }}>{o.id}. {o.text}</Text>
            </Pressable>
          ))}
          {res ? <Text accessibilityLiveRegion="polite" style={{ color: res.correct ? t.ok : t.bad, marginBottom: 8 }}>{res.correct ? "Correct. " : "Not quite. "}{res.explanation}</Text>
            : <Btn t={t} label="Check answer" disabled={!recall} onPress={async () => setRes(await api("POST", `/lessons/${id}/recall`, { selected: recall }))} />}
        </View>
      ) : null}
      <View style={{ marginTop: 16, flexDirection: "row", flexWrap: "wrap" }}>
        <Btn t={t} quiet label="Mark as read" onPress={() => { api("POST", `/lessons/${id}/progress`, { status: "READ" }).catch(() => undefined); }} />
        <Btn t={t} label="Practise this topic" onPress={() => practice(l.conceptCode)} />
      </View>
    </ScrollView>
  );
}

function Block({ t, b, figs }: { t: Theme; b: any; figs: Map<string, any> }) {
  const p = { color: t.ink, fontSize: 16, lineHeight: 24, marginBottom: 10 } as const;
  switch (b.type) {
    case "p": return <Text style={p}>{b.text}</Text>;
    case "list": return <View>{b.items.map((x: string, i: number) => <Text key={i} style={p}>• {x}</Text>)}</View>;
    case "definition": return <Text style={p}><Text style={{ fontWeight: "700" }}>{b.term}. </Text>{b.text}</Text>;
    case "analogy": return <Text style={[p, { fontStyle: "italic" }]}>{b.text}</Text>;
    // CNT-05: drawn natively from the LaTeX (src/math.tsx); screen readers hear the plain reading, which is also the fallback
    case "equation": return <View style={{ borderWidth: 1, borderColor: t.rule, borderRadius: 6, padding: 10, marginBottom: 10, backgroundColor: t.surface }}>
      <Equation latex={b.latex} plain={b.plain} color={t.ink} />
      {b.symbols?.map((x: any, i: number) => <Text key={i} style={{ color: t.ink2 }}>{x.symbol}: {x.meaning} ({x.unit})</Text>)}
      {b.assumptions ? <Text style={{ color: t.ink2, marginTop: 4 }}>Assumes: {b.assumptions}</Text> : null}</View>;
    case "figure": { const f = figs.get(b.figureId); if (!f) return null;
      if (f.omitted || !f.svg) return <View style={{ marginBottom: 12 }} accessible accessibilityLabel={f.altText}><Text style={{ color: t.ink2 }}>Figure not loaded (text-first mode or not downloaded): {f.altText}</Text></View>;
      return <View style={{ marginBottom: 12 }} accessible accessibilityLabel={f.altText}><View style={{ backgroundColor: "#fff", borderRadius: 4, borderWidth: 1, borderColor: t.rule }}><SvgXml xml={f.svg} width="100%" height={200} /></View>
        <Text style={{ color: t.ink2, fontSize: 13, marginTop: 4 }}>{f.title}. {f.caption}</Text></View>; }
    case "example": return <View style={{ borderWidth: 1, borderColor: t.rule, borderRadius: 6, padding: 10, marginBottom: 10, backgroundColor: t.surface }}>
      <Text style={{ color: t.ink, fontWeight: "700", marginBottom: 4 }}>{b.title}</Text><Text style={p}>{b.problem}</Text>
      {b.steps.map((x: string, i: number) => <Text key={i} style={p}>{i + 1}. {x}</Text>)}<Text style={[p, { fontWeight: "700" }]}>Answer: {b.answer}</Text></View>;
    case "derivation": return <View>{b.steps.map((x: string, i: number) => <Text key={i} style={p}>{i + 1}. {x}</Text>)}</View>;
    case "mistake": return <Text style={p}><Text style={{ fontWeight: "700", color: t.bad }}>Mistake: </Text>{b.mistake} <Text style={{ fontWeight: "700", color: t.ok }}>Instead: </Text>{b.fix}</Text>;
    case "check": return <Text style={p}><Text style={{ fontWeight: "700" }}>Think: </Text>{b.prompt} {b.answer}</Text>;
    default: return null;
  }
}

function Practice({ t, concept, only }: { t: Theme; concept?: string; only?: string }) {
  const [q, setQ] = useState<any | null | undefined>(undefined); const [sel, setSel] = useState<string[]>([]); const [num, setNum] = useState(""); const [fb, setFb] = useState<any>(null);
  const [hints, setHints] = useState<string[]>([]); const [err, setErr] = useState(""); const [seen] = useState<string[]>([]); const [eid, setEid] = useState(uuid()); const [t0, setT0] = useState(Date.now());
  const [lang, setLang] = useState("en"); const [clar, setClar] = useState<"ask" | "done">("ask");
  const load = async () => {
    setFb(null); setSel([]); setNum(""); setHints([]); setErr(""); setQ(undefined); setClar("ask");
    const qs = [concept ? `concept=${encodeURIComponent(concept)}` : "", seen.length ? `exclude=${seen.join(",")}` : "", lang !== "en" ? `lang=${lang}` : ""].filter(Boolean).join("&");
    try {
      const r = only && !seen.includes(only) ? await api("GET", `/practice/questions/${encodeURIComponent(only)}${lang !== "en" ? `?lang=${lang}` : ""}`) : await api("GET", qs ? `/practice/next?${qs}` : "/practice/next");
      setQ(r.question); setEid(uuid()); setT0(Date.now());
    } catch (e: any) { setErr(e.message); setQ(null); }
  };
  useEffect(() => { load(); }, [concept, lang]); // eslint-disable-line react-hooks/exhaustive-deps
  if (q === undefined) return <ActivityIndicator accessibilityLabel="Loading question" color={t.teal} style={{ marginTop: 24 }} />;
  if (q === null) return <Text style={{ color: err ? t.bad : t.ink2, padding: 16 }}>{err || "You have answered every available question correctly. More will appear as the bank grows."}</Text>;
  const answer = q.qtype === "NUMERIC" ? (num.trim() ? { value: num } : null) : sel.length ? { selected: [...sel].sort() } : null;
  const submit = async (skip: boolean) => { try { const r = await api("POST", "/practice/answer", { questionId: q.id, clientEventId: eid, answer: skip ? null : answer, hintsUsed: hints.length, timeMs: Date.now() - t0 }); setFb(r); seen.push(q.id); } catch (e: any) { setErr(e.message); } };
  const correct = new Set<string>(fb?.optionFeedback?.filter((o: any) => o.isCorrect).map((o: any) => o.id) ?? []);
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }} keyboardShouldPersistTaps="handled">
      <Text accessibilityRole="header" style={[s.h1, { color: t.ink }]}>Practice</Text>
      <View style={{ flexDirection: "row", flexWrap: "wrap", marginBottom: 8 }} accessibilityRole="radiogroup" accessibilityLabel="Language">
        {([["en", "English"], ["hi", "हिन्दी"], ["te", "తెలుగు"]] as const).map(([k, l]) => <Btn key={k} t={t} quiet={lang !== k} label={l} onPress={() => setLang(k)} />)}</View>
      <Text style={{ color: t.ink2, marginBottom: 8 }}>Difficulty {q.difficulty} of 5{q.previousYear ? ` · ${q.previousYear}` : ""}{q.academicStatus === "DEMO_REVIEW_PENDING" ? " · Demo content, not expert-reviewed" : ""}</Text>
      <BookmarkToggle t={t} itemType="QUESTION" itemId={q.id} />
      {q.translationNote ? <Text style={{ color: t.ink2, marginBottom: 8 }}>{q.translationNote}</Text> : null}
      {q.passage ? <View accessibilityLabel={`Passage: ${q.passage.title}`} style={{ borderLeftWidth: 4, borderLeftColor: t.teal, backgroundColor: t.surface, padding: 10, marginBottom: 12, borderRadius: 4 }}>
        <Text style={{ color: t.ink, fontWeight: "700", marginBottom: 4 }}>Passage: {q.passage.title}</Text><Text style={{ color: t.ink, fontSize: 16, lineHeight: 24 }}>{q.passage.body}</Text></View> : null}
      <Text style={{ color: t.ink, fontSize: 17, lineHeight: 25, marginBottom: 12 }}>{q.stem}</Text>
      {q.qtype === "NUMERIC" ? <TextInput accessibilityLabel="Your answer, a number" keyboardType="numbers-and-punctuation" value={num} editable={!fb} onChangeText={setNum}
        style={{ borderWidth: 1, borderColor: t.ink2, borderRadius: 6, padding: 12, minHeight: 48, color: t.ink, backgroundColor: t.surface, fontSize: 16, marginBottom: 12 }} /> :
        q.options.map((o: any) => { const on = sel.includes(o.id); const fo = fb?.optionFeedback?.find((x: any) => x.id === o.id);
          return (
            <Pressable key={o.id} accessibilityRole={q.qtype === "MULTI" ? "checkbox" : "radio"} accessibilityState={{ checked: on, selected: on }} disabled={!!fb}
              onPress={() => setSel(q.qtype === "MULTI" ? (on ? sel.filter((x) => x !== o.id) : [...sel, o.id]) : [o.id])}
              style={{ minHeight: 48, padding: 12, borderWidth: 1, borderRadius: 6, marginBottom: 8, backgroundColor: t.surface, borderColor: fb ? (correct.has(o.id) ? t.ok : on ? t.bad : t.rule) : on ? t.teal : t.rule }}>
              <Text style={{ color: t.ink, fontSize: 16 }}>{on ? "● " : "○ "}{o.id}. {o.text}</Text>
              {fb && correct.has(o.id) ? <Text style={{ color: t.ok }}>Correct option</Text> : null}
              {fb && !correct.has(o.id) && fo?.explanation ? <Text style={{ color: t.ink2 }}>{on ? "Your choice. " : ""}{fo.explanation}</Text> : null}
            </Pressable>); })}
      {hints.map((h, i) => <Text key={i} style={{ color: t.ink, marginBottom: 6 }}>Hint {i + 1}: {h}</Text>)}
      {err ? <Text style={{ color: t.bad }}>{err}</Text> : null}
      {!fb ? (
        <View style={{ flexDirection: "row", flexWrap: "wrap" }}>
          <Btn t={t} label="Check answer" disabled={!answer} onPress={() => submit(false)} />
          {hints.length < q.hintCount ? <Btn t={t} quiet label="Show a hint" onPress={async () => { const r = await api("GET", `/practice/questions/${q.id}/hints/${hints.length}${lang !== "en" ? `?lang=${lang}` : ""}`); setHints([...hints, r.hint]); }} /> : null}
          <Btn t={t} quiet label="Skip" onPress={() => submit(true)} />
        </View>
      ) : (
        <View>
          <Text accessibilityLiveRegion="polite" style={{ color: fb.outcome.includes("CORRECT") && !fb.outcome.includes("WRONG") ? t.ok : t.bad, fontWeight: "600", marginBottom: 6 }}>
            {fb.outcome === "CORRECT" ? "Correct." : fb.outcome === "GUESSED_CORRECT" ? "Correct, but you were unsure." : fb.outcome === "SKIPPED" ? "Skipped." : fb.outcome === "PARTIAL" ? "Partly correct." : "Not correct."}</Text>
          {q.qtype === "NUMERIC" ? <Text style={{ color: t.ink, marginBottom: 6 }}>Correct answer: {fb.answerKey.value}</Text> : null}
          <Text style={{ color: t.ink, fontSize: 16, lineHeight: 24, marginBottom: 12 }}>Solution: {fb.solution}</Text>
          {clar === "ask" ? <View style={{ flexDirection: "row", flexWrap: "wrap", alignItems: "center" }}>
            <Text style={{ color: t.ink2, marginRight: 8 }}>Was this question clear?</Text>
            <Btn t={t} quiet label="Yes, clear" onPress={() => api("POST", "/clarity", { itemType: "QUESTION", itemId: q.id, clear: true }).then(() => setClar("done")).catch(() => undefined)} />
            <Btn t={t} quiet label="No, confusing" onPress={() => api("POST", "/clarity", { itemType: "QUESTION", itemId: q.id, clear: false }).then(() => setClar("done")).catch(() => undefined)} />
          </View> : <Text accessibilityLiveRegion="polite" style={{ color: t.ink2, marginBottom: 8 }}>Thank you: this helps the teachers improve it.</Text>}
          <Btn t={t} label="Next question" onPress={load} />
        </View>
      )}
    </ScrollView>
  );
}

const s = StyleSheet.create({ fill: { flex: 1 }, bar: { padding: 12, borderBottomWidth: 1 }, h1: { fontSize: 24, fontWeight: "700", marginBottom: 8 }, h2: { fontSize: 19, fontWeight: "700", marginTop: 16, marginBottom: 6 } });
