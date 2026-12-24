import { useState } from "react";
import { get, post, put } from "../api";
import { useLoad, ErrorNote, Loading } from "./ui";
import { Link } from "../router";

interface Reply { interactionId: string; mode: "AI" | "RULE_BASED" | "NON_AI" | "ABSTAINED"; text: string; level: number; answerRevealed: boolean; citations: { id: string; type: string; refId: string; version: number; title: string }[]; notes: string[]; fallbackReason?: string; cached?: boolean; provider: { name: string; usesExternalModel: boolean }; draftOnly?: boolean }

const MODE_LABEL: Record<string, string> = { AI: "Written by an AI model", RULE_BASED: "Built from approved material by fixed rules (not an AI model)", NON_AI: "Approved material, shown without AI", ABSTAINED: "No answer: nothing approved covers this" };

function Citations({ r }: { r: Reply }) {
  if (!r.citations.length) return null;
  return (
    <p className="small" style={{ margin: ".25rem 0" }}><strong>Where this comes from:</strong>{" "}
      {r.citations.map((c, i) => <span key={c.id}>{i ? "; " : ""}[{c.id}] {c.type === "LESSON" ? <Link to={`/lessons/${c.refId}`}>{c.title}</Link> : c.title} (version {c.version})</span>)}</p>
  );
}

function ReplyCard({ r, canReport }: { r: Reply; canReport?: boolean }) {
  const [open, setOpen] = useState(false); const [reason, setReason] = useState(""); const [msg, setMsg] = useState(""); const [err, setErr] = useState<unknown>();
  const send = async () => { setErr(undefined); try { const x = await post<any>(`/ai/interactions/${r.interactionId}/report`, { reason }); setMsg(x.note); setOpen(false); } catch (e) { setErr(e); } };
  return (
    <div className="notice" role="status" aria-live="polite" style={{ maxWidth: "46rem" }}>
      <p className="small" style={{ margin: 0 }}><span className={"tag " + (r.mode === "AI" ? "demo" : "neutral")}>{MODE_LABEL[r.mode]}</span>{r.draftOnly ? " Draft only: not sent to the student." : ""}</p>
      <p style={{ margin: ".5rem 0", whiteSpace: "pre-wrap" }}>{r.text}</p>
      <Citations r={r} />
      <p className="small muted" style={{ margin: ".25rem 0" }}>{r.notes.join(" ")}{r.fallbackReason ? ` (AI not used: ${r.fallbackReason.replace(/_/g, " ").toLowerCase()})` : ""}</p>
      {canReport && !msg ? (open ? (
        <div><label htmlFor={`rep-${r.interactionId}`}>What looks wrong?</label><input id={`rep-${r.interactionId}`} type="text" value={reason} onChange={(e) => setReason(e.target.value)} style={{ maxWidth: "30rem" }} />
          <div className="row" style={{ marginTop: ".5rem" }}><button className="btn" disabled={reason.trim().length < 5} onClick={send}>Send to a teacher</button><button className="btn quiet" onClick={() => setOpen(false)}>Cancel</button></div></div>
      ) : <button className="btn quiet" onClick={() => setOpen(true)}>This looks wrong: ask a teacher</button>) : null}
      {msg ? <p className="small" role="status">{msg}</p> : null}<ErrorNote error={err} />
    </div>
  );
}

/** Shown on a practice question only when every AI switch is on. Hints and lessons work without it. */
export function TutorPanel({ questionId }: { questionId: string }) {
  const [st] = useLoad(() => get<any>("/ai/status"), []);
  const [r, setR] = useState<Reply | null>(null); const [err, setErr] = useState<unknown>(); const [busy, setBusy] = useState(false);
  if (!st?.features?.TUTOR) return null;
  const ask = async () => { setBusy(true); setErr(undefined); try { setR(await post<Reply>("/ai/tutor", { questionId })); } catch (e) { setErr(e); } setBusy(false); };
  return (
    <section aria-label="Tutor" style={{ margin: "1rem 0" }}>
      <button className="btn quiet" disabled={busy} onClick={ask}>{r ? "Another nudge" : "Ask the tutor for a hint"}</button>
      <span className="small muted"> The tutor gives hints first and shows the full solution only after you have worked on the question.</span>
      <ErrorNote error={err} />{r ? <ReplyCard r={r} canReport /> : null}
    </section>
  );
}

/** Staff only: related approved material and a draft. It is never sent to the student. */
export function DoubtSuggest({ doubtId, onUse }: { doubtId: string; onUse(text: string): void }) {
  const [st] = useLoad(() => get<any>("/ai/status"), []);
  const [r, setR] = useState<Reply | null>(null); const [err, setErr] = useState<unknown>();
  if (!st?.features?.DOUBT_ASSIST) return null;
  return (
    <section aria-label="Suggestions from approved material" style={{ margin: "1rem 0" }}>
      <button className="btn quiet" onClick={async () => { setErr(undefined); try { setR(await post<Reply>(`/ai/doubts/${doubtId}/suggest`)); } catch (e) { setErr(e); } }}>Suggest from approved material</button>
      <ErrorNote error={err} />
      {r ? <><ReplyCard r={r} />{r.mode !== "ABSTAINED" ? <button className="btn quiet" onClick={() => onUse(r.text.replace(/\s*\[E\d+\]/g, ""))}>Put this in my answer box to edit</button> : null}</> : null}
    </section>
  );
}

/** Student-facing status and personal switch. */
export function AiStudentCard() {
  const [st, e, reload] = useLoad(() => get<any>("/ai/status"), []);
  const [err, setErr] = useState<unknown>(); const [local, setLocal] = useState<boolean | null>(null); // the switch moves at once; it goes back only if saving fails
  if (e) return <ErrorNote error={e} />;
  if (!st) return <Loading />;
  return (
    <section aria-labelledby="ai-h"><h2 id="ai-h">AI helpers</h2>
      <p className="small muted">{st.note}</p>
      {st.available || st.reason === "USER_OPTED_OUT" ? (
        <><p>{st.available ? "Your institute has turned on the helpers: a hint-first tutor and plan explanations." : "You have turned the helpers off for yourself. Turn them back on any time."} Provider: {st.provider.name}{st.provider.usesExternalModel ? " (an external AI service)" : " (not an AI model)"}.</p>
          <label className="opt" style={{ maxWidth: "26rem" }}><input type="checkbox" checked={local ?? st.userEnabled} onChange={async (ev) => { setErr(undefined); setLocal(ev.target.checked); try { await put("/me/ai", { enabled: ev.target.checked }); reload(); } catch (x) { setErr(x); } finally { setLocal(null); } }} /><span>Use AI helpers</span></label></>
      ) : <p>{st.reasonText ?? "AI helpers are not available."} Hints, lessons and your teachers are always available.</p>}
      <ErrorNote error={err} />
    </section>
  );
}

/** Institute admin controls and the usage numbers. */
export function AiAdminCard() {
  const [d, e, reload] = useLoad(() => get<any>("/admin/ai"), []);
  const [f, setF] = useState<any>(null); const [err, setErr] = useState<unknown>(); const [saved, setSaved] = useState(false);
  if (e) return <ErrorNote error={e} />;
  if (!d) return <Loading />;
  const s = f ?? d.settings; const set = (k: string, v: any) => { setF({ ...s, [k]: v }); setSaved(false); };
  const save = async () => { setErr(undefined); try { await put("/admin/ai", { enabled: s.enabled, tutor: s.tutor, doubtAssist: s.doubtAssist, planExplain: s.planExplain, authoring: !!s.authoring, dailyUserLimit: Number(s.dailyUserLimit), monthlyBudgetMicros: Number(s.monthlyBudgetMicros) }); setSaved(true); reload(); } catch (x) { setErr(x); } };
  const u = d.usageThisMonth;
  return (
    <section aria-labelledby="aia-h"><h2 id="aia-h">AI helpers</h2>
      <p className="small muted">{d.note}</p>
      <p>Installation: provider <strong>{d.platform.provider}</strong>{d.platform.usesExternalModel ? " (external AI service)" : " (no external model)"}. {d.platform.blockedText ? <span className="tag bad">{d.platform.blockedText}</span> : <span className="tag ok">Available</span>}</p>
      <label className="opt" style={{ maxWidth: "28rem" }}><input type="checkbox" checked={s.enabled} onChange={(ev) => set("enabled", ev.target.checked)} /><span>Turn AI helpers on for this institute</span></label>
      <fieldset className="options"><legend>Which helpers</legend>
        {[["tutor", "Hint-first tutor for students"], ["planExplain", "Plan explanations for students"], ["doubtAssist", "Suggestions for teachers answering doubts (drafts only)"], ["authoring", "Drafts for content authors: machine translations and draft questions (never published without review)"]].map(([k, l]) => <label key={k} className="opt" style={{ maxWidth: "34rem" }}><input type="checkbox" checked={s[k]} onChange={(ev) => set(k, ev.target.checked)} /><span>{l}</span></label>)}</fieldset>
      <div className="row"><div className="field"><label htmlFor="ai-lim">Most helper requests per person per day</label><input id="ai-lim" type="text" inputMode="numeric" value={s.dailyUserLimit} onChange={(ev) => set("dailyUserLimit", ev.target.value)} style={{ maxWidth: "8rem" }} /></div>
        <div className="field"><label htmlFor="ai-bud">Monthly budget (millionths of the cost unit)</label><input id="ai-bud" type="text" inputMode="numeric" value={s.monthlyBudgetMicros} onChange={(ev) => set("monthlyBudgetMicros", ev.target.value)} style={{ maxWidth: "14rem" }} /></div></div>
      <button className="btn" onClick={save}>Save AI settings</button>{saved ? <span role="status" className="small"> Saved.</span> : null}<ErrorNote error={err} />
      <h3>This month</h3>
      <p className="small">{u.calls} requests: {u.ok} answered from approved material, {u.fallback} shown without AI, {u.blocked} answers stopped by safety checks, {u.abstained} declined for lack of material, {u.limited} held back by limits, {u.refused} refused during tests. Cost: {u.costMicros} millionths. {u.medianLatencyMs != null ? `Typical response time ${u.medianLatencyMs} ms.` : "Response time is shown after 5 requests."} {u.reportedReplies} replies reported by students.</p>
    </section>
  );
}
