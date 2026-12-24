import { useId, useState } from "react";
import { del, get, post, SUBJECT_NAME } from "../api";
import { fromLocal, localInput, useAct } from "../components/kit";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { ClassTools, ExamRoom } from "./TeachingExtras";
import { tx } from "../i18n";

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
    <section aria-labelledby="bt-h"><h2 id="bt-h">{tx("teach.buildATestFromA")}</h2>
      <p className="lede">{tx("teach.sayHowManyQuestionsYou")}</p>
      <Text label={tx("teach.testTitle")} value={title} onChange={setTitle} /><Num label={tx("teach.durationMinutes")} value={minutes} onChange={setMinutes} />
      <div className="field"><label htmlFor="bt-scheme">{tx("teach.markingScheme")}</label>
        <select id="bt-scheme" value={scheme} onChange={(e) => { setScheme(e.target.value); setPrev(null); }}>
          <option value="PRACTICE">{tx("teach.practiceSchemePartialCreditFor")}</option>
          <option value="profile:NEET_UG-2026">{tx("teach.neetUgDraftProfileSingle")}</option>
          <option value="profile:JEE_MAIN_P1-2026">{tx("teach.jeeMainPaperDraftProfile")}</option>
          <option value="profile:JEE_ADVANCED-2026">{tx("teach.jeeAdvancedNoSchemeExtracted")}</option></select>
        <p className="hint-text">{tx("teach.testsBuiltFromADraft")}</p></div>
      <fieldset className="options"><legend>{tx("teach.sections")}</legend>
        {rows.map((r, i) => (
          <div key={i} className="row" style={{ alignItems: "flex-end" }}>
            <div className="field"><label htmlFor={`bs-${i}`}>{tx("teach.subject")}</label><select id={`bs-${i}`} value={r.subject} onChange={(e) => setRows(rows.map((x, j) => (j === i ? { ...x, subject: e.target.value } : x)))}>{Object.entries(SUBJECT_NAME).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
            <Num label={tx("teach.questions")} value={r.count} onChange={(v) => setRows(rows.map((x, j) => (j === i ? { ...x, count: v } : x)))} width="6rem" />
            {rows.length > 1 ? <button className="btn quiet" onClick={() => setRows(rows.filter((_, j) => j !== i))} aria-label={`Remove section ${i + 1}`}>{tx("teach.remove")}</button> : null}
          </div>))}
        {rows.length < 4 ? <button className="btn quiet" onClick={() => setRows([...rows, { subject: "MATHEMATICS", count: "3" }])}>{tx("teach.addASection")}</button> : null}</fieldset>
      <div className="row"><Num label={tx("teach.easy")} value={mix.easy} onChange={(v) => setMix({ ...mix, easy: v })} width="6rem" /><Num label={tx("teach.medium")} value={mix.medium} onChange={(v) => setMix({ ...mix, medium: v })} width="6rem" /><Num label={tx("teach.hard")} value={mix.hard} onChange={(v) => setMix({ ...mix, hard: v })} width="6rem" />
        <Num label={tx("teach.skipQuestionsUsedInAt")} value={maxUses} onChange={setMaxUses} width="8rem" /><Num label={tx("teach.seed")} value={seed} onChange={setSeed} width="6rem" /></div>
      <div className="row"><button className="btn" onClick={preview}>{tx("teach.previewPaper")}</button></div>
      <ErrorNote error={err} />
      {prev ? (
        <section aria-labelledby="pv-h" style={{ marginTop: "1rem" }}><h3 id="pv-h">{tx("teach.preview")}</h3>
          <p className="small muted">{prev.schemeLabel} {tx("teach.questionTypesInThisScheme")}{" "}{prev.schemeTypes}.</p>
          {prev.warnings.map((w: string, i: number) => <div key={i} className="notice warn"><p>{w}</p></div>)}
          <div className="table-wrap"><table><thead><tr><th scope="col">{tx("teach.section")}</th><th className="num" scope="col">{tx("teach.asked")}</th><th className="num" scope="col">{tx("teach.found")}</th><th className="num" scope="col">{tx("teach.shortBy")}</th><th className="num" scope="col">{tx("teach.easyMediumHard")}</th><th className="num" scope="col">{tx("teach.conceptsCovered")}</th></tr></thead>
            <tbody>{prev.report.map((r: any) => <tr key={r.subject}><th scope="row">{SUBJECT_NAME[r.subject]}</th><td className="num">{r.requested}</td><td className="num">{r.selected}</td><td className="num">{r.shortfall}</td><td className="num">{r.difficulty.easy} / {r.difficulty.medium} / {r.difficulty.hard}</td><td className="num">{r.conceptsCovered}</td></tr>)}</tbody></table></div>
          <div className="table-wrap" style={{ marginTop: ".75rem" }}><table><caption className="visually-hidden">{tx("teach.selectedQuestions")}</caption><thead><tr><th scope="col">{tx("teach.question")}</th><th scope="col">{tx("teach.subject")}</th><th scope="col">{tx("teach.concept")}</th><th scope="col">{tx("teach.type")}</th><th className="num" scope="col">{tx("teach.difficulty")}</th><th className="num" scope="col">{tx("teach.usedBefore")}</th></tr></thead>
            <tbody>{prev.selected.map((q: any) => <tr key={q.id}><td>{q.id}</td><td>{SUBJECT_NAME[q.subject]}</td><td>{q.conceptCode}</td><td>{q.type}</td><td className="num">{q.difficulty}</td><td className="num">{q.previousUses}</td></tr>)}</tbody></table></div>
          <div className="row" style={{ marginTop: ".75rem" }}><button className="btn" disabled={title.trim().length < 3 || prev.selected.length === 0} onClick={create}>{tx("teach.createTest")}{prev.complete ? "" : (" " + tx("teach.withTheQuestionsFound"))}</button></div>
        </section>) : null}
      {made ? <div className="notice ok" role="status"><p>{tx("teach.created")}{made.title}{tx("teach.with")}{" "}{made.questionCount} {tx("teach.questionsStudentsCanTSee")}</p></div> : null}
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
    <section aria-labelledby="as-h"><h2 id="as-h">{tx("teach.assignATest")}</h2>
      <ErrorNote error={e1 ?? e2 ?? err} />
      <p className="lede">{tx("teach.anAssignmentOpensAWindow")}</p>
      {!tests ? <Loading /> : (
        <>
          <div className="field"><label htmlFor="as-t">{tx("teach.test")}</label><select id="as-t" value={testId} onChange={(e) => setTestId(e.target.value)}><option value="">{tx("teach.choose")}</option>{tests.tests.map((t) => <option key={t.id} value={t.id}>{t.title} ({t.questionCount} {tx("teach.questionsB")}{" "}{Math.round(t.durationSec / 60)} {tx("teach.min")}</option>)}</select></div>
          <div className="field"><label htmlFor="as-k">{tx("teach.forWhichClass")}</label><select id="as-k" value={classId} onChange={(e) => { setClassId(e.target.value); setGroupId(""); }}>{has("INSTITUTE_ADMIN") ? <option value="">{tx("teach.wholeInstitute")}</option> : <option value="">{tx("teach.chooseAClass")}</option>}{classes?.classes.map((k) => <option key={k.id} value={k.id}>{k.name}</option>)}</select></div>
          {classId && groups?.groups.length ? <div className="field"><label htmlFor="as-g">{tx("teach.onlyForOneGroupOptional")}</label><select id="as-g" value={groupId} onChange={(e) => setGroupId(e.target.value)}><option value="">{tx("teach.theWholeClass")}</option>{groups.groups.map((g) => <option key={g.id} value={g.id}>{g.name} ({g.students.length})</option>)}</select></div> : null}
          <div className="row"><div className="field"><label htmlFor="as-o">{tx("teach.opensYourDeviceSTime")}</label><input id="as-o" type="datetime-local" value={opens} onChange={(e) => setOpens(e.target.value)} /></div>
            <div className="field"><label htmlFor="as-c">{tx("teach.closes")}</label><input id="as-c" type="datetime-local" value={closes} onChange={(e) => setCloses(e.target.value)} /></div></div>
          <div className="field"><label htmlFor="as-r">{tx("teach.solutions")}</label><select id="as-r" value={release} onChange={(e) => setRelease(e.target.value)}><option value="AFTER_WINDOW">{tx("teach.releasedWhenTheWindowCloses")}</option><option value="AFTER_SUBMIT">{tx("teach.shownToEachStudentRight")}</option></select></div>
          <button className="btn" disabled={!testId || !opens || !closes || (!classId && !has("INSTITUTE_ADMIN"))} onClick={create}>{tx("teach.createAssignment")}</button>
        </>)}
      <h2>{tx("teach.yourAssignments")}</h2>
      {!list ? <Loading /> : list.assignments.length === 0 ? <p className="empty">{tx("teach.noAssignmentsYet")}</p> : (
        <div className="table-wrap"><table><thead><tr><th scope="col">{tx("teach.test")}</th><th scope="col">{tx("teach.for")}</th><th scope="col">{tx("teach.window")}</th><th scope="col">{tx("teach.state")}</th><th className="num" scope="col">{tx("teach.submitted")}</th><th className="num" scope="col">{tx("teach.inProgress")}</th><th scope="col"><span className="visually-hidden">{tx("teach.actions")}</span></th></tr></thead>
          <tbody>{list.assignments.map((a) => <tr key={a.id}><th scope="row">{a.title}{a.remedialOf ? <span className="tag neutral">{tx("teach.remedial")}</span> : null}</th><td>{a.groupName ? `Group: ${a.groupName}` : a.classId ? (classes?.classes.find((k) => k.id === a.classId)?.name ?? tx("teach.class")) : tx("teach.wholeInstitute")}</td><td>{when(a.opensAt)} {tx("teach.to")}{" "}{when(a.closesAt)}</td><td>{a.state === "OPEN" ? tx("teach.open") : a.state === "UPCOMING" ? tx("teach.upcoming") : tx("teach.closed")}</td><td className="num">{a.submitted}</td><td className="num">{a.inProgress}</td><td><button className="btn quiet" onClick={() => open(a.id)}>{tx("teach.gradebook")}</button>{a.classId && a.submitted > 0 ? <button className="btn quiet" onClick={() => setRemedialFor(a)}>{tx("teach.remedialWork")}</button> : null}</td></tr>)}</tbody></table></div>)}
      {remedialFor ? <Remedial a={remedialFor} onDone={() => { setRemedialFor(null); reloadList(); }} /> : null}
      {grade ? (
        <section aria-labelledby="gb-h" style={{ marginTop: "1rem" }}><h3 id="gb-h">{tx("teach.gradebookB")}{" "}{grade.title}</h3>
          <p>{grade.submittedCount} {tx("teach.of")}{" "}{grade.studentCount} {tx("teach.studentsSubmitted")}{grade.meanScore ? `. Mean raw marks: ${grade.meanScore}` : ""}.</p>
          <div className="table-wrap"><table><thead><tr><th scope="col">{tx("teach.student")}</th><th scope="col">{tx("teach.status")}</th><th className="num" scope="col">{tx("teach.marks")}</th><th scope="col">{tx("teach.submitted")}</th></tr></thead>
            <tbody>{grade.rows.map((r: any, i: number) => <tr key={i}><th scope="row">{r.student}</th><td>{r.status === "NOT_STARTED" ? tx("teach.notStarted") : r.status === "IN_PROGRESS" ? tx("teach.inProgress") : r.status === "AUTO_SUBMITTED" ? tx("teach.autoSubmittedAtTimeLimit") : tx("teach.submitted")}</td><td className="num">{r.score ? `${r.score} / ${r.maxScore}` : "—"}</td><td>{r.submittedAt ? when(r.submittedAt) : "—"}</td></tr>)}</tbody></table></div>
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
    <section className="card" aria-labelledby="rem-h" style={{ marginTop: "1rem" }}><h3 id="rem-h">{tx("teach.remedialWorkAfter")}{" "}{a.title}</h3>
      <p className="small muted">{tx("teach.studentsWhoSubmittedAndScored")}</p>
      <div className="row"><Num label={tx("teach.belowThisOfMarks")} value={threshold} onChange={setThreshold} width="6rem" /><Num label={tx("teach.questions")} value={count} onChange={setCount} width="6rem" /></div>
      <div className="row"><div className="field"><label htmlFor="rm-o">{tx("teach.opens")}</label><input id="rm-o" type="datetime-local" value={opens} onChange={(e) => setOpens(e.target.value)} /></div>
        <div className="field"><label htmlFor="rm-c">{tx("teach.closes")}</label><input id="rm-c" type="datetime-local" value={closes} onChange={(e) => setCloses(e.target.value)} /></div></div>
      <div className="row"><button className="btn quiet" disabled={busy} onClick={() => act(async () => setRes(await post(`/teacher/assignments/${a.id}/remedial`, body(true))))}>{tx("teach.preview")}</button>
        <button className="btn" disabled={busy || !res || !res.dryRun || !res.questionIds?.length || res.studentCount === 0} onClick={() => act(async () => { setRes(await post(`/teacher/assignments/${a.id}/remedial`, body(false))); })}>{tx("teach.createAndAssign")}</button>
        <button className="btn quiet" onClick={onDone}>{tx("teach.close")}</button></div>
      <ErrorNote error={err} />
      {res ? <div className="notice" role="status"><p>{res.note}</p>
        {res.concepts?.length ? <p className="small">{tx("teach.concepts")}{" "}{res.concepts.map((c: any) => `${c.conceptCode} (${c.questionsLost} lost, ${c.questionsChosen} chosen)`).join("; ")}</p> : null}
        {res.shortfall ? <p className="small">{tx("teach.only")}{" "}{res.questionIds.length} {tx("teach.suitableQuestionsWereFound")}{res.shortfall} {tx("teach.short")}</p> : null}</div> : null}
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
    <section aria-labelledby="pr-h"><h2 id="pr-h">{tx("teach.pairedPapersJeeAdvanced")}</h2>
      <p className="lede">{tx("teach.twoTestsThatMakeUp")}</p>
      <ErrorNote error={err ?? aerr} />
      <Text label={tx("teach.title")} value={f.title} onChange={(v) => setF({ ...f, title: v })} />
      <div className="row">
        {(["p1", "p2"] as const).map((k, i) => <div key={k} className="field"><label htmlFor={`pr-${k}`}>{tx("teach.paper")}{" "}{i + 1}</label><select id={`pr-${k}`} value={f[k]} onChange={(e) => setF({ ...f, [k]: e.target.value })}><option value="">{tx("teach.choose")}</option>{tests?.tests.map((t) => <option key={t.id} value={t.id}>{t.title}</option>)}</select></div>)}
      </div>
      <button className="btn" disabled={busy || f.title.trim().length < 3 || !f.p1 || !f.p2 || f.p1 === f.p2} onClick={() => act(async () => { await post("/teacher/test-pairs", { title: f.title, paper1TestId: f.p1, paper2TestId: f.p2 }); setF({ title: "", p1: "", p2: "" }); })}>{tx("teach.createPair")}</button>
      {!d ? <Loading /> : d.pairs.length === 0 ? <p className="empty">{tx("teach.noPairedPapersYet")}</p> : <ul className="list">{d.pairs.map((p) => <li key={p.id}>
        <div><div className="title">{p.title}</div><div className="small muted">{tx("teach.paperB")}{" "}{p.paper1Title} {tx("teach.paperC")}{" "}{p.paper2Title}</div></div>
        <div className="row"><select aria-label={`Class for ${p.title}`} value={cls} onChange={(e) => setCls(e.target.value)}><option value="">{tx("teach.classB")}</option>{classes?.classes.map((k) => <option key={k.id} value={k.id}>{k.name}</option>)}</select>
          <button className="btn quiet" disabled={!cls} onClick={() => act(async () => setView(await get(`/teacher/test-pairs/${p.id}/results?classId=${cls}`)))}>{tx("teach.combinedResults")}</button>
          <button className="btn quiet" onClick={() => act(() => del(`/teacher/test-pairs/${p.id}`))}>{tx("teach.removePair")}</button></div></li>)}</ul>}
      {view ? <div className="table-wrap"><table><caption>{view.title}</caption><thead><tr><th scope="col">{tx("teach.student")}</th><th scope="col">{tx("teach.paperD")}</th><th scope="col">{tx("teach.paperE")}</th><th scope="col">{tx("teach.combined")}</th></tr></thead>
        <tbody>{view.rows.map((r: any) => <tr key={r.studentId}><th scope="row">{r.student}</th>{r.result.papers.map((x: any) => <td key={x.paper}>{x.score != null ? `${x.score} / ${x.maxScore}` : tx("teach.notSubmitted")}</td>)}<td>{r.result.complete ? `${r.result.total} / ${r.result.maxTotal}` : "—"}</td></tr>)}</tbody></table>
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
    <section aria-labelledby="rg-h"><h2 id="rg-h">{tx("teach.correctAQuestionAndRegrade")}</h2>
      <p className="lede">{tx("teach.ifAnAnswerKeyWas")}</p>
      <ErrorNote error={e1 ?? err} />
      <div className="field"><label htmlFor="rg-t">{tx("teach.test")}</label><select id="rg-t" value={f.testId} onChange={(e) => setF({ ...f, testId: e.target.value })}><option value="">{tx("teach.choose")}</option>{tests?.tests.map((t) => <option key={t.id} value={t.id}>{t.title}</option>)}</select></div>
      <Text label={tx("teach.questionId")} value={f.questionId} onChange={(v) => setF({ ...f, questionId: v })} width="16rem" /><Num label={tx("teach.correctedVersionNumber")} value={f.toVersion} onChange={(v) => setF({ ...f, toVersion: v })} width="6rem" />
      <Text area label={tx("teach.reasonStudentsWillSeeAt")} value={f.reason} onChange={(v) => setF({ ...f, reason: v })} />
      <div className="row"><button className="btn quiet" disabled={!f.testId || !f.questionId || f.reason.trim().length < 10} onClick={() => run(true)}>{tx("teach.previewChanges")}</button>
        <button className="btn danger" disabled={!f.testId || !f.questionId || f.reason.trim().length < 10 || !res || !res.dryRun} onClick={() => run(false)}>{tx("teach.applyRegrade")}</button></div>
      {res ? (
        <div className="notice" role="status" style={{ marginTop: "1rem" }}><p><strong>{res.dryRun ? tx("teach.preview") : tx("teach.done")}:</strong> {res.attemptsAffected} {tx("teach.attemptSAffected")}{" "}{res.scoresUp} {tx("teach.goUp")}{" "}{res.scoresDown} {tx("teach.goDown")}{" "}{res.scoresUnchanged} {tx("teach.stayTheSame")}{" "}{res.note}</p></div>) : null}
    </section>
  );
}

export function TeacherPage() {
  const [tab, setTab] = useState("build"); const [n, setN] = useState(0);
  return (
    <div className="page">
      <h1>{tx("teach.teaching")}</h1>
      <p className="lede">{tx("teach.buildTestsFromTheApproved")}</p>
      <div className="modes" role="group" aria-label={tx("teach.teachingSections")}>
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
