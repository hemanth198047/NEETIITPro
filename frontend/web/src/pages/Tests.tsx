import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, get, post, put, SUBJECT_NAME, uuid } from "../api";
import { Answer, ClientQuestion, ErrorNote, Loading, QuestionInputs, useLoad } from "../components/ui";
import { Link, navigate } from "../router";
import { Scorecard } from "../components/Scorecard";

interface TestRow { id: string; title: string; label: string; durationSec: number; questionCount: number; demo: boolean; schemeLabel: string; assignedOnly?: boolean; assignment?: { opensAt: string; closesAt: string; state: "UPCOMING" | "OPEN" | "CLOSED"; solutionRelease: string };
  attempts: { id: string; status: string; score: string | null; maxScore: string | null; startedAt: string }[] }

const when = (s: string) => new Date(s).toLocaleString("en-IN", { timeZone: "Asia/Kolkata", dateStyle: "medium", timeStyle: "short" }) + " IST";

export function TestsPage() {
  const [data, error] = useLoad(() => get<{ tests: TestRow[] }>("/tests"), []);
  const [startError, setStartError] = useState<unknown>();
  const [busy, setBusy] = useState("");
  const start = async (id: string) => {
    setBusy(id); setStartError(undefined);
    try { const a = await post<{ attemptId: string }>(`/tests/${id}/attempts`); navigate(`/attempts/${a.attemptId}`); }
    catch (e) { setStartError(e); setBusy(""); }
  };
  if (error) return <ErrorNote error={error} />;
  if (!data) return <Loading what="Loading tests" />;
  return (
    <div className="page">
      <h1>Tests</h1>
      <p className="lede">Timed tests use the server's clock. Your answers save automatically as you go, and you can resume if your connection drops.</p>
      <ErrorNote error={startError} />
      {data.tests.length === 0 ? <p className="empty">No tests are available yet.</p> : null}
      <ul className="list">
        {data.tests.map((t) => {
          const open = t.attempts.find((a) => a.status === "IN_PROGRESS");
          const done = t.attempts.filter((a) => a.status !== "IN_PROGRESS");
          return (
            <li key={t.id}>
              <div style={{ maxWidth: "40rem" }}>
                <div className="title">{t.title}</div>
                <div className="small muted">{t.questionCount} questions, {Math.round(t.durationSec / 60)} minutes. Marking: {t.schemeLabel}</div>
                <div className="small muted">{t.label}</div>
                {t.assignment ? <div className="small"><span className={"tag " + (t.assignment.state === "OPEN" ? "ok" : "neutral")}>{t.assignment.state === "OPEN" ? "Open now" : t.assignment.state === "UPCOMING" ? "Not open yet" : "Closed"}</span> Window: {when(t.assignment.opensAt)} to {when(t.assignment.closesAt)}. One attempt. Solutions {t.assignment.solutionRelease === "AFTER_WINDOW" ? "are released when the window closes" : "are shown after you submit"}.</div> : null}
                {done.length ? <div className="small">Past attempts: {done.map((a, i) => <span key={a.id}>{i ? ", " : ""}<Link to={`/attempts/${a.id}`}>{a.score} / {a.maxScore}</Link></span>)}</div> : null}
              </div>
              <button className="btn" disabled={!!busy || (!!t.assignedOnly && !open && t.assignment?.state !== "OPEN") || (t.assignment?.state === "OPEN" && !open && done.length > 0 && !!t.assignedOnly)} onClick={() => start(t.id)}>{open ? "Resume test" : done.length ? "Take again" : "Start test"}</button>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

interface Item { position: number; question: ClientQuestion; answer: Answer; markedForReview: boolean; confidence?: string | null;
  scored?: { marks: string; max: string; outcome: string; keyPolicy?: string; keyPolicyApplied?: string | null; keyPolicyReason?: string }; answerKey?: { correct?: string[]; value?: string }; solution?: string; optionFeedback?: { id: string; explanation?: string }[] }
interface AttemptView { attemptId: string; testId: string; title: string; label: string; status: string; startedAt: string; deadlineAt: string; serverNow: string;
  durationSec: number; schemeLabel: string; items: Item[]; result?: Result; solutionsWithheld?: boolean; solutionsReleaseAt?: string | null;
  regrades?: { questionId: string; fromVersion: number; toVersion: number; oldScore: string; newScore: string; reason: string; at: string }[] }
interface Result { total: { score: string; max: string; negativeMarksLost: string; correct: number; partial: number; wrong: number; unanswered: number };
  bySubject: Record<string, { score: string; max: string; negativeMarksLost: string; correct?: number; wrong?: number; unanswered?: number; partial?: number }>;
  schemeLabel: string; engineVersion: string; interpretation: string }

export function AttemptPage({ id }: { id: string }) {
  const [view, setView] = useState<AttemptView>();
  const [error, setError] = useState<unknown>();
  const load = useCallback(async () => { try { setView(await get<AttemptView>(`/attempts/${id}`)); } catch (e) { setError(e); } }, [id]);
  useEffect(() => { load(); }, [load]);
  if (error) return <ErrorNote error={error} />;
  if (!view) return <Loading what="Loading test" />;
  return view.status === "IN_PROGRESS" ? <Runner view={view} onFinished={setView} /> : <ResultView view={view} />;
}

function fmt(ms: number) {
  const s = Math.max(0, Math.ceil(ms / 1000));
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), r = s % 60;
  return (h ? `${h}:` : "") + `${String(m).padStart(h ? 2 : 1, "0")}:${String(r).padStart(2, "0")}`;
}

function Runner({ view, onFinished }: { view: AttemptView; onFinished(v: AttemptView): void }) {
  const [answers, setAnswers] = useState<Record<string, Answer>>(() => Object.fromEntries(view.items.map((i) => [i.question.id, i.answer])));
  const [marked, setMarked] = useState<Record<string, boolean>>(() => Object.fromEntries(view.items.map((i) => [i.question.id, i.markedForReview])));
  const [conf, setConf] = useState<Record<string, string | null>>(() => Object.fromEntries(view.items.map((i) => [i.question.id, i.confidence ?? null])));
  const [pos, setPos] = useState(0);
  const offset = useRef(new Date(view.serverNow).getTime() - Date.now()); // server clock is authoritative
  const deadline = new Date(view.deadlineAt).getTime();
  const [now, setNow] = useState(Date.now() + offset.current);
  const pending = useRef(new Map<string, { answer: Answer; markedForReview: boolean; confidence: string | null; clientSeq: number; clientEventId: string }>());
  const seq = useRef(0);
  const [saveState, setSaveState] = useState<"saved" | "saving" | "offline">("saved");
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<unknown>();
  const finishing = useRef(false);
  const dialog = useRef<HTMLDialogElement>(null);

  const finish = useCallback(async (submit: boolean) => {
    if (finishing.current) return;
    finishing.current = true;
    try {
      const v = submit ? await post<AttemptView>(`/attempts/${view.attemptId}/submit`) : await get<AttemptView>(`/attempts/${view.attemptId}`);
      onFinished(v);
    } catch (e) { finishing.current = false; setError(e); }
  }, [view.attemptId, onFinished]);

  const flush = useCallback(async () => {
    if (pending.current.size === 0) return true;
    setSaveState("saving");
    for (const [qid, body] of [...pending.current.entries()]) {
      try {
        await put(`/attempts/${view.attemptId}/responses/${encodeURIComponent(qid)}`, body);
        if (pending.current.get(qid)?.clientSeq === body.clientSeq) pending.current.delete(qid);
      } catch (e) {
        if (e instanceof ApiError && e.status === 409) { finish(false); return false; } // time is up or already submitted
        if (e instanceof ApiError && e.status === 400) { pending.current.delete(qid); setError(e); continue; }
        setSaveState("offline"); return false;
      }
    }
    setSaveState(pending.current.size ? "saving" : "saved");
    return pending.current.size === 0;
  }, [view.attemptId, finish]);

  useEffect(() => {
    const t = setInterval(() => {
      const n = Date.now() + offset.current; setNow(n);
      if (n >= deadline + 1500) finish(false); // server auto-submits saved answers at the deadline
    }, 500);
    const s = setInterval(() => { flush(); }, 3000); // retries queued saves after a dropped connection
    return () => { clearInterval(t); clearInterval(s); };
  }, [deadline, finish, flush]);

  const record = (qid: string, answer: Answer, mark: boolean, confidence: string | null = conf[qid] ?? null) => {
    seq.current = Math.max(seq.current + 1, Date.now()); // monotonic across reloads
    pending.current.set(qid, { answer, markedForReview: mark, confidence: answer == null ? null : confidence, clientSeq: seq.current, clientEventId: uuid() });
    flush();
  };
  const sections = [...new Set(view.items.map((i) => i.question.subject ?? "GENERAL"))];
  const item = view.items[pos];
  const section = item.question.subject ?? "GENERAL";
  const qid = item.question.id;
  const answeredCount = view.items.filter((i) => answers[i.question.id] != null).length;
  const markedCount = view.items.filter((i) => marked[i.question.id]).length;
  const left = deadline - now;

  const openConfirm = async () => { await flush(); setConfirming(true); dialog.current?.showModal(); };

  return (
    <div className="page">
      <div className="test-head">
        <div><h1 style={{ fontSize: "1.3rem", margin: 0 }}>{view.title}</h1><div className="small muted">{view.schemeLabel}</div></div>
        <div className="row">
          <span className="save-state" role="status" aria-live="polite">{saveState === "saved" ? "All answers saved" : saveState === "saving" ? "Saving…" : "Offline: answers will save when you reconnect"}</span>
          <span className={"timer" + (left < 60000 ? " low" : "")} role="timer" aria-label={`Time left ${fmt(left)}`}>{fmt(left)}</span>
          <button className="btn" onClick={openConfirm}>Submit test</button>
        </div>
      </div>
      <ErrorNote error={error} />
      {sections.length > 1 ? (
        <div className="modes" role="group" aria-label="Sections" style={{ flexWrap: "wrap" }}>
          {sections.map((sec) => {
            const its = view.items.filter((i) => (i.question.subject ?? "GENERAL") === sec); const ans = its.filter((i) => answers[i.question.id] != null).length;
            return <button key={sec} type="button" aria-pressed={section === sec} onClick={() => setPos(view.items.findIndex((i) => (i.question.subject ?? "GENERAL") === sec))}>{SUBJECT_NAME[sec] ?? sec} ({ans}/{its.length})</button>;
          })}
        </div>) : null}
      <div className="runner">
        <section className="question" aria-labelledby="qstem">
          <p className="small muted">Question {pos + 1} of {view.items.length} {item.question.subject ? `, ${SUBJECT_NAME[item.question.subject]}` : ""}</p>
          <p className="stem" id="qstem">{item.question.stem}</p>
          <QuestionInputs q={item.question} answer={answers[qid] ?? null}
            onChange={(a) => { setAnswers((s) => ({ ...s, [qid]: a })); record(qid, a, !!marked[qid]); }} />
          {answers[qid] != null ? (
            <fieldset className="options" style={{ marginTop: ".5rem" }}>
              <legend>How sure are you? <span className="small muted">(optional, for your scorecard; never affects marks)</span></legend>
              <div className="confidence">
                {[["LOW", "Guessing"], ["MEDIUM", "Fairly sure"], ["HIGH", "Certain"]].map(([v, t]) => (
                  <label key={v}><input type="radio" name={`conf-${qid}`} value={v} checked={conf[qid] === v} onChange={() => { setConf((s) => ({ ...s, [qid]: v })); record(qid, answers[qid] ?? null, !!marked[qid], v); }} />{t}</label>))}
              </div>
            </fieldset>) : null}
          <div className="row">
            <button className="btn quiet" disabled={pos === 0} onClick={() => setPos(pos - 1)}>Previous</button>
            <button className="btn quiet" onClick={() => { const m = !marked[qid]; setMarked((s) => ({ ...s, [qid]: m })); record(qid, answers[qid] ?? null, m); }}>
              {marked[qid] ? "Unmark review" : "Mark for review"}
            </button>
            <button className="btn quiet" disabled={answers[qid] == null} onClick={() => { setAnswers((s) => ({ ...s, [qid]: null })); setConf((s) => ({ ...s, [qid]: null })); record(qid, null, !!marked[qid], null); }}>Clear answer</button>
            <button className="btn" disabled={pos === view.items.length - 1} onClick={() => setPos(pos + 1)}>Save and next</button>
          </div>
        </section>
        <aside aria-label="Question palette">
          <h2 style={{ marginTop: 0, fontSize: "1rem", fontFamily: "var(--sans)" }}>Questions</h2>
          {sections.map((sec) => (
            <div key={sec} role="group" aria-label={`${SUBJECT_NAME[sec] ?? sec} questions`}>
              {sections.length > 1 ? <p className="small muted" style={{ margin: ".5rem 0 .25rem" }}>{SUBJECT_NAME[sec] ?? sec}</p> : null}
              <div className="palette">
                {view.items.map((it, i) => {
                  if ((it.question.subject ?? "GENERAL") !== sec) return null;
                  const a = answers[it.question.id] != null, m = !!marked[it.question.id];
                  return <button key={it.question.id} className={(a ? "answered " : "") + (m ? "marked" : "")} aria-current={i === pos}
                    aria-label={`Question ${i + 1}, ${a ? "answered" : "not answered"}${m ? ", marked for review" : ""}`} onClick={() => setPos(i)}>{i + 1}</button>;
                })}
              </div>
            </div>))}
          <p className="legend"><span><i className="sw answered" /> Answered</span><span><i className="sw marked" /> Marked</span><span><i className="sw" /> Not answered</span></p>
          <p className="small">{answeredCount} answered, {view.items.length - answeredCount} not answered, {markedCount} marked.</p>
        </aside>
      </div>
      <dialog ref={dialog} onClose={() => setConfirming(false)} aria-labelledby="confirm-title">
        {confirming ? (
          <>
            <h2 id="confirm-title" style={{ marginTop: 0 }}>Submit the test now?</h2>
            <p>You have answered {answeredCount} of {view.items.length} questions{markedCount ? ` and ${markedCount} are marked for review` : ""}. Time left: {fmt(left)}.</p>
            <p>After you submit you can't change answers.</p>
            {saveState !== "saved" ? <p className="notice warn">Some answers haven't reached the server yet. Wait for "All answers saved" before submitting.</p> : null}
            <div className="row">
              <button className="btn" disabled={saveState !== "saved"} onClick={() => { dialog.current?.close(); finish(true); }}>Submit test</button>
              <button className="btn quiet" onClick={() => dialog.current?.close()}>Keep working</button>
            </div>
          </>
        ) : null}
      </dialog>
    </div>
  );
}

interface Remediation { method: string; algorithmVersion: string; message?: string;
  steps: { priority: number; conceptCode: string; conceptTitle?: string; subject?: string; marksLost: string; outcomes: string[]; lesson?: { id: string; title: string };
    freshPracticeQuestionIds: string[]; masteryState?: string; why: string; note?: string }[] }
const OUTCOME_TEXT: Record<string, string> = { CORRECT: "Correct", PARTIAL: "Partly correct", WRONG: "Wrong", UNANSWERED: "Not answered" };

function ResultView({ view }: { view: AttemptView }) {
  const r = view.result!;
  const [rem, remError] = useLoad(() => (view.solutionsWithheld ? Promise.resolve(null) : get<Remediation>(`/attempts/${view.attemptId}/remediation`)), [view.attemptId, view.solutionsWithheld]);
  return (
    <div className="page">
      <p className="small"><Link to="/tests">Tests</Link></p>
      <h1>{view.title}: your result</h1>
      {view.status === "AUTO_SUBMITTED" ? <div className="notice warn"><p>Time ran out, so your saved answers were submitted automatically.</p></div> : null}
      <div className="stats">
        <div className="stat"><b>{r.total.score} / {r.total.max}</b><span>Marks</span></div>
        <div className="stat"><b>{r.total.correct}</b><span>Correct</span></div>
        <div className="stat"><b>{r.total.wrong}</b><span>Wrong</span></div>
        <div className="stat"><b>{r.total.unanswered}</b><span>Not answered</span></div>
        <div className="stat"><b>{r.total.negativeMarksLost}</b><span>Marks lost to negative marking</span></div>
      </div>
      <p className="small muted">{r.interpretation} Scheme: {r.schemeLabel}.</p>
      {view.regrades?.length ? (
        <section aria-labelledby="rg-h"><h2 id="rg-h">Your score was updated</h2>
          <p className="small muted">Your teacher corrected a question after you submitted. Here is what changed and why.</p>
          <ul className="list">{view.regrades.map((g, i) => <li key={i} style={{ display: "block" }}><div className="title">Marks changed from {g.oldScore} to {g.newScore}</div><div className="small">Reason: {g.reason}</div><div className="small muted">{when(g.at)}</div></li>)}</ul>
        </section>) : null}
      {view.solutionsWithheld ? <div className="notice" role="status"><p>Your total is shown above. Solutions, question-by-question results and your repair plan are released {view.solutionsReleaseAt ? "when the test window closes, at " + when(view.solutionsReleaseAt) : "later"}. This keeps the paper fair for classmates who have not taken it yet.</p></div> : null}

      <h2>By subject</h2>
      <div className="table-wrap"><table>
        <thead><tr><th scope="col">Subject</th><th className="num" scope="col">Marks</th><th className="num" scope="col">Correct</th><th className="num" scope="col">Wrong</th><th className="num" scope="col">Not answered</th><th className="num" scope="col">Negative marks</th></tr></thead>
        <tbody>{Object.entries(r.bySubject).map(([s, v]) => (
          <tr key={s}><th scope="row">{SUBJECT_NAME[s] ?? s}</th><td className="num">{v.score} / {v.max}</td><td className="num">{v.correct ?? 0}</td><td className="num">{v.wrong ?? 0}</td><td className="num">{v.unanswered ?? 0}</td><td className="num">{v.negativeMarksLost}</td></tr>
        ))}</tbody>
      </table></div>

      <Scorecard attemptId={view.attemptId} />

      <h2>What to do next</h2>
      <ErrorNote error={remError} />
      {view.solutionsWithheld ? <p className="muted small">Your repair plan unlocks together with the solutions.</p> : !rem ? <Loading what="Building your repair plan" /> : rem.steps.length === 0 ? <p className="notice ok">{rem.message}</p> : (
        <>
          <p className="small muted">{rem.method}</p>
          <ol className="list" style={{ listStyle: "none" }}>
            {rem.steps.map((s) => (
              <li key={s.conceptCode} style={{ display: "block" }}>
                <div className="title">{s.priority}. {s.conceptTitle ?? s.conceptCode} <span className="small muted">({SUBJECT_NAME[s.subject ?? ""] ?? ""}, {s.marksLost} marks lost)</span></div>
                <p className="small" style={{ margin: ".25rem 0" }}>{s.why}</p>
                <div className="row">
                  {s.lesson ? <Link className="btn quiet" to={`/lessons/${s.lesson.id}`}>Re-read: {s.lesson.title}</Link> : null}
                  {s.freshPracticeQuestionIds.length ? <Link className="btn" to={`/practice?concept=${encodeURIComponent(s.conceptCode)}`}>Practise {s.freshPracticeQuestionIds.length} fresh questions</Link> : <span className="small muted">{s.note}</span>}
                </div>
              </li>
            ))}
          </ol>
        </>
      )}

      <h2>Review every question</h2>
      {view.items.map((it) => (
        <section key={it.question.id} className="question" style={{ borderTop: "1px solid var(--rule)", paddingTop: "1rem", marginBottom: "1.5rem" }} aria-label={`Question ${it.position}`}>
          <p className="small"><strong>Question {it.position}.</strong> {it.scored ? `${OUTCOME_TEXT[it.scored.outcome]}, ${it.scored.marks} of ${it.scored.max} marks` : ""}</p>
          {it.scored?.keyPolicyApplied ? <p className="notice small">{it.scored.keyPolicyApplied === "DROPPED_FULL_MARKS" ? "This question was dropped: everyone gets full marks for it." : it.scored.keyPolicyApplied === "DROPPED_EXCLUDED" ? "This question was dropped: it no longer counts." : "Another answer was also accepted for this question."} Reason: {it.scored.keyPolicyReason}</p> : null}
          <p className="stem">{it.question.stem}</p>
          {it.answerKey ? (
            <>
              <QuestionInputs q={it.question} answer={it.answer} onChange={() => undefined} disabled
                feedback={{ key: new Set(it.answerKey.correct ?? []), notes: Object.fromEntries((it.optionFeedback ?? []).map((o) => [o.id, o.explanation])) }} />
              {it.question.qtype === "NUMERIC" ? <p>Your answer: {it.answer && "value" in it.answer ? it.answer.value : "none"}. Correct answer: {it.answerKey.value}</p> : null}
              <p><strong>Solution.</strong> {it.solution}</p>
            </>
          ) : <p className="muted">Solutions for this test are released later{view.solutionsReleaseAt ? ", at " + when(view.solutionsReleaseAt) : ""}.</p>}
        </section>
      ))}
    </div>
  );
}
