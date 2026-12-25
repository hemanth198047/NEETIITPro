import { useEffect, useState } from "react";
import { client, del, get, post, put, SUBJECT_NAME } from "../api";
import { Link } from "../router";
import { ErrorNote, Loading, MathBlock, useLoad } from "../components/ui";
import { Check, SelectField, Tabs, TextField, day, useAct, when } from "../components/kit";
import { CalibrationTable } from "../components/Scorecard";
import { tx } from "../i18n";

type Tab = "today" | "cards" | "bookmarks" | "notes" | "formulas" | "search" | "timer" | "pyq" | "milestones" | "calibration" | "board";
const SUBJECTS: [string, string][] = [["PHYSICS", "Physics"], ["CHEMISTRY", "Chemistry"], ["BIOLOGY", "Biology"], ["MATHEMATICS", "Mathematics"]];
const itemLink = (type: string, id: string) => (type === "LESSON" ? `/lessons/${id}` : `/practice?q=${encodeURIComponent(id)}`);

/** Learner study tools [LRN-05/06/09/10]. Everything here is private to the learner unless they choose to share it. */
export function StudyPage() {
  const [flags] = useLoad(() => get<{ flags: Record<string, boolean> }>("/me/flags"), []);
  const [tab, setTab] = useState<Tab>("today");
  const tabs: [Tab, string][] = [["today", "Today's set"], ["cards", "Flashcards"], ["bookmarks", "Bookmarks"], ["notes", "Notes"], ["formulas", "Formulas"], ["search", "Search"],
    ["timer", "Study timer"], ["pyq", "Previous-year"], ["milestones", "Milestones"], ["calibration", "How sure vs how right"]];
  if (flags?.flags["leaderboard.enabled"]) tabs.push(["board", "Effort board"]);
  return (
    <div className="page"><h1>{tx("study.studyTools")}</h1>
      <p className="lede">{tx("study.yourOwnNotesBookmarksAnd")}</p>
      <Tabs<Tab> label={tx("study.studyTools")} tabs={tabs} value={tab} onChange={setTab} />
      {tab === "today" ? <DailySet /> : tab === "cards" ? <Flashcards /> : tab === "bookmarks" ? <Bookmarks /> : tab === "notes" ? <Notes /> : tab === "formulas" ? <Formulas />
        : tab === "search" ? <Search /> : tab === "timer" ? <Timer enabled={flags?.flags["study_timer.enabled"] !== false} /> : tab === "pyq" ? <Pyq /> : tab === "milestones" ? <Milestones />
        : tab === "calibration" ? <Calibration /> : <Board />}
    </div>
  );
}

function DailySet() {
  const [d, err] = useLoad(() => get<any>("/me/daily-practice"), []);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("study.pickingTodaySQuestions")} />;
  return (
    <section aria-labelledby="ds"><h2 id="ds">{tx("study.todaySSet")}{" "}{d.done} {tx("study.of")}{" "}{d.total} {tx("study.done")}</h2>
      <p className="small muted">{d.rules}</p>
      {d.total === 0 ? <p className="empty">{tx("study.nothingToSuggestYetRead")}</p> : (
        <ol className="list">{d.items.map((it: any) => (
          <li key={it.question.id}><span><span className="title">{it.question.stem.length > 110 ? it.question.stem.slice(0, 107) + "…" : it.question.stem}</span><br />
            <span className="small muted">{SUBJECT_NAME[it.question.subject] ?? ""} · {it.reason}</span></span>
            {it.answeredToday ? <span className="tag ok">{tx("study.doneB")}</span> : <Link className="btn quiet" to={`/practice?q=${encodeURIComponent(it.question.id)}`}>{tx("study.answer")}</Link>}</li>))}</ol>)}
    </section>
  );
}

const REVISE_SUBJECTS = [["", "study.allSubjects"], ["BIOLOGY", "study.biologyRevision"], ["PHYSICS", "study.physicsRevision"], ["CHEMISTRY", "study.chemistryRevision"]] as const;
function Flashcards() {
  const [subject, setSubject] = useState("");
  const [d, err, reload] = useLoad(() => subject ? get<any>(`/me/flashcards/due?subject=${subject}`) : get<any>("/me/flashcards/due"), [subject]);
  const [i, setI] = useState(0); const [shown, setShown] = useState(false); const [act, aerr, busy] = useAct();
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("study.loadingCards")} />;
  const cards = d.cards as any[]; const c = cards[i];
  const grade = (g: number) => act(async () => { await post("/me/flashcards/review", { lessonId: c.lessonId, cardIndex: c.cardIndex, grade: g }); setShown(false); if (i + 1 < cards.length) setI(i + 1); else { setI(0); reload(); } });
  return (
    <section aria-labelledby="fc"><h2 id="fc">{tx("study.flashcardsDue")}{" "}{cards.length}</h2>
      <div className="chips" role="group" aria-label={tx("study.reviseWhich")}>
        {REVISE_SUBJECTS.map(([v, k]) => (
          <button key={v} type="button" className={"chip" + (subject === v ? " on" : "")} aria-pressed={subject === v} onClick={() => { setSubject(v); setI(0); setShown(false); }}>
            {tx(k)}{v && d.dueBySubject?.[v] ? ` (${d.dueBySubject[v]})` : ""}
          </button>
        ))}
      </div>
      <p className="small muted">{d.note}</p>
      {!c ? <p className="empty">{tx("study.noCardsDueCardsCome")}</p> : (
        <div className="card" aria-live="polite">
          <p className="small muted">{c.lessonTitle}{c.isNew ? (" " + tx("study.new")) : ""} {tx("study.card")}{" "}{i + 1} {tx("study.of")}{" "}{cards.length}</p>
          <p className="stem"><strong>{c.front}</strong></p>
          {shown ? <>
            <p className="stem">{c.back}</p>
            <fieldset><legend>{tx("study.howWellDidYouRemember")}</legend>
              <div className="row">{[[1, "Forgot"], [3, "Hard"], [4, "Good"], [5, "Easy"]].map(([g, l]) => <button key={g} className="btn quiet" disabled={busy} onClick={() => grade(g as number)}>{l}</button>)}</div></fieldset>
          </> : <button className="btn" onClick={() => setShown(true)}>{tx("study.showAnswer")}</button>}
          <ErrorNote error={aerr} />
        </div>)}
    </section>
  );
}

function Bookmarks() {
  const [d, err, reload] = useLoad(() => get<any>("/me/bookmarks"), []);
  const [coll, setColl] = useState(""); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("study.loadingBookmarks")} />;
  const shown = (d.bookmarks as any[]).filter((b) => !coll || b.collection === coll);
  return (
    <section aria-labelledby="bm"><h2 id="bm">{tx("study.bookmarks")}</h2>
      {d.collections.length ? <SelectField label={tx("study.collection")} value={coll} onChange={setColl} options={[["", "All"], ...d.collections.map((c: any) => [c.name, `${c.name} (${c.count})`] as [string, string])]} /> : null}
      <ErrorNote error={aerr} />
      {shown.length === 0 ? <p className="empty">{tx("study.noBookmarksYetUseBookmark")}</p> : (
        <ul className="list">{shown.map((b) => (
          <li key={b.itemType + b.itemId}><span>{b.available ? <Link to={itemLink(b.itemType, b.itemId)}>{b.title}</Link> : <span className="muted">{tx("study.noLongerAvailable")}</span>}<br />
            <span className="small muted">{b.itemType === "LESSON" ? tx("study.lesson") : tx("study.question")}{b.collection ? ` · ${b.collection}` : ""} · {day(b.at)}</span></span>
            <span className="row"><MoveTo b={b} onDone={reload} /><button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/me/bookmarks/${b.itemType}/${encodeURIComponent(b.itemId)}`))}>{tx("study.remove")}</button></span></li>))}</ul>)}
    </section>
  );
}
function MoveTo({ b, onDone }: { b: any; onDone(): void }) {
  const [v, setV] = useState(b.collection ?? ""); const [act, err, busy] = useAct(onDone); const [open, setOpen] = useState(false);
  if (!open) return <button className="btn quiet" onClick={() => setOpen(true)}>{tx("study.collectionB")}</button>;
  return <span className="row"><TextField label={tx("study.collectionName")} value={v} onChange={setV} maxLength={60} width="12rem" />
    <button className="btn quiet" disabled={busy} onClick={() => act(() => put("/me/bookmarks", { itemType: b.itemType, itemId: b.itemId, collection: v.trim() || null }))}>{tx("study.save")}</button><ErrorNote error={err} /></span>;
}

function Notes() {
  const [d, err, reload] = useLoad(() => get<any>("/me/notes"), []);
  const [body, setBody] = useState(""); const [edit, setEdit] = useState<{ id: number; body: string } | null>(null); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("study.loadingNotes")} />;
  return (
    <section aria-labelledby="nt"><h2 id="nt">{tx("study.privateNotes")}</h2>
      <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/me/notes", { itemType: "GENERAL", body }); setBody(""); }); }}>
        <TextField label={tx("study.newNote")} value={body} onChange={setBody} multiline maxLength={5000} />
        <button className="btn" disabled={busy || !body.trim()}>{tx("study.saveNote")}</button></form>
      <ErrorNote error={aerr} />
      <ul className="list">{(d.notes as any[]).map((n) => (
        <li key={n.id} style={{ display: "block" }}>
          {edit && edit.id === n.id ? <>
            <TextField label={tx("study.editNote")} value={edit.body} onChange={(v) => setEdit({ id: n.id, body: v })} multiline maxLength={5000} />
            <div className="row"><button className="btn" disabled={busy || !edit.body.trim()} onClick={() => { const text = edit.body; act(async () => { await put(`/me/notes/${n.id}`, { body: text }); setEdit(null); }); }}>{tx("study.save")}</button>
              <button className="btn quiet" onClick={() => setEdit(null)}>{tx("study.cancel")}</button></div>
          </> : <>
            <p style={{ whiteSpace: "pre-wrap", margin: 0 }}>{n.body}</p>
            <p className="small muted">{n.itemType === "GENERAL" ? tx("study.general") : <Link to={itemLink(n.itemType, n.itemId)}>{n.itemType === "LESSON" ? tx("study.onALesson") : tx("study.onAQuestion")}</Link>} · {when(n.updatedAt)}{" "}
              <button className="btn quiet" onClick={() => setEdit({ id: n.id, body: n.body })}>{tx("study.edit")}</button>
              <button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/me/notes/${n.id}`))}>{tx("study.delete")}</button></p></>}
        </li>))}</ul>
      {d.notes.length === 0 ? <p className="empty">{tx("study.noNotesYet")}</p> : null}
    </section>
  );
}

function Formulas() {
  const [d, err, reload] = useLoad(() => get<any>("/me/formulas"), []);
  const [f, setF] = useState({ subject: "PHYSICS", title: "", latex: "", note: "" }); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("study.loadingFormulas")} />;
  const by: Record<string, any[]> = {}; for (const x of d.formulas) (by[x.subject] ??= []).push(x);
  return (
    <section aria-labelledby="fm"><h2 id="fm">{tx("study.formulaNotebook")}</h2>
      <p className="small muted">{tx("study.copyALessonSEquations")}</p>
      {Object.keys(by).length === 0 ? <p className="empty">{tx("study.noFormulasYet")}</p> : SUBJECTS.filter(([s]) => by[s]).map(([s, name]) => (
        <div key={s}><h3>{name}</h3><ul className="list">{by[s].map((x) => (
          <li key={x.id}><span><span className="title">{x.title}</span><MathBlock latex={x.latex} />{x.note ? <span className="small muted">{x.note}</span> : null}
            {x.sourceLessonId ? <><br /><Link to={`/lessons/${x.sourceLessonId}`}>{tx("study.fromTheLesson")}</Link></> : null}</span>
            <button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/me/formulas/${x.id}`))}>{tx("study.remove")}</button></li>))}</ul></div>))}
      <details><summary>{tx("study.addAFormula")}</summary>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/me/formulas", { ...f, note: f.note || null }); setF({ ...f, title: "", latex: "", note: "" }); }); }}>
          <SelectField label={tx("study.subject")} value={f.subject} onChange={(v) => setF({ ...f, subject: v })} options={SUBJECTS} />
          <TextField label={tx("study.name")} value={f.title} onChange={(v) => setF({ ...f, title: v })} maxLength={120} />
          <TextField label={tx("study.formulaLatex")} hint={tx("study.forExampleVUAs")} value={f.latex} onChange={(v) => setF({ ...f, latex: v })} maxLength={1000} />
          {f.latex ? <MathBlock latex={f.latex} /> : null}
          <TextField label={tx("study.noteOptional")} value={f.note} onChange={(v) => setF({ ...f, note: v })} maxLength={1000} />
          <button className="btn" disabled={busy || !f.title.trim() || !f.latex.trim()}>{tx("study.add")}</button></form></details>
      <ErrorNote error={aerr} />
    </section>
  );
}

function Search() {
  const [q, setQ] = useState(""); const [r, setR] = useState<any>(null); const [act, err, busy] = useAct();
  return (
    <section aria-labelledby="sr"><h2 id="sr">{tx("study.searchLessonsQuestionsAndYour")}</h2>
      <form role="search" onSubmit={(e) => { e.preventDefault(); act(async () => setR(await get(`/me/search?q=${encodeURIComponent(q)}`))); }} className="row">
        <TextField label={tx("study.searchFor")} value={q} onChange={setQ} maxLength={100} width="20rem" /><button className="btn" disabled={busy || q.trim().length < 2}>{tx("study.search")}</button></form>
      <ErrorNote error={err} />
      {r ? <div aria-live="polite">
        <Group title={tx("study.lessons")} items={r.lessons} render={(x: any) => <Link to={`/lessons/${x.id}`}>{x.title}</Link>} />
        <Group title={tx("study.questions")} items={r.questions} render={(x: any) => <Link to={`/practice?q=${encodeURIComponent(x.id)}`}>{x.excerpt}</Link>} />
        <Group title={tx("study.yourNotes")} items={r.notes} render={(x: any) => <>{x.excerpt}{x.itemId ? <> · <Link to={itemLink(x.itemType, x.itemId)}>{tx("study.open")}</Link></> : null}</>} />
        <Group title={tx("study.yourFormulas")} items={r.formulas} render={(x: any) => <>{x.title}: <code>{x.latex}</code></>} />
      </div> : null}
    </section>
  );
}
function Group({ title, items, render }: { title: string; items: any[]; render(x: any): React.ReactNode }) {
  return <><h3>{title} ({items.length})</h3>{items.length ? <ul className="list">{items.map((x, i) => <li key={i}><span>{render(x)}</span></li>)}</ul> : <p className="small muted">{tx("study.noneFound")}</p>}</>;
}

function Timer({ enabled }: { enabled: boolean }) {
  const [d, err, reload] = useLoad(() => get<any>("/me/study-sessions"), []);
  const [form, setForm] = useState({ mode: "POMODORO", plannedMinutes: "25", topic: "" }); const [end, setEnd] = useState({ focus: "", intr: "0" }); const [res, setRes] = useState<any>(null);
  const [now, setNow] = useState(Date.now()); const [act, aerr, busy] = useAct(reload);
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t); }, []);
  if (!enabled) return <p className="notice">{tx("study.yourInstituteHasSwitchedThe")}</p>;
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("study.loadingSessions")} />;
  const run = (d.sessions as any[]).find((s) => s.running);
  const left = run ? Math.max(0, run.plannedMinutes * 60 - Math.floor((now - Date.parse(run.startedAt)) / 1000)) : 0;
  return (
    <section aria-labelledby="tm"><h2 id="tm">{tx("study.studyTimer")}</h2>
      <p>{tx("study.thisWeek")}{" "}<strong>{d.weekFocusMinutes}</strong> {tx("study.focusedMinutesOver")}{" "}{d.weekSessions} {tx("study.sessionS")}</p>
      {run ? <div className="card">
        <p className="timer" aria-live="off" role="timer">{Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")}</p>
        <p className="small muted">{run.mode === "POMODORO" ? tx("study.pomodoro") : tx("study.focus")}{run.topic ? ` · ${run.topic}` : ""}. {left === 0 ? tx("study.timeSUpTakeA") : ""}</p>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => setRes(await post(`/me/study-sessions/${run.id}/end`, { focusMinutes: Number(end.focus), interruptions: Number(end.intr) }))); }}>
          <TextField label={tx("study.minutesYouReallyFocused")} hint={tx("study.beHonestItCanT")} value={end.focus} onChange={(v) => setEnd({ ...end, focus: v.replace(/\D/g, "") })} width="7rem" />
          <TextField label={tx("study.interruptions")} value={end.intr} onChange={(v) => setEnd({ ...end, intr: v.replace(/\D/g, "") })} width="7rem" />
          <button className="btn" disabled={busy || end.focus === ""}>{tx("study.endSession")}</button></form></div>
      : <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { setRes(null); await post("/me/study-sessions", { mode: form.mode, plannedMinutes: Number(form.plannedMinutes), topic: form.topic || null }); }); }}>
        <SelectField label={tx("study.kind")} value={form.mode} onChange={(v) => setForm({ ...form, mode: v, plannedMinutes: v === "POMODORO" ? "25" : form.plannedMinutes })} options={[["POMODORO", "Pomodoro (25 minutes)"], ["FOCUS", "Focus block"]]} />
        <TextField label={tx("study.minutes")} value={form.plannedMinutes} onChange={(v) => setForm({ ...form, plannedMinutes: v.replace(/\D/g, "") })} width="7rem" />
        <TextField label={tx("study.topicOptional")} value={form.topic} onChange={(v) => setForm({ ...form, topic: v })} maxLength={120} />
        <button className="btn" disabled={busy || Number(form.plannedMinutes) < 5 || Number(form.plannedMinutes) > 180}>{tx("study.start")}</button></form>}
      {res ? <p className="notice ok" role="status">{tx("study.recorded")}{" "}{res.focusMinutes} {tx("study.focusedMinuteS")}{res.capped ? (" " + tx("study.limitedToTheTimeThat")) : ""}.</p> : null}
      <ErrorNote error={aerr} />
      <h3>{tx("study.recentSessions")}</h3>
      <ul className="list">{(d.sessions as any[]).filter((s) => !s.running).map((s) => <li key={s.id}><span>{when(s.startedAt)}{s.topic ? ` · ${s.topic}` : ""}</span><span>{s.focusMinutes} {tx("study.of")}{" "}{s.plannedMinutes} {tx("study.min")}{" "}{s.interruptions} {tx("study.interruptionS")}</span></li>)}</ul>
    </section>
  );
}

function Pyq() {
  const [exam, setExam] = useState(""); const [d, err] = useLoad(() => client.getMePyq<any>({ exam: exam || undefined }), [exam]);
  return (
    <section aria-labelledby="py"><h2 id="py">{tx("study.previousYearQuestions")}</h2>
      <SelectField label={tx("study.exam")} value={exam} onChange={setExam} options={[["", "All exams"], ["NEET_UG", "NEET-UG"], ["JEE_MAIN_P1", "JEE Main"], ["JEE_ADVANCED", "JEE Advanced"]]} />
      {err ? <ErrorNote error={err} /> : !d ? <Loading what={tx("study.loading")} /> : <>
        <p className="small muted">{d.note}</p>
        {d.questions.length === 0 ? <p className="empty">{tx("study.noneAvailableYet")}</p> : <ul className="list">{d.questions.map((q: any) => <li key={q.questionId}><span>{q.label} · {SUBJECT_NAME[q.subject] ?? q.subject}</span><Link className="btn quiet" to={`/practice?q=${encodeURIComponent(q.questionId)}`}>{tx("study.practise")}</Link></li>)}</ul>}</>}
    </section>
  );
}

function Milestones() {
  const [d, err] = useLoad(() => get<any>("/me/milestones"), []);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("study.loading")} />;
  return (
    <section aria-labelledby="ms"><h2 id="ms">{tx("study.milestones")}</h2><p className="small muted">{d.note}</p>
      <ul className="list">{d.milestones.map((m: any) => <li key={m.key}><span>{m.achieved ? "✓ " : ""}{m.label}</span>
        <span><progress max={m.goal} value={m.progress} aria-label={`${m.label}: ${m.progress} of ${m.goal}`} /> {m.progress} / {m.goal}</span></li>)}</ul>
    </section>
  );
}

function Calibration() {
  const [d, err] = useLoad(() => get<any>("/me/calibration"), []);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("study.loading")} />;
  return <section aria-labelledby="cb"><h2 id="cb">{tx("study.howSureYouWereAnd")}</h2>
    <p className="small muted">{tx("study.last")}{" "}{d.windowDays} {tx("study.daysOfPracticeAndTests")}{" "}{d.minAnswersPerLevel} {tx("study.answersBeforeAnythingIsSuggested")}</p>
    <CalibrationTable levels={d.levels} caption="Confidence and accuracy" /></section>;
}

function Board() {
  const [d, err, reload] = useLoad(() => get<any>("/leaderboard"), []);
  const [alias, setAlias] = useState(""); const [agree, setAgree] = useState(false); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("study.loading")} />;
  return (
    <section aria-labelledby="eb"><h2 id="eb">{tx("study.weeklyEffortBoard")}</h2><p className="small muted">{d.note}</p>
      {d.optedIn ? <p>{tx("study.youAppearAs")}{" "}<strong>{d.myAlias}</strong>. <button className="btn quiet" disabled={busy} onClick={() => act(() => put("/me/leaderboard", { optIn: false }))}>{tx("study.leaveTheBoard")}</button></p>
        : <form className="card" onSubmit={(e) => { e.preventDefault(); act(() => put("/me/leaderboard", { optIn: true, alias })); }}>
          <TextField label={tx("study.alias")} hint={tx("study.notYourRealNameLetters")} value={alias} onChange={setAlias} maxLength={24} />
          <Check label={tx("study.iUnderstandOthersInMy")} checked={agree} onChange={setAgree} />
          <button className="btn" disabled={busy || !agree || alias.trim().length < 3}>{tx("study.join")}</button></form>}
      <ErrorNote error={aerr} />
      {d.hidden ? <p className="notice">{d.hidden}</p> : (
        <div className="table-wrap"><table><caption>{tx("study.thisWeekB")}</caption><thead><tr><th scope="col">{tx("study.alias")}</th><th scope="col">{tx("study.questionsAttempted")}</th><th scope="col">{tx("study.focusedMinutes")}</th></tr></thead>
          <tbody>{d.rows.map((r: any) => <tr key={r.alias}><th scope="row">{r.alias}</th><td>{r.questionsAttempted}</td><td>{r.focusMinutes}</td></tr>)}</tbody></table></div>)}
    </section>
  );
}
