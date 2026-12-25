import { useState } from "react";
import { WeeklySummary } from "../components/AccountExtras";
import { ApiError, client, get, post, SUBJECT_NAME } from "../api";
import { useAuth } from "../auth";
import { DemoTag, ErrorNote, Loading, pct, useLoad } from "../components/ui";
import { ItemTools, PrerequisitePanel, QuestionForm } from "../components/studioTools";
import { tx } from "../i18n";
import { ChildGrowth } from "./Growth";
import { GapsReport, type Diagnosis } from "./Gaps";

// ------------------------------------------------------------------ sign in
// ------------------------------------------------------------------ family: parent and student views
export function FamilyPage() {
  const { has } = useAuth();
  return has("PARENT") ? <ParentView /> : <StudentLinksView />;
}

function ParentView() {
  const [links, error, reload] = useLoad(() => get<{ links: any[] }>("/parent/links"), []);
  const [email, setEmail] = useState(""); const [msg, setMsg] = useState(""); const [err, setErr] = useState<unknown>();
  const [child, setChild] = useState<string | null>(null);
  const request = async (e: React.FormEvent) => {
    e.preventDefault(); setErr(undefined);
    try { const r = await post<{ message: string }>("/parent/links", { studentEmail: email }); setMsg(r.message); setEmail(""); reload(); } catch (x) { setErr(x); }
  };
  return (
    <div className="page">
      <h1>{tx("dash.yourChildren")}</h1>
      <p className="lede">{tx("dash.youSeeAChildS")}</p>
      <ErrorNote error={error} />
      {!links ? <Loading /> : links.links.length === 0 ? <p className="empty">{tx("dash.noLinkedChildrenYetSend")}</p> : (
        <ul className="list">{links.links.map((l) => (
          <li key={l.id}>
            <div><div className="title">{l.studentName ?? l.studentEmail}</div><div className="small muted">{l.status === "APPROVED" ? tx("dash.approved") : l.status === "PENDING" ? tx("dash.waitingForYourChildTo") : l.status === "REJECTED" ? tx("dash.declinedByYourChild") : tx("dash.accessWithdrawnByYourChild")}</div></div>
            {l.status === "APPROVED" ? <button className="btn quiet" onClick={() => setChild(l.studentId)}>{tx("dash.viewProgress")}</button> : null}
          </li>
        ))}</ul>
      )}
      {child ? <ChildSummary id={child} /> : null}
      <h2>{tx("dash.linkAChild")}</h2>
      <form onSubmit={request}>
        <div className="field"><label htmlFor="se">{tx("dash.yourChildSNeetiitproEmail")}</label><input id="se" type="email" value={email} onChange={(e) => setEmail(e.target.value)} /></div>
        <button className="btn" disabled={!email}>{tx("dash.sendRequest")}</button>
      </form>
      {msg ? <div className="notice" role="status" style={{ marginTop: "1rem" }}><p>{msg}</p></div> : null}
      <ErrorNote error={err} />
    </div>
  );
}

function ChildSummary({ id }: { id: string }) {
  const [s, error] = useLoad(() => get<any>(`/parent/children/${id}/summary`), [id]);
  if (error) return <ErrorNote error={error} />;
  if (!s) return <Loading what={tx("dash.loadingSummary")} />;
  if (s.notShared) return <section aria-labelledby="child-h"><h2 id="child-h">{tx("dash.yourChildSProgress")}</h2><p className="notice">{s.note}</p><WeeklySummary id={id} /></section>;
  return (
    <section aria-labelledby="child-h">
      <h2 id="child-h">{s.studentName}</h2>
      <div className="notice"><p>{s.guidance}</p></div>
      <div className="stats">
        <div className="stat"><b>{s.practice.answered}</b><span>{tx("dash.practiceQuestionsAnswered")}</span></div>
        <div className="stat"><b>{pct(s.practice.correct, s.practice.answered)}</b><span>{tx("dash.practiceAccuracy")}</span></div>
        <div className="stat"><b>{s.tests.length}</b><span>{tx("dash.testsCompleted")}</span></div>
      </div>
      <h3>{tx("dash.lessons")}</h3>
      {s.lessonProgressBySubject.length === 0 ? <p className="muted">{tx("dash.noLessonsOpenedYet")}</p> :
        <ul>{s.lessonProgressBySubject.map((l: any) => <li key={l.subject}>{SUBJECT_NAME[l.subject]}: {l.lessonsRead} {tx("dash.readOf")}{" "}{l.lessonsOpened} {tx("dash.opened")}</li>)}</ul>}
      <h3>{tx("dash.tests")}</h3>
      {s.tests.length === 0 ? <p className="muted">{tx("dash.noTestsYet")}</p> : <ul>{s.tests.map((t: any, i: number) => <li key={i}>{t.title}: {t.score} / {t.maxScore} ({new Date(t.submittedAt).toLocaleDateString("en-IN", { timeZone: "Asia/Kolkata" })})</li>)}</ul>}
      <WeeklySummary id={id} />
      <ChildGrowth id={id} />
      <ChildGaps id={id} />
      <h3>{tx("dash.areasToSupport")}</h3>
      {s.focusAreas.length === 0 ? <p className="muted">{tx("dash.nothingFlaggedRightNow")}</p> : <ul>{s.focusAreas.map((f: any, i: number) => <li key={i}><strong>{f.concept}</strong>: {f.explanation}</li>)}</ul>}
    </section>
  );
}

/** The child's current gaps, read-only: what to fix first and how each skill stands (no practice buttons for a parent). */
function ChildGaps({ id }: { id: string }) {
  const [d, err] = useLoad(() => get<Diagnosis>(`/parent/children/${id}/diagnosis`), [id]);
  return (
    <section aria-labelledby="cgaps-h">
      <h3 id="cgaps-h">{tx("growth.parentGaps")}</h3>
      <ErrorNote error={err} />
      {d ? <GapsReport d={d} student={false} /> : err ? null : <Loading />}
    </section>
  );
}

function StudentLinksView() {
  const [d, error, reload] = useLoad(() => get<{ links: any[]; sharingPolicy: string }>("/me/parent-links"), []);
  const [err, setErr] = useState<unknown>();
  const decide = async (id: string, decision: string) => { setErr(undefined); try { await post(`/me/parent-links/${id}/decision`, { decision }); reload(); } catch (e) { setErr(e); } };
  return (
    <div className="page">
      <h1>{tx("dash.familyAccess")}</h1>
      <p className="lede">{tx("dash.parentsCanFollowYourProgress")}</p>
      <ErrorNote error={error ?? err} />
      {!d ? <Loading /> : (
        <>
          <div className="notice"><p>{d.sharingPolicy}</p></div>
          {d.links.length === 0 ? <p className="empty">{tx("dash.noRequestsAParentCan")}</p> : (
            <ul className="list">{d.links.map((l) => (
              <li key={l.id}>
                <div><div className="title">{l.parentName}</div><div className="small muted">{l.parentEmail}{tx("dash.requested")}{" "}{new Date(l.requestedAt).toLocaleDateString("en-IN", { timeZone: "Asia/Kolkata" })}</div></div>
                {l.status === "PENDING" ? <div className="row"><button className="btn" onClick={() => decide(l.id, "APPROVE")}>{tx("dash.approve")}</button><button className="btn quiet" onClick={() => decide(l.id, "REJECT")}>{tx("dash.decline")}</button></div>
                  : l.status === "APPROVED" ? <div className="row"><span className="tag ok">{tx("dash.approved")}</span><button className="btn quiet" onClick={() => decide(l.id, "REVOKE")}>{tx("dash.withdrawAccess")}</button></div>
                  : <span className="tag neutral">{l.status === "REJECTED" ? tx("dash.declined") : tx("dash.withdrawn")}</span>}
              </li>
            ))}</ul>
          )}
        </>
      )}
    </div>
  );
}

// ------------------------------------------------------------------ content studio
const WF: Record<string, string> = { DRAFT: "Draft", IN_REVIEW: "In review", CHANGES_REQUESTED: "Changes requested", APPROVED: "Approved", PUBLISHED: "Published", PUBLISHED_DEMO: "Published as demo", RETIRED: "Retired" };
const NEXT: Record<string, { to: string; label: string; role: string }[]> = {
  DRAFT: [{ to: "IN_REVIEW", label: "Submit for review", role: "CONTENT_AUTHOR" }],
  CHANGES_REQUESTED: [{ to: "IN_REVIEW", label: "Resubmit for review", role: "CONTENT_AUTHOR" }],
  IN_REVIEW: [{ to: "APPROVED", label: "Approve academically", role: "CONTENT_REVIEWER" }, { to: "CHANGES_REQUESTED", label: "Request changes", role: "CONTENT_REVIEWER" }],
  APPROVED: [{ to: "PUBLISHED", label: "Publish", role: "CONTENT_APPROVER" }],
  PUBLISHED_DEMO: [{ to: "IN_REVIEW", label: "Start expert review", role: "CONTENT_REVIEWER" }, { to: "RETIRED", label: "Retire", role: "CONTENT_APPROVER" }],
  PUBLISHED: [{ to: "RETIRED", label: "Retire", role: "CONTENT_APPROVER" }],
};

export function StudioItems() {
  const { has } = useAuth();
  const [state, setState] = useState("");
  const [items, error, reload] = useLoad(() => client.getStudioItems<{ items: any[] }>({ state: state || undefined }), [state]);
  const [open, setOpen] = useState<any>(null);
  const [comment, setComment] = useState(""); const [err, setErr] = useState<unknown>();
  const [draft, setDraft] = useState({ title: "", subject: "PHYSICS", conceptCode: "", text: "" });
  const openItem = async (t: string, id: string) => { setErr(undefined); try { setOpen(await get(`/studio/items/${t}/${id}`)); setComment(""); } catch (e) { setErr(e); } };
  const move = async (to: string) => {
    setErr(undefined);
    try { await post(`/studio/items/${open.type}/${open.id}/transition`, { to, expectedRowVersion: open.rowVersion, comment: comment || null }); await openItem(open.type, open.id); reload(); }
    catch (e) { setErr(e); if (e instanceof ApiError && e.code === "STALE_VERSION") await openItem(open.type, open.id); }
  };
  const create = async (e: React.FormEvent) => {
    e.preventDefault(); setErr(undefined);
    try {
      const r = await post<any>("/studio/lessons", { title: draft.title, subject: draft.subject, conceptCode: draft.conceptCode,
        body: { objectives: [], prerequisites: [], sections: [{ id: "main", title: draft.title, modes: ["quick", "standard", "deep"], blocks: [{ type: "p", text: draft.text }] }], flashcards: [] } });
      setDraft({ title: "", subject: "PHYSICS", conceptCode: "", text: "" }); reload(); openItem("LESSON", r.id);
    } catch (x) { setErr(x); }
  };
  return (
    <div>
      <ErrorNote error={error ?? err} />
      <div className="field" style={{ maxWidth: "16rem" }}>
        <label htmlFor="st">{tx("dash.show")}</label>
        <select id="st" value={state} onChange={(e) => setState(e.target.value)}><option value="">{tx("dash.allStates")}</option>{Object.entries(WF).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select>
      </div>
      {!items ? <Loading /> : (
        <div className="table-wrap"><table>
          <thead><tr><th scope="col">{tx("dash.item")}</th><th scope="col">{tx("dash.type")}</th><th scope="col">{tx("dash.subject")}</th><th scope="col">{tx("dash.state")}</th><th scope="col">{tx("dash.academicStatus")}</th><th className="num" scope="col">{tx("dash.version")}</th></tr></thead>
          <tbody>{items.items.map((i) => (
            <tr key={i.type + i.id}><td><button className="btn quiet" style={{ minHeight: 32, padding: ".2rem .4rem" }} onClick={() => openItem(i.type, i.id)}>{i.id}</button></td>
              <td>{i.type === "LESSON" ? tx("dash.lesson") : i.type === "QUESTION" ? tx("dash.question") : i.type}</td><td>{SUBJECT_NAME[i.subject]}</td><td>{WF[i.workflowState]}</td><td><DemoTag status={i.academicStatus} /></td><td className="num">{i.latestVersion}</td></tr>
          ))}</tbody>
        </table></div>
      )}
      {open ? (
        <section aria-labelledby="item-h" style={{ marginTop: "1.5rem" }}>
          <h2 id="item-h">{open.title ?? open.stem?.slice(0, 80) ?? open.id}</h2>
          <p className="small muted">{open.type} {open.id}{tx("dash.versionB")}{" "}{open.latestVersion}{open.publishedVersion ? ` (learners see v${open.publishedVersion})` : ""}. {open.authorLabel}{tx("dash.licence")}{" "}{open.license}{tx("dash.rights")}{" "}{open.rightsStatus}.</p>
          <p><strong>{tx("dash.stateB")}</strong> <span data-testid="wf-state">{WF[open.workflowState]}</span></p>
          {open.stem ? <p className="stem">{open.stem}</p> : null}
          <div className="field"><label htmlFor="cm">{tx("dash.reviewComment")}{" "}{open.workflowState === "IN_REVIEW" ? tx("dash.requiredWhenRequestingChanges") : tx("dash.optional")}</label><textarea id="cm" rows={3} value={comment} onChange={(e) => setComment(e.target.value)} /></div>
          <div className="row">
            {(NEXT[open.workflowState] ?? []).filter((n) => has(n.role)).map((n) => <button key={n.to} className="btn" onClick={() => move(n.to)}>{n.label}</button>)}
            {(NEXT[open.workflowState] ?? []).filter((n) => has(n.role)).length === 0 ? <span className="small muted">{tx("dash.noActionAvailableToYour")}</span> : null}
          </div>
          <h3>{tx("dash.history")}</h3>
          {open.history.length === 0 ? <p className="muted small">{tx("dash.noWorkflowEventsYetSeeded")}</p> :
            <ol className="small">{open.history.map((h: any, i: number) => <li key={i}>{WF[h.from] ?? h.from} → {WF[h.to]} {tx("dash.by")}{" "}{h.actor ?? tx("dash.system")} {tx("dash.on")}{" "}{new Date(h.at).toLocaleString("en-IN", { timeZone: "Asia/Kolkata" })} {tx("dash.ist")}{h.comment ? `: “${h.comment}”` : ""}</li>)}</ol>}
          <ItemTools item={open} onChanged={() => { openItem(open.type, open.id); reload(); }} />
        </section>
      ) : null}
      {has("CONTENT_AUTHOR") ? (
        <section aria-labelledby="new-h">
          <h2 id="new-h">{tx("dash.newDraftLesson")}</h2>
          <p className="small muted">{tx("dash.phaseEditorOneTextSection")}</p>
          <form onSubmit={create}>
            <div className="field"><label htmlFor="nt">{tx("dash.title")}</label><input id="nt" type="text" value={draft.title} onChange={(e) => setDraft({ ...draft, title: e.target.value })} /></div>
            <div className="field"><label htmlFor="ns">{tx("dash.subject")}</label><select id="ns" value={draft.subject} onChange={(e) => setDraft({ ...draft, subject: e.target.value })}>{Object.entries(SUBJECT_NAME).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
            <div className="field"><label htmlFor="nc">{tx("dash.conceptCode")}</label><input id="nc" type="text" value={draft.conceptCode} onChange={(e) => setDraft({ ...draft, conceptCode: e.target.value })} /><p className="hint-text">{tx("dash.forExamplePhyKinProjectile")}</p></div>
            <div className="field"><label htmlFor="nx">{tx("dash.text")}</label><textarea id="nx" rows={5} value={draft.text} onChange={(e) => setDraft({ ...draft, text: e.target.value })} /></div>
            <button className="btn" disabled={!draft.title || !draft.conceptCode || !draft.text}>{tx("dash.createDraft")}</button>
          </form>
        </section>
      ) : null}
      {has("CONTENT_AUTHOR") ? <QuestionForm onCreated={() => reload()} /> : null}
    </div>
  );
}

// ------------------------------------------------------------------ curriculum, sources and coverage
/** Phase 9: whether each advertised exam may be called complete (all release gates pass). */
function LaunchStatus() {
  const [st] = useLoad(() => get<any>("/launch/status"), []);
  if (!st) return null;
  return <ul className="list" aria-label={tx("dash.launchStatus")}>{st.exams.map((e: any) => <li key={e.exam}><strong>{({ NEET_UG: "NEET-UG", JEE_MAIN_P1: "JEE Main", JEE_ADVANCED: "JEE Advanced" } as Record<string, string>)[e.exam]} {e.year}:</strong> {e.label}</li>)}</ul>;
}

export function CurriculumPage() {
  const { has } = useAuth();
  const canCoverage = ["INSTITUTE_ADMIN", "PLATFORM_ADMIN", "CONTENT_REVIEWER", "CONTENT_APPROVER", "TEACHER"].some(has);
  const [profiles, e1] = useLoad(() => get<{ profiles: any[] }>("/exam-profiles"), []);
  const [sources, e2] = useLoad(() => get<{ sources: any[] }>("/sources"), []);
  const [pid, setPid] = useState("");
  const [cov, e3] = useLoad(() => (pid && canCoverage ? get<any>(`/admin/coverage?profile=${pid}`) : Promise.resolve(null)), [pid]);
  const [syl, e4] = useLoad(() => (pid ? get<{ nodes: any[] }>(`/exam-profiles/${pid}/syllabus`) : Promise.resolve(null)), [pid]);
  return (
    <div className="page">
      <h1>{tx("dash.examsSyllabusAndCoverage")}</h1>
      <LaunchStatus />
      <p className="lede">{tx("dash.examRulesComeFromOfficial")}</p>
      <ErrorNote error={e1 ?? e2 ?? e3 ?? e4} />
      <h2>{tx("dash.examProfiles")}</h2>
      {!profiles ? <Loading /> : (
        <ul className="list">{profiles.profiles.map((p) => (
          <li key={p.id}>
            <div style={{ maxWidth: "44rem" }}><div className="title">{p.id}</div><div className="small muted">{p.label}</div>
              <div className="small">{p.verifiedSyllabusNodes} {tx("dash.of")}{" "}{p.syllabusNodes} {tx("dash.syllabusNodesVerified")}{" "}{p.officialSimulationAllowed ? tx("dash.officialSimulationAllowed") : tx("dash.notAllowedAsAnOfficial")}</div></div>
            <div className="row"><span className={"tag " + (p.status === "VERIFIED" ? "ok" : "demo")}>{p.status === "VERIFIED" ? tx("dash.verified") : tx("dash.draft")}</span><button className="btn quiet" onClick={() => setPid(p.id)}>{tx("dash.showSyllabus")}</button></div>
          </li>
        ))}</ul>
      )}
      {pid && syl ? (
        <section aria-labelledby="syl-h">
          <h2 id="syl-h">{pid}{tx("dash.syllabusMap")}</h2>
          <div className="notice warn"><p>{tx("dash.unitHeadingsOnlyNoNode")}</p></div>
          <div className="table-wrap"><table>
            <thead><tr><th scope="col">{tx("dash.level")}</th><th scope="col">{tx("dash.subject")}</th><th scope="col">{tx("dash.title")}</th><th scope="col">{tx("dash.verification")}</th>{cov ? <><th className="num" scope="col">{tx("dash.reviewedLessons")}</th><th className="num" scope="col">{tx("dash.demoLessons")}</th><th className="num" scope="col">{tx("dash.demoQuestions")}</th><th scope="col">{tx("dash.releaseStatus")}</th></> : null}</tr></thead>
            <tbody>{syl.nodes.map((n) => { const c = cov?.nodes.find((x: any) => x.nodeId === n.id); return (
              <tr key={n.id}><td>{n.level.toLowerCase()}</td><td>{SUBJECT_NAME[n.subject] ?? n.subject}</td><td>{n.title}</td><td>{n.verification === "VERIFIED" ? tx("dash.verifiedByAReviewer") : n.verification === "EXTRACTED_PENDING_REVIEW" ? tx("dash.extractedFromOfficialTextReview") : tx("dash.unverifiedPartial")}</td>
                {cov ? <><td className="num">{c?.lessonsReviewed ?? 0}</td><td className="num">{c?.lessonsDemo ?? 0}</td><td className="num">{c?.questionsDemo ?? 0}</td><td>{c?.releaseStatus === "REVIEWED_CONTENT" ? tx("dash.reviewedContent") : c?.releaseStatus === "DEMO_ONLY" ? tx("dash.demoOnly") : tx("dash.noContent")}</td></> : null}</tr>); })}</tbody>
          </table></div>
          {cov ? <p className="small muted">{cov.summary.nodesWithHumanReviewedContent} {tx("dash.of")}{" "}{cov.summary.syllabusNodes} {tx("dash.nodesHaveHumanReviewedContent")}{" "}{cov.summary.nodesWithAnyContent} {tx("dash.haveAnyContent")}{" "}{cov.summary.note}</p> : null}
        </section>
      ) : null}
      <PrerequisitePanel />
      <h2>{tx("dash.sourceRegister")}</h2>
      {!sources ? <Loading /> : (
        <div className="table-wrap"><table>
          <thead><tr><th scope="col">{tx("dash.source")}</th><th scope="col">{tx("dash.retrieval")}</th><th scope="col">{tx("dash.verification")}</th><th scope="col">{tx("dash.checksum")}</th><th scope="col">{tx("dash.notes")}</th></tr></thead>
          <tbody>{sources.sources.map((s) => (
            <tr key={s.id}><td>{s.url ? <a href={s.url} rel="noreferrer noopener" target="_blank">{s.title}</a> : s.title}<div className="small muted">{s.id}{s.retrieved_on ? `, retrieved ${s.retrieved_on}` : ""}</div></td>
              <td>{s.retrieval_status}</td><td>{s.verification_status}</td><td>{s.sha256 ? s.sha256.slice(0, 12) + "…" : tx("dash.notComputed")}</td><td className="small">{s.extraction_notes}</td></tr>
          ))}</tbody>
        </table></div>
      )}
    </div>
  );
}
