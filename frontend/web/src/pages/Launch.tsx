import { useId, useState } from "react";
import { get, post, put } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";

const EXAM: Record<string, string> = { NEET_UG: "NEET-UG", JEE_MAIN_P1: "JEE Main", JEE_ADVANCED: "JEE Advanced" };
const SOURCE: Record<string, string> = { UNDECIDED: "Not decided", EDUCATORS: "Our educators write", LICENSED: "Licensed content", AI_DRAFT_EDUCATOR_REVIEW: "Claude drafts, educators review", MIXED: "Mixed" };
const ATTEST: Record<string, string> = { BACKEND_TESTS: "Backend test run", BROWSER_TESTS: "Browser test run", MANUAL_ACCESSIBILITY: "Manual accessibility pass (screen readers)", SECURITY_TEST: "External security test",
  LEGAL_REVIEW: "Legal review", CA_TAX_REVIEW: "Chartered accountant's tax review", PILOT_REPORT: "Pilot report", DEVICE_TEST: "Mobile device test" };
function useAct(reload?: () => void): [(fn: () => Promise<unknown>) => Promise<boolean>, unknown, boolean] {
  const [err, setErr] = useState<unknown>(); const [busy, setBusy] = useState(false);
  return [async (fn) => { setErr(undefined); setBusy(true); try { await fn(); reload?.(); return true; } catch (x) { setErr(x); return false; } finally { setBusy(false); } }, err, busy];
}
function Num({ label, value, onChange }: { label: string; value: number; onChange(v: number): void }) {
  const id = useId(); return <div className="field"><label htmlFor={id}>{label}</label><input id={id} inputMode="decimal" value={String(value)} onChange={(e) => onChange(Number(e.target.value))} style={{ width: "7rem" }} /></div>;
}
const Pass = ({ ok }: { ok: boolean }) => <strong>{ok ? "✓ Passes" : "✗ Not yet"}</strong>;

/** Platform admin and approvers: may each advertised exam be called complete? */
export function LaunchPage() {
  const { has } = useAuth(); const admin = has("PLATFORM_ADMIN");
  const [rep, re, reloadRep] = useLoad(() => get<any>("/launch/readiness"), []);
  const [set, se, reloadSet] = useLoad(() => get<any>("/launch/settings"), []);
  const [act, err, busy] = useAct(() => { reloadRep(); reloadSet(); });
  const [g, setG] = useState<any>(null); const [ev, setEv] = useState({ kind: "BACKEND_TESTS", evidence: "" }); const [src, setSrc] = useState<Record<string, { source: string; note: string }>>({});
  if (re || se) return <ErrorNote error={re ?? se} />; if (!rep || !set) return <Loading what="Checking launch readiness" />;
  const gates = g ?? set.gates;
  return (
    <div className="page"><h1>Launch readiness</h1>
      <p className="notice">{rep.note} An exam may be advertised as complete only when everything below passes for it.</p>
      <ErrorNote error={err} />
      {rep.exams.map((e: any) => (
        <section key={e.exam} aria-labelledby={`ex-${e.exam}`} className="card" style={{ marginBottom: "1rem" }}>
          <h2 id={`ex-${e.exam}`}>{EXAM[e.exam]} {e.year} <span className="small">({e.languages})</span>: <Pass ok={e.ready} /></h2>
          <p>{e.summary}</p>
          <ul className="list">{e.examGates.map((x: any) => <li key={x.gate}><Pass ok={x.passed} /> {x.gate.replaceAll("_", " ").toLowerCase()}: {x.detail}</li>)}</ul>
          {Object.keys(e.objectives.failuresByGate).length ? <><h3>What objectives still lack</h3><ul className="list">{Object.entries(e.objectives.failuresByGate).map(([k, v]) => <li key={k}>{k.replaceAll("_", " ").toLowerCase()}: {String(v)} objective(s)</li>)}</ul></> : null}
          {e.objectivesNotReady?.length ? <details><summary>First {e.objectivesNotReady.length} objectives not ready</summary>
            <div className="table-wrap"><table><caption className="visually-hidden">Objectives not ready</caption><thead><tr><th scope="col">Objective</th><th scope="col">Missing</th></tr></thead>
              <tbody>{e.objectivesNotReady.map((o: any) => <tr key={o.nodeId}><td>{o.title} <span className="small muted">({o.subject})</span></td><td className="small">{o.missing.join("; ")}</td></tr>)}</tbody></table></div></details> : null}
        </section>))}
      <section aria-labelledby="pg-h"><h2 id="pg-h">Platform evidence</h2>
        <ul className="list">{rep.platformGates.map((x: any) => <li key={x.gate}><Pass ok={x.passed} /> {ATTEST[x.gate] ?? x.gate.replaceAll("_", " ").toLowerCase()}: {x.detail}</li>)}</ul>
        {admin ? <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/launch/attestations", ev); setEv({ ...ev, evidence: "" }); }); }}>
          <div className="field"><label htmlFor="att-kind">Evidence for</label><select id="att-kind" value={ev.kind} onChange={(e) => setEv({ ...ev, kind: e.target.value })}>{Object.entries(ATTEST).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
          <div className="field"><label htmlFor="att-ev">Evidence (link, report name, date)</label><input id="att-ev" value={ev.evidence} onChange={(e) => setEv({ ...ev, evidence: e.target.value })} /></div>
          <button className="btn quiet" disabled={busy || ev.evidence.trim().length < 10}>Record evidence</button></form> : null}
      </section>
      <section aria-labelledby="gt-h"><h2 id="gt-h">Thresholds</h2>
        <p className={set.gates.agreed ? "" : "notice"}>{set.gates.note}</p>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => { await put("/launch/gates", { ...gates, agree: true }); setG(null); }); }}>
          <div style={{ display: "flex", flexWrap: "wrap", gap: "1rem" }}>
            <Num label="Worked examples per objective" value={gates.minWorkedExamples} onChange={(v) => setG({ ...gates, minWorkedExamples: v })} />
            <Num label="Checked questions per objective" value={gates.minQuestions} onChange={(v) => setG({ ...gates, minQuestions: v })} />
            <Num label="Full mock tests per exam" value={gates.minMockTests} onChange={(v) => setG({ ...gates, minMockTests: v })} />
            <Num label="Audit sample (%)" value={gates.auditSamplePercent} onChange={(v) => setG({ ...gates, auditSamplePercent: v })} />
            <Num label="Hold above serious errors per 100" value={gates.auditMaxSubstantivePer100} onChange={(v) => setG({ ...gates, auditMaxSubstantivePer100: v })} />
            <Num label="Pilot learners per lesson" value={gates.pilotMinLearners} onChange={(v) => setG({ ...gates, pilotMinLearners: v })} />
            <Num label="Most learners finding it unclear (%)" value={gates.pilotMaxUnclearPercent} onChange={(v) => setG({ ...gates, pilotMaxUnclearPercent: v })} />
          </div>
          {admin ? <button className="btn" disabled={busy}>Agree these thresholds (with the academic lead)</button> : null}
        </form>
      </section>
      <section aria-labelledby="src-h"><h2 id="src-h">Who writes each subject</h2>
        <div className="table-wrap"><table><caption className="visually-hidden">Content source per exam and subject</caption>
          <thead><tr><th scope="col">Exam</th><th scope="col">Subject</th><th scope="col">Source</th>{admin ? <th scope="col">Change</th> : null}</tr></thead>
          <tbody>{set.sourcing.map((s: any) => { const k = s.exam + "/" + s.subject, cur = src[k] ?? { source: s.source, note: s.note ?? "" }; return (
            <tr key={k}><td>{EXAM[s.exam]}</td><td>{s.subject.toLowerCase()}</td><td>{SOURCE[s.source]}{s.note ? <span className="small muted"> ({s.note})</span> : null}</td>
              {admin ? <td><label className="visually-hidden" htmlFor={`src-${k}`}>Source for {EXAM[s.exam]} {s.subject.toLowerCase()}</label>
                <select id={`src-${k}`} value={cur.source} onChange={(e) => setSrc({ ...src, [k]: { ...cur, source: e.target.value } })}>{Object.entries(SOURCE).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select>{" "}
                <label className="visually-hidden" htmlFor={`note-${k}`}>Note</label><input id={`note-${k}`} placeholder="Licensor or note" value={cur.note} onChange={(e) => setSrc({ ...src, [k]: { ...cur, note: e.target.value } })} style={{ width: "10rem" }} />{" "}
                <button className="btn quiet" disabled={busy} onClick={() => act(() => put(`/launch/sourcing/${s.exam}/${s.subject}`, cur))}>Save</button></td> : null}</tr>); })}</tbody></table></div>
        <p className="small muted">Anything Claude drafts is labelled as an AI draft permanently and counts only after full educator review, an independent answer-key check and the audits, like everything else.</p>
      </section>
    </div>
  );
}

// ------------------------------------------------------------------ quality workflow for content staff
export function QualityPage() {
  const { has } = useAuth(); const tabs = [["keys", "Answer-key checks"], ["tr", "Question translations"], ["audits", "Sample audits"], ["pilot", "Pilot gaps"], ["syl", "Syllabus checking"]] as const;
  const [tab, setTab] = useState<string>("keys");
  return (
    <div className="page"><h1>Quality checks</h1>
      <div role="tablist" aria-label="Quality checks" className="row">{tabs.map(([k, l]) => <button key={k} role="tab" aria-selected={tab === k} className={tab === k ? "btn" : "btn quiet"} onClick={() => setTab(k)}>{l}</button>)}</div>
      <div role="tabpanel" style={{ marginTop: "1rem" }}>
        {tab === "keys" ? (has("CONTENT_REVIEWER") || has("CONTENT_APPROVER") ? <KeyChecks /> : <p>Reviewers and approvers check answer keys.</p>) : null}
        {tab === "tr" ? <QuestionTranslations /> : null}
        {tab === "audits" ? <Audits /> : null}
        {tab === "pilot" ? <PilotGaps /> : null}
        {tab === "syl" ? <SyllabusCheck /> : null}
      </div>
    </div>
  );
}

function KeyChecks() {
  const [q, e, reload] = useLoad(() => get<any>("/studio/key-checks"), []); const [task, setTask] = useState<any>(null); const [ans, setAns] = useState<string[]>([]); const [num, setNum] = useState(""); const [res, setRes] = useState<any>(null);
  const [act, err, busy] = useAct(reload);
  const open = (id: string) => act(async () => { setRes(null); setAns([]); setNum(""); setTask(await get<any>(`/studio/questions/${id}/key-check`)); });
  if (e) return <ErrorNote error={e} />; if (!q) return <Loading />;
  return (
    <section aria-labelledby="kc-h"><h2 id="kc-h">Answer-key checks</h2>
      <p>Solve each question yourself, without the key. The server compares your answer with the author's key. You cannot check questions you wrote.</p>
      <ErrorNote error={err} />
      {task ? <div className="card"><p className="small muted">{task.questionId}, version {task.version} · {task.note}</p><p>{task.stem}</p>
        {task.qtype === "NUMERIC" ? <div className="field"><label htmlFor="kc-num">Your answer</label><input id="kc-num" value={num} onChange={(e) => setNum(e.target.value)} /></div> :
          <fieldset><legend>Your answer</legend>{task.options.map((o: any) => <label key={o.id} style={{ display: "block" }}><input type={task.qtype === "SINGLE" ? "radio" : "checkbox"} name="kc" checked={ans.includes(o.id)}
            onChange={(e) => setAns(task.qtype === "SINGLE" ? [o.id] : e.target.checked ? [...ans, o.id] : ans.filter((x) => x !== o.id))} /> {o.id}. {o.text}</label>)}</fieldset>}
        <button className="btn" disabled={busy || (task.qtype === "NUMERIC" ? !num.trim() : ans.length === 0)} onClick={() => act(async () => setRes(await post<any>(`/studio/questions/${task.questionId}/key-check`, { version: task.version, answer: task.qtype === "NUMERIC" ? { value: num } : { selected: ans } })))}>Submit my answer</button>{" "}
        <button className="btn quiet" onClick={() => setTask(null)}>Close</button>
        {res ? <p role="status" className="notice">{res.matches ? "Agrees with the key." : "Disagrees with the key."} {res.note}{res.key ? ` Author's key: ${JSON.stringify(res.key)}` : ""}</p> : null}</div> : null}
      {q.questions.length === 0 ? <p className="empty">Nothing waiting.</p> : <ul className="list">{q.questions.map((x: any) => <li key={x.questionId}>{x.questionId} <span className="small muted">({x.subject.toLowerCase()}, {x.state === "NOT_CHECKED" ? "not checked" : "mismatch to resolve"})</span> <button className="btn quiet" onClick={() => open(x.questionId)}>Check</button></li>)}</ul>}
    </section>
  );
}

function QuestionTranslations() {
  const { has } = useAuth(); const [qid, setQid] = useState(""); const [lang, setLang] = useState("hi"); const [data, setData] = useState<any>(null); const [f, setF] = useState<any>(null);
  const [act, err, busy] = useAct();
  // the English source comes with the translations (the blind key-check endpoint is not for authors of the question)
  const load = () => act(async () => { const d = await get<any>(`/studio/questions/${qid.trim()}/translations`); setData(d);
    const cur = d.translations.find((x: any) => x.language === lang), en = d.english ?? { options: [], hintCount: 1 };
    setF({ stem: cur?.stem ?? "", solution: cur?.solution ?? "", hints: Array.from({ length: Math.max(1, en.hintCount) }, () => ""), options: (cur?.options ?? en.options).map((o: any) => ({ id: o.id, text: cur ? o.text : "", whyWrong: o.whyWrong ?? "" })) }); });
  return (
    <section aria-labelledby="qt-h"><h2 id="qt-h">Question translations</h2>
      <p>Translations are of the published English version, keep the same options in the same order, and need a different person to approve. They expire when the English changes.</p>
      <div className="row"><div className="field"><label htmlFor="qt-id">Question id</label><input id="qt-id" value={qid} onChange={(e) => setQid(e.target.value)} /></div>
        <div className="field"><label htmlFor="qt-lang">Language</label><select id="qt-lang" value={lang} onChange={(e) => setLang(e.target.value)}><option value="hi">Hindi</option><option value="te">Telugu</option></select></div>
        <button className="btn quiet" disabled={!qid.trim()} onClick={load}>Open</button></div>
      <ErrorNote error={err} />
      {data ? <ul className="list">{data.translations.map((t: any) => <li key={t.language}>{t.language}: {t.status}{t.current ? "" : " (out of date)"} · by {t.translator}{t.reviewer ? `, approved by ${t.reviewer}` : ""}
        {t.status === "DRAFT" && t.current && (has("CONTENT_REVIEWER") || has("CONTENT_APPROVER")) ? <> <button className="btn quiet" disabled={busy} onClick={() => act(async () => { await post(`/studio/questions/${qid.trim()}/translations/${t.language}/approve`); await load(); })}>Approve</button></> : null}</li>)}</ul> : null}
      {f && has("CONTENT_AUTHOR") ? <form onSubmit={(e) => { e.preventDefault(); act(async () => { await put(`/studio/questions/${qid.trim()}/translations/${lang}`, f); await load(); }); }}>
        {data?.english ? <details><summary>English being translated</summary><p className="stem">{data.english.stem}</p>
          <ol type="A">{data.english.options.map((o: any) => <li key={o.id}>{o.text}</li>)}</ol>
          {data.english.hints.length ? <p className="small">Hints: {data.english.hints.join(" | ")}</p> : null}<p className="small">Solution: {data.english.solution}</p></details> : null}
        <div className="field"><label htmlFor="qt-stem">Question ({lang})</label><textarea id="qt-stem" rows={3} lang={lang} value={f.stem} onChange={(e) => setF({ ...f, stem: e.target.value })} /></div>
        {f.options.map((o: any, i: number) => <div className="field" key={o.id}><label htmlFor={`qt-o-${o.id}`}>Option {o.id}</label><input id={`qt-o-${o.id}`} lang={lang} value={o.text} onChange={(e) => setF({ ...f, options: f.options.map((x: any, j: number) => j === i ? { ...x, text: e.target.value } : x) })} /></div>)}
        <div className="field"><label htmlFor="qt-hint">Hints, one per line (same number as English)</label><textarea id="qt-hint" rows={2} lang={lang} value={f.hints.join("\n")} onChange={(e) => setF({ ...f, hints: e.target.value.split("\n") })} /></div>
        <div className="field"><label htmlFor="qt-sol">Solution ({lang})</label><textarea id="qt-sol" rows={3} lang={lang} value={f.solution} onChange={(e) => setF({ ...f, solution: e.target.value })} /></div>
        <button className="btn" disabled={busy}>Save draft translation</button></form> : null}
    </section>
  );
}

function Audits() {
  const { has } = useAuth(); const [list, e, reload] = useLoad(() => get<any>("/studio/audits"), []); const [subject, setSubject] = useState("PHYSICS"); const [note, setNote] = useState<Record<string, string>>({}); const [msg, setMsg] = useState<string>();
  const [act, err, busy] = useAct(reload);
  if (e) return <ErrorNote error={e} />; if (!list) return <Loading />;
  return (
    <section aria-labelledby="au-h"><h2 id="au-h">Sample audits</h2>
      <p>A random sample of a subject's published items is re-checked by a second expert. A batch is held when serious errors exceed the agreed rate.</p>
      {has("CONTENT_APPROVER") ? <div className="row"><div className="field"><label htmlFor="au-sub">Subject</label><select id="au-sub" value={subject} onChange={(e) => setSubject(e.target.value)}>{["PHYSICS", "CHEMISTRY", "BIOLOGY", "MATHEMATICS"].map((s) => <option key={s} value={s}>{s.toLowerCase()}</option>)}</select></div>
        <button className="btn quiet" disabled={busy} onClick={() => act(() => post("/studio/audits", { subject }))}>Draw a new sample</button></div> : null}
      <ErrorNote error={err} />{msg ? <p role="status" className="notice">{msg}</p> : null}
      {list.audits.length === 0 ? <p className="empty">No audits yet.</p> : list.audits.map((a: any) => (
        <details key={a.id} className="card" open={a.status === "OPEN"}><summary>{a.subject.toLowerCase()}: {a.sampleSize} of {a.population} items · {a.status}</summary>
          <ul className="list">{a.items.map((it: any) => { const k = a.id + it.itemId; return <li key={k}>{it.itemType.toLowerCase()} {it.itemId} v{it.version}: {it.outcome ?? "not audited"}{it.note ? ` (${it.note})` : ""}
            {a.status === "OPEN" && !it.outcome ? <> <label className="visually-hidden" htmlFor={`an-${k}`}>Finding for {it.itemId}</label><input id={`an-${k}`} placeholder="Finding (needed unless OK)" value={note[k] ?? ""} onChange={(e) => setNote({ ...note, [k]: e.target.value })} />
              {["OK", "MINOR", "SUBSTANTIVE"].map((o) => <button key={o} className="btn quiet" disabled={busy} onClick={() => act(() => put(`/studio/audits/${a.id}/items/${it.itemType}/${it.itemId}`, { outcome: o, note: note[k] }))}>{o.toLowerCase()}</button>)}</> : null}</li>; })}</ul>
          {a.status === "OPEN" && has("CONTENT_APPROVER") ? <button className="btn" disabled={busy} onClick={() => act(async () => setMsg((await post<any>(`/studio/audits/${a.id}/close`)).note))}>Close audit</button> : null}
        </details>))}
    </section>
  );
}

function PilotGaps() {
  const [r, e] = useLoad(() => get<any>("/studio/pilot-report"), []);
  if (e) return <ErrorNote error={e} />; if (!r) return <Loading />;
  return (
    <section aria-labelledby="pi-h"><h2 id="pi-h">Pilot gaps</h2><p>{r.note} Worst first.</p>
      {r.items.length === 0 ? <p className="empty">No pilot answers yet.</p> : <div className="table-wrap"><table><caption className="visually-hidden">Items learners found unclear</caption>
        <thead><tr><th scope="col">Item</th><th scope="col">Learners</th><th scope="col">Unclear</th><th scope="col">What they said</th></tr></thead>
        <tbody>{r.items.map((i: any) => <tr key={i.itemType + i.itemId}><td>{i.itemType.toLowerCase()} {i.itemId}</td><td className="num">{i.learners}</td><td className="num">{i.unclearPercent}%</td><td className="small">{i.notes.join(" · ")}</td></tr>)}</tbody></table></div>}
    </section>
  );
}

function SyllabusCheck() {
  const { has } = useAuth(); const [pid, setPid] = useState("NEET_UG-2027"); const [data, setData] = useState<any>(null); const [sel, setSel] = useState<Record<string, boolean>>({}); const [confirm, setConfirm] = useState(false);
  const [act, err, busy] = useAct();
  const load = () => act(async () => { setData(await get<any>(`/studio/syllabus/${pid}`)); setSel({}); });
  const ids = Object.keys(sel).filter((k) => sel[k]);
  return (
    <section aria-labelledby="sy-h"><h2 id="sy-h">Syllabus checking</h2>
      <p>Compare each entry with the official document and tick the ones that match exactly. You cannot check a map you imported. An approver signs off when every entry is checked.</p>
      <div className="row"><div className="field"><label htmlFor="sy-pid">Exam profile</label><select id="sy-pid" value={pid} onChange={(e) => setPid(e.target.value)}>{["NEET_UG-2027", "JEE_MAIN_P1-2027", "JEE_ADVANCED-2027"].map((p) => <option key={p}>{p}</option>)}</select></div>
        <button className="btn quiet" onClick={load}>Open</button></div>
      <ErrorNote error={err} />
      {data ? <>
        <p><strong>{data.label}</strong>: {data.verified} of {data.nodes} entries checked; {data.objectivesMapped} of {data.objectives} objectives linked to concepts; status {data.status}.</p>
        <ul className="list" style={{ maxHeight: "28rem", overflow: "auto" }}>{data.entries.map((n: any) => <li key={n.id} style={{ paddingLeft: `${["SUBJECT", "UNIT", "CHAPTER", "SECTION", "TOPIC", "CONCEPT", "OBJECTIVE"].indexOf(n.level)}rem` }}>
          <label>{n.verification !== "VERIFIED" && (has("CONTENT_REVIEWER") || has("CONTENT_APPROVER")) ? <input type="checkbox" checked={!!sel[n.id]} onChange={(e) => setSel({ ...sel, [n.id]: e.target.checked })} /> : null} {n.title}</label>
          <span className="small muted"> · {n.level.toLowerCase()} · {n.verification === "VERIFIED" ? `checked by ${n.checkedBy}` : "not checked"}{n.objective ? ` · concepts: ${n.concepts ?? "none"}` : ""}</span></li>)}</ul>
        {has("CONTENT_REVIEWER") || has("CONTENT_APPROVER") ? <>
          <p><label><input type="checkbox" checked={confirm} onChange={(e) => setConfirm(e.target.checked)} /> I compared the ticked entries with the official document</label></p>
          <button className="btn" disabled={busy || !confirm || ids.length === 0} onClick={() => act(async () => { await post(`/studio/syllabus/${pid}/verify`, { nodeIds: ids, comparedWithOfficialDocument: true }); await load(); })}>Mark {ids.length} entr{ids.length === 1 ? "y" : "ies"} as checked</button></> : null}
        {has("CONTENT_APPROVER") && data.status !== "VERIFIED" ? <> <button className="btn quiet" disabled={busy || data.verified < data.nodes} onClick={() => act(async () => { await post(`/studio/syllabus/${pid}/sign-off`, { confirm: true }); await load(); })}>Sign off the whole map</button></> : null}
      </> : null}
    </section>
  );
}
