import { useState } from "react";
import { del, get, post } from "../api";
import { ErrorNote, Loading, useLoad } from "./ui";
import { TextField, day, useAct, when } from "./kit";

/** Student side of classes: paper answers to confirm, office hours, the class topic plan and rubric feedback. */
export function MyClassExtras({ classes }: { classes: { id: string; name: string }[] }) {
  return <><OmrToConfirm />{classes.map((c) => <OfficeHoursFor key={c.id} cls={c} />)}<MyTopicPlan /><MyRubricScores /></>;
}

function OmrToConfirm() {
  const [d, err, reload] = useLoad(() => get<any>("/me/omr"), []); const [note, setNote] = useState<Record<string, string>>({}); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return null;
  const pending = d.entries.filter((e: any) => e.status === "PENDING_STUDENT");
  if (pending.length === 0) return null;
  const show = (a: any) => ("value" in a ? a.value : (a.selected ?? []).join(", "));
  return (
    <section aria-labelledby="omr-h" className="card"><h2 id="omr-h">Check your paper answers</h2>
      <p className="small muted">Your teacher typed these in from your answer sheet. Confirm only if they match what you wrote; otherwise tell them what is wrong.</p>
      {pending.map((e: any) => <div key={e.id}><h3>{e.test}</h3><p className="small muted">Entered by {e.enteredBy}</p>
        <ol>{Object.entries(e.answers).map(([q, a]) => <li key={q}><code className="small">{q}</code>: <strong>{show(a)}</strong></li>)}</ol>
        <div className="row"><button className="btn" disabled={busy} onClick={() => act(() => post(`/me/omr/${e.id}/confirm`, {}))}>These match my sheet</button></div>
        <TextField label="Or describe what is wrong (at least 5 characters)" value={note[e.id] ?? ""} onChange={(v) => setNote({ ...note, [e.id]: v })} maxLength={500} />
        <button className="btn quiet" disabled={busy || (note[e.id] ?? "").trim().length < 5} onClick={() => act(() => post(`/me/omr/${e.id}/dispute`, { note: note[e.id] }))}>Send back to the teacher</button></div>)}
      <ErrorNote error={aerr} />
    </section>
  );
}

function OfficeHoursFor({ cls }: { cls: { id: string; name: string } }) {
  const [d, err, reload] = useLoad(() => get<any>(`/classes/${cls.id}/office-hours`), [cls.id]); const [topic, setTopic] = useState(""); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading office hours" />;
  const open = d.slots.filter((s: any) => !s.cancelled);
  if (open.length === 0) return null;
  return (
    <section aria-labelledby={`oh-${cls.id}`}><h2 id={`oh-${cls.id}`}>Office hours: {cls.name}</h2>
      <TextField label="What would you like help with? (optional)" value={topic} onChange={setTopic} maxLength={300} />
      <ul className="list">{open.map((s: any) => <li key={s.id}><span>{when(s.startsAt)}, {s.minutes} min · {s.place}<br /><span className="small muted">{s.teacher} · {s.capacity - s.booked} place(s) left</span></span>
        {s.bookedByMe ? <button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/office-hours/${s.id}/book`))}>Cancel my booking</button>
          : <button className="btn" disabled={busy || s.booked >= s.capacity} onClick={() => act(() => post(`/office-hours/${s.id}/book`, { topic: topic || null }))}>{s.booked >= s.capacity ? "Full" : "Book"}</button>}</li>)}</ul>
      <ErrorNote error={aerr} />
    </section>
  );
}

function MyTopicPlan() {
  const [d] = useLoad(() => get<any>("/me/topic-plan"), []);
  if (!d) return null; const withWeeks = d.classes.filter((c: any) => c.weeks.length);
  if (withWeeks.length === 0) return null;
  return <section aria-labelledby="tp-h"><h2 id="tp-h">What your classes cover</h2>{withWeeks.map((c: any) => <div key={c.classId}><h3>{c.className}</h3>
    <ul className="list">{c.weeks.map((w: any, i: number) => <li key={i}><span>Week of {day(w.weekStart)}: {w.conceptTitle}{w.note ? <span className="small muted"> · {w.note}</span> : null}</span></li>)}</ul></div>)}</section>;
}

function MyRubricScores() {
  const [d] = useLoad(() => get<any>("/me/rubric-scores"), []);
  if (!d || d.scores.length === 0) return null;
  return <section aria-labelledby="rs-h"><h2 id="rs-h">Feedback on your work</h2><ul className="list">{d.scores.map((s: any) => <li key={s.id} style={{ display: "block" }}>
    <p className="title" style={{ margin: 0 }}>{s.workTitle}: {s.total} / {s.maxPoints}</p>
    <p className="small">{Object.entries(s.scores).map(([k, v]) => `${k}: ${v}`).join(" · ")}</p>
    {s.feedback ? <p style={{ whiteSpace: "pre-wrap" }}>{s.feedback}</p> : null}<p className="small muted">{s.scoredBy} · {when(s.at)}</p></li>)}</ul></section>;
}
