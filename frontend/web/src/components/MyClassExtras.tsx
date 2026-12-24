import { useState } from "react";
import { del, get, post } from "../api";
import { ErrorNote, Loading, useLoad } from "./ui";
import { TextField, day, useAct, when } from "./kit";
import { tx } from "../i18n";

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
    <section aria-labelledby="omr-h" className="card"><h2 id="omr-h">{tx("myclass.checkYourPaperAnswers")}</h2>
      <p className="small muted">{tx("myclass.yourTeacherTypedTheseIn")}</p>
      {pending.map((e: any) => <div key={e.id}><h3>{e.test}</h3><p className="small muted">{tx("myclass.enteredBy")}{" "}{e.enteredBy}</p>
        <ol>{Object.entries(e.answers).map(([q, a]) => <li key={q}><code className="small">{q}</code>: <strong>{show(a)}</strong></li>)}</ol>
        <div className="row"><button className="btn" disabled={busy} onClick={() => act(() => post(`/me/omr/${e.id}/confirm`, {}))}>{tx("myclass.theseMatchMySheet")}</button></div>
        <TextField label={tx("myclass.orDescribeWhatIsWrong")} value={note[e.id] ?? ""} onChange={(v) => setNote({ ...note, [e.id]: v })} maxLength={500} />
        <button className="btn quiet" disabled={busy || (note[e.id] ?? "").trim().length < 5} onClick={() => act(() => post(`/me/omr/${e.id}/dispute`, { note: note[e.id] }))}>{tx("myclass.sendBackToTheTeacher")}</button></div>)}
      <ErrorNote error={aerr} />
    </section>
  );
}

function OfficeHoursFor({ cls }: { cls: { id: string; name: string } }) {
  const [d, err, reload] = useLoad(() => get<any>(`/classes/${cls.id}/office-hours`), [cls.id]); const [topic, setTopic] = useState(""); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("myclass.loadingOfficeHours")} />;
  const open = d.slots.filter((s: any) => !s.cancelled);
  if (open.length === 0) return null;
  return (
    <section aria-labelledby={`oh-${cls.id}`}><h2 id={`oh-${cls.id}`}>{tx("myclass.officeHours")}{" "}{cls.name}</h2>
      <TextField label={tx("myclass.whatWouldYouLikeHelp")} value={topic} onChange={setTopic} maxLength={300} />
      <ul className="list">{open.map((s: any) => <li key={s.id}><span>{when(s.startsAt)}, {s.minutes} {tx("myclass.min")}{" "}{s.place}<br /><span className="small muted">{s.teacher} · {s.capacity - s.booked} {tx("myclass.placeSLeft")}</span></span>
        {s.bookedByMe ? <button className="btn quiet" disabled={busy} onClick={() => act(() => del(`/office-hours/${s.id}/book`))}>{tx("myclass.cancelMyBooking")}</button>
          : <button className="btn" disabled={busy || s.booked >= s.capacity} onClick={() => act(() => post(`/office-hours/${s.id}/book`, { topic: topic || null }))}>{s.booked >= s.capacity ? tx("myclass.full") : tx("myclass.book")}</button>}</li>)}</ul>
      <ErrorNote error={aerr} />
    </section>
  );
}

function MyTopicPlan() {
  const [d] = useLoad(() => get<any>("/me/topic-plan"), []);
  if (!d) return null; const withWeeks = d.classes.filter((c: any) => c.weeks.length);
  if (withWeeks.length === 0) return null;
  return <section aria-labelledby="tp-h"><h2 id="tp-h">{tx("myclass.whatYourClassesCover")}</h2>{withWeeks.map((c: any) => <div key={c.classId}><h3>{c.className}</h3>
    <ul className="list">{c.weeks.map((w: any, i: number) => <li key={i}><span>{tx("myclass.weekOf")}{" "}{day(w.weekStart)}: {w.conceptTitle}{w.note ? <span className="small muted"> · {w.note}</span> : null}</span></li>)}</ul></div>)}</section>;
}

function MyRubricScores() {
  const [d] = useLoad(() => get<any>("/me/rubric-scores"), []);
  if (!d || d.scores.length === 0) return null;
  return <section aria-labelledby="rs-h"><h2 id="rs-h">{tx("myclass.feedbackOnYourWork")}</h2><ul className="list">{d.scores.map((s: any) => <li key={s.id} style={{ display: "block" }}>
    <p className="title" style={{ margin: 0 }}>{s.workTitle}: {s.total} / {s.maxPoints}</p>
    <p className="small">{Object.entries(s.scores).map(([k, v]) => `${k}: ${v}`).join(" · ")}</p>
    {s.feedback ? <p style={{ whiteSpace: "pre-wrap" }}>{s.feedback}</p> : null}<p className="small muted">{s.scoredBy} · {when(s.at)}</p></li>)}</ul></section>;
}
