import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, get, post, put, SUBJECT_NAME, uuid } from "../api";
import { Answer, ClientQuestion, ErrorNote, Loading, QuestionInputs, useLoad } from "../components/ui";
import { Link, navigate } from "../router";
import { Scorecard } from "../components/Scorecard";
import { Instructions, Keypad, Legend, PaletteState, paletteState, QuestionText, STATE_KEYS } from "../components/Cbt";
import { useI18n, tx } from "../i18n";

interface TestRow { id: string; title: string; label: string; durationSec: number; questionCount: number; demo: boolean; schemeLabel: string; assignedOnly?: boolean; assignment?: { opensAt: string; closesAt: string; state: "UPCOMING" | "OPEN" | "CLOSED"; solutionRelease: string };
  attempts: { id: string; status: string; score: string | null; maxScore: string | null; startedAt: string }[] }

const when = (s: string) => new Date(s).toLocaleString("en-IN", { timeZone: "Asia/Kolkata", dateStyle: "medium", timeStyle: "short" }) + " IST";

interface PairRow { id: string; title: string; paper1TestId: string; paper1Title: string; paper2TestId: string; paper2Title: string;
  result: { complete: boolean; total?: string; maxTotal?: string; note: string; papers: { paper: number; status: string; score?: string; maxScore?: string }[]; bySubject?: Record<string, { score: string; max: string }> } }

export function TestsPage() {
  const { t } = useI18n(); const translate = t;
  const [data, error] = useLoad(() => get<{ tests: TestRow[] }>("/tests"), []);
  const [pairs] = useLoad(() => get<{ pairs: PairRow[] }>("/me/test-pairs").catch(() => ({ pairs: [] })), []);
  const [startError, setStartError] = useState<unknown>();
  const [busy, setBusy] = useState("");
  const [ready, setReady] = useState<TestRow>();
  const start = async (id: string, language?: string, bilingual?: boolean) => {
    setBusy(id); setStartError(undefined);
    try { const a = await post<{ attemptId: string }>(`/tests/${id}/attempts`, language ? { language, bilingual } : {}); navigate(`/attempts/${a.attemptId}${bilingual ? "?bilingual=1" : ""}`); }
    catch (e) { setStartError(e); setBusy(""); }
  };
  if (error) return <ErrorNote error={error} />;
  if (!data) return <Loading what={t("common.loading")} />;
  const pairOf = (id: string) => pairs?.pairs.find((p) => p.paper1TestId === id || p.paper2TestId === id);
  if (ready) {
    const pr = pairOf(ready.id);
    return (
      <div className="page">
        <p className="small"><button className="linkish" onClick={() => setReady(undefined)}>{t("tests.back")}</button></p>
        <ErrorNote error={startError} />
        <Instructions title={ready.title} questionCount={ready.questionCount} minutes={Math.round(ready.durationSec / 60)} schemeLabel={ready.schemeLabel} busy={!!busy}
          pairNote={pr ? t("tests.pairNote", { paper: pr.paper1TestId === ready.id ? 1 : 2, title: pr.title }) : undefined}
          onBegin={(lang, bi) => start(ready.id, lang, bi)} />
      </div>
    );
  }
  return (
    <div className="page">
      <h1>{t("nav.tests")}</h1>
      <p className="lede">{t("tests.lede")}</p>
      <ErrorNote error={startError} />
      {pairs?.pairs.length ? (
        <section aria-labelledby="pairs-h"><h2 id="pairs-h">{t("tests.pairs")}</h2>
          <ul className="list">{pairs.pairs.map((p) => (
            <li key={p.id} style={{ display: "block" }}>
              <div className="title">{p.title}</div>
              <div className="small">{t("tests.paper", { n: 1 })}: {p.paper1Title} ({p.result.papers[0]?.status === "NOT_SUBMITTED" ? t("tests.notSubmitted") : `${p.result.papers[0]?.score} / ${p.result.papers[0]?.maxScore}`}).
                {" "}{t("tests.paper", { n: 2 })}: {p.paper2Title} ({p.result.papers[1]?.status === "NOT_SUBMITTED" ? t("tests.notSubmitted") : `${p.result.papers[1]?.score} / ${p.result.papers[1]?.maxScore}`}).</div>
              {p.result.complete ? <div><strong>{t("tests.combined")}: {p.result.total} / {p.result.maxTotal}</strong>{p.result.bySubject ? " (" + Object.entries(p.result.bySubject).map(([s, v]) => `${SUBJECT_NAME[s] ?? s} ${v.score}/${v.max}`).join(", ") + ")" : ""}</div> : null}
              <div className="small muted">{p.result.note}</div>
            </li>))}</ul>
        </section>) : null}
      {data.tests.length === 0 ? <p className="empty">{t("tests.none")}</p> : null}
      <ul className="list">
        {data.tests.map((t) => { const tr = translate;
          const open = t.attempts.find((a) => a.status === "IN_PROGRESS");
          const done = t.attempts.filter((a) => a.status !== "IN_PROGRESS");
          return (
            <li key={t.id}>
              <div style={{ maxWidth: "40rem" }}>
                <div className="title">{t.title}</div>
                <div className="small muted">{t.questionCount} {tx("tests.questions")}{" "}{Math.round(t.durationSec / 60)} {tx("tests.minutesMarking")}{" "}{t.schemeLabel}</div>
                <div className="small muted">{t.label}</div>
                {t.assignment ? <div className="small"><span className={"tag " + (t.assignment.state === "OPEN" ? "ok" : "neutral")}>{t.assignment.state === "OPEN" ? tx("tests.openNow") : t.assignment.state === "UPCOMING" ? tx("tests.notOpenYet") : tx("tests.closed")}</span> {tx("tests.window")}{" "}{when(t.assignment.opensAt)} {tx("tests.to")}{" "}{when(t.assignment.closesAt)}{tx("tests.oneAttemptSolutions")}{" "}{t.assignment.solutionRelease === "AFTER_WINDOW" ? tx("tests.areReleasedWhenTheWindow") : tx("tests.areShownAfterYouSubmit")}.</div> : null}
                {done.length ? <div className="small">{tx("tests.pastAttempts")}{" "}{done.map((a, i) => <span key={a.id}>{i ? ", " : ""}<Link to={`/attempts/${a.id}`}>{a.score} / {a.maxScore}</Link></span>)}</div> : null}
              </div>
              <button className="btn" disabled={!!busy || (!!t.assignedOnly && !open && t.assignment?.state !== "OPEN") || (t.assignment?.state === "OPEN" && !open && done.length > 0 && !!t.assignedOnly)} onClick={() => (open ? start(t.id) : setReady(t))}>{open ? tr("tests.resume") : done.length ? tr("tests.again") : tr("tests.start")}</button>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

interface Item { position: number; question: ClientQuestion; answer: Answer; markedForReview: boolean; confidence?: string | null; visited?: boolean;
  scored?: { marks: string; max: string; outcome: string; keyPolicy?: string; keyPolicyApplied?: string | null; keyPolicyReason?: string }; answerKey?: { correct?: string[]; value?: string }; solution?: string; optionFeedback?: { id: string; explanation?: string }[] }
interface AttemptView { attemptId: string; testId: string; title: string; label: string; status: string; startedAt: string; deadlineAt: string; serverNow: string;
  durationSec: number; schemeLabel: string; items: Item[]; result?: Result; solutionsWithheld?: boolean; solutionsReleaseAt?: string | null;
  language?: string; bilingual?: boolean; pair?: { id: string; title: string; paper: number };
  regrades?: { questionId: string; fromVersion: number; toVersion: number; oldScore: string; newScore: string; reason: string; at: string }[] }
interface Result { total: { score: string; max: string; negativeMarksLost: string; correct: number; partial: number; wrong: number; unanswered: number };
  bySubject: Record<string, { score: string; max: string; negativeMarksLost: string; correct?: number; wrong?: number; unanswered?: number; partial?: number }>;
  schemeLabel: string; engineVersion: string; interpretation: string }

export function AttemptPage({ id }: { id: string }) {
  const [view, setView] = useState<AttemptView>();
  const [error, setError] = useState<unknown>();
  const load = useCallback(async () => { try { setView(await get<AttemptView>(`/attempts/${id}${new URLSearchParams(location.search).get("bilingual") === "1" ? "?bilingual=1" : ""}`)); } catch (e) { setError(e); } }, [id]);
  useEffect(() => { load(); }, [load]);
  if (error) return <ErrorNote error={error} />;
  if (!view) return <Loading what={tx("tests.loadingTest")} />;
  return view.status === "IN_PROGRESS" ? <Runner view={view} onFinished={setView} /> : <ResultView view={view} />;
}

function fmt(ms: number) {
  const s = Math.max(0, Math.ceil(ms / 1000));
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), r = s % 60;
  return (h ? `${h}:` : "") + `${String(m).padStart(h ? 2 : 1, "0")}:${String(r).padStart(2, "0")}`;
}

function Runner({ view, onFinished }: { view: AttemptView; onFinished(v: AttemptView): void }) {
  const { t } = useI18n();
  const [items, setItems] = useState<Item[]>(view.items); // texts change with the paper language; answers never do
  const [lang, setLang] = useState(view.language ?? "en");
  const [bilingual, setBilingual] = useState(!!view.bilingual || new URLSearchParams(location.search).get("bilingual") === "1");
  const [answers, setAnswers] = useState<Record<string, Answer>>(() => Object.fromEntries(view.items.map((i) => [i.question.id, i.answer])));
  const [marked, setMarked] = useState<Record<string, boolean>>(() => Object.fromEntries(view.items.map((i) => [i.question.id, i.markedForReview])));
  const [conf, setConf] = useState<Record<string, string | null>>(() => Object.fromEntries(view.items.map((i) => [i.question.id, i.confidence ?? null])));
  const [visited, setVisited] = useState<Set<string>>(() => new Set(view.items.filter((i) => i.visited).map((i) => i.question.id)));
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
    const tm = setInterval(() => {
      const n = Date.now() + offset.current; setNow(n);
      if (n >= deadline + 1500) finish(false); // server auto-submits saved answers at the deadline
    }, 500);
    const sv = setInterval(() => { flush(); }, 3000); // retries queued saves after a dropped connection
    return () => { clearInterval(tm); clearInterval(sv); };
  }, [deadline, finish, flush]);

  const item = items[pos];
  const qid = item.question.id;
  useEffect(() => { // NTA palette: a question opened once is "not answered" rather than "not visited", on every device
    if (visited.has(qid)) return;
    setVisited((s) => new Set(s).add(qid));
    post(`/attempts/${view.attemptId}/visits/${encodeURIComponent(qid)}`).catch(() => undefined);
  }, [qid, visited, view.attemptId]);

  const switchLanguage = async (l: string, bi: boolean) => {
    try { const v = await get<AttemptView>(`/attempts/${view.attemptId}?lang=${l}${bi ? "&bilingual=1" : ""}`); setItems(v.items); setLang(l); setBilingual(bi); }
    catch (e) { setError(e); }
  };

  const record = (id: string, answer: Answer, mark: boolean, confidence: string | null = conf[id] ?? null) => {
    seq.current = Math.max(seq.current + 1, Date.now()); // monotonic across reloads
    pending.current.set(id, { answer, markedForReview: mark, confidence: answer == null ? null : confidence, clientSeq: seq.current, clientEventId: uuid() });
    flush();
  };
  const sections = [...new Set(items.map((i) => i.question.subject ?? "GENERAL"))];
  const section = item.question.subject ?? "GENERAL";
  const stateOf = (id: string): PaletteState => paletteState(visited.has(id), answers[id] != null, !!marked[id]);
  const counts = { notVisited: 0, notAnswered: 0, answered: 0, marked: 0, answeredMarked: 0 } as Record<PaletteState, number>;
  items.forEach((i) => { counts[stateOf(i.question.id)]++; });
  const answeredCount = counts.answered + counts.answeredMarked;
  const markedCount = counts.marked + counts.answeredMarked;
  const left = deadline - now;
  const next = () => setPos(Math.min(pos + 1, items.length - 1));
  const setMark = (m: boolean) => { setMarked((s) => ({ ...s, [qid]: m })); record(qid, answers[qid] ?? null, m); };

  const openConfirm = async () => { await flush(); setConfirming(true); dialog.current?.showModal(); };

  return (
    <div className="page cbt">
      <div className="test-head">
        <div><h1 style={{ fontSize: "1.3rem", margin: 0 }}>{view.title}</h1><div className="small muted">{view.pair ? t("tests.pairNote", { paper: view.pair.paper, title: view.pair.title }) + " " : ""}{view.schemeLabel}</div></div>
        <div className="row">
          <label className="small">{t("cbt.viewIn")}{" "}
            <select value={lang} onChange={(e) => switchLanguage(e.target.value, bilingual && e.target.value !== "en")} aria-label={t("cbt.paperLanguage")}>
              <option value="en">{tx("tests.english")}</option><option value="hi">हिन्दी</option><option value="te">తెలుగు</option>
            </select></label>
          {lang !== "en" ? <label className="small check"><input type="checkbox" checked={bilingual} onChange={(e) => switchLanguage(lang, e.target.checked)} /> {t("cbt.showEnglish")}</label> : null}
          <span className="save-state" role="status" aria-live="polite">{saveState === "saved" ? t("cbt.saved") : saveState === "saving" ? t("cbt.saving") : t("cbt.offline")}</span>
          <span className={"timer" + (left < 60000 ? " low" : "")} role="timer" aria-label={t("cbt.timeLeft", { time: fmt(left) })}>{fmt(left)}</span>
          <button className="btn" onClick={openConfirm}>{t("cbt.submit")}</button>
        </div>
      </div>
      <ErrorNote error={error} />
      {sections.length > 1 ? (
        <div className="modes" role="group" aria-label={t("cbt.sections")} style={{ flexWrap: "wrap" }}>
          {sections.map((sec) => {
            const its = items.filter((i) => (i.question.subject ?? "GENERAL") === sec); const ans = its.filter((i) => answers[i.question.id] != null).length;
            return <button key={sec} type="button" aria-pressed={section === sec} onClick={() => setPos(items.findIndex((i) => (i.question.subject ?? "GENERAL") === sec))}>{SUBJECT_NAME[sec] ?? sec} ({ans}/{its.length})</button>;
          })}
        </div>) : null}
      <div className="runner">
        <section className="question" aria-labelledby="qstem">
          <p className="q-chip">{t("cbt.questionOf", { n: pos + 1, total: items.length })}{item.question.subject ? `, ${SUBJECT_NAME[item.question.subject]}` : ""}</p>
          <QuestionText q={item.question} stemId="qstem" />
          <QuestionInputs q={item.question} answer={answers[qid] ?? null}
            onChange={(a) => { setAnswers((s) => ({ ...s, [qid]: a })); record(qid, a, !!marked[qid]); }} />
          {item.question.qtype === "NUMERIC" ? <Keypad answer={answers[qid] ?? null} onChange={(a) => { setAnswers((s) => ({ ...s, [qid]: a })); record(qid, a, !!marked[qid]); }} /> : null}
          {answers[qid] != null ? (
            <fieldset className="options" style={{ marginTop: ".5rem" }}>
              <legend>{t("cbt.howSure")} <span className="small muted">{t("cbt.howSureNote")}</span></legend>
              <div className="confidence">
                {([["LOW", "cbt.guessing"], ["MEDIUM", "cbt.fairlySure"], ["HIGH", "cbt.certain"]] as const).map(([v, k]) => (
                  <label key={v}><input type="radio" name={`conf-${qid}`} value={v} checked={conf[qid] === v} onChange={() => { setConf((s) => ({ ...s, [qid]: v })); record(qid, answers[qid] ?? null, !!marked[qid], v); }} />{t(k)}</label>))}
              </div>
            </fieldset>) : null}
          <div className="row cbt-actions">
            <button className="btn" onClick={() => { setMark(false); next(); }}>{t("cbt.saveNext")}</button>
            <button className="btn quiet" onClick={() => { setMark(true); next(); }}>{t("cbt.markNext")}</button>
            <button className="btn quiet" disabled={answers[qid] == null} onClick={() => { setAnswers((s) => ({ ...s, [qid]: null })); setConf((s) => ({ ...s, [qid]: null })); record(qid, null, !!marked[qid], null); }}>{t("cbt.clear")}</button>
            <button className="btn quiet" disabled={pos === 0} onClick={() => setPos(pos - 1)}>{t("cbt.previous")}</button>
          </div>
          <p className="small muted">{t("cbt.insMarked")}</p>
        </section>
        <aside aria-label={t("cbt.palette")}>
          <div className={"timer-ring" + (left < 60000 ? " low" : "")} style={{ ["--p" as string]: Math.max(0, Math.min(100, (left / (view.durationSec * 1000)) * 100)) }} aria-hidden="true">
            <div><b>{fmt(left)}</b><span>{t("cbt.timeRemaining")}</span></div></div>
          <h2 style={{ marginTop: 0, fontSize: "1rem" }}>{t("cbt.palette")}</h2>
          {sections.map((sec) => (
            <div key={sec} role="group" aria-label={`${SUBJECT_NAME[sec] ?? sec}`}>
              {sections.length > 1 ? <p className="small muted" style={{ margin: ".5rem 0 .25rem" }}>{SUBJECT_NAME[sec] ?? sec}</p> : null}
              <div className="palette">
                {items.map((it, i) => {
                  if ((it.question.subject ?? "GENERAL") !== sec) return null;
                  const st = stateOf(it.question.id);
                  return <button key={it.question.id} className={"pal " + st} aria-current={i === pos}
                    aria-label={t("cbt.paletteItem", { n: i + 1, state: t(STATE_KEYS[st]) })} onClick={() => setPos(i)}>{i + 1}</button>;
                })}
              </div>
            </div>))}
          <Legend counts={counts} />
        </aside>
      </div>
      <dialog ref={dialog} onClose={() => setConfirming(false)} aria-labelledby="confirm-title">
        {confirming ? (
          <>
            <h2 id="confirm-title" style={{ marginTop: 0 }}>{t("cbt.confirmTitle")}</h2>
            <p>{t("cbt.confirmBody", { answered: answeredCount, total: items.length, marked: markedCount, time: fmt(left) })}</p>
            <Legend counts={counts} />
            <p>{t("cbt.confirmFinal")}</p>
            {saveState !== "saved" ? <p className="notice warn">{t("cbt.confirmWait")}</p> : null}
            <div className="row">
              <button className="btn" disabled={saveState !== "saved"} onClick={() => { dialog.current?.close(); finish(true); }}>{t("cbt.submit")}</button>
              <button className="btn quiet" onClick={() => dialog.current?.close()}>{t("cbt.keepWorking")}</button>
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
      <p className="small"><Link to="/tests">{tx("tests.tests")}</Link></p>
      <h1>{view.title}{tx("tests.yourResult")}</h1>
      {view.status === "AUTO_SUBMITTED" ? <div className="notice warn"><p>{tx("tests.timeRanOutSoYour")}</p></div> : null}
      <div className="stats">
        <div className="stat"><b>{r.total.score} / {r.total.max}</b><span>{tx("tests.marks")}</span></div>
        <div className="stat"><b>{r.total.correct}</b><span>{tx("tests.correct")}</span></div>
        <div className="stat"><b>{r.total.wrong}</b><span>{tx("tests.wrong")}</span></div>
        <div className="stat"><b>{r.total.unanswered}</b><span>{tx("tests.notAnswered")}</span></div>
        <div className="stat"><b>{r.total.negativeMarksLost}</b><span>{tx("tests.marksLostToNegativeMarking")}</span></div>
      </div>
      <p className="small muted">{r.interpretation} {tx("tests.scheme")}{" "}{r.schemeLabel}.</p>
      {view.regrades?.length ? (
        <section aria-labelledby="rg-h"><h2 id="rg-h">{tx("tests.yourScoreWasUpdated")}</h2>
          <p className="small muted">{tx("tests.yourTeacherCorrectedAQuestion")}</p>
          <ul className="list">{view.regrades.map((g, i) => <li key={i} style={{ display: "block" }}><div className="title">{tx("tests.marksChangedFrom")}{" "}{g.oldScore} {tx("tests.to")}{" "}{g.newScore}</div><div className="small">{tx("tests.reason")}{" "}{g.reason}</div><div className="small muted">{when(g.at)}</div></li>)}</ul>
        </section>) : null}
      {view.solutionsWithheld ? <div className="notice" role="status"><p>{tx("tests.yourTotalIsShownAbove")}{" "}{view.solutionsReleaseAt ? "when the test window closes, at " + when(view.solutionsReleaseAt) : tx("tests.later")}{tx("tests.thisKeepsThePaperFair")}</p></div> : null}

      <h2>{tx("tests.bySubject")}</h2>
      <div className="table-wrap"><table>
        <thead><tr><th scope="col">{tx("tests.subject")}</th><th className="num" scope="col">{tx("tests.marks")}</th><th className="num" scope="col">{tx("tests.correct")}</th><th className="num" scope="col">{tx("tests.wrong")}</th><th className="num" scope="col">{tx("tests.notAnswered")}</th><th className="num" scope="col">{tx("tests.negativeMarks")}</th></tr></thead>
        <tbody>{Object.entries(r.bySubject).map(([s, v]) => (
          <tr key={s}><th scope="row">{SUBJECT_NAME[s] ?? s}</th><td className="num">{v.score} / {v.max}</td><td className="num">{v.correct ?? 0}</td><td className="num">{v.wrong ?? 0}</td><td className="num">{v.unanswered ?? 0}</td><td className="num">{v.negativeMarksLost}</td></tr>
        ))}</tbody>
      </table></div>

      <Scorecard attemptId={view.attemptId} />

      <h2>{tx("tests.whatToDoNext")}</h2>
      <ErrorNote error={remError} />
      {view.solutionsWithheld ? <p className="muted small">{tx("tests.yourRepairPlanUnlocksTogether")}</p> : !rem ? <Loading what={tx("tests.buildingYourRepairPlan")} /> : rem.steps.length === 0 ? <p className="notice ok">{rem.message}</p> : (
        <>
          <p className="small muted">{rem.method}</p>
          <ol className="list" style={{ listStyle: "none" }}>
            {rem.steps.map((s) => (
              <li key={s.conceptCode} style={{ display: "block" }}>
                <div className="title">{s.priority}. {s.conceptTitle ?? s.conceptCode} <span className="small muted">({SUBJECT_NAME[s.subject ?? ""] ?? ""}, {s.marksLost} {tx("tests.marksLost")}</span></div>
                <p className="small" style={{ margin: ".25rem 0" }}>{s.why}</p>
                <div className="row">
                  {s.lesson ? <Link className="btn quiet" to={`/lessons/${s.lesson.id}`}>{tx("tests.reRead")}{" "}{s.lesson.title}</Link> : null}
                  {s.freshPracticeQuestionIds.length ? <Link className="btn" to={`/practice?concept=${encodeURIComponent(s.conceptCode)}`}>{tx("tests.practise")}{" "}{s.freshPracticeQuestionIds.length} {tx("tests.freshQuestions")}</Link> : <span className="small muted">{s.note}</span>}
                </div>
              </li>
            ))}
          </ol>
        </>
      )}

      <h2>{tx("tests.reviewEveryQuestion")}</h2>
      {view.items.map((it) => (
        <section key={it.question.id} className="question" style={{ borderTop: "1px solid var(--rule)", paddingTop: "1rem", marginBottom: "1.5rem" }} aria-label={`Question ${it.position}`}>
          <p className="small"><strong>{tx("tests.question")}{" "}{it.position}.</strong> {it.scored ? `${OUTCOME_TEXT[it.scored.outcome]}, ${it.scored.marks} of ${it.scored.max} marks` : ""}</p>
          {it.scored?.keyPolicyApplied ? <p className="notice small">{it.scored.keyPolicyApplied === "DROPPED_FULL_MARKS" ? tx("tests.thisQuestionWasDroppedEveryone") : it.scored.keyPolicyApplied === "DROPPED_EXCLUDED" ? tx("tests.thisQuestionWasDroppedIt") : tx("tests.anotherAnswerWasAlsoAccepted")} {tx("tests.reason")}{" "}{it.scored.keyPolicyReason}</p> : null}
          <QuestionText q={it.question} />
          {it.answerKey ? (
            <>
              <QuestionInputs q={it.question} answer={it.answer} onChange={() => undefined} disabled
                feedback={{ key: new Set(it.answerKey.correct ?? []), notes: Object.fromEntries((it.optionFeedback ?? []).map((o) => [o.id, o.explanation])) }} />
              {it.question.qtype === "NUMERIC" ? <p>{tx("tests.yourAnswer")}{" "}{it.answer && "value" in it.answer ? it.answer.value : tx("tests.noneB")}{tx("tests.correctAnswer")}{" "}{it.answerKey.value}</p> : null}
              <p><strong>{tx("tests.solution")}</strong> {it.solution}</p>
            </>
          ) : <p className="muted">{tx("tests.solutionsForThisTestAre")}{view.solutionsReleaseAt ? ", at " + when(view.solutionsReleaseAt) : ""}.</p>}
        </section>
      ))}
    </div>
  );
}
