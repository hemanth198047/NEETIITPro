import { useId, useState } from "react";
import { MyClassExtras } from "../components/MyClassExtras";
import { api, get, post, put, SUBJECT_NAME } from "../api";
import { useAuth } from "../auth";
import { AiAdminCard, DoubtSuggest } from "../components/Ai";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { tx } from "../i18n";

const when = (s: string) => new Date(s).toLocaleString("en-IN", { timeZone: "Asia/Kolkata", dateStyle: "medium", timeStyle: "short" }) + " IST";
function Field({ label, value, onChange, area, type = "text", width = "30rem" }: { label: string; value: string; onChange(v: string): void; area?: boolean; type?: string; width?: string }) {
  const id = useId();
  return <div className="field"><label htmlFor={id}>{label}</label>{area ? <textarea id={id} rows={3} value={value} onChange={(e) => onChange(e.target.value)} style={{ maxWidth: width }} /> : <input id={id} type={type} value={value} onChange={(e) => onChange(e.target.value)} style={{ maxWidth: width }} />}</div>;
}
const toIso = (local: string) => new Date(local).toISOString();

// ------------------------------------------------------------------ forced password change
export function ChangePasswordPage({ onDone }: { onDone(): void }) {
  const [f, setF] = useState({ cur: "", next: "" }); const [err, setErr] = useState<unknown>();
  const save = async (e: React.FormEvent) => { e.preventDefault(); setErr(undefined); try { await post("/me/password", { currentPassword: f.cur, newPassword: f.next }); onDone(); } catch (x) { setErr(x); } };
  return (
    <main className="page" style={{ padding: "2rem" }} id="main"><h1>{tx("inst.chooseANewPassword")}</h1>
      <p className="lede">{tx("inst.youSignedInWithA")}</p>
      <form onSubmit={save}><Field label={tx("inst.temporaryPassword")} type="password" value={f.cur} onChange={(v) => setF({ ...f, cur: v })} /><Field label={tx("inst.newPassword")} type="password" value={f.next} onChange={(v) => setF({ ...f, next: v })} />
        <button className="btn" disabled={!f.cur || !f.next}>{tx("inst.savePassword")}</button></form><ErrorNote error={err} /></main>
  );
}

// ------------------------------------------------------------------ doubts
function Thread({ id, onBack, role }: { id: string; onBack(): void; role: "student" | "staff" | "admin" }) {
  const [t, e, reload] = useLoad(() => get<any>(`/doubts/${id}`), [id]);
  const [body, setBody] = useState(""); const [file, setFile] = useState<{ contentType: string; dataBase64: string } | null>(null); const [err, setErr] = useState<unknown>(); const [photos, setPhotos] = useState<Record<string, string>>({});
  const [photoText, setPhotoText] = useState<Record<string, string>>({});
  const act = async (fn: () => Promise<unknown>) => { setErr(undefined); try { await fn(); reload(); } catch (x) { setErr(x); } };
  const pick = (f?: File) => { if (!f) return setFile(null); const r = new FileReader(); r.onload = () => setFile({ contentType: f.type, dataBase64: String(r.result).split(",")[1] }); r.readAsDataURL(f); };
  const show = async (aid: string) => { const d = await get<any>(`/doubts/attachments/${aid}`); setPhotos((p) => ({ ...p, [aid]: `data:${d.contentType};base64,${d.dataBase64}` })); };
  if (e) return <ErrorNote error={e} />;
  if (!t) return <Loading />;
  return (
    <section aria-labelledby="th-h"><button className="btn quiet" onClick={onBack}>{tx("inst.backToTheList")}</button>
      <h2 id="th-h">{t.title}</h2>
      <p className="small muted">{SUBJECT_NAME[t.subject]} · {t.status === "OPEN" ? tx("inst.waitingForAnAnswer") : t.status === "ANSWERED" ? tx("inst.answered") : t.status === "ESCALATED" ? tx("inst.escalatedToTheInstituteAdmin") : tx("inst.resolved")}{t.assignedTo ? ` · ${t.assignedTo}` : (" " + tx("inst.inTheSubjectQueue"))}{t.student ? ` · from ${t.student}` : ""} {tx("inst.replyExpectedBy")}{" "}{when(t.dueAt)}</p>
      <ErrorNote error={err} />
      <ul className="list">{t.messages.map((m: any) => (
        <li key={m.id} style={{ display: "block" }}><div className="small muted">{m.authorRole === "STAFF" ? tx("inst.teacher") : tx("inst.student")}: {m.author}, {when(m.at)}{m.reported ? (" " + tx("inst.reported")) : ""}</div>
          <p style={{ margin: ".25rem 0", whiteSpace: "pre-wrap" }}>{m.body}</p>
          {m.attachments.map((a: any) => <div key={a.id}>
            {photos[a.id] ? <img src={photos[a.id]} alt={tx("inst.photoAttachedToThisMessage")} style={{ maxWidth: "20rem", border: "1px solid var(--rule)" }} /> : <button className="btn quiet" onClick={() => show(a.id)}>{tx("inst.showPhoto")}{Math.round(a.bytes / 1024)} {tx("inst.kb")}</button>}
            {role !== "student" ? (photoText[a.id] ? <div className="notice small"><p><strong>{tx("inst.machineReadText")}</strong> {tx("inst.checkItAgainstThePhoto")}{" "}</p><pre style={{ whiteSpace: "pre-wrap", margin: 0 }}>{photoText[a.id]}</pre></div>
              : <button className="btn quiet" onClick={() => act(async () => { const r = await post<any>(`/doubts/attachments/${a.id}/read-text`); setPhotoText((x) => ({ ...x, [a.id]: r.text })); })}>{tx("inst.readTextFromPhoto")}</button>) : null}
          </div>)}
          {!m.hidden ? <div className="row"><button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/messages/${m.id}/report`))}>{tx("inst.reportThisMessage")}</button>
            {role === "admin" ? <button className="btn quiet" onClick={() => { const r = prompt("Why is this message being removed?"); if (r) act(() => post(`/doubts/${id}/messages/${m.id}/hide`, { reason: r })); }}>{tx("inst.removeMessage")}</button> : null}</div> : <div className="small muted">{m.hiddenReason ? `Removed: ${m.hiddenReason}` : null}</div>}
        </li>))}</ul>
      {t.status !== "RESOLVED" ? (
        <div>{role !== "student" ? <DoubtSuggest doubtId={id} onUse={(t) => setBody(t)} /> : null}<Field label={role === "student" ? "Your reply" : "Your answer"} area value={body} onChange={setBody} width="40rem" />
          <div className="field"><label htmlFor="ph">{tx("inst.attachAPhotoPngOr")}</label><input id="ph" type="file" accept="image/png,image/jpeg" onChange={(e) => pick(e.target.files?.[0])} /></div>
          <div className="row"><button className="btn" disabled={!body.trim()} onClick={() => act(async () => { await post(`/doubts/${id}/messages`, { body, attachment: file }); setBody(""); setFile(null); })}>{tx("inst.send")}</button>
            {role === "student" ? <button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/resolve`, {}))}>{tx("inst.markAsResolved")}</button> : null}
            {t.status !== "ESCALATED" ? <button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/escalate`))}>{tx("inst.escalate")}</button> : null}</div>
          {role === "student" ? <p className="hint-text">{tx("inst.youCanEscalateOnceA")}</p> : null}</div>
      ) : role === "student" ? <div className="row"><span className="small">{tx("inst.wasTheAnswerHelpful")}</span><button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/feedback`, { helpful: true }))}>{tx("inst.yes")}</button><button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/feedback`, { helpful: false }))}>{tx("inst.no")}</button></div> : null}
    </section>
  );
}

export function DoubtsPage() {
  const { has } = useAuth();
  const role = has("INSTITUTE_ADMIN") ? "admin" : has("TEACHER") ? "staff" : "student";
  const [list, e, reload] = useLoad(() => get<{ doubts: any[] }>("/doubts"), []);
  const [stats] = useLoad(() => (role === "admin" ? get<any>("/doubts/stats") : Promise.resolve(null)), [role]);
  const [open, setOpen] = useState<string | null>(null); const [err, setErr] = useState<unknown>(); const [msg, setMsg] = useState("");
  const [f, setF] = useState({ subject: "PHYSICS", title: "", body: "" }); const [file, setFile] = useState<{ contentType: string; dataBase64: string } | null>(null);
  const [subs, setSubs] = useState<string[]>([]);
  const pick = (x?: File) => { if (!x) return setFile(null); const r = new FileReader(); r.onload = () => setFile({ contentType: x.type, dataBase64: String(r.result).split(",")[1] }); r.readAsDataURL(x); };
  const ask = async (ev: React.FormEvent) => { ev.preventDefault(); setErr(undefined); try { const r = await post<any>("/doubts", { ...f, attachment: file }); setMsg(r.note); setF({ ...f, title: "", body: "" }); setFile(null); reload(); } catch (x) { setErr(x); } };
  if (open) return <div className="page"><h1>{tx("inst.doubts")}</h1><Thread id={open} role={role} onBack={() => { setOpen(null); reload(); }} /></div>;
  return (
    <div className="page"><h1>{tx("inst.doubts")}</h1>
      <p className="lede">{role === "student" ? tx("inst.askATeacherAboutAnything") : tx("inst.doubtsRoutedToYouOr")}</p>
      <ErrorNote error={e ?? err} />
      {stats ? <div className="stats"><div className="stat"><b>{stats.open}</b><span>{tx("inst.open")}</span></div><div className="stat"><b>{stats.overdue}</b><span>{tx("inst.overdue")}</span></div><div className="stat"><b>{stats.escalated}</b><span>{tx("inst.escalated")}</span></div><div className="stat"><b>{stats.unassigned}</b><span>{tx("inst.noTeacherYet")}</span></div><div className="stat"><b>{stats.reportedMessagesToReview}</b><span>{tx("inst.reportedMessages")}</span></div></div> : null}
      {role === "staff" ? <div className="field"><fieldset className="options"><legend>{tx("inst.subjectsYouAnswer")}</legend>{Object.entries(SUBJECT_NAME).map(([k, v]) => <label key={k} className="opt" style={{ maxWidth: "16rem" }}><input type="checkbox" checked={subs.includes(k)} onChange={() => { const n = subs.includes(k) ? subs.filter((x) => x !== k) : [...subs, k]; setSubs(n); put("/me/subjects", { subjects: n }).catch(setErr); }} /><span>{v}</span></label>)}</fieldset></div> : null}
      {!list ? <Loading /> : list.doubts.length === 0 ? <p className="empty">{tx("inst.noDoubtsYet")}</p> : (
        <ul className="list">{list.doubts.map((d) => <li key={d.id}><div><button className="btn quiet" onClick={() => setOpen(d.id)}>{d.title}</button><div className="small muted">{SUBJECT_NAME[d.subject]}{d.student ? ` · ${d.student}` : ""} · {d.messages} {tx("inst.messageS")}</div></div>
          <span className={"tag " + (d.overdue || d.status === "ESCALATED" ? "bad" : d.status === "RESOLVED" ? "ok" : "neutral")}>{d.overdue ? tx("inst.overdue") : d.status === "OPEN" ? tx("inst.open") : d.status === "ANSWERED" ? tx("inst.answered") : d.status === "ESCALATED" ? tx("inst.escalated") : tx("inst.resolved")}</span></li>)}</ul>)}
      {role === "student" ? (
        <form onSubmit={ask} aria-labelledby="ask-h"><h2 id="ask-h">{tx("inst.askANewDoubt")}</h2>
          <div className="field"><label htmlFor="ds">{tx("inst.subject")}</label><select id="ds" value={f.subject} onChange={(x) => setF({ ...f, subject: x.target.value })}>{Object.entries(SUBJECT_NAME).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
          <Field label={tx("inst.title")} value={f.title} onChange={(v) => setF({ ...f, title: v })} /><Field label={tx("inst.describeYourDoubt")} area value={f.body} onChange={(v) => setF({ ...f, body: v })} width="40rem" />
          <div className="field"><label htmlFor="dp">{tx("inst.photoOfYourWorkingOptional")}</label><input id="dp" type="file" accept="image/png,image/jpeg" onChange={(x) => pick(x.target.files?.[0])} /></div>
          <button className="btn" disabled={f.title.trim().length < 5 || f.body.trim().length < 10}>{tx("inst.sendDoubt")}</button>{msg ? <div className="notice ok" role="status" style={{ marginTop: ".75rem" }}><p>{msg}</p></div> : null}</form>) : null}
    </div>
  );
}

// ------------------------------------------------------------------ classes, sessions and attendance
function ClassPanel({ id, staff, onBack }: { id: string; staff: boolean; onBack(): void }) {
  const [c, e, reload] = useLoad(() => get<any>(`/classes/${id}`), [id]);
  const [s, e2, reloadS] = useLoad(() => get<{ sessions: any[] }>(`/classes/${id}/sessions`), [id]);
  const [emails, setEmails] = useState(""); const [res, setRes] = useState<any>(null); const [err, setErr] = useState<unknown>();
  const [ns, setNs] = useState({ title: "", starts: "", ends: "", url: "" }); const [marking, setMarking] = useState<any>(null);
  const act = async (fn: () => Promise<unknown>) => { setErr(undefined); try { await fn(); } catch (x) { setErr(x); } };
  if (e || e2) return <ErrorNote error={e ?? e2} />;
  if (!c || !s) return <Loading />;
  return (
    <section aria-labelledby="cl-h"><button className="btn quiet" onClick={onBack}>{tx("inst.backToClasses")}</button><h2 id="cl-h">{c.name}</h2>
      <p className="small muted">{tx("inst.teachers")}{" "}{c.teachers.join(", ") || tx("inst.noneYet")}{c.campus ? ` · ${c.campus}` : ""}</p><ErrorNote error={err} />
      <h3>{tx("inst.liveSessions")}</h3>
      <p className="small muted">{tx("inst.neetiitproDoesNotStreamVideo")}</p>
      {s.sessions.length === 0 ? <p className="empty">{tx("inst.noSessionsScheduled")}</p> : <ul className="list">{s.sessions.map((x) => <li key={x.id} style={{ display: "block" }}>
        <div className="title">{x.title} {x.status === "CANCELLED" ? <span className="tag bad">{tx("inst.cancelled")}</span> : null}</div><div className="small">{when(x.startsAt)} {tx("inst.to")}{" "}{when(x.endsAt)}</div>
        <div className="row">{x.joinUrl && x.status !== "CANCELLED" ? <a className="btn quiet" href={x.joinUrl} target="_blank" rel="noreferrer noopener">{tx("inst.openMeetingLink")}</a> : null}{x.replayUrl ? <a className="btn quiet" href={x.replayUrl} target="_blank" rel="noreferrer noopener">{tx("inst.watchReplay")}{x.captionsAvailable ? (" " + tx("inst.captions")) : ""}</a> : null}
          {staff && x.status !== "CANCELLED" ? <><button className="btn quiet" onClick={() => act(async () => setMarking({ ...(await get<any>(`/sessions/${x.id}/attendance`)), session: x }))}>{tx("inst.attendance")}</button>
            <button className="btn quiet" onClick={() => { const u = prompt("Replay link (https://)"); if (u) act(async () => { await put(`/sessions/${x.id}/replay`, { replayUrl: u, replayVisible: true, captionsAvailable: confirm("Does the replay have captions?") }); reloadS(); }); }}>{tx("inst.addReplay")}</button>
            <button className="btn quiet" onClick={() => act(async () => { await post(`/sessions/${x.id}/cancel`); reloadS(); })}>{tx("inst.cancel")}</button></> : null}</div></li>)}</ul>}
      {marking ? <section aria-labelledby="at-h"><h3 id="at-h">{tx("inst.attendanceB")}{" "}{marking.session.title}</h3>
        <div className="table-wrap"><table><thead><tr><th scope="col">{tx("inst.student")}</th><th scope="col">{tx("inst.status")}</th></tr></thead><tbody>{marking.students.map((st: any, i: number) => <tr key={st.studentId}><th scope="row">{st.student}</th><td>
          <label htmlFor={`as-${i}`} className="visually-hidden">{tx("inst.attendanceFor")}{" "}{st.student}</label><select id={`as-${i}`} value={st.status} onChange={(ev) => setMarking({ ...marking, students: marking.students.map((y: any, j: number) => (j === i ? { ...y, status: ev.target.value } : y)) })}>
            <option value="NOT_MARKED" disabled>{tx("inst.notMarked")}</option><option value="PRESENT">{tx("inst.present")}</option><option value="LATE">{tx("inst.late")}</option><option value="ABSENT">{tx("inst.absent")}</option><option value="EXCUSED">{tx("inst.excused")}</option></select></td></tr>)}</tbody></table></div>
        <button className="btn" onClick={() => act(async () => { await put(`/sessions/${marking.session.id}/attendance`, { records: marking.students.filter((y: any) => y.status !== "NOT_MARKED").map((y: any) => ({ studentId: y.studentId, status: y.status })) }); setMarking(null); })}>{tx("inst.saveAttendance")}</button></section> : null}
      {staff ? (
        <>
          <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { await post(`/classes/${id}/sessions`, { title: ns.title, startsAt: toIso(ns.starts), endsAt: toIso(ns.ends), joinUrl: ns.url || null }); setNs({ title: "", starts: "", ends: "", url: "" }); reloadS(); }); }}>
            <h3>{tx("inst.scheduleASession")}</h3><Field label={tx("inst.title")} value={ns.title} onChange={(v) => setNs({ ...ns, title: v })} />
            <div className="row"><Field label={tx("inst.startsYourDeviceSTime")} type="datetime-local" value={ns.starts} onChange={(v) => setNs({ ...ns, starts: v })} /><Field label={tx("inst.ends")} type="datetime-local" value={ns.ends} onChange={(v) => setNs({ ...ns, ends: v })} /></div>
            <Field label={tx("inst.meetingLinkHttpsOptional")} value={ns.url} onChange={(v) => setNs({ ...ns, url: v })} /><button className="btn" disabled={!ns.title || !ns.starts || !ns.ends}>{tx("inst.schedule")}</button></form>
          <h3>{tx("inst.students")}{c.students.length})</h3>
          <ul className="list">{c.students.map((st: any) => <li key={st.id}><span>{st.name} <span className="small muted">{st.email}</span></span><button className="btn quiet" aria-label={`Remove ${st.name} from this class`} onClick={() => act(async () => { await api("DELETE", `/classes/${id}/students/${st.id}`); reload(); })}>{tx("inst.remove")}</button></li>)}</ul>
          <Field label={tx("inst.addStudentsByEmailOne")} area value={emails} onChange={setEmails} />
          <button className="btn" disabled={!emails.trim()} onClick={() => act(async () => { setRes(await post(`/classes/${id}/students`, { emails: emails.split(/[\s,;]+/).filter(Boolean) })); setEmails(""); reload(); })}>{tx("inst.addToClass")}</button>
          {res ? <div className="notice" role="status" style={{ marginTop: ".5rem" }}><p>{res.added} {tx("inst.added")}{res.results.filter((r: any) => r.status === "NOT_FOUND").length ? ` Not found in your institute: ${res.results.filter((r: any) => r.status === "NOT_FOUND").map((r: any) => r.email).join(", ")}.` : ""}</p></div> : null}
        </>) : null}
    </section>
  );
}

export function ClassesPage() {
  const { has } = useAuth(); const staff = has("TEACHER") || has("INSTITUTE_ADMIN");
  const [list, e, reload] = useLoad(() => get<{ classes: any[] }>("/classes"), []);
  const [att] = useLoad(() => (has("STUDENT") ? get<any>("/me/attendance") : Promise.resolve(null)), []);
  const [open, setOpen] = useState<string | null>(null); const [name, setName] = useState(""); const [err, setErr] = useState<unknown>();
  if (open) return <div className="page"><h1>{tx("inst.classes")}</h1><ClassPanel id={open} staff={staff} onBack={() => { setOpen(null); reload(); }} /></div>;
  return (
    <div className="page"><h1>{tx("inst.classes")}</h1><ErrorNote error={e ?? err} />
      {!list ? <Loading /> : list.classes.length === 0 ? <p className="empty">{staff ? tx("inst.noClassesYetCreateOne") : tx("inst.youAreNotInA")}</p> : <ul className="list">{list.classes.map((c) => <li key={c.id}><div><button className="btn quiet" onClick={() => setOpen(c.id)}>{c.name}</button><div className="small muted">{c.students} {tx("inst.studentS")}{c.campus ? ` · ${c.campus}` : ""}</div></div></li>)}</ul>}
      {staff ? <form onSubmit={async (ev) => { ev.preventDefault(); setErr(undefined); try { await post("/classes", { name }); setName(""); reload(); } catch (x) { setErr(x); } }}><h2>{tx("inst.createAClass")}</h2><Field label={tx("inst.className")} value={name} onChange={setName} width="20rem" /><button className="btn" disabled={name.trim().length < 2}>{tx("inst.createClass")}</button></form> : null}
      {has("STUDENT") && list ? <MyClassExtras classes={list.classes} /> : null}
      {att ? <section aria-labelledby="ma-h"><h2 id="ma-h">{tx("inst.myAttendance")}</h2><p>{att.attendedPercent ? `You attended ${att.attendedPercent} of counted sessions.` : `${att.sessionsMarked} session(s) marked so far.`} <span className="small muted">{att.note}</span></p></section> : null}
    </div>
  );
}

// ------------------------------------------------------------------ meetings
export function MeetingsPage() {
  const { has } = useAuth();
  const [d, e, reload] = useLoad(() => get<{ meetings: any[] }>("/meetings"), []);
  const [f, setF] = useState({ studentId: "", teacherId: "", topic: "" }); const [err, setErr] = useState<unknown>();
  const act = async (fn: () => Promise<unknown>) => { setErr(undefined); try { await fn(); reload(); } catch (x) { setErr(x); } };
  const STATE: Record<string, string> = { REQUESTED: "Waiting for the teacher to suggest a time", PROPOSED: "A time was suggested", CONFIRMED: "Confirmed", DECLINED: "Declined", CANCELLED: "Cancelled", COMPLETED: "Done" };
  return (
    <div className="page"><h1>{tx("inst.parentTeacherMeetings")}</h1>
      <p className="lede">{tx("inst.parentsCanAskForA")}</p><ErrorNote error={e ?? err} />
      {!d ? <Loading /> : d.meetings.length === 0 ? <p className="empty">{tx("inst.noMeetings")}</p> : <ul className="list">{d.meetings.map((m) => <li key={m.id} style={{ display: "block" }}><div className="title">{m.topic}</div>
        <div className="small">{tx("inst.parent")}{" "}{m.parent} {tx("inst.teacherB")}{" "}{m.teacher} {tx("inst.about")}{" "}{m.student} · {STATE[m.status]}{m.proposedAt ? ` · ${when(m.proposedAt)}` : ""}</div>
        <div className="row">{has("TEACHER") && (m.status === "REQUESTED" || m.status === "PROPOSED") ? <button className="btn quiet" onClick={() => { const t = prompt("Suggest a date and time, e.g. 2026-11-05T16:30 (your time)"); if (t) act(() => post(`/meetings/${m.id}/propose`, { proposedAt: new Date(t).toISOString() })); }}>{tx("inst.suggestATime")}</button> : null}
          {has("PARENT") && m.status === "PROPOSED" ? <button className="btn quiet" onClick={() => act(() => post(`/meetings/${m.id}/confirm`))}>{tx("inst.confirm")}</button> : null}
          {has("TEACHER") && m.status === "CONFIRMED" ? <button className="btn quiet" onClick={() => act(() => post(`/meetings/${m.id}/complete`))}>{tx("inst.markDone")}</button> : null}
          {(has("PARENT") || has("TEACHER")) && (m.status === "REQUESTED" || m.status === "PROPOSED") ? <button className="btn quiet" onClick={() => act(() => post(`/meetings/${m.id}/decline`))}>{tx("inst.decline")}</button> : null}</div></li>)}</ul>}
      {has("PARENT") ? <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { await post("/meetings", f); setF({ studentId: "", teacherId: "", topic: "" }); }); }}><h2>{tx("inst.requestAMeeting")}</h2>
        <Field label={tx("inst.yourChildSId")} value={f.studentId} onChange={(v) => setF({ ...f, studentId: v })} /><Field label={tx("inst.teacherSId")} value={f.teacherId} onChange={(v) => setF({ ...f, teacherId: v })} /><Field label={tx("inst.whatWouldYouLikeTo")} value={f.topic} onChange={(v) => setF({ ...f, topic: v })} />
        <p className="hint-text">{tx("inst.askTheSchoolOfficeOr")}</p><button className="btn" disabled={!f.studentId || !f.teacherId || f.topic.trim().length < 5}>{tx("inst.sendRequest")}</button></form> : null}
    </div>
  );
}

// ------------------------------------------------------------------ institute administration
export function AdminPage() {
  const [u, e, reload] = useLoad(() => get<any>("/admin/users"), []);
  const [r] = useLoad(() => get<any>("/admin/report"), []);
  const [f, setF] = useState({ email: "", displayName: "", role: "STUDENT" }); const [created, setCreated] = useState<any>(null); const [err, setErr] = useState<unknown>(); const [set, setSet] = useState({ displayTitle: "", brandColor: "" });
  const act = async (fn: () => Promise<unknown>) => { setErr(undefined); try { await fn(); reload(); } catch (x) { setErr(x); } };
  const download = async () => { const x = await get<any>("/admin/export/roster"); const a = document.createElement("a"); a.href = URL.createObjectURL(new Blob([x.csv], { type: "text/csv" })); a.download = x.filename; a.click(); };
  return (
    <div className="page"><h1>{tx("inst.institute")}</h1><ErrorNote error={e ?? err} />
      {r ? <><div className="stats"><div className="stat"><b>{r.students}</b><span>{tx("inst.studentsB")}{r.seatLimit != null ? ` of ${r.seatLimit} seats` : ""}</span></div><div className="stat"><b>{r.teachers}</b><span>{tx("inst.teachersB")}</span></div><div className="stat"><b>{r.classes}</b><span>{tx("inst.classes")}</span></div><div className="stat"><b>{r.studentsPractisingLast7Days}</b><span>{tx("inst.practisedInTheLastDays")}</span></div><div className="stat"><b>{r.testsSubmittedLast7Days}</b><span>{tx("inst.testsSubmittedThisWeek")}</span></div></div><p className="small muted">{r.note}</p></> : null}
      <h2>{tx("inst.people")}</h2>
      {!u ? <Loading /> : <div className="table-wrap"><table><thead><tr><th scope="col">{tx("inst.name")}</th><th scope="col">{tx("inst.email")}</th><th scope="col">{tx("inst.roles")}</th><th scope="col">{tx("inst.status")}</th><th scope="col"><span className="visually-hidden">{tx("inst.actions")}</span></th></tr></thead>
        <tbody>{u.users.map((x: any) => <tr key={x.id}><th scope="row">{x.name}</th><td>{x.email}</td><td>{x.roles.join(", ")}</td><td>{x.status === "ACTIVE" ? tx("inst.active") : tx("inst.disabled")}{x.mustChangePassword ? (" " + tx("inst.temporaryPasswordB")) : ""}</td>
          <td>{x.roles.some((rr: string) => rr === "INSTITUTE_ADMIN" || rr === "PLATFORM_ADMIN") ? <span className="muted small">{tx("inst.administrator")}</span> : <button className="btn quiet" aria-label={`${x.status === "ACTIVE" ? "Disable" : "Enable"} ${x.name}`} onClick={() => act(() => post(`/admin/users/${x.id}/status`, { status: x.status === "ACTIVE" ? "DISABLED" : "ACTIVE" }))}>{x.status === "ACTIVE" ? tx("inst.disable") : tx("inst.enable")}</button>}</td></tr>)}</tbody></table></div>}
      {u && u.seatLimit != null ? <p className="small muted">{u.activeStudents} {tx("inst.of")}{" "}{u.seatLimit} {tx("inst.studentSeatsInUse")}</p> : null}
      <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { setCreated(await post("/admin/users", f)); setF({ email: "", displayName: "", role: f.role }); }); }}><h2>{tx("inst.addAPerson")}</h2>
        <Field label={tx("inst.email")} value={f.email} onChange={(v) => setF({ ...f, email: v })} /><Field label={tx("inst.fullName")} value={f.displayName} onChange={(v) => setF({ ...f, displayName: v })} />
        <div className="field"><label htmlFor="ar">{tx("inst.role")}</label><select id="ar" value={f.role} onChange={(x) => setF({ ...f, role: x.target.value })}><option value="STUDENT">{tx("inst.student")}</option><option value="TEACHER">{tx("inst.teacher")}</option><option value="PARENT">{tx("inst.parent")}</option></select></div>
        <button className="btn" disabled={!f.email || f.displayName.trim().length < 2}>{tx("inst.createAccount")}</button></form>
      {created ? <div className="notice warn" role="status"><p><strong>{tx("inst.temporaryPasswordFor")}{" "}{created.email}: <code>{created.temporaryPassword}</code></strong></p><p>{created.note}</p></div> : null}
      <AiAdminCard />
      <h2>{tx("inst.settingsAndExport")}</h2>
      <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { await put("/admin/institute", { displayTitle: set.displayTitle || undefined, brandColor: set.brandColor || undefined }); }); }}><Field label={tx("inst.instituteDisplayTitle")} value={set.displayTitle} onChange={(v) => setSet({ ...set, displayTitle: v })} width="20rem" /><Field label={tx("inst.brandColourForExampleE")} value={set.brandColor} onChange={(v) => setSet({ ...set, brandColor: v })} width="12rem" /><button className="btn quiet">{tx("inst.saveSettings")}</button></form>
      <p><button className="btn quiet" onClick={download}>{tx("inst.downloadRosterCsv")}</button></p>
    </div>
  );
}
