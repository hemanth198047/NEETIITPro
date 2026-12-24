import { useState } from "react";
import { get, put } from "../api";
import { ErrorNote, Loading, useLoad } from "./ui";
import { Check, TextField, useAct } from "./kit";
import { tx } from "../i18n";

/** Students choose what approved parents can see [PAR-02]. */
export function SharingSettings() {
  const [d, err, reload] = useLoad(() => get<any>("/me/sharing"), []); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("accx.loading")} />;
  const set = (k: string, v: boolean) => act(() => put("/me/sharing", { progress: d.progress, tests: d.tests, attendance: d.attendance, studyTime: d.studyTime, [k]: v }));
  return (
    <section aria-labelledby="sh-h"><h2 id="sh-h">{tx("accx.whatYourParentsCanSee")}</h2>
      <p className="small muted">{d.note}</p>
      <Check label={tx("accx.practiceAndLessonProgress")} checked={d.progress} onChange={(v) => set("progress", v)} />
      <Check label={tx("accx.testMarks")} checked={d.tests} onChange={(v) => set("tests", v)} />
      <Check label={tx("accx.classAttendance")} checked={d.attendance} onChange={(v) => set("attendance", v)} />
      <Check label={tx("accx.timeOnTheStudyTimer")} checked={d.studyTime} onChange={(v) => set("studyTime", v)} />
      {busy ? <p className="small" role="status">{tx("accx.saving")}</p> : null}<ErrorNote error={aerr} />
    </section>
  );
}

/** Phone number and how notifications reach the person [NOT-01]. */
export function ChannelSettings({ student }: { student: boolean }) {
  const [d, err, reload] = useLoad(() => get<any>("/me/notification-prefs"), []); const [phone, setPhone] = useState(""); const [act, aerr, busy] = useAct(reload); const [msg, setMsg] = useState("");
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("accx.loading")} />;
  const save = (patch: Record<string, boolean>) => act(() => put("/me/notification-prefs", { ...d, ...patch }));
  return (
    <section aria-labelledby="ch-h"><h2 id="ch-h">{tx("accx.notifications")}</h2>
      <Check label={tx("accx.revisionReminders")} checked={d.revisionDue} onChange={(v) => save({ revisionDue: v })} />
      <Check label={tx("accx.testWindowsOpeningAndClosing")} checked={d.testWindow} onChange={(v) => save({ testWindow: v })} />
      <Check label={tx("accx.updatesOnProblemsIReported")} checked={d.contentReports} onChange={(v) => save({ contentReports: v })} />
      {!student ? <Check label={tx("accx.weeklySummaryAboutMyChild")} checked={d.weeklySummary} onChange={(v) => save({ weeklySummary: v })} /> : null}
      <Check label={tx("accx.alsoByEmail")} checked={d.emailEnabled} onChange={(v) => save({ emailEnabled: v })} />
      <Check label={tx("accx.alsoBySmsNeedsA")} checked={d.smsEnabled} onChange={(v) => save({ smsEnabled: v })} />
      <form className="row" onSubmit={(e) => { e.preventDefault(); act(async () => { const r = await put<any>("/me/phone", { phone }); setMsg(r.phoneSet ? "Phone number saved." : "Phone number removed; SMS is off."); setPhone(""); }); }}>
        <TextField label={tx("accx.phoneNumberForSms")} hint={tx("accx.internationalFormForExampleLeave")} value={phone} onChange={setPhone} type="tel" maxLength={20} width="14rem" />
        <button className="btn quiet" disabled={busy}>{tx("accx.saveNumber")}</button></form>
      {msg ? <p className="small" role="status">{msg}</p> : null}
      <p className="small muted">{tx("accx.yourNumberIsUsedOnly")}</p>
      <ErrorNote error={aerr} />
    </section>
  );
}

/** The last 7 days for one child, limited to what the child shares. */
export function WeeklySummary({ id }: { id: string }) {
  const [w, err] = useLoad(() => get<any>(`/parent/children/${id}/weekly`), [id]);
  if (err) return <ErrorNote error={err} />; if (!w) return <Loading what={tx("accx.loadingThisWeek")} />;
  const NS: Record<string, string> = { progress: "practice and lessons", tests: "test marks", attendance: "attendance", studyTime: "study time" };
  return (
    <section aria-labelledby="wk-h"><h3 id="wk-h">{tx("accx.thisWeek")}{w.from} {tx("accx.to")}{" "}{w.to})</h3>
      <ul>
        {w.practice ? <li>{w.practice.answered} {tx("accx.practiceAnswers")}{w.practice.accuracyPercent !== null ? `, ${w.practice.accuracyPercent}% correct` : ""}; {w.lessonsRead} {tx("accx.lessonSRead")}</li> : null}
        {w.tests ? <li>{w.tests.length ? w.tests.map((t: any) => `${t.title}: ${t.score} / ${t.max}`).join("; ") : tx("accx.noTests")}</li> : null}
        {w.attendance ? <li>{tx("accx.attended")}{" "}{w.attendance.present} {tx("accx.of")}{" "}{w.attendance.sessions} {tx("accx.classSessionS")}</li> : null}
        {w.focusMinutes !== undefined ? <li>{w.focusMinutes} {tx("accx.focusedMinutesOnTheStudy")}</li> : null}
      </ul>
      {w.notShared.length ? <p className="small muted">{w.name} {tx("accx.hasChosenNotToShare")}{" "}{w.notShared.map((k: string) => NS[k] ?? k).join(", ")}.</p> : null}
      <p className="small muted">{w.note}</p>
    </section>
  );
}
