import { useId, useState } from "react";
import { del, get, post, SUBJECT_NAME } from "../api";
import { fromLocal, localInput, useAct } from "../components/kit";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { ClassTools, ExamRoom } from "./TeachingExtras";

const when = (s: string) => new Date(s).toLocaleString("en-IN", { timeZone: "Asia/Kolkata", dateStyle: "medium", timeStyle: "short" }) + " IST";

function Num({ label, value, onChange, width = "8rem" }: { label: string; value: string; onChange(v: string): void; width?: string }) {
  const id = useId();
  return <div className="field"><label htmlFor={id}>{label}</label><input id={id} type="text" inputMode="numeric" value={value} onChange={(e) => onChange(e.target.value)} style={{ maxWidth: width }} /></div>;
}
function Text({ label, value, onChange, area, width = "30rem" }: { label: string; value: string; onChange(v: string): void; area?: boolean; width?: string }) {
  const id = useId();
  return <div className="field"><label htmlFor={id}>{label}</label>{area ? <textarea id={id} rows={3} value={value} onChange={(e) => onChange(e.target.value)} style={{ maxWidth: width }} /> : <input id={id} type="text" value={value} onChange={(e) => onChange(e.target.value)} style={{ maxWidth: width }} />}</div>;
}

// ------------------------------------------------------------------ build a test from a blueprint
function BuildTest({ onCreated }: { onCreated(): void }) {
  const [title, setTitle] = useState(""); const [minutes, setMinutes] = useState("30"); const [scheme, setScheme] = useState("PRACTICE");
  const [rows, setRows] = useState([{ subject: "PHYSICS", count: "3" }, { subject: "CHEMISTRY", count: "3" }]);
  const [mix, setMix] = useState({ easy: "40", medium: "30", hard: "30" }); const [maxUses, setMaxUses] = useState(""); const [seed, setSeed] = useState("1");
  const [prev, setPrev] = useState<any>(null); const [err, setErr] = useState<unknown>(); const [made, setMade] = useState<any>(null);
  const blueprint = () => ({
    schemeSource: scheme, seed: Number(seed) || 1, subjects: rows.map((r) => ({ subject: r.subject, count: Number(r.count) || 0 })),
    difficultyMix: { easy: Number(mix.easy) / 100, medium: Number(mix.medium) / 100, hard: Number(mix.hard) / 100 }, ...(maxUses ? { maxQuestionUses: Number(maxUses) } : {}),
  });
  const preview = async () => { setErr(undefined); setMade(null); try { setPrev(await post("/teacher/tests/assemble", blueprint())); } catch (e) { setPrev(null); setErr(e); } };
  const create = async () => {
    setErr(undefined);
    try { setMade(await post("/teacher/tests", { title, durationSec: Math.round(Number(minutes) * 60), schemeSource: scheme, questionIds: prev.selected.map((s: any) => s.id), blueprint: blueprint() })); onCreated(); }
    catch (e) { setErr(e); }
  };
  return (
    <section aria-labelledby="bt-h"><h2 id="bt-h">Build a test from a blueprint</h2>
      <p className="lede">Say how many questions you want from each subject and how hard. The same blueprint and seed always give the same paper. Questions already used in other tests are chosen last.</p>
      <Text label="Test title" value={title} onChange={setTitle} /><Num label="Duration (minutes)" value={minutes} onChange={setMinutes} />
      <div className="field"><label htmlFor="bt-scheme">Marking scheme</label>
        <select id="bt-scheme" value={scheme} onChange={(e) => { setScheme(e.target.value); setPrev(null); }}>
          <option value="PRACTICE">Practice scheme (+4 / -1, partial credit for multi-select)</option>
          <option value="profile:NEET_UG-2026">NEET (UG) 2026 draft profile (+4 / -1, single-answer only)</option>
          <option value="profile:JEE_MAIN_P1-2026">JEE Main Paper 1 2026 draft profile (+4 / -1)</option>
          <option value="profile:JEE_ADVANCED-2026">JEE Advanced 2026 (no scheme extracted yet)</option></select>
        <p className="hint-text">Tests built from a draft profile are labelled as unverified and are never official simulations.</p></div>
      <fieldset className="options"><legend>Sections</legend>
        {rows.map((r, i) => (
          <div key={i} className="row" style={{ alignItems: "flex-end" }}>
            <div className="field"><label htmlFor={`bs-${i}`}>Subject</label><select id={`bs-${i}`} value={r.subject} onChange={(e) => setRows(rows.map((x, j) => (j === i ? { ...x, subject: e.target.value } : x)))}>{Object.entries(SUBJECT_NAME).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
            <Num label="Questions" value={r.count} onChange={(v) => setRows(rows.map((x, j) => (j === i ? { ...x, count: v } : x)))} width="6rem" />
            {rows.length > 1 ? <button className="btn quiet" onClick={() => setRows(rows.filter((_, j) => j !== i))} aria-label={`Remove section ${i + 1}`}>Remove</button> : null}
          </div>))}
        {rows.length < 4 ? <button className="btn quiet" onClick={() => setRows([...rows, { subject: "MATHEMATICS", count: "3" }])}>Add a section</button> : null}</fieldset>
      <div className="row"><Num label="Easy (%)" value={mix.easy} onChange={(v) => setMix({ ...mix, easy: v })} width="6rem" /><Num label="Medium (%)" value={mix.medium} onChange={(v) => setMix({ ...mix, medium: v })} width="6rem" /><Num label="Hard (%)" value={mix.hard} onChange={(v) => setMix({ ...mix, hard: v })} width="6rem" />
        <Num label="Skip questions used in at least this many tests (optional)" value={maxUses} onChange={setMaxUses} width="8rem" /><Num label="Seed" value={seed} onChange={setSeed} width="6rem" /></div>
      <div className="row"><button className="btn" onClick={preview}>Preview paper</button></div>
      <ErrorNote error={err} />
      {prev ? (
        <section aria-labelledby="pv-h" style={{ marginTop: "1rem" }}><h3 id="pv-h">Preview</h3>
          <p className="small muted">{prev.schemeLabel} Question types in this scheme: {prev.schemeTypes}.</p>
          {prev.warnings.map((w: string, i: number) => <div key={i} className="notice warn"><p>{w}</p></div>)}
          <div className="table-wrap"><table><thead><tr><th scope="col">Section</th><th className="num" scope="col">Asked</th><th className="num" scope="col">Found</th><th className="num" scope="col">Short by</th><th className="num" scope="col">Easy / medium / hard</th><th className="num" scope="col">Concepts covered</th></tr></thead>
            <tbody>{prev.report.map((r: any) => <tr key={r.subject}><th scope="row">{SUBJECT_NAME[r.subject]}</th><td className="num">{r.requested}</td><td className="num">{r.selected}</td><td className="num">{r.shortfall}</td><td className="num">{r.difficulty.easy} / {r.difficulty.medium} / {r.difficulty.hard}</td><td className="num">{r.conceptsCovered}</td></tr>)}</tbody></table></div>
          <div className="table-wrap" style={{ marginTop: ".75rem" }}><table><caption className="visually-hidden">Selected questions</caption><thead><tr><th scope="col">Question</th><th scope="col">Subject</th><th scope="col">Concept</th><th scope="col">Type</th><th className="num" scope="col">Difficulty</th><th className="num" scope="col">Used before</th></tr></thead>
            <tbody>{prev.selected.map((q: any) => <tr key={q.id}><td>{q.id}</td><td>{SUBJECT_NAME[q.subject]}</td><td>{q.conceptCode}</td><td>{q.type}</td><td className="num">{q.difficulty}</td><td className="num">{q.previousUses}</td></tr>)}</tbody></table></div>
          <div className="row" style={{ marginTop: ".75rem" }}><button className="btn" disabled={title.trim().length < 3 || prev.selected.length === 0} onClick={create}>Create test{prev.complete ? "" : " with the questions found"}</button></div>
        </section>) : null}
      {made ? <div className="notice ok" role="status"><p>Created “{made.title}” with {made.questionCount} questions. Students can't see it until you assign it under Assignments.</p></div> : null}
    </section>
  );
}

// ------------------------------------------------------------------ assignments and gradebook
function Assignments() {
  const [tests, e1, reloadTests] = useLoad(() => get<{ tests: any[] }>("/teacher/tests"), []);
  const [list, e2, reloadList] = useLoad(() => get<{ assignments: any[] }>("/teacher/assignments"), []);
  const { has } = useAuth();
  const [classes] = useLoad(() => get<{ classes: any[] }>("/classes"), []); const [classId, setClassId] = useState(""); const [groupId, setGroupId] = useState("");
  const [groups] = useLoad(() => (classId ? get<{ groups: { id: string; name: string; students: unknown[] }[] }>(`/classes/${classId}/groups`) : Promise.resolve({ groups: [] })), [classId]);
  const [remedialFor, setRemedialFor] = useState<any>(null);
  const [testId, setTestId] = useState(""); const [opens, setOpens] = useState(""); const [closes, setCloses] = useState(""); const [release, setRelease] = useState("AFTER_WINDOW");
  const [err, setErr] = useState<unknown>(); const [grade, setGrade] = useState<any>(null);
  const create = async () => {
    setErr(undefined);
    try { await post("/teacher/assignments", { testId, classId: classId || undefined, groupId: groupId || undefined, opensAt: new Date(opens).toISOString(), closesAt: new Date(closes).toISOString(), solutionRelease: release }); reloadList(); reloadTests(); }
    catch (e) { setErr(e); }
  };
  const open = async (id: string) => { setErr(undefined); try { setGrade(await get(`/teacher/assignments/${id}/results`)); } catch (e) { setErr(e); } };
  return (
    <section aria-labelledby="as-h"><h2 id="as-h">Assign a test</h2>
      <ErrorNote error={e1 ?? e2 ?? err} />
      <p className="lede">An assignment opens a window for one class (or one group of it). Each student gets one attempt and the clock stops at the window's close.</p>
      {!tests ? <Loading /> : (
        <>
          <div className="field"><label htmlFor="as-t">Test</label><select id="as-t" value={testId} onChange={(e) => setTestId(e.target.value)}><option value="">Choose…</option>{tests.tests.map((t) => <option key={t.id} value={t.id}>{t.title} ({t.questionCount} questions, {Math.round(t.durationSec / 60)} min)</option>)}</select></div>
          <div className="field"><label htmlFor="as-k">For which class</label><select id="as-k" value={classId} onChange={(e) => { setClassId(e.target.value); setGroupId(""); }}>{has("INSTITUTE_ADMIN") ? <option value="">Whole institute</option> : <option value="">Choose a class…</option>}{classes?.classes.map((k) => <option key={k.id} value={k.id}>{k.name}</option>)}</select></div>
          {classId && groups?.groups.length ? <div className="field"><label htmlFor="as-g">Only for one group (optional)</label><select id="as-g" value={groupId} onChange={(e) => setGroupId(e.target.value)}><option value="">The whole class</option>{groups.groups.map((g) => <option key={g.id} value={g.id}>{g.name} ({g.students.length})</option>)}</select></div> : null}
          <div className="row"><div className="field"><label htmlFor="as-o">Opens (your device's time zone)</label><input id="as-o" type="datetime-local" value={opens} onChange={(e) => setOpens(e.target.value)} /></div>
            <div className="field"><label htmlFor="as-c">Closes</label><input id="as-c" type="datetime-local" value={closes} onChange={(e) => setCloses(e.target.value)} /></div></div>
          <div className="field"><label htmlFor="as-r">Solutions</label><select id="as-r" value={release} onChange={(e) => setRelease(e.target.value)}><option value="AFTER_WINDOW">Released when the window closes (keeps the paper fair)</option><option value="AFTER_SUBMIT">Shown to each student right after they submit</option></select></div>
          <button className="btn" disabled={!testId || !opens || !closes || (!classId && !has("INSTITUTE_ADMIN"))} onClick={create}>Create assignment</button>
        </>)}
      <h2>Your assignments</h2>
      {!list ? <Loading /> : list.assignments.length === 0 ? <p className="empty">No assignments yet.</p> : (
        <div className="table-wrap"><table><thead><tr><th scope="col">Test</th><th scope="col">For</th><th scope="col">Window</th><th scope="col">State</th><th className="num" scope="col">Submitted</th><th className="num" scope="col">In progress</th><th scope="col"><span className="visually-hidden">Actions</span></th></tr></thead>
          <tbody>{list.assignments.map((a) => <tr key={a.id}><th scope="row">{a.title}{a.remedialOf ? <span className="tag neutral">Remedial</span> : null}</th><td>{a.groupName ? `Group: ${a.groupName}` : a.classId ? (classes?.classes.find((k) => k.id === a.classId)?.name ?? "Class") : "Whole institute"}</td><td>{when(a.opensAt)} to {when(a.closesAt)}</td><td>{a.state === "OPEN" ? "Open" : a.state === "UPCOMING" ? "Upcoming" : "Closed"}</td><td className="num">{a.submitted}</td><td className="num">{a.inProgress}</td><td><button className="btn quiet" onClick={() => open(a.id)}>Gradebook</button>{a.classId && a.submitted > 0 ? <button className="btn quiet" onClick={() => setRemedialFor(a)}>Remedial work</button> : null}</td></tr>)}</tbody></table></div>)}
      {remedialFor ? <Remedial a={remedialFor} onDone={() => { setRemedialFor(null); reloadList(); }} /> : null}
      {grade ? (
        <section aria-labelledby="gb-h" style={{ marginTop: "1rem" }}><h3 id="gb-h">Gradebook: {grade.title}</h3>
          <p>{grade.submittedCount} of {grade.studentCount} students submitted{grade.meanScore ? `. Mean raw marks: ${grade.meanScore}` : ""}.</p>
          <div className="table-wrap"><table><thead><tr><th scope="col">Student</th><th scope="col">Status</th><th className="num" scope="col">Marks</th><th scope="col">Submitted</th></tr></thead>
            <tbody>{grade.rows.map((r: any, i: number) => <tr key={i}><th scope="row">{r.student}</th><td>{r.status === "NOT_STARTED" ? "Not started" : r.status === "IN_PROGRESS" ? "In progress" : r.status === "AUTO_SUBMITTED" ? "Auto-submitted at time limit" : "Submitted"}</td><td className="num">{r.score ? `${r.score} / ${r.maxScore}` : "—"}</td><td>{r.submittedAt ? when(r.submittedAt) : "—"}</td></tr>)}</tbody></table></div>
          <p className="small muted">{grade.note}</p></section>) : null}
    </section>
  );
}

/** TCH-01: follow-up work for students below a threshold, on the concepts where they lost most marks. Preview first. */
function Remedial({ a, onDone }: { a: any; onDone(): void }) {
  const [threshold, setThreshold] = useState("40"); const [count, setCount] = useState("10");
  const [opens, setOpens] = useState(localInput(60)); const [closes, setCloses] = useState(localInput(60 * 24 * 3));
  const [res, setRes] = useState<any>(null); const [act, err, busy] = useAct();
  const body = (dryRun: boolean) => ({ thresholdPercent: Number(threshold), questionCount: Number(count), dryRun, opensAt: fromLocal(opens), closesAt: fromLocal(closes) });
  return (
    <section className="card" aria-labelledby="rem-h" style={{ marginTop: "1rem" }}><h3 id="rem-h">Remedial work after {a.title}</h3>
      <p className="small muted">Students who submitted and scored below the threshold get fresh questions (never from this test) on the concepts where they lost the most marks, as a new group of the class. Only they see it.</p>
      <div className="row"><Num label="Below this % of marks" value={threshold} onChange={setThreshold} width="6rem" /><Num label="Questions" value={count} onChange={setCount} width="6rem" /></div>
      <div className="row"><div className="field"><label htmlFor="rm-o">Opens</label><input id="rm-o" type="datetime-local" value={opens} onChange={(e) => setOpens(e.target.value)} /></div>
        <div className="field"><label htmlFor="rm-c">Closes</label><input id="rm-c" type="datetime-local" value={closes} onChange={(e) => setCloses(e.target.value)} /></div></div>
      <div className="row"><button className="btn quiet" disabled={busy} onClick={() => act(async () => setRes(await post(`/teacher/assignments/${a.id}/remedial`, body(true))))}>Preview</button>
        <button className="btn" disabled={busy || !res || !res.dryRun || !res.questionIds?.length || res.studentCount === 0} onClick={() => act(async () => { setRes(await post(`/teacher/assignments/${a.id}/remedial`, body(false))); })}>Create and assign</button>
        <button className="btn quiet" onClick={onDone}>Close</button></div>
      <ErrorNote error={err} />
      {res ? <div className="notice" role="status"><p>{res.note}</p>
        {res.concepts?.length ? <p className="small">Concepts: {res.concepts.map((c: any) => `${c.conceptCode} (${c.questionsLost} lost, ${c.questionsChosen} chosen)`).join("; ")}</p> : null}
        {res.shortfall ? <p className="small">Only {res.questionIds.length} suitable questions were found ({res.shortfall} short).</p> : null}</div> : null}
    </section>
  );
}

/** ASM-07: JEE Advanced paired papers. Paper 2 opens for a student after they submit Paper 1; results are added up. */
function Pairs() {
  const [tests] = useLoad(() => get<{ tests: any[] }>("/teacher/tests"), []);
  const [d, err, reload] = useLoad(() => get<{ pairs: any[] }>("/teacher/test-pairs"), []);
  const [classes] = useLoad(() => get<{ classes: any[] }>("/classes"), []);
  const [f, setF] = useState({ title: "", p1: "", p2: "" }); const [view, setView] = useState<any>(null); const [cls, setCls] = useState("");
  const [act, aerr, busy] = useAct(reload);
  return (
    <section aria-labelledby="pr-h"><h2 id="pr-h">Paired papers (JEE Advanced)</h2>
      <p className="lede">Two tests that make up one exam. Assign both to the same students. A student can start Paper 2 only after submitting Paper 1, and sees the combined raw marks when both are done.</p>
      <ErrorNote error={err ?? aerr} />
      <Text label="Title" value={f.title} onChange={(v) => setF({ ...f, title: v })} />
      <div className="row">
        {(["p1", "p2"] as const).map((k, i) => <div key={k} className="field"><label htmlFor={`pr-${k}`}>Paper {i + 1}</label><select id={`pr-${k}`} value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })}><option value="">Choose…</option>{tests?.tests.map((t) => <option key={t.id} value={t.id}>{t.title}</option>)}</select></div>)}
      </div>
      <button className="btn" disabled={busy || f.title.trim().length < 3 || !f.p1 || !f.p2 || f.p1 === f.p2} onClick={() => act(async () => { await post("/teacher/test-pairs", { title: f.title, paper1TestId: f.p1, paper2TestId: f.p2 }); setF({ title: "", p1: "", p2: "" }); })}>Create pair</button>
      {!d ? <Loading /> : d.pairs.length === 0 ? <p className="empty">No paired papers yet.</p> : <ul className="list">{d.pairs.map((p) => <li key={p.id}>
        <div><div className="title">{p.title}</div><div className="small muted">Paper 1: {p.paper1Title} · Paper 2: {p.paper2Title}</div></div>
        <div className="row"><select aria-label={`Class for ${p.title}`} value={cls} onChange={(e) => setCls(e.target.value)}><option value="">Class…</option>{classes?.classes.map((k) => <option key={k.id} value={k.id}>{k.name}</option>)}</select>
          <button className="btn quiet" disabled={!cls} onClick={() => act(async () => setView(await get(`/teacher/test-pairs/${p.id}/results?classId=${cls}`)))}>Combined results</button>
          <button className="btn quiet" onClick={() => act(() => del(`/teacher/test-pairs/${p.id}`))}>Remove pair</button></div></li>)}</ul>}
      {view ? <div className="table-wrap"><table><caption>{view.title}</caption><thead><tr><th scope="col">Student</th><th scope="col">Paper 1</th><th scope="col">Paper 2</th><th scope="col">Combined</th></tr></thead>
        <tbody>{view.rows.map((r: any) => <tr key={r.studentId}><th scope="row">{r.student}</th>{r.result.papers.map((x: any) => <td key={x.paper}>{x.score != null ? `${x.score} / ${x.maxScore}` : "Not submitted"}</td>)}<td>{r.result.complete ? `${r.result.total} / ${r.result.maxTotal}` : "—"}</td></tr>)}</tbody></table>
        <p className="small muted">{view.note}</p></div> : null}
    </section>
  );
}

// ------------------------------------------------------------------ regrade
function Regrade() {
  const [tests, e1] = useLoad(() => get<{ tests: any[] }>("/teacher/tests"), []);
  const [f, setF] = useState({ testId: "", questionId: "", toVersion: "2", reason: "" });
  const [res, setRes] = useState<any>(null); const [err, setErr] = useState<unknown>();
  const run = async (dryRun: boolean) => { setErr(undefined); try { setRes(await post(`/teacher/tests/${f.testId}/regrade`, { questionId: f.questionId, toVersion: Number(f.toVersion), reason: f.reason, dryRun })); } catch (e) { setRes(null); setErr(e); } };
  return (
    <section aria-labelledby="rg-h"><h2 id="rg-h">Correct a question and regrade</h2>
      <p className="lede">If an answer key was wrong, publish a corrected version of the question, then regrade here. Students who already submitted are rescored, and each of them sees the old and new marks and your reason. Always preview first.</p>
      <ErrorNote error={e1 ?? err} />
      <div className="field"><label htmlFor="rg-t">Test</label><select id="rg-t" value={f.testId} onChange={(e) => setF({ ...f, testId: e.target.value })}><option value="">Choose…</option>{tests?.tests.map((t) => <option key={t.id} value={t.id}>{t.title}</option>)}</select></div>
      <Text label="Question ID" value={f.questionId} onChange={(v) => setF({ ...f, questionId: v })} width="16rem" /><Num label="Corrected version number" value={f.toVersion} onChange={(v) => setF({ ...f, toVersion: v })} width="6rem" />
      <Text area label="Reason students will see (at least 10 characters)" value={f.reason} onChange={(v) => setF({ ...f, reason: v })} />
      <div className="row"><button className="btn quiet" disabled={!f.testId || !f.questionId || f.reason.trim().length < 10} onClick={() => run(true)}>Preview changes</button>
        <button className="btn danger" disabled={!f.testId || !f.questionId || f.reason.trim().length < 10 || !res || !res.dryRun} onClick={() => run(false)}>Apply regrade</button></div>
      {res ? (
        <div className="notice" role="status" style={{ marginTop: "1rem" }}><p><strong>{res.dryRun ? "Preview" : "Done"}:</strong> {res.attemptsAffected} attempt(s) affected: {res.scoresUp} go up, {res.scoresDown} go down, {res.scoresUnchanged} stay the same. {res.note}</p></div>) : null}
    </section>
  );
}

export function TeacherPage() {
  const [tab, setTab] = useState("build"); const [n, setN] = useState(0);
  return (
    <div className="page">
      <h1>Teaching</h1>
      <p className="lede">Build tests from the approved question bank, schedule them for your students and review raw marks. Marks are never turned into ranks or percentiles.</p>
      <div className="modes" role="group" aria-label="Teaching sections">
        {[["build", "Build a test"], ["assign", "Assignments"], ["pairs", "Paired papers"], ["exam", "Exam room"], ["class", "Class tools"], ["regrade", "Regrade"]].map(([id, label]) => <button key={id} type="button" aria-pressed={tab === id} onClick={() => setTab(id)}>{label}</button>)}
      </div>
      {tab === "build" ? <BuildTest onCreated={() => setN(n + 1)} /> : null}
      {tab === "assign" ? <Assignments key={n} /> : null}
      {tab === "pairs" ? <Pairs key={n} /> : null}
      {tab === "exam" ? <ExamRoom key={n} /> : null}
      {tab === "class" ? <ClassTools /> : null}
      {tab === "regrade" ? <Regrade key={n} /> : null}
    </div>
  );
}
