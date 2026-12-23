import { useId, useState } from "react";
import { MyClassExtras } from "../components/MyClassExtras";
import { api, get, post, put, SUBJECT_NAME } from "../api";
import { useAuth } from "../auth";
import { AiAdminCard, DoubtSuggest } from "../components/Ai";
import { ErrorNote, Loading, useLoad } from "../components/ui";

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
    <main className="page" style={{ padding: "2rem" }} id="main"><h1>Choose a new password</h1>
      <p className="lede">You signed in with a temporary password. Pick your own before continuing. At least 10 characters, with a letter and a number.</p>
      <form onSubmit={save}><Field label="Temporary password" type="password" value={f.cur} onChange={(v) => setF({ ...f, cur: v })} /><Field label="New password" type="password" value={f.next} onChange={(v) => setF({ ...f, next: v })} />
        <button className="btn" disabled={!f.cur || !f.next}>Save password</button></form><ErrorNote error={err} /></main>
  );
}

// ------------------------------------------------------------------ doubts
function Thread({ id, onBack, role }: { id: string; onBack(): void; role: "student" | "staff" | "admin" }) {
  const [t, e, reload] = useLoad(() => get<any>(`/doubts/${id}`), [id]);
  const [body, setBody] = useState(""); const [file, setFile] = useState<{ contentType: string; dataBase64: string } | null>(null); const [err, setErr] = useState<unknown>(); const [photos, setPhotos] = useState<Record<string, string>>({});
  const act = async (fn: () => Promise<unknown>) => { setErr(undefined); try { await fn(); reload(); } catch (x) { setErr(x); } };
  const pick = (f?: File) => { if (!f) return setFile(null); const r = new FileReader(); r.onload = () => setFile({ contentType: f.type, dataBase64: String(r.result).split(",")[1] }); r.readAsDataURL(f); };
  const show = async (aid: string) => { const d = await get<any>(`/doubts/attachments/${aid}`); setPhotos((p) => ({ ...p, [aid]: `data:${d.contentType};base64,${d.dataBase64}` })); };
  if (e) return <ErrorNote error={e} />;
  if (!t) return <Loading />;
  return (
    <section aria-labelledby="th-h"><button className="btn quiet" onClick={onBack}>Back to the list</button>
      <h2 id="th-h">{t.title}</h2>
      <p className="small muted">{SUBJECT_NAME[t.subject]} · {t.status === "OPEN" ? "Waiting for an answer" : t.status === "ANSWERED" ? "Answered" : t.status === "ESCALATED" ? "Escalated to the institute admin" : "Resolved"}{t.assignedTo ? ` · ${t.assignedTo}` : " · in the subject queue"}{t.student ? ` · from ${t.student}` : ""} · reply expected by {when(t.dueAt)}</p>
      <ErrorNote error={err} />
      <ul className="list">{t.messages.map((m: any) => (
        <li key={m.id} style={{ display: "block" }}><div className="small muted">{m.authorRole === "STAFF" ? "Teacher" : "Student"}: {m.author}, {when(m.at)}{m.reported ? " · reported" : ""}</div>
          <p style={{ margin: ".25rem 0", whiteSpace: "pre-wrap" }}>{m.body}</p>
          {m.attachments.map((a: any) => photos[a.id] ? <img key={a.id} src={photos[a.id]} alt="Photo attached to this message" style={{ maxWidth: "20rem", border: "1px solid var(--rule)" }} /> : <button key={a.id} className="btn quiet" onClick={() => show(a.id)}>Show photo ({Math.round(a.bytes / 1024)} KB)</button>)}
          {!m.hidden ? <div className="row"><button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/messages/${m.id}/report`))}>Report this message</button>
            {role === "admin" ? <button className="btn quiet" onClick={() => { const r = prompt("Why is this message being removed?"); if (r) act(() => post(`/doubts/${id}/messages/${m.id}/hide`, { reason: r })); }}>Remove message</button> : null}</div> : <div className="small muted">{m.hiddenReason ? `Removed: ${m.hiddenReason}` : null}</div>}
        </li>))}</ul>
      {t.status !== "RESOLVED" ? (
        <div>{role !== "student" ? <DoubtSuggest doubtId={id} onUse={(t) => setBody(t)} /> : null}<Field label={role === "student" ? "Your reply" : "Your answer"} area value={body} onChange={setBody} width="40rem" />
          <div className="field"><label htmlFor="ph">Attach a photo (PNG or JPEG, up to 2 MB)</label><input id="ph" type="file" accept="image/png,image/jpeg" onChange={(e) => pick(e.target.files?.[0])} /></div>
          <div className="row"><button className="btn" disabled={!body.trim()} onClick={() => act(async () => { await post(`/doubts/${id}/messages`, { body, attachment: file }); setBody(""); setFile(null); })}>Send</button>
            {role === "student" ? <button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/resolve`, {}))}>Mark as resolved</button> : null}
            {t.status !== "ESCALATED" ? <button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/escalate`))}>Escalate</button> : null}</div>
          {role === "student" ? <p className="hint-text">You can escalate once a doubt has waited longer than 24 hours.</p> : null}</div>
      ) : role === "student" ? <div className="row"><span className="small">Was the answer helpful?</span><button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/feedback`, { helpful: true }))}>Yes</button><button className="btn quiet" onClick={() => act(() => post(`/doubts/${id}/feedback`, { helpful: false }))}>No</button></div> : null}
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
  if (open) return <div className="page"><h1>Doubts</h1><Thread id={open} role={role} onBack={() => { setOpen(null); reload(); }} /></div>;
  return (
    <div className="page"><h1>Doubts</h1>
      <p className="lede">{role === "student" ? "Ask a teacher about anything you are stuck on. Only you and the teachers who handle your subject can see a doubt; parents cannot." : "Doubts routed to you or waiting in your subjects' queue. Replies are expected within 24 hours."}</p>
      <ErrorNote error={e ?? err} />
      {stats ? <div className="stats"><div className="stat"><b>{stats.open}</b><span>Open</span></div><div className="stat"><b>{stats.overdue}</b><span>Overdue</span></div><div className="stat"><b>{stats.escalated}</b><span>Escalated</span></div><div className="stat"><b>{stats.unassigned}</b><span>No teacher yet</span></div><div className="stat"><b>{stats.reportedMessagesToReview}</b><span>Reported messages</span></div></div> : null}
      {role === "staff" ? <div className="field"><fieldset className="options"><legend>Subjects you answer</legend>{Object.entries(SUBJECT_NAME).map(([k, v]) => <label key={k} className="opt" style={{ maxWidth: "16rem" }}><input type="checkbox" checked={subs.includes(k)} onChange={() => { const n = subs.includes(k) ? subs.filter((x) => x !== k) : [...subs, k]; setSubs(n); put("/me/subjects", { subjects: n }).catch(setErr); }} /><span>{v}</span></label>)}</fieldset></div> : null}
      {!list ? <Loading /> : list.doubts.length === 0 ? <p className="empty">No doubts yet.</p> : (
        <ul className="list">{list.doubts.map((d) => <li key={d.id}><div><button className="btn quiet" onClick={() => setOpen(d.id)}>{d.title}</button><div className="small muted">{SUBJECT_NAME[d.subject]}{d.student ? ` · ${d.student}` : ""} · {d.messages} message(s)</div></div>
          <span className={"tag " + (d.overdue || d.status === "ESCALATED" ? "bad" : d.status === "RESOLVED" ? "ok" : "neutral")}>{d.overdue ? "Overdue" : d.status === "OPEN" ? "Open" : d.status === "ANSWERED" ? "Answered" : d.status === "ESCALATED" ? "Escalated" : "Resolved"}</span></li>)}</ul>)}
      {role === "student" ? (
        <form onSubmit={ask} aria-labelledby="ask-h"><h2 id="ask-h">Ask a new doubt</h2>
          <div className="field"><label htmlFor="ds">Subject</label><select id="ds" value={f.subject} onChange={(x) => setF({ ...f, subject: x.target.value })}>{Object.entries(SUBJECT_NAME).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
          <Field label="Title" value={f.title} onChange={(v) => setF({ ...f, title: v })} /><Field label="Describe your doubt" area value={f.body} onChange={(v) => setF({ ...f, body: v })} width="40rem" />
          <div className="field"><label htmlFor="dp">Photo of your working (optional, PNG or JPEG, up to 2 MB)</label><input id="dp" type="file" accept="image/png,image/jpeg" onChange={(x) => pick(x.target.files?.[0])} /></div>
          <button className="btn" disabled={f.title.trim().length < 5 || f.body.trim().length < 10}>Send doubt</button>{msg ? <div className="notice ok" role="status" style={{ marginTop: ".75rem" }}><p>{msg}</p></div> : null}</form>) : null}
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
    <section aria-labelledby="cl-h"><button className="btn quiet" onClick={onBack}>Back to classes</button><h2 id="cl-h">{c.name}</h2>
      <p className="small muted">Teachers: {c.teachers.join(", ") || "none yet"}{c.campus ? ` · ${c.campus}` : ""}</p><ErrorNote error={err} />
      <h3>Live sessions</h3>
      <p className="small muted">NEETIITPro does not stream video. A teacher pastes a meeting link from a tool the institute already uses; NEETIITPro schedules it, shows the link to the class and records attendance.</p>
      {s.sessions.length === 0 ? <p className="empty">No sessions scheduled.</p> : <ul className="list">{s.sessions.map((x) => <li key={x.id} style={{ display: "block" }}>
        <div className="title">{x.title} {x.status === "CANCELLED" ? <span className="tag bad">Cancelled</span> : null}</div><div className="small">{when(x.startsAt)} to {when(x.endsAt)}</div>
        <div className="row">{x.joinUrl && x.status !== "CANCELLED" ? <a className="btn quiet" href={x.joinUrl} target="_blank" rel="noreferrer noopener">Open meeting link</a> : null}{x.replayUrl ? <a className="btn quiet" href={x.replayUrl} target="_blank" rel="noreferrer noopener">Watch replay{x.captionsAvailable ? " (captions)" : ""}</a> : null}
          {staff && x.status !== "CANCELLED" ? <><button className="btn quiet" onClick={() => act(async () => setMarking({ ...(await get<any>(`/sessions/${x.id}/attendance`)), session: x }))}>Attendance</button>
            <button className="btn quiet" onClick={() => { const u = prompt("Replay link (https://)"); if (u) act(async () => { await put(`/sessions/${x.id}/replay`, { replayUrl: u, replayVisible: true, captionsAvailable: confirm("Does the replay have captions?") }); reloadS(); }); }}>Add replay</button>
            <button className="btn quiet" onClick={() => act(async () => { await post(`/sessions/${x.id}/cancel`); reloadS(); })}>Cancel</button></> : null}</div></li>)}</ul>}
      {marking ? <section aria-labelledby="at-h"><h3 id="at-h">Attendance: {marking.session.title}</h3>
        <div className="table-wrap"><table><thead><tr><th scope="col">Student</th><th scope="col">Status</th></tr></thead><tbody>{marking.students.map((st: any, i: number) => <tr key={st.studentId}><th scope="row">{st.student}</th><td>
          <label htmlFor={`as-${i}`} className="visually-hidden">Attendance for {st.student}</label><select id={`as-${i}`} value={st.status} onChange={(ev) => setMarking({ ...marking, students: marking.students.map((y: any, j: number) => (j === i ? { ...y, status: ev.target.value } : y)) })}>
            <option value="NOT_MARKED" disabled>Not marked</option><option value="PRESENT">Present</option><option value="LATE">Late</option><option value="ABSENT">Absent</option><option value="EXCUSED">Excused</option></select></td></tr>)}</tbody></table></div>
        <button className="btn" onClick={() => act(async () => { await put(`/sessions/${marking.session.id}/attendance`, { records: marking.students.filter((y: any) => y.status !== "NOT_MARKED").map((y: any) => ({ studentId: y.studentId, status: y.status })) }); setMarking(null); })}>Save attendance</button></section> : null}
      {staff ? (
        <>
          <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { await post(`/classes/${id}/sessions`, { title: ns.title, startsAt: toIso(ns.starts), endsAt: toIso(ns.ends), joinUrl: ns.url || null }); setNs({ title: "", starts: "", ends: "", url: "" }); reloadS(); }); }}>
            <h3>Schedule a session</h3><Field label="Title" value={ns.title} onChange={(v) => setNs({ ...ns, title: v })} />
            <div className="row"><Field label="Starts (your device's time zone)" type="datetime-local" value={ns.starts} onChange={(v) => setNs({ ...ns, starts: v })} /><Field label="Ends" type="datetime-local" value={ns.ends} onChange={(v) => setNs({ ...ns, ends: v })} /></div>
            <Field label="Meeting link (https://, optional)" value={ns.url} onChange={(v) => setNs({ ...ns, url: v })} /><button className="btn" disabled={!ns.title || !ns.starts || !ns.ends}>Schedule</button></form>
          <h3>Students ({c.students.length})</h3>
          <ul className="list">{c.students.map((st: any) => <li key={st.id}><span>{st.name} <span className="small muted">{st.email}</span></span><button className="btn quiet" aria-label={`Remove ${st.name} from this class`} onClick={() => act(async () => { await api("DELETE", `/classes/${id}/students/${st.id}`); reload(); })}>Remove</button></li>)}</ul>
          <Field label="Add students by email (one per line)" area value={emails} onChange={setEmails} />
          <button className="btn" disabled={!emails.trim()} onClick={() => act(async () => { setRes(await post(`/classes/${id}/students`, { emails: emails.split(/[\s,;]+/).filter(Boolean) })); setEmails(""); reload(); })}>Add to class</button>
          {res ? <div className="notice" role="status" style={{ marginTop: ".5rem" }}><p>{res.added} added.{res.results.filter((r: any) => r.status === "NOT_FOUND").length ? ` Not found in your institute: ${res.results.filter((r: any) => r.status === "NOT_FOUND").map((r: any) => r.email).join(", ")}.` : ""}</p></div> : null}
        </>) : null}
    </section>
  );
}

export function ClassesPage() {
  const { has } = useAuth(); const staff = has("TEACHER") || has("INSTITUTE_ADMIN");
  const [list, e, reload] = useLoad(() => get<{ classes: any[] }>("/classes"), []);
  const [att] = useLoad(() => (has("STUDENT") ? get<any>("/me/attendance") : Promise.resolve(null)), []);
  const [open, setOpen] = useState<string | null>(null); const [name, setName] = useState(""); const [err, setErr] = useState<unknown>();
  if (open) return <div className="page"><h1>Classes</h1><ClassPanel id={open} staff={staff} onBack={() => { setOpen(null); reload(); }} /></div>;
  return (
    <div className="page"><h1>Classes</h1><ErrorNote error={e ?? err} />
      {!list ? <Loading /> : list.classes.length === 0 ? <p className="empty">{staff ? "No classes yet. Create one below." : "You are not in a class yet. Your teacher adds you by email."}</p> : <ul className="list">{list.classes.map((c) => <li key={c.id}><div><button className="btn quiet" onClick={() => setOpen(c.id)}>{c.name}</button><div className="small muted">{c.students} student(s){c.campus ? ` · ${c.campus}` : ""}</div></div></li>)}</ul>}
      {staff ? <form onSubmit={async (ev) => { ev.preventDefault(); setErr(undefined); try { await post("/classes", { name }); setName(""); reload(); } catch (x) { setErr(x); } }}><h2>Create a class</h2><Field label="Class name" value={name} onChange={setName} width="20rem" /><button className="btn" disabled={name.trim().length < 2}>Create class</button></form> : null}
      {has("STUDENT") && list ? <MyClassExtras classes={list.classes} /> : null}
      {att ? <section aria-labelledby="ma-h"><h2 id="ma-h">My attendance</h2><p>{att.attendedPercent ? `You attended ${att.attendedPercent} of counted sessions.` : `${att.sessionsMarked} session(s) marked so far.`} <span className="small muted">{att.note}</span></p></section> : null}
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
    <div className="page"><h1>Parent-teacher meetings</h1>
      <p className="lede">Parents can ask for a meeting with a teacher of their child's class. The teacher suggests a time and the parent confirms it.</p><ErrorNote error={e ?? err} />
      {!d ? <Loading /> : d.meetings.length === 0 ? <p className="empty">No meetings.</p> : <ul className="list">{d.meetings.map((m) => <li key={m.id} style={{ display: "block" }}><div className="title">{m.topic}</div>
        <div className="small">Parent {m.parent} · Teacher {m.teacher} · about {m.student} · {STATE[m.status]}{m.proposedAt ? ` · ${when(m.proposedAt)}` : ""}</div>
        <div className="row">{has("TEACHER") && (m.status === "REQUESTED" || m.status === "PROPOSED") ? <button className="btn quiet" onClick={() => { const t = prompt("Suggest a date and time, e.g. 2026-11-05T16:30 (your time)"); if (t) act(() => post(`/meetings/${m.id}/propose`, { proposedAt: new Date(t).toISOString() })); }}>Suggest a time</button> : null}
          {has("PARENT") && m.status === "PROPOSED" ? <button className="btn quiet" onClick={() => act(() => post(`/meetings/${m.id}/confirm`))}>Confirm</button> : null}
          {has("TEACHER") && m.status === "CONFIRMED" ? <button className="btn quiet" onClick={() => act(() => post(`/meetings/${m.id}/complete`))}>Mark done</button> : null}
          {(has("PARENT") || has("TEACHER")) && (m.status === "REQUESTED" || m.status === "PROPOSED") ? <button className="btn quiet" onClick={() => act(() => post(`/meetings/${m.id}/decline`))}>Decline</button> : null}</div></li>)}</ul>}
      {has("PARENT") ? <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { await post("/meetings", f); setF({ studentId: "", teacherId: "", topic: "" }); }); }}><h2>Request a meeting</h2>
        <Field label="Your child's ID" value={f.studentId} onChange={(v) => setF({ ...f, studentId: v })} /><Field label="Teacher's ID" value={f.teacherId} onChange={(v) => setF({ ...f, teacherId: v })} /><Field label="What would you like to discuss?" value={f.topic} onChange={(v) => setF({ ...f, topic: v })} />
        <p className="hint-text">Ask the school office or the teacher for these IDs; a directory with names arrives in a later release.</p><button className="btn" disabled={!f.studentId || !f.teacherId || f.topic.trim().length < 5}>Send request</button></form> : null}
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
    <div className="page"><h1>Institute</h1><ErrorNote error={e ?? err} />
      {r ? <><div className="stats"><div className="stat"><b>{r.students}</b><span>Students{r.seatLimit != null ? ` of ${r.seatLimit} seats` : ""}</span></div><div className="stat"><b>{r.teachers}</b><span>Teachers</span></div><div className="stat"><b>{r.classes}</b><span>Classes</span></div><div className="stat"><b>{r.studentsPractisingLast7Days}</b><span>Practised in the last 7 days</span></div><div className="stat"><b>{r.testsSubmittedLast7Days}</b><span>Tests submitted this week</span></div></div><p className="small muted">{r.note}</p></> : null}
      <h2>People</h2>
      {!u ? <Loading /> : <div className="table-wrap"><table><thead><tr><th scope="col">Name</th><th scope="col">Email</th><th scope="col">Roles</th><th scope="col">Status</th><th scope="col"><span className="visually-hidden">Actions</span></th></tr></thead>
        <tbody>{u.users.map((x: any) => <tr key={x.id}><th scope="row">{x.name}</th><td>{x.email}</td><td>{x.roles.join(", ")}</td><td>{x.status === "ACTIVE" ? "Active" : "Disabled"}{x.mustChangePassword ? " (temporary password)" : ""}</td>
          <td>{x.roles.some((rr: string) => rr === "INSTITUTE_ADMIN" || rr === "PLATFORM_ADMIN") ? <span className="muted small">Administrator</span> : <button className="btn quiet" aria-label={`${x.status === "ACTIVE" ? "Disable" : "Enable"} ${x.name}`} onClick={() => act(() => post(`/admin/users/${x.id}/status`, { status: x.status === "ACTIVE" ? "DISABLED" : "ACTIVE" }))}>{x.status === "ACTIVE" ? "Disable" : "Enable"}</button>}</td></tr>)}</tbody></table></div>}
      {u && u.seatLimit != null ? <p className="small muted">{u.activeStudents} of {u.seatLimit} student seats in use.</p> : null}
      <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { setCreated(await post("/admin/users", f)); setF({ email: "", displayName: "", role: f.role }); }); }}><h2>Add a person</h2>
        <Field label="Email" value={f.email} onChange={(v) => setF({ ...f, email: v })} /><Field label="Full name" value={f.displayName} onChange={(v) => setF({ ...f, displayName: v })} />
        <div className="field"><label htmlFor="ar">Role</label><select id="ar" value={f.role} onChange={(x) => setF({ ...f, role: x.target.value })}><option value="STUDENT">Student</option><option value="TEACHER">Teacher</option><option value="PARENT">Parent</option></select></div>
        <button className="btn" disabled={!f.email || f.displayName.trim().length < 2}>Create account</button></form>
      {created ? <div className="notice warn" role="status"><p><strong>Temporary password for {created.email}: <code>{created.temporaryPassword}</code></strong></p><p>{created.note}</p></div> : null}
      <AiAdminCard />
      <h2>Settings and export</h2>
      <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { await put("/admin/institute", { displayTitle: set.displayTitle || undefined, brandColor: set.brandColor || undefined }); }); }}><Field label="Institute display title" value={set.displayTitle} onChange={(v) => setSet({ ...set, displayTitle: v })} width="20rem" /><Field label="Brand colour (for example #0e5c61)" value={set.brandColor} onChange={(v) => setSet({ ...set, brandColor: v })} width="12rem" /><button className="btn quiet">Save settings</button></form>
      <p><button className="btn quiet" onClick={download}>Download roster (CSV)</button></p>
    </div>
  );
}
