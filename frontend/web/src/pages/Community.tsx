import { useState } from "react";
import { ApiError, client, get, post, SUBJECT_NAME } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { SelectField, Tabs, TextField, useAct, when } from "../components/kit";
import { tx } from "../i18n";

const SUBJ: [string, string][] = [["GENERAL", "General"], ["PHYSICS", "Physics"], ["CHEMISTRY", "Chemistry"], ["BIOLOGY", "Biology"], ["MATHEMATICS", "Mathematics"]];
const STATUS: Record<string, string> = { PENDING: "Waiting for a teacher", PUBLISHED: "Published", REJECTED: "Not approved", HIDDEN: "Hidden by a teacher" };

/** Moderated study community [DBT-01]: students' posts and replies appear only after a teacher approves them. */
export function CommunityPage() {
  const { has } = useAuth(); const mod = has("TEACHER") || has("INSTITUTE_ADMIN");
  const [tab, setTab] = useState<"posts" | "moderate">("posts"); const [open, setOpen] = useState<string | null>(null);
  return (
    <div className="page"><h1>{tx("community.community")}</h1>
      {mod ? <Tabs<"posts" | "moderate"> label={tx("community.community")} tabs={[["posts", "Posts"], ["moderate", "Moderation"]]} value={tab} onChange={setTab} /> : null}
      {tab === "moderate" && mod ? <Moderation /> : open ? <PostView id={open} onBack={() => setOpen(null)} /> : <PostList onOpen={setOpen} canPost={has("STUDENT") || has("TEACHER")} />}
    </div>
  );
}

function PostList({ onOpen, canPost }: { onOpen(id: string): void; canPost: boolean }) {
  const [subject, setSubject] = useState(""); const [d, err, reload] = useLoad(() => client.getCommunityPosts<any>({ subject: subject || undefined }), [subject]);
  const [f, setF] = useState({ subject: "GENERAL", title: "", body: "" }); const [note, setNote] = useState(""); const [act, aerr, busy] = useAct(reload);
  if (err instanceof ApiError && err.status === 404) return <p className="notice">{tx("community.theCommunityIsSwitchedOff")}</p>;
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("community.loadingPosts")} />;
  return (
    <>
      <p className="notice">{d.rules}</p>
      <SelectField label={tx("community.subject")} value={subject} onChange={setSubject} options={[["", "All subjects"], ...SUBJ]} />
      {d.posts.length === 0 ? <p className="empty">{tx("community.noPostsYet")}</p> : (
        <ul className="list">{d.posts.map((p: any) => (
          <li key={p.id}><span><button className="btn quiet" style={{ padding: 0, minHeight: 0 }} onClick={() => onOpen(p.id)}><span className="title">{p.title}</span></button><br />
            <span className="small muted">{SUBJECT_NAME[p.subject] ?? tx("community.general")} · {p.author} · {when(p.at)} · {p.replies} {tx("community.repl")}{p.replies === 1 ? "y" : tx("community.ies")}</span></span>
            {p.status !== "PUBLISHED" ? <span className="tag neutral">{STATUS[p.status]}</span> : null}</li>))}</ul>)}
      {canPost ? <details style={{ marginTop: "1rem" }}><summary>{tx("community.startANewPost")}</summary>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => { const r = await post<any>("/community/posts", f); setNote(r.note); setF({ ...f, title: "", body: "" }); }); }}>
          <SelectField label={tx("community.subject")} value={f.subject} onChange={(v) => setF({ ...f, subject: v })} options={SUBJ} />
          <TextField label={tx("community.titleCharacters")} value={f.title} onChange={(v) => setF({ ...f, title: v })} maxLength={140} />
          <TextField label={tx("community.yourQuestionOrIdeaCharacters")} value={f.body} onChange={(v) => setF({ ...f, body: v })} multiline maxLength={4000} />
          <button className="btn" disabled={busy || f.title.trim().length < 5 || f.body.trim().length < 10}>{tx("community.post")}</button></form></details> : null}
      {note ? <p className="notice ok" role="status">{note}</p> : null}
      <ErrorNote error={aerr} />
    </>
  );
}

function PostView({ id, onBack }: { id: string; onBack(): void }) {
  const { has } = useAuth(); const [d, err, reload] = useLoad(() => get<any>(`/community/posts/${id}`), [id]);
  const [reply, setReply] = useState(""); const [msg, setMsg] = useState(""); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("community.loadingPost")} />;
  return (
    <article>
      <p><button className="btn quiet" onClick={onBack}>{tx("community.allPosts")}</button></p>
      <h2>{d.title}</h2>
      <p className="small muted">{SUBJECT_NAME[d.subject] ?? tx("community.general")} · {d.author}{d.status !== "PUBLISHED" ? ` · ${STATUS[d.status]}` : ""}</p>
      <p style={{ whiteSpace: "pre-wrap" }}>{d.body}</p>
      <Report type="POST" id={d.id} />
      <h3>{tx("community.replies")}</h3>
      {d.replies.length === 0 ? <p className="muted">{tx("community.noRepliesYet")}</p> : <ul className="list">{d.replies.map((r: any) => (
        <li key={r.id} style={{ display: "block" }}><p style={{ whiteSpace: "pre-wrap", margin: 0 }}>{r.body}</p>
          <p className="small muted">{r.author}{r.teacher ? (" " + tx("community.teacher")) : ""} · {when(r.at)}{r.status !== "PUBLISHED" ? ` · ${STATUS[r.status]}` : ""}</p><Report type="REPLY" id={r.id} /></li>))}</ul>}
      {d.status === "PUBLISHED" && (has("STUDENT") || has("TEACHER")) ? (
        <form onSubmit={(e) => { e.preventDefault(); act(async () => { const r = await post<any>(`/community/posts/${id}/replies`, { body: reply }); setReply(""); setMsg(r.status === "PENDING" ? "Thanks. A teacher will check your reply before others see it." : "Reply published."); }); }}>
          <TextField label={tx("community.yourReply")} value={reply} onChange={setReply} multiline maxLength={4000} />
          <button className="btn" disabled={busy || reply.trim().length < 2}>{tx("community.reply")}</button></form>) : null}
      {msg ? <p className="notice ok" role="status">{msg}</p> : null}
      <ErrorNote error={aerr} />
    </article>
  );
}

function Report({ type, id }: { type: "POST" | "REPLY"; id: string }) {
  const [open, setOpen] = useState(false); const [reason, setReason] = useState(""); const [done, setDone] = useState(false); const [act, err, busy] = useAct();
  if (done) return <p className="small" role="status">{tx("community.reportedATeacherWillLook")}</p>;
  if (!open) return <button className="btn quiet small" onClick={() => setOpen(true)}>{tx("community.report")}</button>;
  return <div><TextField label={tx("community.whatIsWrong")} value={reason} onChange={setReason} maxLength={500} />
    <button className="btn quiet" disabled={busy || reason.trim().length < 5} onClick={() => act(async () => { await post("/community/report", { targetType: type, targetId: id, reason }); setDone(true); })}>{tx("community.sendReport")}</button><ErrorNote error={err} /></div>;
}

function Moderation() {
  const [d, err, reload] = useLoad(() => get<any>("/community/moderation"), []); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("community.loadingTheQueue")} />;
  const decide = (type: string, id: string, decision: string) => act(() => post(`/community/moderation/${type}/${id}/${decision}`, {}));
  const buttons = (type: string, id: string) => <span className="row">
    <button className="btn" disabled={busy} onClick={() => decide(type, id, "approve")}>{tx("community.approve")}</button>
    <button className="btn quiet" disabled={busy} onClick={() => decide(type, id, "reject")}>{tx("community.reject")}</button></span>;
  return (
    <>
      <ErrorNote error={aerr} />
      <h2>{tx("community.postsWaiting")}{d.posts.length})</h2>
      {d.posts.length === 0 ? <p className="muted">{tx("community.none")}</p> : <ul className="list">{d.posts.map((p: any) => <li key={p.id}><span><span className="title">{p.title}</span> <span className="small muted">{tx("community.by")}{" "}{p.author}</span><br /><span style={{ whiteSpace: "pre-wrap" }}>{p.body}</span></span>{buttons("post", p.id)}</li>)}</ul>}
      <h2>{tx("community.repliesWaiting")}{d.replies.length})</h2>
      {d.replies.length === 0 ? <p className="muted">{tx("community.none")}</p> : <ul className="list">{d.replies.map((r: any) => <li key={r.id}><span><span className="small muted">{tx("community.on")}{r.post}{tx("community.byB")}{" "}{r.author}</span><br />{r.body}</span>{buttons("reply", r.id)}</li>)}</ul>}
      <h2>{tx("community.reports")}{d.reports.length})</h2>
      {d.reports.length === 0 ? <p className="muted">{tx("community.none")}</p> : <ul className="list">{d.reports.map((r: any) => <li key={r.id}><span>“{r.excerpt ?? tx("community.removed")}”<br /><span className="small muted">{r.reporter}: {r.reason}</span></span>
        <span className="row"><button className="btn danger" disabled={busy} onClick={() => decide(r.targetType === "POST" ? "post" : "reply", r.targetId, "hide")}>{tx("community.hideIt")}</button>
          <button className="btn quiet" disabled={busy} onClick={() => decide(r.targetType === "POST" ? "post" : "reply", r.targetId, "approve")}>{tx("community.keepIt")}</button></span></li>)}</ul>}
    </>
  );
}
