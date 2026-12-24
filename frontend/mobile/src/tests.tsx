import { useCallback, useEffect, useRef, useState } from "react";
import { ActivityIndicator, Pressable, ScrollView, Switch, Text, TextInput, View } from "react-native";
import { api, ApiError, uuid } from "./api";
import type { Theme } from "./tokens";

/**
 * Timed tests on the phone (ASM-07). Same server rules as the web: the server's clock, autosave with client sequence numbers,
 * the NTA palette states (kept on the server), paper language switch, linked passages, paired papers, one attempt for
 * assigned tests, and solutions only when released. Tests never work offline. Typechecked and bundled only; never run on a phone.
 */
type Answer = { selected: string[] } | { value: string } | null;
interface Q { id: string; qtype: "SINGLE" | "MULTI" | "NUMERIC"; stem: string; subject?: string; options: { id: string; text: string }[]; passage?: { title: string; body: string; english?: { body: string } }; english?: { stem: string }; translationNote?: string }
interface Item { position: number; question: Q; answer: Answer; markedForReview: boolean; visited?: boolean; scored?: { marks: string; max: string; outcome: string }; answerKey?: { correct?: string[]; value?: string }; solution?: string }
interface View_ { attemptId: string; title: string; status: string; deadlineAt: string; serverNow: string; schemeLabel: string; language?: string; items: Item[]; pair?: { title: string; paper: number };
  result?: { total: { score: string; max: string; correct: number; wrong: number; unanswered: number }; bySubject: Record<string, { score: string; max: string }>; interpretation: string }; solutionsWithheld?: boolean }

const Btn = ({ t, label, onPress, quiet, disabled }: { t: Theme; label: string; onPress(): void; quiet?: boolean; disabled?: boolean }) => (
  <Pressable accessibilityRole="button" accessibilityState={{ disabled }} disabled={disabled} onPress={onPress}
    style={{ minHeight: 48, paddingHorizontal: 14, justifyContent: "center", borderRadius: 6, marginRight: 8, marginBottom: 8, borderWidth: 1, borderColor: t.teal, backgroundColor: quiet ? "transparent" : t.teal, opacity: disabled ? 0.5 : 1 }}>
    <Text style={{ color: quiet ? t.teal : t.tealInk, fontWeight: "600", fontSize: 16 }}>{label}</Text>
  </Pressable>);
const H = ({ t, children }: { t: Theme; children: React.ReactNode }) => <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 22, fontWeight: "700", marginBottom: 8 }}>{children}</Text>;
const P = ({ t, children, muted }: { t: Theme; children: React.ReactNode; muted?: boolean }) => <Text style={{ color: muted ? t.ink2 : t.ink, fontSize: 16, lineHeight: 23, marginBottom: 8 }}>{children}</Text>;
const msg = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong. Check your connection and try again.");
const fmt = (ms: number) => { const s = Math.max(0, Math.ceil(ms / 1000)); const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), r = s % 60; return (h ? `${h}:` : "") + `${String(m).padStart(h ? 2 : 1, "0")}:${String(r).padStart(2, "0")}`; };
const LANGS = [["en", "English"], ["hi", "हिन्दी"], ["te", "తెలుగు"]] as const;

type State = "notVisited" | "notAnswered" | "answered" | "marked" | "answeredMarked";
const STATE_TEXT: Record<State, string> = { notVisited: "Not visited", notAnswered: "Not answered", answered: "Answered", marked: "Marked for review", answeredMarked: "Answered and marked" };
const stateOf = (visited: boolean, answered: boolean, marked: boolean): State => (answered && marked ? "answeredMarked" : marked ? "marked" : answered ? "answered" : visited ? "notAnswered" : "notVisited");

export function TestsScreen({ t }: { t: Theme }) {
  const [list, setList] = useState<any[] | null>(null); const [pairs, setPairs] = useState<any[]>([]); const [err, setErr] = useState("");
  const [ready, setReady] = useState<any>(null); const [attempt, setAttempt] = useState<string | null>(null);
  const load = useCallback(() => { setErr(""); api<any>("GET", "/tests").then((r) => setList(r.tests)).catch((e) => setErr(msg(e))); api<any>("GET", "/me/test-pairs").then((r) => setPairs(r.pairs)).catch(() => setPairs([])); }, []);
  useEffect(() => { load(); }, [load]);
  if (attempt) return <Attempt t={t} id={attempt} onExit={() => { setAttempt(null); load(); }} />;
  if (ready) return <Instructions t={t} test={ready} pair={pairs.find((p) => p.paper1TestId === ready.id || p.paper2TestId === ready.id)} onBack={() => setReady(null)} onStarted={(id) => { setReady(null); setAttempt(id); }} />;
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <H t={t}>Tests</H>
      <P t={t} muted>Timed tests use the server's clock and save every answer as you go. You need a connection; tests cannot be taken offline.</P>
      {err ? <P t={t}>{err}</P> : null}
      {!list ? <ActivityIndicator accessibilityLabel="Loading tests" color={t.teal} /> : list.length === 0 ? <P t={t}>No tests are available yet.</P> : list.map((x) => {
        const open = x.attempts.find((a: any) => a.status === "IN_PROGRESS"); const done = x.attempts.filter((a: any) => a.status !== "IN_PROGRESS");
        const locked = (x.assignedOnly && !open && x.assignment?.state !== "OPEN") || (x.assignedOnly && !open && done.length > 0);
        return (
          <View key={x.id} style={{ borderBottomWidth: 1, borderColor: t.rule, paddingVertical: 10 }}>
            <Text style={{ color: t.ink, fontSize: 17, fontWeight: "600" }}>{x.title}</Text>
            <Text style={{ color: t.ink2 }}>{x.questionCount} questions, {Math.round(x.durationSec / 60)} minutes. {x.schemeLabel}</Text>
            {x.assignment ? <Text style={{ color: t.ink2 }}>{x.assignment.state === "OPEN" ? "Open now" : x.assignment.state === "UPCOMING" ? "Not open yet" : "Closed"} · one attempt</Text> : null}
            {done.length ? <Text style={{ color: t.ink2 }}>Past: {done.map((a: any) => `${a.score} / ${a.maxScore}`).join(", ")}</Text> : null}
            <View style={{ flexDirection: "row", flexWrap: "wrap", marginTop: 6 }}>
              <Btn t={t} label={open ? "Resume" : done.length ? "Take again" : "Start"} disabled={locked} onPress={() => (open ? setAttempt(open.id) : setReady(x))} />
              {done.length ? <Btn t={t} quiet label="Last result" onPress={() => setAttempt(done[0].id)} /> : null}
            </View>
          </View>);
      })}
      {pairs.length ? <>
        <Text accessibilityRole="header" style={{ color: t.ink, fontSize: 19, fontWeight: "700", marginTop: 16 }}>Paired papers</Text>
        {pairs.map((p) => <P key={p.id} t={t}>{p.title}: {p.result.complete ? `combined ${p.result.total} / ${p.result.maxTotal}` : "the combined result appears when both papers are submitted"}.</P>)}
      </> : null}
    </ScrollView>
  );
}

function Instructions({ t, test, pair, onBack, onStarted }: { t: Theme; test: any; pair?: any; onBack(): void; onStarted(id: string): void }) {
  const [lang, setLang] = useState("en"); const [bilingual, setBilingual] = useState(false); const [agreed, setAgreed] = useState(false); const [err, setErr] = useState(""); const [busy, setBusy] = useState(false);
  const start = async () => { setBusy(true); setErr(""); try { const a = await api<any>("POST", `/tests/${test.id}/attempts`, { language: lang, bilingual: lang !== "en" && bilingual }); onStarted(a.attemptId); } catch (e) { setErr(msg(e)); } setBusy(false); };
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <H t={t}>Instructions: {test.title}</H>
      {pair ? <P t={t}>Paper {pair.paper1TestId === test.id ? 1 : 2} of {pair.title}. Paper 2 opens only after you submit Paper 1.</P> : null}
      <P t={t}>• {test.questionCount} questions, {Math.round(test.durationSec / 60)} minutes. The clock is the server's and keeps running if you leave the app.</P>
      <P t={t}>• When time is up, your saved answers are submitted automatically.</P>
      <P t={t}>• The palette shows each question: not visited, not answered, answered, marked for review, or answered and marked. Answered and marked questions are evaluated.</P>
      <P t={t}>• You can change the paper language at any time; marks never depend on it.</P>
      <P t={t} muted>Marking: {test.schemeLabel}</P>
      <Text style={{ color: t.ink, fontWeight: "600", marginTop: 8 }}>Paper language</Text>
      <View style={{ flexDirection: "row", flexWrap: "wrap" }} accessibilityRole="radiogroup">{LANGS.map(([k, l]) => <Btn key={k} t={t} quiet={lang !== k} label={l} onPress={() => setLang(k)} />)}</View>
      {lang !== "en" ? <Row t={t} label="Show English alongside" value={bilingual} onChange={setBilingual} /> : null}
      <Row t={t} label="I have read and understood the instructions" value={agreed} onChange={setAgreed} />
      {err ? <P t={t}>{err}</P> : null}
      <View style={{ flexDirection: "row", flexWrap: "wrap" }}><Btn t={t} label={busy ? "Starting…" : "I am ready to begin"} disabled={!agreed || busy} onPress={start} /><Btn t={t} quiet label="Back" onPress={onBack} /></View>
    </ScrollView>
  );
}

const Row = ({ t, label, value, onChange }: { t: Theme; label: string; value: boolean; onChange(v: boolean): void }) => (
  <View style={{ flexDirection: "row", justifyContent: "space-between", alignItems: "center", minHeight: 52 }}><Text style={{ color: t.ink, fontSize: 16, flex: 1 }}>{label}</Text><Switch accessibilityLabel={label} value={value} onValueChange={onChange} /></View>);

function Attempt({ t, id, onExit }: { t: Theme; id: string; onExit(): void }) {
  const [view, setView] = useState<View_ | null>(null); const [err, setErr] = useState("");
  const [lang, setLang] = useState("en"); const [bilingual, setBilingual] = useState(false);
  const load = useCallback(async (l?: string, bi?: boolean) => {
    try { const v = await api<View_>("GET", `/attempts/${id}${l ? `?lang=${l}${bi ? "&bilingual=1" : ""}` : ""}`); setView(v); setLang(v.language ?? "en"); } catch (e) { setErr(msg(e)); }
  }, [id]);
  useEffect(() => { load(); }, [load]);
  if (err && !view) return <ScrollView contentContainerStyle={{ padding: 16 }}><P t={t}>{err}</P><Btn t={t} quiet label="Back" onPress={onExit} /></ScrollView>;
  if (!view) return <ActivityIndicator accessibilityLabel="Loading test" color={t.teal} style={{ marginTop: 24 }} />;
  if (view.status !== "IN_PROGRESS") return <Result t={t} v={view} onExit={onExit} />;
  return <Runner t={t} view={view} lang={lang} bilingual={bilingual} onLanguage={(l, bi) => { setBilingual(bi); load(l, bi); }} onFinished={setView} />;
}

function Runner({ t, view, lang, bilingual, onLanguage, onFinished }: { t: Theme; view: View_; lang: string; bilingual: boolean; onLanguage(l: string, bi: boolean): void; onFinished(v: View_): void }) {
  const items = view.items;
  const [answers, setAnswers] = useState<Record<string, Answer>>(() => Object.fromEntries(items.map((i) => [i.question.id, i.answer])));
  const [marked, setMarked] = useState<Record<string, boolean>>(() => Object.fromEntries(items.map((i) => [i.question.id, i.markedForReview])));
  const [visited, setVisited] = useState<Set<string>>(() => new Set(items.filter((i) => i.visited).map((i) => i.question.id)));
  const [pos, setPos] = useState(0); const [palette, setPalette] = useState(false); const [confirm, setConfirm] = useState(false);
  const offset = useRef(new Date(view.serverNow).getTime() - Date.now()); const deadline = new Date(view.deadlineAt).getTime();
  const [now, setNow] = useState(Date.now() + offset.current);
  const pending = useRef(new Map<string, any>()); const seq = useRef(0); const [saveState, setSaveState] = useState<"saved" | "saving" | "offline">("saved"); const [err, setErr] = useState("");
  const finishing = useRef(false);
  const finish = useCallback(async (submit: boolean) => {
    if (finishing.current) return; finishing.current = true;
    try { onFinished(await (submit ? api<View_>("POST", `/attempts/${view.attemptId}/submit`) : api<View_>("GET", `/attempts/${view.attemptId}`))); } catch (e) { finishing.current = false; setErr(msg(e)); }
  }, [view.attemptId, onFinished]);
  const flush = useCallback(async () => {
    if (!pending.current.size) return true; setSaveState("saving");
    for (const [qid, body] of [...pending.current.entries()]) {
      try { await api("PUT", `/attempts/${view.attemptId}/responses/${encodeURIComponent(qid)}`, body); if (pending.current.get(qid)?.clientSeq === body.clientSeq) pending.current.delete(qid); }
      catch (e) { if (e instanceof ApiError && e.status === 409) { finish(false); return false; } if (e instanceof ApiError && e.status === 400) { pending.current.delete(qid); setErr(e.message); continue; } setSaveState("offline"); return false; }
    }
    setSaveState(pending.current.size ? "saving" : "saved"); return pending.current.size === 0;
  }, [view.attemptId, finish]);
  useEffect(() => {
    const tm = setInterval(() => { const n = Date.now() + offset.current; setNow(n); if (n >= deadline + 1500) finish(false); }, 500);
    const sv = setInterval(() => { flush(); }, 4000);
    return () => { clearInterval(tm); clearInterval(sv); };
  }, [deadline, finish, flush]);
  const item = items[pos]; const q = item.question; const qid = q.id;
  useEffect(() => { if (!visited.has(qid)) { setVisited((s) => new Set(s).add(qid)); api("POST", `/attempts/${view.attemptId}/visits/${encodeURIComponent(qid)}`).catch(() => undefined); } }, [qid, visited, view.attemptId]);
  const record = (id: string, a: Answer, m: boolean) => { seq.current = Math.max(seq.current + 1, Date.now()); pending.current.set(id, { answer: a, markedForReview: m, clientSeq: seq.current, clientEventId: uuid() }); flush(); };
  const setAnswer = (a: Answer) => { setAnswers((s) => ({ ...s, [qid]: a })); record(qid, a, !!marked[qid]); };
  const setMark = (m: boolean) => { setMarked((s) => ({ ...s, [qid]: m })); record(qid, answers[qid] ?? null, m); };
  const next = () => setPos(Math.min(pos + 1, items.length - 1));
  const states = items.map((i) => stateOf(visited.has(i.question.id), answers[i.question.id] != null, !!marked[i.question.id]));
  const count = (st: State) => states.filter((x) => x === st).length;
  const ans = answers[qid]; const selected = ans && "selected" in ans ? ans.selected : []; const value = ans && "value" in ans ? ans.value : "";
  const left = deadline - now;
  const color: Record<State, string> = { notVisited: t.surface, notAnswered: t.surface, answered: t.ok, marked: t.surface, answeredMarked: t.ok };
  const border: Record<State, string> = { notVisited: t.rule, notAnswered: t.bad, answered: t.ok, marked: t.teal, answeredMarked: t.teal };
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }} keyboardShouldPersistTaps="handled">
      <View style={{ flexDirection: "row", justifyContent: "space-between", alignItems: "center", marginBottom: 6 }}>
        <Text style={{ color: t.ink, fontWeight: "700", fontSize: 17, flex: 1 }}>{view.title}{view.pair ? ` · Paper ${view.pair.paper}` : ""}</Text>
        <Text accessibilityRole="timer" accessibilityLabel={`Time left ${fmt(left)}`} style={{ color: left < 60000 ? t.bad : t.ink, fontWeight: "700", fontSize: 18 }}>{fmt(left)}</Text>
      </View>
      <Text accessibilityLiveRegion="polite" style={{ color: t.ink2, marginBottom: 6 }}>{saveState === "saved" ? "All answers saved" : saveState === "saving" ? "Saving…" : "No connection: answers will save when you reconnect"}</Text>
      <View style={{ flexDirection: "row", flexWrap: "wrap" }}>{LANGS.map(([k, l]) => <Btn key={k} t={t} quiet={lang !== k} label={l} onPress={() => onLanguage(k, bilingual && k !== "en")} />)}</View>
      {lang !== "en" ? <Row t={t} label="Show English alongside" value={bilingual} onChange={(v) => onLanguage(lang, v)} /> : null}
      {err ? <P t={t}>{err}</P> : null}
      <Text style={{ color: t.ink2, marginBottom: 6 }}>Question {pos + 1} of {items.length}{q.subject ? ` · ${q.subject.charAt(0) + q.subject.slice(1).toLowerCase()}` : ""}</Text>
      {q.passage ? <View style={{ borderLeftWidth: 4, borderLeftColor: t.teal, backgroundColor: t.surface, padding: 10, marginBottom: 10 }}><Text style={{ color: t.ink, fontWeight: "700" }}>Passage: {q.passage.title}</Text><Text style={{ color: t.ink, fontSize: 16, lineHeight: 23 }}>{q.passage.body}</Text>{q.passage.english ? <Text style={{ color: t.ink2, marginTop: 6 }}>{q.passage.english.body}</Text> : null}</View> : null}
      <Text style={{ color: t.ink, fontSize: 17, lineHeight: 25, marginBottom: 6 }}>{q.stem}</Text>
      {q.english ? <Text style={{ color: t.ink2, marginBottom: 8 }}>English: {q.english.stem}</Text> : null}
      {q.translationNote ? <Text style={{ color: t.ink2, marginBottom: 8 }}>{q.translationNote}</Text> : null}
      {q.qtype === "NUMERIC"
        ? <TextInput accessibilityLabel="Your answer, a number" keyboardType="numbers-and-punctuation" value={value} onChangeText={(v) => setAnswer(v.trim() ? { value: v.trim() } : null)}
            style={{ borderWidth: 1, borderColor: t.ink2, borderRadius: 6, padding: 12, minHeight: 48, color: t.ink, backgroundColor: t.surface, fontSize: 16, marginBottom: 12 }} />
        : q.options.map((o) => { const on = selected.includes(o.id); return (
          <Pressable key={o.id} accessibilityRole={q.qtype === "MULTI" ? "checkbox" : "radio"} accessibilityState={{ checked: on }}
            onPress={() => { const s = q.qtype === "MULTI" ? (on ? selected.filter((x) => x !== o.id) : [...selected, o.id].sort()) : [o.id]; setAnswer(s.length ? { selected: s } : null); }}
            style={{ minHeight: 48, padding: 12, borderWidth: on ? 2 : 1, borderRadius: 6, marginBottom: 8, borderColor: on ? t.teal : t.rule, backgroundColor: t.surface }}>
            <Text style={{ color: t.ink, fontSize: 16 }}><Text style={{ fontWeight: "700" }}>{o.id}. </Text>{o.text}</Text>
          </Pressable>); })}
      <View style={{ flexDirection: "row", flexWrap: "wrap" }}>
        <Btn t={t} label="Save and next" onPress={() => { setMark(false); next(); }} />
        <Btn t={t} quiet label="Mark for review and next" onPress={() => { setMark(true); next(); }} />
        <Btn t={t} quiet label="Clear response" disabled={ans == null} onPress={() => setAnswer(null)} />
        <Btn t={t} quiet label="Previous" disabled={pos === 0} onPress={() => setPos(pos - 1)} />
      </View>
      <Btn t={t} quiet label={palette ? "Hide question palette" : "Question palette"} onPress={() => setPalette(!palette)} />
      {palette ? <View>
        <View style={{ flexDirection: "row", flexWrap: "wrap" }}>{items.map((it, i) => (
          <Pressable key={it.question.id} accessibilityRole="button" accessibilityLabel={`Question ${i + 1}, ${STATE_TEXT[states[i]]}`} onPress={() => { setPos(i); setPalette(false); }}
            style={{ width: 44, height: 44, margin: 3, alignItems: "center", justifyContent: "center", borderWidth: i === pos ? 3 : 2, borderColor: i === pos ? t.ink : border[states[i]], backgroundColor: color[states[i]], borderRadius: states[i] === "marked" || states[i] === "answeredMarked" ? 22 : 4 }}>
            <Text style={{ color: states[i] === "answered" || states[i] === "answeredMarked" ? t.surface : t.ink, fontWeight: "700" }}>{i + 1}</Text></Pressable>))}</View>
        <P t={t} muted>{(Object.keys(STATE_TEXT) as State[]).map((s) => `${STATE_TEXT[s]}: ${count(s)}`).join(" · ")}</P>
      </View> : null}
      {!confirm ? <Btn t={t} label="Submit test" onPress={async () => { await flush(); setConfirm(true); }} /> : (
        <View style={{ borderWidth: 1, borderColor: t.rule, borderRadius: 6, padding: 12, marginTop: 8 }}>
          <P t={t}>Submit now? Answered {count("answered") + count("answeredMarked")} of {items.length}; {count("marked") + count("answeredMarked")} marked. Time left {fmt(left)}. You can't change answers afterwards.</P>
          {saveState !== "saved" ? <P t={t}>Some answers have not reached the server yet. Wait for "All answers saved".</P> : null}
          <View style={{ flexDirection: "row" }}><Btn t={t} label="Submit test" disabled={saveState !== "saved"} onPress={() => finish(true)} /><Btn t={t} quiet label="Keep working" onPress={() => setConfirm(false)} /></View>
        </View>)}
    </ScrollView>
  );
}

function Result({ t, v, onExit }: { t: Theme; v: View_; onExit(): void }) {
  const r = v.result;
  return (
    <ScrollView contentContainerStyle={{ padding: 16 }}>
      <H t={t}>{v.title}: your result</H>
      {v.status === "AUTO_SUBMITTED" ? <P t={t}>Time ran out, so your saved answers were submitted automatically.</P> : null}
      {r ? <>
        <P t={t}>Marks: {r.total.score} / {r.total.max} · correct {r.total.correct} · wrong {r.total.wrong} · not answered {r.total.unanswered}</P>
        {Object.entries(r.bySubject).map(([s, x]) => <P key={s} t={t} muted>{s.charAt(0) + s.slice(1).toLowerCase()}: {x.score} / {x.max}</P>)}
        <P t={t} muted>{r.interpretation}</P>
      </> : null}
      {v.solutionsWithheld ? <P t={t}>Solutions are released when the test window closes.</P> : v.items.map((it) => (
        <View key={it.question.id} style={{ borderTopWidth: 1, borderColor: t.rule, paddingTop: 8, marginTop: 8 }}>
          <Text style={{ color: t.ink, fontWeight: "700" }}>Question {it.position}{it.scored ? ` · ${it.scored.outcome.toLowerCase()} · ${it.scored.marks} of ${it.scored.max}` : ""}</Text>
          <Text style={{ color: t.ink, marginVertical: 4 }}>{it.question.stem}</Text>
          {it.answerKey ? <Text style={{ color: t.ink2 }}>Correct: {it.answerKey.correct ? it.answerKey.correct.join(", ") : it.answerKey.value}</Text> : null}
          {it.solution ? <Text style={{ color: t.ink }}>Solution: {it.solution}</Text> : null}
        </View>))}
      <Btn t={t} quiet label="Back to tests" onPress={onExit} />
    </ScrollView>
  );
}
