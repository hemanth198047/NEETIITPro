import { useState } from "react";
import { del, get, post, put, SUBJECT_NAME } from "../api";
import { useAuth } from "../auth";
import { Answer, ErrorNote, Loading, QuestionInputs, useLoad } from "../components/ui";
import { Check, SelectField, Tabs, TextField, day, fromLocal, localInput, useAct, when } from "../components/kit";
import { Scorecard } from "../components/Scorecard";
import { tx } from "../i18n";

// ================================================================== class tools [TCH-01]
type CT = "groups" | "rubrics" | "heatmap" | "office" | "plan";
export function ClassTools() {
  const [classes, err] = useLoad(() => get<{ classes: { id: string; name: string }[] }>("/classes"), []);
  const [cid, setCid] = useState(""); const [tab, setTab] = useState<CT>("heatmap");
  if (err) return <ErrorNote error={err} />; if (!classes) return <Loading what={tx("teachx.loadingClasses")} />;
  if (classes.classes.length === 0) return <p className="empty">{tx("teachx.createAClassUnderClasses")}</p>;
  const id = cid || classes.classes[0].id;
  return (
    <section aria-labelledby="ct-h"><h2 id="ct-h">{tx("teachx.classTools")}</h2>
      <SelectField label={tx("teachx.class")} value={id} onChange={setCid} options={classes.classes.map((k) => [k.id, k.name] as [string, string])} />
      <Tabs<CT> label={tx("teachx.classTools")} tabs={[["heatmap", "Topic heatmap"], ["groups", "Groups"], ["rubrics", "Rubrics"], ["office", "Office hours"], ["plan", "Topic plan"]]} value={tab} onChange={setTab} />
      {tab === "groups" ? <Groups cid={id} key={id} /> : tab === "rubrics" ? <Rubrics cid={id} key={id} /> : tab === "heatmap" ? <Heatmap cid={id} key={id} /> : tab === "office" ? <OfficeHours cid={id} key={id} /> : <TopicPlan cid={id} key={id} />}
    </section>
  );
}
const useRoster = (cid: string) => useLoad(() => get<{ students?: { id: string; name: string }[] }>(`/classes/${cid}`), [cid]);

function Groups({ cid }: { cid: string }) {
  const [d, err, reload] = useLoad(() => get<any>(`/classes/${cid}/groups`), [cid]); const [roster] = useRoster(cid);
  const [name, setName] = useState(""); const [pick, setPick] = useState<string[]>([]); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d || !roster) return <Loading what={tx("teachx.loading")} />;
  return (
    <>
      <p className="small muted">{tx("teachx.groupsHelpYouSetDifferent")}</p>
      <ul className="list">{d.groups.map((g: any) => <li key={g.id}><span><span className="title">{g.name}</span><br /><span className="small muted">{g.students.map((s: any) => s.name).join(", ") || tx("teachx.noStudents")}</span></span>
        <button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/classes/${cid}/groups/${g.id}`))}>{tx("teachx.delete")}</button></li>)}</ul>
      <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { await post(`/classes/${cid}/groups`, { name, studentIds: pick }); setName(""); setPick([]); }); }}>
        <TextField label={tx("teachx.newGroupName")} value={name} onChange={setName} maxLength={60} />
        <fieldset><legend>{tx("teachx.students")}</legend>{(roster.students ?? []).map((s) => <Check key={s.id} label={s.name} checked={pick.includes(s.id)} onChange={(on) => setPick(on ? [...pick, s.id] : pick.filter((x) => x !== s.id))} />)}</fieldset>
        <button className="btn" disabled={busy || !name.trim()}>{tx("teachx.createGroup")}</button></form>
      <ErrorNote error={aerr} />
    </>
  );
}

function Rubrics({ cid }: { cid: string }) {
  const [d, err, reload] = useLoad(() => Promise.all([get<any>("/teacher/rubrics"), get<any>(`/classes/${cid}/rubric-scores`)]), [cid]); const [roster] = useRoster(cid);
  const [title, setTitle] = useState(""); const [crit, setCrit] = useState([{ name: "Method", levels: "Missing:0, Partly:2, Clear:4" }]);
  const [sc, setSc] = useState<{ rubricId: string; studentId: string; workTitle: string; feedback: string; scores: Record<string, string> }>({ rubricId: "", studentId: "", workTitle: "", feedback: "", scores: {} });
  const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d || !roster) return <Loading what={tx("teachx.loading")} />;
  const [rubrics, scores] = d; const rubric = rubrics.rubrics.find((r: any) => r.id === sc.rubricId);
  const criteria = () => crit.map((c) => ({ name: c.name.trim(), levels: c.levels.split(",").map((x) => x.trim()).filter(Boolean).map((x) => { const i = x.lastIndexOf(":"); return { label: x.slice(0, i).trim(), points: x.slice(i + 1).trim() }; }) }));
  return (
    <>
      <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/teacher/rubrics", { title, criteria: criteria() }); setTitle(""); }); }}>
        <h3>{tx("teachx.newRubric")}</h3>
        <TextField label={tx("teachx.title")} value={title} onChange={setTitle} maxLength={120} />
        {crit.map((c, i) => <div key={i} className="row" style={{ alignItems: "flex-end" }}>
          <TextField label={`Criterion ${i + 1}`} value={c.name} onChange={(v) => setCrit(crit.map((x, j) => (j === i ? { ...x, name: v } : x)))} width="12rem" />
          <TextField label={tx("teachx.levelsAsLabelPointsSeparated")} value={c.levels} onChange={(v) => setCrit(crit.map((x, j) => (j === i ? { ...x, levels: v } : x)))} width="22rem" />
          {crit.length > 1 ? <button type="button" className="btn quiet" onClick={() => setCrit(crit.filter((_, j) => j !== i))}>{tx("teachx.remove")}</button> : null}</div>)}
        {crit.length < 12 ? <button type="button" className="btn quiet" onClick={() => setCrit([...crit, { name: "", levels: "Not yet:0, Good:2" }])}>{tx("teachx.addACriterion")}</button> : null}
        <button className="btn" disabled={busy || title.trim().length < 3}>{tx("teachx.saveRubric")}</button></form>
      {rubrics.rubrics.length ? <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { await post(`/classes/${cid}/rubric-scores`, { ...sc, feedback: sc.feedback || null }); setSc({ ...sc, studentId: "", feedback: "", scores: {} }); }); }}>
        <h3>{tx("teachx.scoreAPieceOfWork")}</h3>
        <SelectField label={tx("teachx.rubric")} value={sc.rubricId} onChange={(v) => setSc({ ...sc, rubricId: v, scores: {} })} options={[["", "Choose…"], ...rubrics.rubrics.map((r: any) => [r.id, `${r.title} (out of ${r.maxPoints})`] as [string, string])]} />
        <SelectField label={tx("teachx.student")} value={sc.studentId} onChange={(v) => setSc({ ...sc, studentId: v })} options={[["", "Choose…"], ...(roster.students ?? []).map((s) => [s.id, s.name] as [string, string])]} />
        <TextField label={tx("teachx.work")} value={sc.workTitle} onChange={(v) => setSc({ ...sc, workTitle: v })} maxLength={120} />
        {rubric ? rubric.criteria.map((c: any) => <SelectField key={c.name} label={c.name} value={sc.scores[c.name] ?? ""} onChange={(v) => setSc({ ...sc, scores: { ...sc.scores, [c.name]: v } })}
          options={[["", "Choose…"], ...c.levels.map((l: any) => [l.label, `${l.label} (${l.points})`] as [string, string])]} />) : null}
        <TextField label={tx("teachx.feedbackForTheStudentOptional")} value={sc.feedback} onChange={(v) => setSc({ ...sc, feedback: v })} multiline maxLength={4000} />
        <button className="btn" disabled={busy || !rubric || !sc.studentId || sc.workTitle.trim().length < 3 || rubric.criteria.some((c: any) => !sc.scores[c.name])}>{tx("teachx.saveScore")}</button></form> : null}
      <ErrorNote error={aerr} />
      <h3>{tx("teachx.scoresInThisClass")}</h3>
      {scores.scores.length === 0 ? <p className="muted">{tx("teachx.noneYet")}</p> : <ul className="list">{scores.scores.map((s: any) => <li key={s.id}><span><span className="title">{s.student}: {s.workTitle}</span><br /><span className="small muted">{s.rubric} · {Object.entries(s.scores).map(([k, v]) => `${k}: ${v}`).join("; ")}</span></span><span>{s.total} / {s.maxPoints}</span></li>)}</ul>}
    </>
  );
}

function Heatmap({ cid }: { cid: string }) {
  const [days, setDays] = useState("60"); const [d, err] = useLoad(() => get<any>(`/classes/${cid}/heatmap?days=${days}`), [cid, days]);
  const band = (p: number) => (p < 50 ? "low" : p < 75 ? "mid" : "high");
  return (
    <>
      <SelectField label={tx("teachx.period")} value={days} onChange={setDays} options={[["14", "Last 14 days"], ["30", "Last 30 days"], ["60", "Last 60 days"], ["180", "Last 180 days"]]} />
      {err ? <ErrorNote error={err} /> : !d ? <Loading what={tx("teachx.loading")} /> : d.concepts.length === 0 ? <p className="empty">{tx("teachx.noPracticeAnswersInThis")}</p> : <>
        <p className="small muted">{d.note} {tx("teachx.colourBandsUnderAndAbove")}</p>
        <div className="table-wrap"><table className="heat"><caption>{tx("teachx.practiceAccuracyByStudentAnd")}</caption>
          <thead><tr><th scope="col">{tx("teachx.student")}</th>{d.concepts.map((k: any) => <th key={k.code} scope="col"><abbr title={k.code}>{k.code.split(".").slice(-1)[0]}</abbr><br /><span className="small muted">{k.accuracyPercent}{tx("teachx.of")}{" "}{k.answers}</span></th>)}</tr></thead>
          <tbody>{d.students.map((s: any) => <tr key={s.id}><th scope="row">{s.name}</th>{d.concepts.map((k: any) => { const c = s.cells?.[k.code];
            return <td key={k.code} data-band={c ? band(c.accuracyPercent) : undefined} data-thin={c?.thin ? "true" : undefined}>{c ? `${c.accuracyPercent}% (${c.answers})` : "—"}</td>; })}</tr>)}</tbody></table></div></>}
    </>
  );
}

function OfficeHours({ cid }: { cid: string }) {
  const { has } = useAuth(); const [d, err, reload] = useLoad(() => get<any>(`/classes/${cid}/office-hours`), [cid]);
  const [f, setF] = useState({ startsAt: localInput(60 * 24), minutes: "30", capacity: "5", place: "" }); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("teachx.loading")} />;
  return (
    <>
      {has("TEACHER") ? <form className="card" onSubmit={(e) => { e.preventDefault(); act(() => post(`/classes/${cid}/office-hours`, { startsAt: fromLocal(f.startsAt), minutes: Number(f.minutes), capacity: Number(f.capacity), place: f.place })); }}>
        <h3>{tx("teachx.offerOfficeHours")}</h3>
        <div className="row"><TextField label={tx("teachx.starts")} type="datetime-local" value={f.startsAt} onChange={(v) => setF({ ...f, startsAt: v })} />
          <TextField label={tx("teachx.minutes")} value={f.minutes} onChange={(v) => setF({ ...f, minutes: v.replace(/\D/g, "") })} width="6rem" />
          <TextField label={tx("teachx.places")} value={f.capacity} onChange={(v) => setF({ ...f, capacity: v.replace(/\D/g, "") })} width="6rem" /></div>
        <TextField label={tx("teachx.whereARoomOrAn")} value={f.place} onChange={(v) => setF({ ...f, place: v })} maxLength={300} />
        <button className="btn" disabled={busy || f.place.trim().length < 3}>{tx("teachx.offer")}</button></form> : null}
      <ErrorNote error={aerr} />
      {d.slots.length === 0 ? <p className="empty">{tx("teachx.noOfficeHoursScheduled")}</p> : <ul className="list">{d.slots.map((s: any) => <li key={s.id} style={{ display: "block" }}>
        <p className="title" style={{ margin: 0 }}>{when(s.startsAt)}, {s.minutes} {tx("teachx.min")}{" "}{s.place}{s.cancelled ? (" " + tx("teachx.cancelled")) : ""}</p>
        <p className="small muted">{s.teacher} · {s.booked} {tx("teachx.ofB")}{" "}{s.capacity} {tx("teachx.booked")}</p>
        {s.bookings?.length ? <ul>{s.bookings.map((b: any, i: number) => <li key={i} className="small">{b.student}{b.topic ? `: ${b.topic}` : ""}</li>)}</ul> : null}
        {!s.cancelled ? <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/office-hours/${s.id}/cancel`, {}))}>{tx("teachx.cancelAndTellTheStudents")}</button> : null}</li>)}</ul>}
    </>
  );
}

function TopicPlan({ cid }: { cid: string }) {
  const [d, err, reload] = useLoad(() => Promise.all([get<any>(`/classes/${cid}/topic-plan`), get<any>("/curriculum/concepts")]), [cid]);
  const [wk, setWk] = useState(new Date().toISOString().slice(0, 10)); const [pick, setPick] = useState<string[]>([]); const [subject, setSubject] = useState("PHYSICS"); const [note, setNote] = useState("");
  const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("teachx.loading")} />;
  const [plan, concepts] = d;
  return (
    <>
      <p className="small muted">{tx("teachx.planWhichTopicsTheClass")}</p>
      {plan.weeks.length === 0 ? <p className="muted">{tx("teachx.nothingPlannedYet")}</p> : <ul className="list">{plan.weeks.map((w: any, i: number) => <li key={i}><span>{tx("teachx.weekOf")}{" "}{day(w.weekStart)}: <strong>{w.conceptTitle}</strong>{w.note ? <span className="small muted"> · {w.note}</span> : null}</span></li>)}</ul>}
      <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { await put(`/classes/${cid}/topic-plan`, { weekStart: wk, concepts: pick, note: note || null }); setPick([]); setNote(""); }); }}>
        <h3>{tx("teachx.setOneWeekSTopics")}</h3>
        <TextField label={tx("teachx.anyDayInThatWeek")} type="date" value={wk} onChange={setWk} />
        <SelectField label={tx("teachx.subject")} value={subject} onChange={setSubject} options={Object.entries(SUBJECT_NAME) as [string, string][]} />
        <fieldset><legend>{tx("teachx.topicsReplacesWhatThatWeek")}</legend>{concepts.concepts.filter((k: any) => k.subject === subject).map((k: any) => <Check key={k.code} label={k.title} checked={pick.includes(k.code)} onChange={(on) => setPick(on ? [...pick, k.code] : pick.filter((x) => x !== k.code))} />)}</fieldset>
        <TextField label={tx("teachx.noteForTheClassOptional")} value={note} onChange={setNote} maxLength={500} />
        <button className="btn" disabled={busy}>{tx("teachx.saveWeek")}</button></form>
      <ErrorNote error={aerr} />
    </>
  );
}

// ================================================================== exam room [ASM-08/09/10, ASM-05]
type ER = "results" | "accommodations" | "paper" | "omr" | "stats" | "keys";
export function ExamRoom() {
  const [list, err] = useLoad(() => get<{ assignments: any[] }>("/teacher/assignments"), []);
  const [aid, setAid] = useState(""); const [tab, setTab] = useState<ER>("results");
  if (err) return <ErrorNote error={err} />; if (!list) return <Loading what={tx("teachx.loadingAssignments")} />;
  if (list.assignments.length === 0) return <p className="empty">{tx("teachx.createAnAssignmentFirst")}</p>;
  const a = list.assignments.find((x) => x.id === aid) ?? list.assignments[0];
  return (
    <section aria-labelledby="er-h"><h2 id="er-h">{tx("teachx.examRoom")}</h2>
      <SelectField label={tx("teachx.assignment")} value={a.id} onChange={setAid} options={list.assignments.map((x) => [x.id, `${x.title} (${day(x.opensAt)})`] as [string, string])} />
      <Tabs<ER> label={tx("teachx.examRoom")} tabs={[["results", "Scorecards"], ["accommodations", "Extra time"], ["paper", "Print paper"], ["omr", "Enter paper answers"], ["stats", "Statistics"], ["keys", "Fix a key"]]} value={tab} onChange={setTab} />
      {tab === "results" ? <Results aid={a.id} key={a.id} /> : tab === "accommodations" ? <Accommodations aid={a.id} key={a.id} /> : tab === "paper" ? <Paper aid={a.id} key={a.id} />
        : tab === "omr" ? <Omr aid={a.id} key={a.id} /> : tab === "stats" ? <Stats aid={a.id} key={a.id} /> : <KeyPolicy aid={a.id} testId={a.testId} key={a.id} />}
    </section>
  );
}
const useGradebook = (aid: string) => useLoad(() => get<any>(`/teacher/assignments/${aid}/results`), [aid]);

function Results({ aid }: { aid: string }) {
  const [g, err] = useGradebook(aid); const [open, setOpen] = useState<string | null>(null);
  if (err) return <ErrorNote error={err} />; if (!g) return <Loading what={tx("teachx.loading")} />;
  const done = g.rows.filter((r: any) => r.attemptId && r.status !== "IN_PROGRESS");
  return (
    <>
      <p className="small muted">{tx("teachx.aStudentSScorecardShows")}</p>
      {done.length === 0 ? <p className="empty">{tx("teachx.noSubmittedAttemptsYet")}</p> : <ul className="list">{done.map((r: any) => <li key={r.attemptId}><span>{r.student}: {r.score} / {r.maxScore}</span>
        <button className="btn quiet" aria-expanded={open === r.attemptId} onClick={() => setOpen(open === r.attemptId ? null : r.attemptId)}>{open === r.attemptId ? tx("teachx.closeScorecard") : tx("teachx.scorecard")}</button></li>)}</ul>}
      {open ? <div className="card"><Scorecard attemptId={open} readOnly /></div> : null}
    </>
  );
}

function Accommodations({ aid }: { aid: string }) {
  const [d, err, reload] = useLoad(() => Promise.all([get<any>(`/teacher/assignments/${aid}/accommodations`), get<any>(`/teacher/assignments/${aid}/results`)]), [aid]);
  const [f, setF] = useState({ studentId: "", pct: "25", note: "" }); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("teachx.loading")} />;
  const [acc, g] = d;
  return (
    <>
      <p className="small muted">{tx("teachx.extraTimeAppliesWhenThe")}</p>
      {acc.accommodations.length === 0 ? <p className="muted">{tx("teachx.noExtraTimeGranted")}</p> : <ul className="list">{acc.accommodations.map((x: any) => <li key={x.studentId}><span>{x.student}: +{x.extraTimePercent}%<br /><span className="small muted">{x.note}</span></span>
        <button className="btn quiet" disabled={busy} onClick={() => act(() => put(`/teacher/assignments/${aid}/accommodations/${x.studentId}`, { extraTimePercent: 0, note: "Removed by teacher" }))}>{tx("teachx.remove")}</button></li>)}</ul>}
      <form className="card" onSubmit={(e) => { e.preventDefault(); act(() => put(`/teacher/assignments/${aid}/accommodations/${f.studentId}`, { extraTimePercent: Number(f.pct), note: f.note })); }}>
        <SelectField label={tx("teachx.student")} value={f.studentId} onChange={(v) => setF({ ...f, studentId: v })} options={[["", "Choose…"], ...g.rows.filter((r: any) => !r.attemptId).map((r: any) => [r.studentId, r.student] as [string, string])]} />
        <TextField label={tx("teachx.extraTime")} value={f.pct} onChange={(v) => setF({ ...f, pct: v.replace(/\D/g, "") })} width="6rem" />
        <TextField label={tx("teachx.reasonKeptWithTheRecord")} value={f.note} onChange={(v) => setF({ ...f, note: v })} maxLength={300} />
        <button className="btn" disabled={busy || !f.studentId || Number(f.pct) < 1 || Number(f.pct) > 100 || f.note.trim().length < 5}>{tx("teachx.grant")}</button></form>
      <ErrorNote error={aerr} />
    </>
  );
}

function Paper({ aid }: { aid: string }) {
  const [p, err] = useLoad(() => get<any>(`/teacher/assignments/${aid}/paper`), [aid]);
  if (err) return <ErrorNote error={err} />; if (!p) return <Loading what={tx("teachx.preparingThePaper")} />;
  return (
    <div>
      <p className="no-print"><button className="btn" onClick={() => window.print()}>{tx("teachx.print")}</button> <span className="small muted">{tx("teachx.thePaperHasNoAnswers")}</span></p>
      <h2>{p.title}</h2><p className="small">{p.label} · {p.durationMinutes} {tx("teachx.minutesB")}</p><p className="small">{p.instructions}</p>
      <p>{tx("teachx.nameRollNo")}</p>
      <ol>{p.questions.map((q: any) => <li key={q.id} className="paper-q"><p className="stem">{q.stem} {q.qtype === "MULTI" ? <em>{tx("teachx.oneOrMore")}</em> : null}</p>
        {q.options?.length ? <ol type="A">{q.options.map((o: any) => <li key={o.id}>{o.text}</li>)}</ol> : <p>{tx("teachx.answer")}</p>}</li>)}</ol>
    </div>
  );
}

function Omr({ aid }: { aid: string }) {
  const [d, err] = useLoad(() => Promise.all([get<any>(`/teacher/assignments/${aid}/paper`), get<any>(`/teacher/assignments/${aid}/results`)]), [aid]);
  const [sid, setSid] = useState(""); const [ans, setAns] = useState<Record<string, Answer>>({}); const [msg, setMsg] = useState(""); const [act, aerr, busy] = useAct();
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("teachx.loading")} />;
  const [paper, g] = d;
  const submit = () => act(async () => { const answers = Object.fromEntries(Object.entries(ans).filter(([, v]) => v != null)); const r = await post<any>(`/teacher/assignments/${aid}/omr`, { studentId: sid, answers }); setMsg(r.note); setAns({}); setSid(""); });
  return (
    <>
      <p className="small muted">{tx("teachx.typeInAStudentS")}</p>
      <SelectField label={tx("teachx.studentOnlyThoseWithoutAn")} value={sid} onChange={setSid} options={[["", "Choose…"], ...g.rows.filter((r: any) => !r.attemptId).map((r: any) => [r.studentId, r.student] as [string, string])]} />
      {sid ? <>{paper.questions.map((q: any, i: number) => <div key={q.id} className="question"><p className="small"><strong>{tx("teachx.question")}{" "}{i + 1}.</strong> {q.stem}</p>
        <QuestionInputs q={q} answer={ans[q.id] ?? null} onChange={(a) => setAns({ ...ans, [q.id]: a })} /></div>)}
        <button className="btn" disabled={busy} onClick={submit}>{tx("teachx.sendToTheStudentTo")}</button></> : null}
      {msg ? <p className="notice ok" role="status">{msg}</p> : null}
      <ErrorNote error={aerr} />
    </>
  );
}

function Stats({ aid }: { aid: string }) {
  const [s, err] = useLoad(() => get<any>(`/teacher/assignments/${aid}/statistics`), [aid]);
  if (err) return <ErrorNote error={err} />; if (!s) return <Loading what={tx("teachx.loading")} />;
  return (
    <>
      <p className="small muted">{s.methodology}</p>
      {s.withheld ? <p className="notice">{s.withheld}</p> : <>
        <div className="stats">{[["Students", s.n], ["Mean", s.mean], ["Median", s.median], ["Spread (SD)", s.sd], ["Middle half", `${s.q1}–${s.q3}`], ["Range", `${s.min}–${s.max} of ${s.maxPossible}`]].map(([l, v]) => <div key={String(l)} className="stat"><b>{String(v)}</b><span>{l}</span></div>)}</div>
        <div className="table-wrap"><table><caption>{tx("teachx.howManyStudentsScoredIn")}</caption><thead><tr><th scope="col">{tx("teachx.band")}</th><th scope="col" className="num">{tx("teachx.students")}</th></tr></thead>
          <tbody>{s.histogram.map((h: any) => <tr key={h.fromPercent}><th scope="row">{h.fromPercent}–{h.toPercent}%</th><td className="num">{h.count}</td></tr>)}</tbody></table></div>
        <div className="table-wrap"><table><caption>{tx("teachx.questionsShareWithFullMarks")}</caption><thead><tr><th scope="col">{tx("teachx.question")}</th><th scope="col" className="num">{tx("teachx.facility")}</th><th scope="col" className="num">{tx("teachx.discrimination")}</th></tr></thead>
          <tbody>{s.items.map((i: any) => <tr key={i.questionId}><th scope="row"><code>{i.questionId}</code></th><td className="num">{i.facility}</td><td className="num">{i.discrimination}{i.discrimination < 0 ? (" " + tx("teachx.checkTheKey")) : ""}</td></tr>)}</tbody></table></div></>}
    </>
  );
}

function KeyPolicy({ aid, testId }: { aid: string; testId: string }) {
  const [p, err] = useLoad(() => get<any>(`/teacher/assignments/${aid}/paper`), [aid]);
  const [f, setF] = useState({ questionId: "", policy: "DROP_AWARD_ALL", reason: "" }); const [alt, setAlt] = useState<Answer>(null); const [res, setRes] = useState<any>(null); const [act, aerr, busy] = useAct();
  if (err) return <ErrorNote error={err} />; if (!p) return <Loading what={tx("teachx.loading")} />;
  const q = p.questions.find((x: any) => x.id === f.questionId);
  const run = (dryRun: boolean) => act(async () => setRes(await post(`/teacher/tests/${testId}/key-policy`, { ...f, dryRun, ...(f.policy === "ACCEPT_ANY_OF" ? { extraKeys: [alt && "value" in alt ? { value: alt.value } : { correct: alt && "selected" in alt ? alt.selected : [] }] } : {}) })));
  return (
    <>
      <p className="small muted">{tx("teachx.whenAPrintedQuestionTurns")}</p>
      <SelectField label={tx("teachx.question")} value={f.questionId} onChange={(v) => { setF({ ...f, questionId: v }); setAlt(null); setRes(null); }} options={[["", "Choose…"], ...p.questions.map((x: any, i: number) => [x.id, `${i + 1}. ${x.stem.slice(0, 70)}`] as [string, string])]} />
      <SelectField label={tx("teachx.whatToDo")} value={f.policy} onChange={(v) => { setF({ ...f, policy: v }); setRes(null); }} options={[["DROP_AWARD_ALL", "Drop it: everyone gets full marks"], ["DROP_EXCLUDE", "Drop it: it no longer counts"], ["ACCEPT_ANY_OF", "Also accept another answer"], ["NONE", "Undo: back to the normal key"]]} />
      {f.policy === "ACCEPT_ANY_OF" && q ? <div className="question"><p className="small">{tx("teachx.theOtherAnswerToAccept")}</p><QuestionInputs q={q} answer={alt} onChange={setAlt} /></div> : null}
      <TextField label={tx("teachx.reasonStudentsWillSeeAt")} value={f.reason} onChange={(v) => setF({ ...f, reason: v })} multiline maxLength={500} />
      <div className="row"><button className="btn quiet" disabled={busy || !f.questionId || f.reason.trim().length < 10} onClick={() => run(true)}>{tx("teachx.preview")}</button>
        <button className="btn danger" disabled={busy || !res?.dryRun} onClick={() => run(false)}>{tx("teachx.apply")}</button></div>
      {res ? <p className="notice" role="status"><strong>{res.dryRun ? tx("teachx.preview") : tx("teachx.done")}:</strong> {res.attemptsAffected} {tx("teachx.attemptS")}{" "}{res.scoresUp} {tx("teachx.up")}{" "}{res.scoresDown} {tx("teachx.down")}{" "}{res.scoresUnchanged} {tx("teachx.unchanged")}{" "}{res.note}</p> : null}
      <ErrorNote error={aerr} />
    </>
  );
}
