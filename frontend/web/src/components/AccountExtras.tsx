import { useState } from "react";
import { get, put } from "../api";
import { ErrorNote, Loading, useLoad } from "./ui";
import { Check, TextField, useAct } from "./kit";

/** Students choose what approved parents can see [PAR-02]. */
export function SharingSettings() {
  const [d, err, reload] = useLoad(() => get<any>("/me/sharing"), []); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  const set = (k: string, v: boolean) => act(() => put("/me/sharing", { progress: d.progress, tests: d.tests, attendance: d.attendance, studyTime: d.studyTime, [k]: v }));
  return (
    <section aria-labelledby="sh-h"><h2 id="sh-h">What your parents can see</h2>
      <p className="small muted">{d.note}</p>
      <Check label="Practice and lesson progress" checked={d.progress} onChange={(v) => set("progress", v)} />
      <Check label="Test marks" checked={d.tests} onChange={(v) => set("tests", v)} />
      <Check label="Class attendance" checked={d.attendance} onChange={(v) => set("attendance", v)} />
      <Check label="Time on the study timer" checked={d.studyTime} onChange={(v) => set("studyTime", v)} />
      {busy ? <p className="small" role="status">Saving…</p> : null}<ErrorNote error={aerr} />
    </section>
  );
}

/** Phone number and how notifications reach the person [NOT-01]. */
export function ChannelSettings({ student }: { student: boolean }) {
  const [d, err, reload] = useLoad(() => get<any>("/me/notification-prefs"), []); const [phone, setPhone] = useState(""); const [act, aerr, busy] = useAct(reload); const [msg, setMsg] = useState("");
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  const save = (patch: Record<string, boolean>) => act(() => put("/me/notification-prefs", { ...d, ...patch }));
  return (
    <section aria-labelledby="ch-h"><h2 id="ch-h">Notifications</h2>
      <Check label="Revision reminders" checked={d.revisionDue} onChange={(v) => save({ revisionDue: v })} />
      <Check label="Test windows opening and closing" checked={d.testWindow} onChange={(v) => save({ testWindow: v })} />
      <Check label="Updates on problems I reported" checked={d.contentReports} onChange={(v) => save({ contentReports: v })} />
      {!student ? <Check label="Weekly summary about my child" checked={d.weeklySummary} onChange={(v) => save({ weeklySummary: v })} /> : null}
      <Check label="Also by email" checked={d.emailEnabled} onChange={(v) => save({ emailEnabled: v })} />
      <Check label="Also by SMS (needs a phone number below)" checked={d.smsEnabled} onChange={(v) => save({ smsEnabled: v })} />
      <form className="row" onSubmit={(e) => { e.preventDefault(); act(async () => { const r = await put<any>("/me/phone", { phone }); setMsg(r.phoneSet ? "Phone number saved." : "Phone number removed; SMS is off."); setPhone(""); }); }}>
        <TextField label="Phone number for SMS" hint="International form, for example +91 98765 43210. Leave empty and save to remove it." value={phone} onChange={setPhone} type="tel" maxLength={20} width="14rem" />
        <button className="btn quiet" disabled={busy}>Save number</button></form>
      {msg ? <p className="small" role="status">{msg}</p> : null}
      <p className="small muted">Your number is used only for these notifications and is never shown to other people.</p>
      <ErrorNote error={aerr} />
    </section>
  );
}

/** The last 7 days for one child, limited to what the child shares. */
export function WeeklySummary({ id }: { id: string }) {
  const [w, err] = useLoad(() => get<any>(`/parent/children/${id}/weekly`), [id]);
  if (err) return <ErrorNote error={err} />; if (!w) return <Loading what="Loading this week" />;
  const NS: Record<string, string> = { progress: "practice and lessons", tests: "test marks", attendance: "attendance", studyTime: "study time" };
  return (
    <section aria-labelledby="wk-h"><h3 id="wk-h">This week ({w.from} to {w.to})</h3>
      <ul>
        {w.practice ? <li>{w.practice.answered} practice answers{w.practice.accuracyPercent !== null ? `, ${w.practice.accuracyPercent}% correct` : ""}; {w.lessonsRead} lesson(s) read</li> : null}
        {w.tests ? <li>{w.tests.length ? w.tests.map((t: any) => `${t.title}: ${t.score} / ${t.max}`).join("; ") : "No tests"}</li> : null}
        {w.attendance ? <li>Attended {w.attendance.present} of {w.attendance.sessions} class session(s)</li> : null}
        {w.focusMinutes !== undefined ? <li>{w.focusMinutes} focused minutes on the study timer</li> : null}
      </ul>
      {w.notShared.length ? <p className="small muted">{w.name} has chosen not to share: {w.notShared.map((k: string) => NS[k] ?? k).join(", ")}.</p> : null}
      <p className="small muted">{w.note}</p>
    </section>
  );
}
