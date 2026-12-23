import { useEffect, useState } from "react";
import { del, get, post, put, SUBJECT_NAME } from "../api";
import { Link } from "../router";
import { ErrorNote, Loading, MathBlock, useLoad } from "../components/ui";
import { Check, SelectField, Tabs, TextField, day, useAct, when } from "../components/kit";
import { CalibrationTable } from "../components/Scorecard";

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
    <div className="page"><h1>Study tools</h1>
      <p className="lede">Your own notes, bookmarks and revision. Only you see them; parents see only what you choose to share (Account and privacy).</p>
      <Tabs<Tab> label="Study tools" tabs={tabs} value={tab} onChange={setTab} />
      {tab === "today" ? <DailySet /> : tab === "cards" ? <Flashcards /> : tab === "bookmarks" ? <Bookmarks /> : tab === "notes" ? <Notes /> : tab === "formulas" ? <Formulas />
        : tab === "search" ? <Search /> : tab === "timer" ? <Timer enabled={flags?.flags["study_timer.enabled"] !== false} /> : tab === "pyq" ? <Pyq /> : tab === "milestones" ? <Milestones />
        : tab === "calibration" ? <Calibration /> : <Board />}
    </div>
  );
}

function DailySet() {
  const [d, err] = useLoad(() => get<any>("/me/daily-practice"), []);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Picking today's questions" />;
  return (
    <section aria-labelledby="ds"><h2 id="ds">Today's set: {d.done} of {d.total} done</h2>
      <p className="small muted">{d.rules}</p>
      {d.total === 0 ? <p className="empty">Nothing to suggest yet. Read a lesson or answer a few practice questions first.</p> : (
        <ol className="list">{d.items.map((it: any) => (
          <li key={it.question.id}><span><span className="title">{it.question.stem.length > 110 ? it.question.stem.slice(0, 107) + "…" : it.question.stem}</span><br />
            <span className="small muted">{SUBJECT_NAME[it.question.subject] ?? ""} · {it.reason}</span></span>
            {it.answeredToday ? <span className="tag ok">Done</span> : <Link className="btn quiet" to={`/practice?q=${encodeURIComponent(it.question.id)}`}>Answer</Link>}</li>))}</ol>)}
    </section>
  );
}

function Flashcards() {
  const [d, err, reload] = useLoad(() => get<any>("/me/flashcards/due"), []);
  const [i, setI] = useState(0); const [shown, setShown] = useState(false); const [act, aerr, busy] = useAct();
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading cards" />;
  const cards = d.cards as any[]; const c = cards[i];
  const grade = (g: number) => act(async () => { await post("/me/flashcards/review", { lessonId: c.lessonId, cardIndex: c.cardIndex, grade: g }); setShown(false); if (i + 1 < cards.length) setI(i + 1); else { setI(0); reload(); } });
  return (
    <section aria-labelledby="fc"><h2 id="fc">Flashcards due: {cards.length}</h2>
      <p className="small muted">{d.note}</p>
      {!c ? <p className="empty">No cards due. Cards come from lessons you mark as read.</p> : (
        <div className="card" aria-live="polite">
          <p className="small muted">{c.lessonTitle}{c.isNew ? " · new" : ""} · card {i + 1} of {cards.length}</p>
          <p className="stem"><strong>{c.front}</strong></p>
          {shown ? <>
            <p className="stem">{c.back}</p>
            <fieldset><legend>How well did you remember it?</legend>
              <div className="row">{[[1, "Forgot"], [3, "Hard"], [4, "Good"], [5, "Easy"]].map(([g, l]) => <button key={g} className="btn quiet" disabled={busy} onClick={() => grade(g as number)}>{l}</button>)}</div></fieldset>
          </> : <button className="btn" onClick={() => setShown(true)}>Show answer</button>}
          <ErrorNote error={aerr} />
        </div>)}
    </section>
  );
}

function Bookmarks() {
  const [d, err, reload] = useLoad(() => get<any>("/me/bookmarks"), []);
  const [coll, setColl] = useState(""); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading bookmarks" />;
  const shown = (d.bookmarks as any[]).filter((b) => !coll || b.collection === coll);
  return (
    <section aria-labelledby="bm"><h2 id="bm">Bookmarks</h2>
      {d.collections.length ? <SelectField label="Collection" value={coll} onChange={setColl} options={[["", "All"], ...d.collections.map((c: any) => [c.name, `${c.name} (${c.count})`] as [string, string])]} /> : null}
      <ErrorNote error={aerr} />
      {shown.length === 0 ? <p className="empty">No bookmarks yet. Use ☆ Bookmark on a lesson or question.</p> : (
        <ul className="list">{shown.map((b) => (
          <li key={b.itemType + b.itemId}><span>{b.available ? <Link to={itemLink(b.itemType, b.itemId)}>{b.title}</Link> : <span className="muted">No longer available</span>}<br />
            <span className="small muted">{b.itemType === "LESSON" ? "Lesson" : "Question"}{b.collection ? ` · ${b.collection}` : ""} · {day(b.at)}</span></span>
            <span className="row"><MoveTo b={b} onDone={reload} /><button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/me/bookmarks/${b.itemType}/${encodeURIComponent(b.itemId)}`))}>Remove</button></span></li>))}</ul>)}
    </section>
  );
}
function MoveTo({ b, onDone }: { b: any; onDone(): void }) {
  const [v, setV] = useState(b.collection ?? ""); const [act, err, busy] = useAct(onDone); const [open, setOpen] = useState(false);
  if (!open) return <button className="btn quiet" onClick={() => setOpen(true)}>Collection…</button>;
  return <span className="row"><TextField label="Collection name" value={v} onChange={setV} maxLength={60} width="12rem" />
    <button className="btn quiet" disabled={busy} onClick={() => act(() => put("/me/bookmarks", { itemType: b.itemType, itemId: b.itemId, collection: v.trim() || null }))}>Save</button><ErrorNote error={err} /></span>;
}

function Notes() {
  const [d, err, reload] = useLoad(() => get<any>("/me/notes"), []);
  const [body, setBody] = useState(""); const [edit, setEdit] = useState<{ id: number; body: string } | null>(null); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading notes" />;
  return (
    <section aria-labelledby="nt"><h2 id="nt">Private notes</h2>
      <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/me/notes", { itemType: "GENERAL", body }); setBody(""); }); }}>
        <TextField label="New note" value={body} onChange={setBody} multiline maxLength={5000} />
        <button className="btn" disabled={busy || !body.trim()}>Save note</button></form>
      <ErrorNote error={aerr} />
      <ul className="list">{(d.notes as any[]).map((n) => (
        <li key={n.id} style={{ display: "block" }}>
          {edit && edit.id === n.id ? <>
            <TextField label="Edit note" value={edit.body} onChange={(v) => setEdit({ id: n.id, body: v })} multiline maxLength={5000} />
            <div className="row"><button className="btn" disabled={busy || !edit.body.trim()} onClick={() => { const text = edit.body; act(async () => { await put(`/me/notes/${n.id}`, { body: text }); setEdit(null); }); }}>Save</button>
              <button className="btn quiet" onClick={() => setEdit(null)}>Cancel</button></div>
          </> : <>
            <p style={{ whiteSpace: "pre-wrap", margin: 0 }}>{n.body}</p>
            <p className="small muted">{n.itemType === "GENERAL" ? "General" : <Link to={itemLink(n.itemType, n.itemId)}>{n.itemType === "LESSON" ? "On a lesson" : "On a question"}</Link>} · {when(n.updatedAt)}{" "}
              <button className="btn quiet" onClick={() => setEdit({ id: n.id, body: n.body })}>Edit</button>
              <button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/me/notes/${n.id}`))}>Delete</button></p></>}
        </li>))}</ul>
      {d.notes.length === 0 ? <p className="empty">No notes yet.</p> : null}
    </section>
  );
}

function Formulas() {
  const [d, err, reload] = useLoad(() => get<any>("/me/formulas"), []);
  const [f, setF] = useState({ subject: "PHYSICS", title: "", latex: "", note: "" }); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading formulas" />;
  const by: Record<string, any[]> = {}; for (const x of d.formulas) (by[x.subject] ??= []).push(x);
  return (
    <section aria-labelledby="fm"><h2 id="fm">Formula notebook</h2>
      <p className="small muted">Copy a lesson's equations with “Copy formulas” on the lesson, or add your own.</p>
      {Object.keys(by).length === 0 ? <p className="empty">No formulas yet.</p> : SUBJECTS.filter(([s]) => by[s]).map(([s, name]) => (
        <div key={s}><h3>{name}</h3><ul className="list">{by[s].map((x) => (
          <li key={x.id}><span><span className="title">{x.title}</span><MathBlock latex={x.latex} />{x.note ? <span className="small muted">{x.note}</span> : null}
            {x.sourceLessonId ? <><br /><Link to={`/lessons/${x.sourceLessonId}`}>From the lesson</Link></> : null}</span>
            <button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/me/formulas/${x.id}`))}>Remove</button></li>))}</ul></div>))}
      <details><summary>Add a formula</summary>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/me/formulas", { ...f, note: f.note || null }); setF({ ...f, title: "", latex: "", note: "" }); }); }}>
          <SelectField label="Subject" value={f.subject} onChange={(v) => setF({ ...f, subject: v })} options={SUBJECTS} />
          <TextField label="Name" value={f.title} onChange={(v) => setF({ ...f, title: v })} maxLength={120} />
          <TextField label="Formula (LaTeX)" hint="For example: v^2 = u^2 + 2as" value={f.latex} onChange={(v) => setF({ ...f, latex: v })} maxLength={1000} />
          {f.latex ? <MathBlock latex={f.latex} /> : null}
          <TextField label="Note (optional)" value={f.note} onChange={(v) => setF({ ...f, note: v })} maxLength={1000} />
          <button className="btn" disabled={busy || !f.title.trim() || !f.latex.trim()}>Add</button></form></details>
      <ErrorNote error={aerr} />
    </section>
  );
}

function Search() {
  const [q, setQ] = useState(""); const [r, setR] = useState<any>(null); const [act, err, busy] = useAct();
  return (
    <section aria-labelledby="sr"><h2 id="sr">Search lessons, questions and your notes</h2>
      <form role="search" onSubmit={(e) => { e.preventDefault(); act(async () => setR(await get(`/me/search?q=${encodeURIComponent(q)}`))); }} className="row">
        <TextField label="Search for" value={q} onChange={setQ} maxLength={100} width="20rem" /><button className="btn" disabled={busy || q.trim().length < 2}>Search</button></form>
      <ErrorNote error={err} />
      {r ? <div aria-live="polite">
        <Group title="Lessons" items={r.lessons} render={(x: any) => <Link to={`/lessons/${x.id}`}>{x.title}</Link>} />
        <Group title="Questions" items={r.questions} render={(x: any) => <Link to={`/practice?q=${encodeURIComponent(x.id)}`}>{x.excerpt}</Link>} />
        <Group title="Your notes" items={r.notes} render={(x: any) => <>{x.excerpt}{x.itemId ? <> · <Link to={itemLink(x.itemType, x.itemId)}>open</Link></> : null}</>} />
        <Group title="Your formulas" items={r.formulas} render={(x: any) => <>{x.title}: <code>{x.latex}</code></>} />
      </div> : null}
    </section>
  );
}
function Group({ title, items, render }: { title: string; items: any[]; render(x: any): React.ReactNode }) {
  return <><h3>{title} ({items.length})</h3>{items.length ? <ul className="list">{items.map((x, i) => <li key={i}><span>{render(x)}</span></li>)}</ul> : <p className="small muted">None found.</p>}</>;
}

function Timer({ enabled }: { enabled: boolean }) {
  const [d, err, reload] = useLoad(() => get<any>("/me/study-sessions"), []);
  const [form, setForm] = useState({ mode: "POMODORO", plannedMinutes: "25", topic: "" }); const [end, setEnd] = useState({ focus: "", intr: "0" }); const [res, setRes] = useState<any>(null);
  const [now, setNow] = useState(Date.now()); const [act, aerr, busy] = useAct(reload);
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t); }, []);
  if (!enabled) return <p className="notice">Your institute has switched the study timer off.</p>;
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading sessions" />;
  const run = (d.sessions as any[]).find((s) => s.running);
  const left = run ? Math.max(0, run.plannedMinutes * 60 - Math.floor((now - Date.parse(run.startedAt)) / 1000)) : 0;
  return (
    <section aria-labelledby="tm"><h2 id="tm">Study timer</h2>
      <p>This week: <strong>{d.weekFocusMinutes}</strong> focused minutes over {d.weekSessions} session(s).</p>
      {run ? <div className="card">
        <p className="timer" aria-live="off" role="timer">{Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")}</p>
        <p className="small muted">{run.mode === "POMODORO" ? "Pomodoro" : "Focus"}{run.topic ? ` · ${run.topic}` : ""}. {left === 0 ? "Time's up: take a short break." : ""}</p>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => setRes(await post(`/me/study-sessions/${run.id}/end`, { focusMinutes: Number(end.focus), interruptions: Number(end.intr) }))); }}>
          <TextField label="Minutes you really focused" hint="Be honest; it can't be more than the time that passed." value={end.focus} onChange={(v) => setEnd({ ...end, focus: v.replace(/\D/g, "") })} width="7rem" />
          <TextField label="Interruptions" value={end.intr} onChange={(v) => setEnd({ ...end, intr: v.replace(/\D/g, "") })} width="7rem" />
          <button className="btn" disabled={busy || end.focus === ""}>End session</button></form></div>
      : <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { setRes(null); await post("/me/study-sessions", { mode: form.mode, plannedMinutes: Number(form.plannedMinutes), topic: form.topic || null }); }); }}>
        <SelectField label="Kind" value={form.mode} onChange={(v) => setForm({ ...form, mode: v, plannedMinutes: v === "POMODORO" ? "25" : form.plannedMinutes })} options={[["POMODORO", "Pomodoro (25 minutes)"], ["FOCUS", "Focus block"]]} />
        <TextField label="Minutes (5-180)" value={form.plannedMinutes} onChange={(v) => setForm({ ...form, plannedMinutes: v.replace(/\D/g, "") })} width="7rem" />
        <TextField label="Topic (optional)" value={form.topic} onChange={(v) => setForm({ ...form, topic: v })} maxLength={120} />
        <button className="btn" disabled={busy || Number(form.plannedMinutes) < 5 || Number(form.plannedMinutes) > 180}>Start</button></form>}
      {res ? <p className="notice ok" role="status">Recorded {res.focusMinutes} focused minute(s){res.capped ? " (limited to the time that actually passed)" : ""}.</p> : null}
      <ErrorNote error={aerr} />
      <h3>Recent sessions</h3>
      <ul className="list">{(d.sessions as any[]).filter((s) => !s.running).map((s) => <li key={s.id}><span>{when(s.startedAt)}{s.topic ? ` · ${s.topic}` : ""}</span><span>{s.focusMinutes} of {s.plannedMinutes} min · {s.interruptions} interruption(s)</span></li>)}</ul>
    </section>
  );
}

function Pyq() {
  const [exam, setExam] = useState(""); const [d, err] = useLoad(() => get<any>(`/me/pyq${exam ? `?exam=${exam}` : ""}`), [exam]);
  return (
    <section aria-labelledby="py"><h2 id="py">Previous-year questions</h2>
      <SelectField label="Exam" value={exam} onChange={setExam} options={[["", "All exams"], ["NEET_UG", "NEET-UG"], ["JEE_MAIN_P1", "JEE Main"], ["JEE_ADVANCED", "JEE Advanced"]]} />
      {err ? <ErrorNote error={err} /> : !d ? <Loading what="Loading" /> : <>
        <p className="small muted">{d.note}</p>
        {d.questions.length === 0 ? <p className="empty">None available yet.</p> : <ul className="list">{d.questions.map((q: any) => <li key={q.questionId}><span>{q.label} · {SUBJECT_NAME[q.subject] ?? q.subject}</span><Link className="btn quiet" to={`/practice?q=${encodeURIComponent(q.questionId)}`}>Practise</Link></li>)}</ul>}</>}
    </section>
  );
}

function Milestones() {
  const [d, err] = useLoad(() => get<any>("/me/milestones"), []);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  return (
    <section aria-labelledby="ms"><h2 id="ms">Milestones</h2><p className="small muted">{d.note}</p>
      <ul className="list">{d.milestones.map((m: any) => <li key={m.key}><span>{m.achieved ? "✓ " : ""}{m.label}</span>
        <span><progress max={m.goal} value={m.progress} aria-label={`${m.label}: ${m.progress} of ${m.goal}`} /> {m.progress} / {m.goal}</span></li>)}</ul>
    </section>
  );
}

function Calibration() {
  const [d, err] = useLoad(() => get<any>("/me/calibration"), []);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  return <section aria-labelledby="cb"><h2 id="cb">How sure you were, and how often you were right</h2>
    <p className="small muted">Last {d.windowDays} days of practice and tests. A level needs at least {d.minAnswersPerLevel} answers before anything is suggested.</p>
    <CalibrationTable levels={d.levels} caption="Confidence and accuracy" /></section>;
}

function Board() {
  const [d, err, reload] = useLoad(() => get<any>("/leaderboard"), []);
  const [alias, setAlias] = useState(""); const [agree, setAgree] = useState(false); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  return (
    <section aria-labelledby="eb"><h2 id="eb">Weekly effort board</h2><p className="small muted">{d.note}</p>
      {d.optedIn ? <p>You appear as <strong>{d.myAlias}</strong>. <button className="btn quiet" disabled={busy} onClick={() => act(() => put("/me/leaderboard", { optIn: false }))}>Leave the board</button></p>
        : <form className="card" onSubmit={(e) => { e.preventDefault(); act(() => put("/me/leaderboard", { optIn: true, alias })); }}>
          <TextField label="Alias" hint="Not your real name: 3-24 letters, digits, spaces, - or _." value={alias} onChange={setAlias} maxLength={24} />
          <Check label="I understand others in my institute will see my alias and weekly effort (not marks)." checked={agree} onChange={setAgree} />
          <button className="btn" disabled={busy || !agree || alias.trim().length < 3}>Join</button></form>}
      <ErrorNote error={aerr} />
      {d.hidden ? <p className="notice">{d.hidden}</p> : (
        <div className="table-wrap"><table><caption>This week</caption><thead><tr><th scope="col">Alias</th><th scope="col">Questions attempted</th><th scope="col">Focused minutes</th></tr></thead>
          <tbody>{d.rows.map((r: any) => <tr key={r.alias}><th scope="row">{r.alias}</th><td>{r.questionsAttempted}</td><td>{r.focusMinutes}</td></tr>)}</tbody></table></div>)}
    </section>
  );
}
