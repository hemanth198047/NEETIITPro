import { useState } from "react";
import { get, post, uuid } from "../api";
import { Answer, ClientQuestion, ErrorNote, Loading, QuestionInputs, useLoad } from "../components/ui";
import { QuestionText } from "../components/Cbt";
import { Ring } from "../components/Brand";
import { Link, navigate } from "../router";
import { useI18n } from "../i18n";

/** Learning engine (26 Dec 2026): "Find my gaps" diagnostic run, the gaps report (fix-first list and skill strengths), and the
 *  overview page. The diagnosis comes from the misconception each wrong option reveals and from accuracy per skill. */
export interface FixItem { kind: "MISCONCEPTION" | "SKILL"; code: string; title: string; fix: string; times?: number; lessonId?: string | null; section?: string | null; skill?: string | null }
export interface SkillRow { code: string; title: string; answered: number; correct: number; percent: number; status: "STRONG" | "SHAKY" | "WEAK" | "TOO_FEW"; lessonId?: string; section?: string; concept?: string }
export interface Diagnosis { answered: number; correct: number; summary: string; fixFirst: FixItem[]; skills: SkillRow[]; notShared?: boolean; note?: string }

const STATUS_TAG: Record<string, string> = { STRONG: "ok", SHAKY: "info", WEAK: "bad", TOO_FEW: "neutral" };
const STATUS_KEY = { STRONG: "gaps.statusStrong", SHAKY: "gaps.statusShaky", WEAK: "gaps.statusWeak", TOO_FEW: "gaps.statusTooFew" } as const;
interface Chapter { concept: string; title: string; subject: string; questions: number }
const short = (t: string) => t.split(":")[0];
export function GapsReport({ d, student = true }: { d: Diagnosis; student?: boolean }) {
  const { t } = useI18n();
  if (d.notShared) return <div className="notice"><p>{d.note}</p></div>;
  return (
    <div className="gaps">
      <div className="panel syl-summary">
        <Ring value={d.answered ? Math.round((d.correct / d.answered) * 100) : 0} label={t("gaps.correctOf", { n: d.correct, total: d.answered })} />
        <div><h2 style={{ margin: 0 }}>{t("gaps.summaryTitle")}</h2><p style={{ margin: ".3rem 0 0" }}>{d.summary}</p></div>
      </div>
      {d.fixFirst.length ? (
        <>
          <h2>{t("gaps.fixFirst")}</h2>
          <ol className="fix-list">
            {d.fixFirst.map((f, i) => (
              <li key={f.code} className="fix-card">
                <div className="fix-rank" aria-hidden>{i + 1}</div>
                <div>
                  <p className="fix-kind small">{f.kind === "MISCONCEPTION" ? t("gaps.misconception", { n: f.times ?? 1 }) : t("gaps.weakSkill")}</p>
                  <h3>{f.title}</h3>
                  <p><strong>{t("gaps.theFix")}</strong> {f.fix}</p>
                  {student ? (
                    <div className="row">
                      {f.lessonId ? <Link className="btn sm" to={`/lessons/${f.lessonId}${f.section ? "#" + f.section : ""}`}>{t("gaps.learnIt")}</Link> : null}
                      {f.skill ? <Link className="btn quiet sm" to={`/practice?skill=${encodeURIComponent(f.skill)}`}>{t("gaps.practiseIt")}</Link> : null}
                    </div>
                  ) : null}
                </div>
              </li>
            ))}
          </ol>
        </>
      ) : null}
      {d.skills.length ? (
        <>
          <h2>{t("gaps.skills")}</h2>
          <ul className="skill-bars">
            {d.skills.map((s) => (
              <li key={s.code}>
                <div className="row" style={{ justifyContent: "space-between" }}>
                  <span>{s.title}</span>
                  <span className="row" style={{ gap: ".4rem" }}><span className="small muted">{t("gaps.ofCorrect", { n: s.correct, total: s.answered })}</span>
                    <span className={"tag " + STATUS_TAG[s.status]}>{t(STATUS_KEY[s.status])}</span></span>
                </div>
                <div className="bar" role="img" aria-label={t("gaps.percentCorrect", { n: s.percent })}><span className={"bar-fill " + STATUS_TAG[s.status]} style={{ width: `${Math.max(4, s.percent)}%` }} /></div>
              </li>
            ))}
          </ul>
        </>
      ) : null}
    </div>
  );
}

/** /gaps: the overall diagnosis, or one chapter's, with a start button for each chapter's diagnostic. */
export function GapsPage() {
  const { t } = useI18n();
  const [concept, setConcept] = useState<string>("");
  const [chs] = useLoad(() => get<{ chapters: Chapter[] }>("/gaps/chapters"), []);
  const chapters = chs?.chapters ?? [];
  const [d, err] = useLoad(() => (concept ? get<Diagnosis>(`/me/diagnosis?concept=${encodeURIComponent(concept)}`) : get<Diagnosis>("/me/diagnosis")), [concept]);
  return (
    <div className="page">
      <div className="page-head"><div><h1>{t("gaps.title")}</h1><p className="lede">{t("gaps.lede")}</p></div></div>
      <div className="panel">
        <h2 style={{ marginTop: 0 }}>{t("gaps.checkTitle")}</h2>
        <p className="small muted">{t("gaps.checkHelp")}</p>
        <div className="row">{chapters.map((c) => <Link key={c.concept} className="btn quiet sm" to={`/diagnose/${encodeURIComponent(c.concept)}`}>{t("gaps.checkChapter", { title: short(c.title) })}</Link>)}</div>
      </div>
      <div className="chips" role="group" aria-label={t("gaps.showFor")} style={{ margin: "1rem 0" }}>
        <button type="button" className="chip" aria-pressed={concept === ""} onClick={() => setConcept("")}>{t("gaps.allChapters")}</button>
        {chapters.map((c) => <button key={c.concept} type="button" className="chip" aria-pressed={concept === c.concept} onClick={() => setConcept(c.concept)}>{short(c.title)}</button>)}
      </div>
      <ErrorNote error={err} />
      {d ? <GapsReport d={d} /> : err ? null : <Loading what={t("common.loading")} />}
    </div>
  );
}

interface Feedback { outcome: string; solution: string; optionFeedback: { id: string; isCorrect: boolean; explanation?: string }[]; answerKey: { value?: string } }

/** /diagnose/{concept}: the chapter's diagnostic questions one at a time, then the chapter's gaps report. */
export function DiagnosePage({ concept }: { concept: string }) {
  const { t } = useI18n();
  const [plan, err] = useLoad(() => get<{ title: string; count: number; questionIds: string[]; note: string }>(`/gaps/check/${encodeURIComponent(concept)}`), [concept]);
  const [i, setI] = useState(-1);
  const [q, setQ] = useState<ClientQuestion | null>(null);
  const [answer, setAnswer] = useState<Answer>(null);
  const [fb, setFb] = useState<Feedback | null>(null);
  const [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false);
  const [started, setStarted] = useState(0);
  const [result, setResult] = useState<Diagnosis | null>(null);

  const open = async (n: number) => {
    if (!plan) return;
    setError(undefined); setFb(null); setAnswer(null); setQ(null);
    if (n >= plan.questionIds.length) {
      try { setResult(await get<Diagnosis>(`/me/diagnosis?concept=${encodeURIComponent(concept)}`)); setI(n); } catch (e) { setError(e); }
      return;
    }
    try { const r = await get<{ question: ClientQuestion }>(`/practice/questions/${encodeURIComponent(plan.questionIds[n])}`); setQ(r.question); setI(n); setStarted(Date.now()); }
    catch (e) { setError(e); }
  };
  const submit = async (dontKnow: boolean) => {
    if (!q) return;
    setBusy(true); setError(undefined);
    try {
      setFb(await post<Feedback>("/practice/answer", { questionId: q.id, clientEventId: uuid(), answer: dontKnow ? null : answer, confidence: dontKnow ? "LOW" : null, hintsUsed: 0, timeMs: Date.now() - started }));
    } catch (e) { setError(e); } finally { setBusy(false); }
  };

  if (err) return <div className="page"><ErrorNote error={err} /></div>;
  if (!plan) return <Loading what={t("common.loading")} />;
  const total = plan.questionIds.length;
  return (
    <div className="page">
      <div className="page-head"><div><h1>{t("gaps.diagTitle", { title: plan.title })}</h1>
        <p className="lede">{i < 0 ? t("gaps.diagLede", { n: total }) : i < total ? t("gaps.questionOf", { n: i + 1, total }) : t("gaps.diagDone")}</p></div></div>
      <ErrorNote error={error} />
      {i < 0 ? (
        <div className="panel">
          <p>{plan.note}</p>
          <ul><li>{t("gaps.ruleOne")}</li><li>{t("gaps.ruleTwo")}</li><li>{t("gaps.ruleThree")}</li></ul>
          {total ? <button className="btn" onClick={() => open(0)}>{t("gaps.start")}</button> : <p className="empty">{t("gaps.noQuestions")}</p>}
        </div>
      ) : null}
      {i >= 0 && i < total ? (
        <>
          <div className="progress-track" role="progressbar" aria-valuemin={0} aria-valuemax={total} aria-valuenow={i} aria-label={t("gaps.progress")}><span style={{ width: `${(i / total) * 100}%` }} /></div>
          {q ? (
            <section className="question" aria-labelledby="dstem">
              <QuestionText q={q} stemId="dstem" />
              <QuestionInputs q={q} answer={answer} onChange={setAnswer} disabled={!!fb}
                feedback={fb ? { key: new Set(fb.optionFeedback.filter((o) => o.isCorrect).map((o) => o.id)), notes: Object.fromEntries(fb.optionFeedback.map((o) => [o.id, o.explanation])) } : undefined} />
              {!fb ? (
                <div className="row">
                  <button className="btn" disabled={busy || answer === null} onClick={() => submit(false)}>{t("gaps.submit")}</button>
                  <button className="btn quiet" disabled={busy} onClick={() => submit(true)}>{t("gaps.dontKnow")}</button>
                </div>
              ) : (
                <div aria-live="polite">
                  <div className={"notice " + (fb.outcome === "CORRECT" ? "ok" : "bad")}><p>{fb.outcome === "CORRECT" ? t("gaps.right") : t("gaps.notYet")}</p></div>
                  {q.qtype === "NUMERIC" ? <p><strong>{t("practice.correctAnswer")}</strong> {fb.answerKey.value}</p> : null}
                  <details className="check"><summary>{t("practice.solution")}</summary><p>{fb.solution}</p></details>
                  <button className="btn" onClick={() => open(i + 1)}>{i + 1 < total ? t("practice.next") : t("gaps.seeResult")}</button>
                </div>
              )}
            </section>
          ) : <Loading what={t("practice.finding")} />}
        </>
      ) : null}
      {result ? (
        <>
          <GapsReport d={result} />
          <div className="row" style={{ marginTop: "1rem" }}>
            <button className="btn quiet" onClick={() => navigate("/gaps")}>{t("gaps.allGaps")}</button>
            <Link className="btn quiet" to="/notebook">{t("nav.notebook")}</Link>
          </div>
        </>
      ) : null}
    </div>
  );
}
