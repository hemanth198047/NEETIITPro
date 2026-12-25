import { useEffect, useState } from "react";
import { get, post, put } from "../api";
import { useLoad, ErrorNote, Loading } from "./ui";
import { Link } from "../router";
import { tx } from "../i18n";

interface Reply { interactionId: string; mode: "AI" | "RULE_BASED" | "NON_AI" | "ABSTAINED"; text: string; level: number; answerRevealed: boolean; citations: { id: string; type: string; refId: string; version: number; title: string }[]; notes: string[]; fallbackReason?: string; cached?: boolean; provider: { name: string; usesExternalModel: boolean }; draftOnly?: boolean }

const MODE_LABEL: Record<string, string> = { AI: "Written by an AI model", RULE_BASED: "Built from approved material by fixed rules (not an AI model)", NON_AI: "Approved material, shown without AI", ABSTAINED: "No answer: nothing approved covers this" };

function Citations({ r }: { r: Reply }) {
  if (!r.citations.length) return null;
  return (
    <p className="small" style={{ margin: ".25rem 0" }}><strong>{tx("ai.whereThisComesFrom")}</strong>{" "}
      {r.citations.map((c, i) => <span key={c.id}>{i ? "; " : ""}[{c.id}] {c.type === "LESSON" ? <Link to={`/lessons/${c.refId}`}>{c.title}</Link> : c.title} {tx("ai.version")}{" "}{c.version})</span>)}</p>
  );
}

function ReplyCard({ r, canReport }: { r: Reply; canReport?: boolean }) {
  const [open, setOpen] = useState(false); const [reason, setReason] = useState(""); const [msg, setMsg] = useState(""); const [err, setErr] = useState<unknown>();
  const send = async () => { setErr(undefined); try { const x = await post<any>(`/ai/interactions/${r.interactionId}/report`, { reason }); setMsg(x.note); setOpen(false); } catch (e) { setErr(e); } };
  return (
    <div className="notice" role="status" aria-live="polite" style={{ maxWidth: "46rem" }}>
      <p className="small" style={{ margin: 0 }}><span className={"tag " + (r.mode === "AI" ? "demo" : "neutral")}>{MODE_LABEL[r.mode]}</span>{r.draftOnly ? (" " + tx("ai.draftOnlyNotSentTo")) : ""}</p>
      <p style={{ margin: ".5rem 0", whiteSpace: "pre-wrap" }}>{r.text}</p>
      <Citations r={r} />
      <p className="small muted" style={{ margin: ".25rem 0" }}>{r.notes.join(" ")}{r.fallbackReason ? ` (AI not used: ${r.fallbackReason.replace(/_/g, " ").toLowerCase()})` : ""}</p>
      {canReport && !msg ? (open ? (
        <div><label htmlFor={`rep-${r.interactionId}`}>{tx("ai.whatLooksWrong")}</label><input id={`rep-${r.interactionId}`} type="text" value={reason} onChange={(e) => setReason(e.target.value)} style={{ maxWidth: "30rem" }} />
          <div className="row" style={{ marginTop: ".5rem" }}><button className="btn" disabled={reason.trim().length < 5} onClick={send}>{tx("ai.sendToATeacher")}</button><button className="btn quiet" onClick={() => setOpen(false)}>{tx("ai.cancel")}</button></div></div>
      ) : <button className="btn quiet" onClick={() => setOpen(true)}>{tx("ai.thisLooksWrongAskA")}</button>) : null}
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
    <section aria-label={tx("ai.tutor")} style={{ margin: "1rem 0" }}>
      <button className="btn quiet" disabled={busy} onClick={ask}>{r ? tx("ai.anotherNudge") : tx("ai.askTheTutorForA")}</button>
      <span className="small muted"> {tx("ai.theTutorGivesHintsFirst")}</span>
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
    <section aria-label={tx("ai.suggestionsFromApprovedMaterial")} style={{ margin: "1rem 0" }}>
      <button className="btn quiet" onClick={async () => { setErr(undefined); try { setR(await post<Reply>(`/ai/doubts/${doubtId}/suggest`)); } catch (e) { setErr(e); } }}>{tx("ai.suggestFromApprovedMaterial")}</button>
      <ErrorNote error={err} />
      {r ? <><ReplyCard r={r} />{r.mode !== "ABSTAINED" ? <button className="btn quiet" onClick={() => onUse(r.text.replace(/\s*\[E\d+\]/g, ""))}>{tx("ai.putThisInMyAnswer")}</button> : null}</> : null}
    </section>
  );
}

/** Student-facing status and personal switch. */
export function AiStudentCard() {
  const [st, e, reload] = useLoad(() => get<any>("/ai/status"), []);
  const [err, setErr] = useState<unknown>(); const [local, setLocal] = useState<boolean | null>(null); // the switch moves at once; it goes back only if saving fails
  // keep the new position until the reloaded status agrees (clearing it earlier made the switch flick back for a moment)
  useEffect(() => { if (local !== null && st && st.userEnabled === local) setLocal(null); }, [st, local]);
  if (e) return <ErrorNote error={e} />;
  if (!st) return <Loading />;
  return (
    <section aria-labelledby="ai-h"><h2 id="ai-h">{tx("ai.aiHelpers")}</h2>
      <p className="small muted">{st.note}</p>
      {st.available || st.reason === "USER_OPTED_OUT" ? (
        <><p>{st.available ? tx("ai.yourInstituteHasTurnedOn") : tx("ai.youHaveTurnedTheHelpers")} {tx("ai.provider")}{" "}{st.provider.name}{st.provider.usesExternalModel ? (" " + tx("ai.anExternalAiService")) : (" " + tx("ai.notAnAiModel"))}.</p>
          <label className="opt" style={{ maxWidth: "26rem" }}><input type="checkbox" checked={local ?? st.userEnabled} onChange={async (ev) => { const v = ev.target.checked; setErr(undefined); setLocal(v); try { await put("/me/ai", { enabled: v }); reload(); } catch (x) { setErr(x); setLocal(null); } }} /><span>{tx("ai.useAiHelpers")}</span></label></>
      ) : <p>{st.reasonText ?? tx("ai.aiHelpersAreNotAvailable")} {tx("ai.hintsLessonsAndYourTeachers")}</p>}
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
  const save = async () => { setErr(undefined); try { await put("/admin/ai", { enabled: s.enabled, tutor: s.tutor, doubtAssist: s.doubtAssist, planExplain: s.planExplain, authoring: !!s.authoring, languageHelp: !!s.languageHelp, dailyUserLimit: Number(s.dailyUserLimit), monthlyBudgetMicros: Number(s.monthlyBudgetMicros) }); setSaved(true); reload(); } catch (x) { setErr(x); } };
  const u = d.usageThisMonth;
  return (
    <section aria-labelledby="aia-h"><h2 id="aia-h">{tx("ai.aiHelpers")}</h2>
      <p className="small muted">{d.note}</p>
      <p>{tx("ai.installationProvider")}{" "}<strong>{d.platform.provider}</strong>{d.platform.usesExternalModel ? (" " + tx("ai.externalAiService")) : (" " + tx("ai.noExternalModel"))}. {d.platform.blockedText ? <span className="tag bad">{d.platform.blockedText}</span> : <span className="tag ok">{tx("ai.available")}</span>}</p>
      <label className="opt" style={{ maxWidth: "28rem" }}><input type="checkbox" checked={s.enabled} onChange={(ev) => set("enabled", ev.target.checked)} /><span>{tx("ai.turnAiHelpersOnFor")}</span></label>
      <fieldset className="options"><legend>{tx("ai.whichHelpers")}</legend>
        {[["tutor", "Hint-first tutor for students"], ["planExplain", "Plan explanations for students"], ["doubtAssist", "Suggestions for teachers answering doubts (drafts only)"], ["authoring", "Drafts for content authors: machine translations and draft questions (never published without review)"], ["languageHelp", "Explanations for students in simpler English, Hindi or Telugu (AI-written, not reviewed by a teacher; never during tests)"]].map(([k, l]) => <label key={k} className="opt" style={{ maxWidth: "34rem" }}><input type="checkbox" checked={s[k]} onChange={(ev) => set(k, ev.target.checked)} /><span>{l}</span></label>)}</fieldset>
      <div className="row"><div className="field"><label htmlFor="ai-lim">{tx("ai.mostHelperRequestsPerPerson")}</label><input id="ai-lim" type="text" inputMode="numeric" value={s.dailyUserLimit} onChange={(ev) => set("dailyUserLimit", ev.target.value)} style={{ maxWidth: "8rem" }} /></div>
        <div className="field"><label htmlFor="ai-bud">{tx("ai.monthlyBudgetMillionthsOfThe")}</label><input id="ai-bud" type="text" inputMode="numeric" value={s.monthlyBudgetMicros} onChange={(ev) => set("monthlyBudgetMicros", ev.target.value)} style={{ maxWidth: "14rem" }} /></div></div>
      <button className="btn" onClick={save}>{tx("ai.saveAiSettings")}</button>{saved ? <span role="status" className="small"> {tx("ai.saved")}</span> : null}<ErrorNote error={err} />
      <h3>{tx("ai.thisMonth")}</h3>
      <p className="small">{u.calls} {tx("ai.requests")}{" "}{u.ok} {tx("ai.answeredFromApprovedMaterial")}{" "}{u.fallback} {tx("ai.shownWithoutAi")}{" "}{u.blocked} {tx("ai.answersStoppedBySafetyChecks")}{" "}{u.abstained} {tx("ai.declinedForLackOfMaterial")}{" "}{u.limited} {tx("ai.heldBackByLimits")}{" "}{u.refused} {tx("ai.refusedDuringTestsCost")}{" "}{u.costMicros} {tx("ai.millionths")}{" "}{u.medianLatencyMs != null ? `Typical response time ${u.medianLatencyMs} ms.` : tx("ai.responseTimeIsShownAfter")} {u.reportedReplies} {tx("ai.repliesReportedByStudents")}</p>
    </section>
  );
}

/** AI-02 language help: an unreviewed, labelled explanation of a question or lesson section in simpler English, Hindi or Telugu. */
export function ExplainButton({ questionId, lessonId, sectionId }: { questionId?: string; lessonId?: string; sectionId?: string }) {
  const [st] = useLoad(() => get<any>("/ai/status").catch(() => null), []);
  const [r, setR] = useState<Reply | null>(null); const [err, setErr] = useState<unknown>(); const [busy, setBusy] = useState(false); const [lang, setLang] = useState("hi");
  if (!st?.features?.LANGUAGE_HELP) return null;
  const ask = async () => { setBusy(true); setErr(undefined); try { setR(await post<Reply>("/ai/explain", { questionId, lessonId, sectionId, language: lang })); } catch (e) { setErr(e); } setBusy(false); };
  return (
    <section aria-label={tx("ai.explainInOtherWords")} className="no-print" style={{ margin: ".75rem 0" }}>
      <div className="row small">
        <label>{tx("ai.explainAiNotReviewedIn")}{" "}<select value={lang} onChange={(e) => setLang(e.target.value)}><option value="en">{tx("ai.simplerEnglish")}</option><option value="hi">हिन्दी</option><option value="te">తెలుగు</option></select></label>
        <button className="btn quiet" disabled={busy} onClick={ask}>{busy ? tx("ai.asking") : tx("ai.explain")}</button>
      </div>
      <ErrorNote error={err} />
      {r ? <ReplyCard r={r} canReport /> : null}
    </section>
  );
}
