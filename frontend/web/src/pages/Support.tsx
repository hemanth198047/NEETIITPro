import { useState } from "react";
import { client, get, post } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { SelectField, Tabs, TextField, useAct, when } from "../components/kit";
import { tx } from "../i18n";

const CAT: [string, string][] = [["ACCOUNT", "My account"], ["CONTENT", "A lesson or question"], ["BILLING", "Plans and payments"], ["TECHNICAL", "Something isn't working"], ["PRIVACY", "Privacy and my data"], ["OTHER", "Something else"]];
const CATNAME = Object.fromEntries(CAT); const STATUS: Record<string, string> = { OPEN: "Open", ANSWERED: "Answered", CLOSED: "Closed" };

/** Help requests [BIZ-01]. Institute admins answer their institute's requests; the platform team sees all. */
export function SupportPage() {
  const { has } = useAuth(); const staff = has("INSTITUTE_ADMIN") || has("PLATFORM_ADMIN");
  const [tab, setTab] = useState<"mine" | "queue">("mine"); const [open, setOpen] = useState<string | null>(null);
  return (
    <div className="page"><h1>{tx("support.helpAndSupport")}</h1>
      {staff ? <Tabs<"mine" | "queue"> label={tx("support.support")} tabs={[["mine", "My requests"], ["queue", "Requests to answer"]]} value={tab} onChange={(t) => { setTab(t); setOpen(null); }} /> : null}
      {open ? <Thread id={open} onBack={() => setOpen(null)} /> : tab === "queue" && staff ? <Queue onOpen={setOpen} /> : <Mine onOpen={setOpen} />}
    </div>
  );
}

function Mine({ onOpen }: { onOpen(id: string): void }) {
  const [d, err, reload] = useLoad(() => get<any>("/support/tickets"), []); const [f, setF] = useState({ category: "TECHNICAL", subject: "", message: "" }); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("support.loading")} />;
  return (
    <>
      <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { const r = await post<any>("/support/tickets", f); setF({ ...f, subject: "", message: "" }); onOpen(r.id); }); }}>
        <h2>{tx("support.askForHelp")}</h2>
        <p className="small muted">{tx("support.neverIncludePasswordsOrSign")}</p>
        <SelectField label={tx("support.about")} value={f.category} onChange={(v) => setF({ ...f, category: v })} options={CAT} />
        <TextField label={tx("support.subjectCharacters")} value={f.subject} onChange={(v) => setF({ ...f, subject: v })} maxLength={140} />
        <TextField label={tx("support.whatHappened")} value={f.message} onChange={(v) => setF({ ...f, message: v })} multiline maxLength={4000} />
        <button className="btn" disabled={busy || f.subject.trim().length < 5 || f.message.trim().length < 2}>{tx("support.send")}</button>
        <ErrorNote error={aerr} />
      </form>
      <h2>{tx("support.yourRequests")}</h2>
      <TicketList tickets={d.tickets} onOpen={onOpen} />
    </>
  );
}
function Queue({ onOpen }: { onOpen(id: string): void }) {
  const [status, setStatus] = useState("OPEN"); const [d, err] = useLoad(() => client.getAdminSupportTickets<any>({ status: status || undefined }), [status]);
  return <><SelectField label={tx("support.show")} value={status} onChange={setStatus} options={[["OPEN", "Open"], ["ANSWERED", "Answered"], ["CLOSED", "Closed"], ["", "All"]]} />
    {err ? <ErrorNote error={err} /> : !d ? <Loading what={tx("support.loading")} /> : <TicketList tickets={d.tickets} onOpen={onOpen} showFrom />}</>;
}
function TicketList({ tickets, onOpen, showFrom }: { tickets: any[]; onOpen(id: string): void; showFrom?: boolean }) {
  if (tickets.length === 0) return <p className="empty">{tx("support.noRequests")}</p>;
  return <ul className="list">{tickets.map((t) => <li key={t.id}><span><button className="btn quiet" style={{ padding: 0, minHeight: 0 }} onClick={() => onOpen(t.id)}><span className="title">{t.subject}</span></button><br />
    <span className="small muted">{CATNAME[t.category]}{showFrom ? ` · from ${t.from}` : ""} {tx("support.updated")}{" "}{when(t.updatedAt)}</span></span><span className={"tag " + (t.status === "OPEN" ? "neutral" : t.status === "ANSWERED" ? "ok" : "")}>{STATUS[t.status]}</span></li>)}</ul>;
}
function Thread({ id, onBack }: { id: string; onBack(): void }) {
  const [d, err, reload] = useLoad(() => get<any>(`/support/tickets/${id}`), [id]); const [msg, setMsg] = useState(""); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("support.loading")} />;
  return (
    <section aria-labelledby="th"><p><button className="btn quiet" onClick={onBack}>{tx("support.back")}</button></p>
      <h2 id="th">{d.subject}</h2><p className="small muted">{CATNAME[d.category]} · {STATUS[d.status]}</p>
      <ol className="list">{d.messages.map((m: any, i: number) => <li key={i} style={{ display: "block" }}><p style={{ whiteSpace: "pre-wrap", margin: 0 }}>{m.body}</p><p className="small muted">{m.author}{m.staff ? (" " + tx("support.supportB")) : ""} · {when(m.at)}</p></li>)}</ol>
      {d.status !== "CLOSED" ? <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post(`/support/tickets/${id}/messages`, { message: msg }); setMsg(""); }); }}>
        <TextField label={tx("support.addAMessage")} value={msg} onChange={setMsg} multiline maxLength={4000} />
        <div className="row"><button className="btn" disabled={busy || msg.trim().length < 2}>{tx("support.send")}</button>
          <button type="button" className="btn quiet" disabled={busy} onClick={() => act(() => post(`/support/tickets/${id}/close`, {}))}>{tx("support.closeThisRequest")}</button></div></form>
        : <p className="muted">{tx("support.thisRequestIsClosedOpen")}</p>}
      <ErrorNote error={aerr} />
    </section>
  );
}
