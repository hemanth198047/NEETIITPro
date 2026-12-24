import { useId, useState } from "react";
import { client, get, post, put } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { tx } from "../i18n";

const EXAM: Record<string, string> = { NEET_UG: "NEET-UG", JEE_MAIN: "JEE Main", JEE_ADVANCED: "JEE Advanced", COUNSELLING: "Counselling", OTHER: "Other" };
const day = (d: string) => new Date(d + "T00:00:00+05:30").toLocaleDateString("en-IN", { day: "numeric", month: "long", year: "numeric", timeZone: "Asia/Kolkata" });

function NoticeCard({ n, children }: { n: any; children?: React.ReactNode }) {
  return (
    <article className="card" aria-labelledby={`n-${n.id}`} style={{ marginBottom: "1rem" }}>
      <p className="small muted" style={{ margin: 0 }}>{EXAM[n.exam]}{n.status ? ` · ${n.status}` : ""}</p>
      <h2 id={`n-${n.id}`} style={{ marginTop: ".2rem" }}>{n.title}</h2>
      <p style={{ whiteSpace: "pre-wrap" }}>{n.body}</p>
      <div className="table-wrap"><table><caption className="visually-hidden">{tx("notices.datesFor")}{" "}{n.title}</caption>
        <thead><tr><th scope="col">{tx("notices.what")}</th><th scope="col">{tx("notices.date")}</th><th scope="col">{tx("notices.status")}</th></tr></thead>
        <tbody>{n.keyDates.map((d: any, i: number) => <tr key={i}><td>{d.label}</td><td>{day(d.date)}</td><td>{d.passed ? tx("notices.passed") : d.daysLeft === 0 ? tx("notices.today") : `${d.daysLeft} day${d.daysLeft === 1 ? "" : "s"} left`}</td></tr>)}</tbody></table></div>
      <p className="small">{tx("notices.source")}{" "}<a href={n.sourceUrl} target="_blank" rel="noopener noreferrer">{n.sourceName}</a>{" "}
        {n.officialSource ? <strong>{tx("notices.officialWebsite")}</strong> : <strong>{tx("notices.notAnOfficialExamWebsite")}</strong>}
        {n.sourceCheckedOn ? <> {tx("notices.checkedByOurTeamOn")}{" "}{day(n.sourceCheckedOn)}</> : null}</p>
      {children}
    </article>
  );
}

/** What students, parents, teachers and admins see. */
export function NoticesPage() {
  const [exam, setExam] = useState(""); const [data, err] = useLoad(() => client.getNotices<any>({ exam: exam || undefined }), [exam]);
  return (
    <div className="page"><h1>{tx("notices.admissionNotices")}</h1>
      {data ? <p className="notice">{data.disclaimer}</p> : null}
      <div className="field"><label htmlFor="exam-filter">{tx("notices.exam")}</label>
        <select id="exam-filter" value={exam} onChange={(e) => setExam(e.target.value)}><option value="">{tx("notices.allExams")}</option>{Object.entries(EXAM).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
      {err ? <ErrorNote error={err} /> : !data ? <Loading what={tx("notices.loadingNotices")} /> : data.notices.length === 0 ? <p className="empty">{tx("notices.noCurrentNotices")}</p> : data.notices.map((n: any) => <NoticeCard key={n.id} n={n} />)}
    </div>
  );
}

function F({ label, children, hint }: { label: string; hint?: string; children: (id: string) => React.ReactNode }) {
  const id = useId(); return <div className="field"><label htmlFor={id}>{label}</label>{hint ? <p className="small muted" style={{ margin: "0 0 .3rem" }}>{hint}</p> : null}{children(id)}</div>;
}
const blank = () => ({ exam: "NEET_UG", title: "", body: "", sourceUrl: "https://", sourceName: "", keyDates: [{ label: "", date: "" }] as { label: string; date: string }[] });

/** Content staff: authors draft; a different approver checks the source and publishes, or rejects/withdraws with a reason. */
export function ManageNoticesPage() {
  const { me, has } = useAuth(); const [list, le, reload] = useLoad(() => get<any>("/studio/notices"), []);
  const [form, setForm] = useState(blank()); const [editing, setEditing] = useState<string | null>(null);
  const [err, setErr] = useState<unknown>(); const [busy, setBusy] = useState(false); const [reason, setReason] = useState<Record<string, string>>({}); const [checked, setChecked] = useState<Record<string, boolean>>({});
  const run = async (fn: () => Promise<unknown>) => { setErr(undefined); setBusy(true); try { await fn(); reload(); return true; } catch (x) { setErr(x); return false; } finally { setBusy(false); } };
  const canDraft = has("CONTENT_AUTHOR") || has("PLATFORM_ADMIN"), canPublish = has("CONTENT_APPROVER") || has("PLATFORM_ADMIN");
  const save = (e: React.FormEvent) => { e.preventDefault(); const body = { ...form, keyDates: form.keyDates.filter((d) => d.label || d.date) };
    run(() => editing ? put(`/studio/notices/${editing}`, body) : post("/studio/notices", body)).then((ok) => { if (ok) { setForm(blank()); setEditing(null); } }); };
  if (le) return <ErrorNote error={le} />; if (!list) return <Loading what={tx("notices.loadingNotices")} />;
  return (
    <div className="page"><h1>{tx("notices.manageAdmissionNotices")}</h1>
      <p>{tx("notices.everyNoticeNeedsItsSource")}</p>
      <ErrorNote error={err} />
      {canDraft ? <section aria-labelledby="draft-h"><h2 id="draft-h">{editing ? tx("notices.editDraft") : tx("notices.newDraft")}</h2>
        <form onSubmit={save}>
          <F label={tx("notices.exam")}>{(id) => <select id={id} value={form.exam} onChange={(e) => setForm({ ...form, exam: e.target.value })}>{Object.entries(EXAM).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select>}</F>
          <F label={tx("notices.title")}>{(id) => <input id={id} value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} />}</F>
          <F label={tx("notices.noticeText")}>{(id) => <textarea id={id} rows={4} value={form.body} onChange={(e) => setForm({ ...form, body: e.target.value })} />}</F>
          <F label={tx("notices.sourceAddress")} hint={tx("notices.theHttpsPageTheFacts")}>{(id) => <input id={id} type="url" value={form.sourceUrl} onChange={(e) => setForm({ ...form, sourceUrl: e.target.value })} />}</F>
          <F label={tx("notices.sourceName")} hint={tx("notices.forExampleNationalTestingAgency")}>{(id) => <input id={id} value={form.sourceName} onChange={(e) => setForm({ ...form, sourceName: e.target.value })} />}</F>
          <fieldset><legend>{tx("notices.dates")}</legend>
            {form.keyDates.map((d, i) => <div key={i} style={{ display: "flex", gap: ".5rem", flexWrap: "wrap", alignItems: "end" }}>
              <F label={`Date ${i + 1}: what happens`}>{(id) => <input id={id} value={d.label} onChange={(e) => setForm({ ...form, keyDates: form.keyDates.map((x, j) => j === i ? { ...x, label: e.target.value } : x) })} />}</F>
              <F label={`Date ${i + 1}: day`}>{(id) => <input id={id} type="date" value={d.date} onChange={(e) => setForm({ ...form, keyDates: form.keyDates.map((x, j) => j === i ? { ...x, date: e.target.value } : x) })} />}</F>
              {form.keyDates.length > 1 ? <button type="button" className="btn quiet" onClick={() => setForm({ ...form, keyDates: form.keyDates.filter((_, j) => j !== i) })}>{tx("notices.removeDate")}{" "}{i + 1}</button> : null}</div>)}
            {form.keyDates.length < 12 ? <button type="button" className="btn quiet" onClick={() => setForm({ ...form, keyDates: [...form.keyDates, { label: "", date: "" }] })}>{tx("notices.addADate")}</button> : null}
          </fieldset>
          <button className="btn" disabled={busy}>{editing ? tx("notices.saveDraft") : tx("notices.createDraft")}</button>{editing ? <> <button type="button" className="btn quiet" onClick={() => { setEditing(null); setForm(blank()); }}>{tx("notices.cancel")}</button></> : null}
        </form></section> : null}
      <section aria-labelledby="list-h"><h2 id="list-h">{tx("notices.allNotices")}</h2>
        {list.notices.length === 0 ? <p className="empty">{tx("notices.noneYet")}</p> : list.notices.map((n: any) => (
          <NoticeCard key={n.id} n={n}>
            <p className="small muted">{tx("notices.draftedBy")}{" "}{n.createdBy}{n.checkedBy ? ` · checked by ${n.checkedBy}` : ""}{n.closedReason ? ` · reason: ${n.closedReason}` : ""}</p>
            {n.status === "DRAFT" && canDraft && n.createdBy === me?.displayName ? <button className="btn quiet" onClick={() => { setEditing(n.id); setForm({ exam: n.exam, title: n.title, body: n.body, sourceUrl: n.sourceUrl, sourceName: n.sourceName, keyDates: n.keyDates.map((d: any) => ({ label: d.label, date: d.date })) }); window.scrollTo(0, 0); }}>{tx("notices.editDraft")}</button> : null}
            {canPublish && (n.status === "DRAFT" || n.status === "PUBLISHED") ? <div>
              {n.status === "DRAFT" ? <><label><input type="checkbox" checked={!!checked[n.id]} onChange={(e) => setChecked({ ...checked, [n.id]: e.target.checked })} /> {tx("notices.iOpenedTheSourceAnd")}</label>{" "}
                <button className="btn" disabled={busy || !checked[n.id]} onClick={() => run(() => post(`/studio/notices/${n.id}/publish`, { sourceChecked: true }))}>{tx("notices.publish")}</button></> : null}
              <F label={n.status === "DRAFT" ? "Reason to reject" : "Reason to withdraw"}>{(id) => <input id={id} value={reason[n.id] ?? ""} onChange={(e) => setReason({ ...reason, [n.id]: e.target.value })} />}</F>
              <button className="btn quiet" disabled={busy || (reason[n.id] ?? "").trim().length < 5} onClick={() => run(() => post(`/studio/notices/${n.id}/close`, { reason: reason[n.id] }))}>{n.status === "DRAFT" ? tx("notices.reject") : tx("notices.withdraw")}</button></div> : null}
          </NoticeCard>))}
      </section>
    </div>
  );
}
