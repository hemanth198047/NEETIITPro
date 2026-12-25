import { ClarityAsk } from "../components/Clarity";
import { useEffect, useRef, useState } from "react";
import { get, post, SUBJECT_NAME, uuid } from "../api";
import { Answer, ClientQuestion, DemoTag, ErrorNote, Loading, QuestionInputs } from "../components/ui";
import { Link, query } from "../router";
import { ReportProblem } from "../components/ReportProblem";
import { ExplainButton, TutorPanel } from "../components/Ai";
import { AltMethods, BookmarkButton, QuickNote } from "../components/StudyBits";
import { QuestionText } from "../components/Cbt";
import { Key, useI18n, tx } from "../i18n";
import { MistakeReason } from "./Mistakes";
import { GuideMe } from "../components/Guide";

type PQ = ClientQuestion & { previousYear?: string | null };
interface Feedback {
  outcome: string; slow: boolean; solution: string; answerKey: { correct?: string[]; value?: string };
  optionFeedback: { id: string; text: string; isCorrect: boolean; explanation?: string }[]; relatedLesson?: { id: string; title: string };
  misconceptions?: { code: string; title: string; fix: string; lessonId?: string; section?: string }[];
  skill?: { code: string; title: string; lessonId?: string; section?: string };
}
const OUTCOME: Record<string, [string, Key]> = {
  CORRECT: ["ok", "practice.outCorrect"], GUESSED_CORRECT: ["ok", "practice.outGuessed"], PARTIAL: ["warn", "practice.outPartial"],
  WRONG: ["bad", "practice.outWrong"], CONFIDENTLY_WRONG: ["bad", "practice.outConfWrong"], SKIPPED: ["warn", "practice.outSkipped"],
};

export function PracticePage() {
  const concept = query("concept");
  const subject = query("subject");
  const only = query("q"); // one named question: from a bookmark, the daily set, search or the previous-year list
  const skill = query("skill"); // practise one skill (from the gaps report)
  const mode = query("mode"); // "mistakes": redo open mistakes from the journal
  const [q, setQ] = useState<PQ | null | undefined>(undefined);
  const [remaining, setRemaining] = useState(0);
  const [message, setMessage] = useState("");
  const [answer, setAnswer] = useState<Answer>(null);
  const [confidence, setConfidence] = useState<string>("");
  const [hints, setHints] = useState<string[]>([]);
  const [guideHints, setGuideHints] = useState(0);
  const [fb, setFb] = useState<Feedback | null>(null);
  const [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false);
  const { t, lang: uiLang } = useI18n();
  const [lang, setLang] = useState<string>(uiLang); // reviewed Hindi/Telugu translations only; otherwise English with a note
  const [bilingual, setBilingual] = useState(false);
  const seen = useRef<string[]>([]);
  const started = useRef(Date.now());
  const eventId = useRef(uuid());

  const loadNext = async () => {
    setError(undefined); setFb(null); setAnswer(null); setConfidence(""); setHints([]); setGuideHints(0); setQ(undefined);
    const p = new URLSearchParams();
    if (concept) p.set("concept", concept);
    if (subject) p.set("subject", subject);
    if (skill) p.set("skill", skill);
    if (mode === "mistakes") p.set("mode", "mistakes");
    if (seen.current.length) p.set("exclude", seen.current.join(","));
    if (lang !== "en") p.set("lang", lang);
    if (lang !== "en" && bilingual) p.set("bilingual", "1");
    try {
      if (only && !seen.current.includes(only)) {
        const r = await get<{ question: PQ }>(`/practice/questions/${encodeURIComponent(only)}${lang !== "en" ? `?lang=${lang}${bilingual ? "&bilingual=1" : ""}` : ""}`);
        setQ(r.question); setRemaining(-1); setMessage("");
        started.current = Date.now(); eventId.current = uuid(); return;
      }
      const r = await get<{ question: PQ | null; remainingNotYetCorrect: number; message?: string }>(`/practice/next?${p}`);
      setQ(r.question); setRemaining(r.remainingNotYetCorrect); setMessage(r.message ?? "");
      started.current = Date.now(); eventId.current = uuid();
    } catch (e) { setError(e); setQ(null); }
  };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => { loadNext(); }, [concept, subject, skill, mode, lang, bilingual, only]);

  const showHint = async () => {
    if (!q) return;
    try { const r = await get<{ hint: string }>(`/practice/questions/${q.id}/hints/${hints.length}${lang !== "en" ? `?lang=${lang}` : ""}`); setHints((h) => [...h, r.hint]); }
    catch (e) { setError(e); }
  };
  const submit = async (skip = false) => {
    if (!q) return;
    setBusy(true); setError(undefined);
    try {
      const r = await post<Feedback>("/practice/answer", {
        questionId: q.id, clientEventId: eventId.current, answer: skip ? null : answer, confidence: confidence || null,
        hintsUsed: Math.max(hints.length, guideHints), timeMs: Date.now() - started.current,
      });
      setFb(r); seen.current.push(q.id);
    } catch (e) { setError(e); }
    finally { setBusy(false); }
  };

  return (
    <div className="page">
      <h1>{mode === "mistakes" ? t("practice.redoTitle") : t("nav.practice")}</h1>
      <p className="lede">{mode === "mistakes" ? t("practice.redoLede") : skill ? t("practice.skillLede") : <>{concept ? t("practice.ledeTopic") : t("practice.ledeMixed")} {t("practice.ledeFresh")}</>}</p>
      <div className="row">
        <div className="field"><label htmlFor="plang">{t("common.contentLanguage")}</label>
          <select id="plang" value={lang} onChange={(e) => { seen.current = []; setLang(e.target.value); }}><option value="en">{tx("practice.english")}</option><option value="hi">{tx("practice.hindi")}</option><option value="te">{tx("practice.telugu")}</option></select></div>
        {lang !== "en" ? <label className="check"><input type="checkbox" checked={bilingual} onChange={(e) => setBilingual(e.target.checked)} /> {t("cbt.showEnglish")}</label> : null}
      </div>
      <ErrorNote error={error} />
      {q === undefined ? <Loading what={t("practice.finding")} /> : null}
      {q === null && !error ? (
        <div className="empty"><p>{message || t("practice.noneHere")}</p><p><Link to="/lessons">{t("practice.backLessons")}</Link></p></div>
      ) : null}
      {q ? (
        <section className="question" aria-labelledby="qstem">
          <div className="row small muted" style={{ marginBottom: ".75rem" }}>
            <span>{q.subject ? SUBJECT_NAME[q.subject] : ""}</span>
            <span>{t("practice.difficulty", { n: q.difficulty })}</span>
            <span>{t("practice.about", { m: Math.round(q.expectedTimeSec / 60 * 10) / 10 })}</span>
            <DemoTag status={q.academicStatus} />
            {remaining >= 0 ? <span>{t("practice.remaining", { n: remaining })}</span> : null}
            {q.previousYear ? <span className="tag neutral">{q.previousYear}</span> : null}
          </div>
          <QuestionText q={q} stemId="qstem" />
          <div className="row small"><BookmarkButton itemType="QUESTION" itemId={q.id} /><QuickNote itemType="QUESTION" itemId={q.id} /></div>
          <QuestionInputs q={q} answer={answer} onChange={setAnswer} disabled={!!fb}
            feedback={fb ? { key: new Set(fb.optionFeedback.filter((o) => o.isCorrect).map((o) => o.id)), notes: Object.fromEntries(fb.optionFeedback.map((o) => [o.id, o.explanation])) } : undefined} />

          <ExplainButton key={"x" + q.id} questionId={q.id} />
          <GuideMe key={"g" + q.id} questionId={q.id} answered={!!fb} onHint={setGuideHints} />
          <TutorPanel key={q.id} questionId={q.id} />
          {fb ? <ClarityAsk key={"c" + q.id} itemType="QUESTION" itemId={q.id} /> : null}
          {hints.length ? (
            <div className="notice" aria-live="polite">
              {hints.map((h, i) => <p key={i}><strong>{t("practice.hint", { n: i + 1 })}</strong> {h}</p>)}
            </div>
          ) : null}

          {!fb ? (
            <>
              <fieldset className="options" style={{ marginTop: "1rem" }}>
                <legend>{t("cbt.howSure")}</legend>
                <div className="confidence">
                  {([["LOW", "cbt.guessing"], ["MEDIUM", "cbt.fairlySure"], ["HIGH", "cbt.certain"]] as const).map(([v, k]) => (
                    <label key={v}><input type="radio" name="conf" value={v} checked={confidence === v} onChange={() => setConfidence(v)} />{t(k)}</label>
                  ))}
                </div>
              </fieldset>
              <div className="row">
                <button className="btn" onClick={() => submit(false)} disabled={busy || answer === null}>{t("practice.check")}</button>
                {hints.length < q.hintCount ? <button className="btn quiet" onClick={showHint}>{hints.length ? t("practice.anotherHint") : t("practice.showHint")}</button> : null}
                <button className="btn quiet" onClick={() => submit(true)} disabled={busy}>{t("practice.skip")}</button>
              </div>
              <p className="small muted">{t("practice.hintNote")}</p>
            </>
          ) : (
            <div aria-live="polite">
              <div className={"notice " + (OUTCOME[fb.outcome]?.[0] ?? "")}><p>{OUTCOME[fb.outcome] ? t(OUTCOME[fb.outcome][1]) : fb.outcome}{fb.slow ? " " + t("practice.slow") : ""}</p></div>
              {q.qtype === "NUMERIC" ? <p><strong>{t("practice.correctAnswer")}</strong> {fb.answerKey.value}</p> : null}
              {fb.misconceptions?.length ? (
                <div className="fix-list" aria-label={t("practice.whatWentWrong")}>
                  {fb.misconceptions.map((m) => (
                    <div className="fix-card" key={m.code}>
                      <p style={{ marginTop: 0 }}><strong>{t("practice.likelyThinking")}</strong> {m.title}</p>
                      <p><strong>{t("practice.theIdea")}</strong> {m.fix}</p>
                      {m.lessonId ? <Link className="btn sm" to={`/lessons/${m.lessonId}#${m.section ?? ""}`}>{t("practice.relearnThis")}</Link> : null}
                    </div>
                  ))}
                </div>
              ) : null}
              {["WRONG", "CONFIDENTLY_WRONG"].includes(fb.outcome) ? <MistakeReason key={"m" + q.id} questionId={q.id} /> : null}
              <h3>{t("practice.solution")}</h3>
              <p className="stem">{fb.solution}</p>
              <AltMethods questionId={q.id} />
              <ReportProblem itemType="QUESTION" itemId={q.id} />
              <div className="row">
                <button className="btn" onClick={loadNext}>{only ? t("practice.continue") : t("practice.next")}</button>
                {fb.skill?.lessonId && fb.outcome !== "CORRECT" ? <Link className="btn quiet" to={`/lessons/${fb.skill.lessonId}#${fb.skill.section ?? ""}`}>{t("practice.relearnSkill", { title: fb.skill.title })}</Link>
                  : fb.relatedLesson ? <Link className="btn quiet" to={`/lessons/${fb.relatedLesson.id}`}>{t("practice.revisit", { title: fb.relatedLesson.title })}</Link> : null}
              </div>
            </div>
          )}
        </section>
      ) : null}
    </div>
  );
}
