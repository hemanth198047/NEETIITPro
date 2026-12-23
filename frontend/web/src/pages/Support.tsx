import { useState } from "react";
import { get, post } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { SelectField, Tabs, TextField, useAct, when } from "../components/kit";

const CAT: [string, string][] = [["ACCOUNT", "My account"], ["CONTENT", "A lesson or question"], ["BILLING", "Plans and payments"], ["TECHNICAL", "Something isn't working"], ["PRIVACY", "Privacy and my data"], ["OTHER", "Something else"]];
const CATNAME = Object.fromEntries(CAT); const STATUS: Record<string, string> = { OPEN: "Open", ANSWERED: "Answered", CLOSED: "Closed" };

/** Help requests [BIZ-01]. Institute admins answer their institute's requests; the platform team sees all. */
export function SupportPage() {
  const { has } = useAuth(); const staff = has("INSTITUTE_ADMIN") || has("PLATFORM_ADMIN");
  const [tab, setTab] = useState<"mine" | "queue">("mine"); const [open, setOpen] = useState<string | null>(null);
  return (
    <div className="page"><h1>Help and support</h1>
      {staff ? <Tabs<"mine" | "queue"> label="Support" tabs={[["mine", "My requests"], ["queue", "Requests to answer"]]} value={tab} onChange={(t) => { setTab(t); setOpen(null); }} /> : null}
      {open ? <Thread id={open} onBack={() => setOpen(null)} /> : tab === "queue" && staff ? <Queue onOpen={setOpen} /> : <Mine onOpen={setOpen} />}
    </div>
  );
}

function Mine({ onOpen }: { onOpen(id: string): void }) {
  const [d, err, reload] = useLoad(() => get<any>("/support/tickets"), []); const [f, setF] = useState({ category: "TECHNICAL", subject: "", message: "" }); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  return (
    <>
      <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { const r = await post<any>("/support/tickets", f); setF({ ...f, subject: "", message: "" }); onOpen(r.id); }); }}>
        <h2>Ask for help</h2>
        <p className="small muted">Never include passwords or sign-in codes. Your institute's staff will reply here.</p>
        <SelectField label="About" value={f.category} onChange={(v) => setF({ ...f, category: v })} options={CAT} />
        <TextField label="Subject (5-140 characters)" value={f.subject} onChange={(v) => setF({ ...f, subject: v })} maxLength={140} />
        <TextField label="What happened?" value={f.message} onChange={(v) => setF({ ...f, message: v })} multiline maxLength={4000} />
        <button className="btn" disabled={busy || f.subject.trim().length < 5 || f.message.trim().length < 2}>Send</button>
        <ErrorNote error={aerr} />
      </form>
      <h2>Your requests</h2>
      <TicketList tickets={d.tickets} onOpen={onOpen} />
    </>
  );
}
function Queue({ onOpen }: { onOpen(id: string): void }) {
  const [status, setStatus] = useState("OPEN"); const [d, err] = useLoad(() => get<any>(`/admin/support/tickets${status ? `?status=${status}` : ""}`), [status]);
  return <><SelectField label="Show" value={status} onChange={setStatus} options={[["OPEN", "Open"], ["ANSWERED", "Answered"], ["CLOSED", "Closed"], ["", "All"]]} />
    {err ? <ErrorNote error={err} /> : !d ? <Loading what="Loading" /> : <TicketList tickets={d.tickets} onOpen={onOpen} showFrom />}</>;
}
function TicketList({ tickets, onOpen, showFrom }: { tickets: any[]; onOpen(id: string): void; showFrom?: boolean }) {
  if (tickets.length === 0) return <p className="empty">No requests.</p>;
  return <ul className="list">{tickets.map((t) => <li key={t.id}><span><button className="btn quiet" style={{ padding: 0, minHeight: 0 }} onClick={() => onOpen(t.id)}><span className="title">{t.subject}</span></button><br />
    <span className="small muted">{CATNAME[t.category]}{showFrom ? ` · from ${t.from}` : ""} · updated {when(t.updatedAt)}</span></span><span className={"tag " + (t.status === "OPEN" ? "neutral" : t.status === "ANSWERED" ? "ok" : "")}>{STATUS[t.status]}</span></li>)}</ul>;
}
function Thread({ id, onBack }: { id: string; onBack(): void }) {
  const [d, err, reload] = useLoad(() => get<any>(`/support/tickets/${id}`), [id]); const [msg, setMsg] = useState(""); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  return (
    <section aria-labelledby="th"><p><button className="btn quiet" onClick={onBack}>← Back</button></p>
      <h2 id="th">{d.subject}</h2><p className="small muted">{CATNAME[d.category]} · {STATUS[d.status]}</p>
      <ol className="list">{d.messages.map((m: any, i: number) => <li key={i} style={{ display: "block" }}><p style={{ whiteSpace: "pre-wrap", margin: 0 }}>{m.body}</p><p className="small muted">{m.author}{m.staff ? " (support)" : ""} · {when(m.at)}</p></li>)}</ol>
      {d.status !== "CLOSED" ? <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post(`/support/tickets/${id}/messages`, { message: msg }); setMsg(""); }); }}>
        <TextField label="Add a message" value={msg} onChange={setMsg} multiline maxLength={4000} />
        <div className="row"><button className="btn" disabled={busy || msg.trim().length < 2}>Send</button>
          <button type="button" className="btn quiet" disabled={busy} onClick={() => act(() => post(`/support/tickets/${id}/close`, {}))}>Close this request</button></div></form>
        : <p className="muted">This request is closed. Open a new one if you need more help.</p>}
      <ErrorNote error={aerr} />
    </section>
  );
}
