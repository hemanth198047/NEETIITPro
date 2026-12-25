import { SubjectBadge, subjectIcon } from "../components/Brand";
import { ClarityAsk } from "../components/Clarity";
import { useAuth } from "../auth";
import { useEffect, useState } from "react";
import { del, get, post, SUBJECT_NAME } from "../api";
import { DemoTag, ErrorNote, Figure, FigureData, Loading, MathBlock, useLoad } from "../components/ui";
import { Link } from "../router";
import { ReportProblem } from "../components/ReportProblem";
import { AudioBlock, ImageBlock, ProjectileSim, VideoBlock } from "../components/Media";
import { BookmarkButton, QuickNote } from "../components/StudyBits";
import { useAct } from "../components/kit";
import { ExplainButton } from "../components/Ai";
import { Key, useI18n, tx } from "../i18n";

interface LessonRow { id: string; title: string; subject: string; conceptCode: string; version: number; academicStatus: string; provenance?: string; progress: string | null }
const PROGRESS: Record<string, Key> = { OPENED: "lessons.started", READ: "lessons.read", RECALL_CHECKED: "lessons.recallChecked" };

export function LessonsPage() {
  const { t } = useI18n();
  const [data, error] = useLoad(() => get<{ lessons: LessonRow[] }>("/lessons"), []);
  const params = new URLSearchParams(location.search);
  const [q, setQ] = useState(params.get("q") ?? "");
  const [subj, setSubj] = useState<string>(params.get("subject") ?? "ALL");
  if (error) return <ErrorNote error={error} />;
  if (!data) return <Loading what={t("common.loading")} />;
  const subjects = [...new Set(data.lessons.map((l) => l.subject))];
  const needle = q.trim().toLowerCase();
  const shown = data.lessons.filter((l) => (subj === "ALL" || l.subject === subj) && (!needle || l.title.toLowerCase().includes(needle)));
  const bySubject = new Map<string, LessonRow[]>();
  shown.forEach((l) => bySubject.set(l.subject, [...(bySubject.get(l.subject) ?? []), l]));
  return (
    <div className="page">
      <div className="page-head"><div><h1>{t("nav.lessons")}</h1><p className="lede">{t("lessons.lede")}</p></div></div>
      <div className="filter-bar">
        <div className="chips" role="group" aria-label={t("lessons.filterSubject")}>
          <button type="button" className="chip" aria-pressed={subj === "ALL"} onClick={() => setSubj("ALL")}>{t("lessons.all")} ({data.lessons.length})</button>
          {subjects.map((s) => <button key={s} type="button" className="chip" aria-pressed={subj === s} onClick={() => setSubj(s)}>{subjectIcon(s)}{SUBJECT_NAME[s] ?? s}</button>)}
        </div>
        <div className="field" style={{ margin: 0 }}><label htmlFor="lesson-q" className="visually-hidden">{t("lessons.search")}</label>
          <input id="lesson-q" type="search" value={q} onChange={(e) => setQ(e.target.value)} placeholder={t("lessons.search")} /></div>
      </div>
      {data.lessons.length === 0 ? <p className="empty">{t("lessons.none")}</p> : shown.length === 0 ? <p className="empty">{t("lessons.noMatch")}</p> : null}
      {[...bySubject.entries()].map(([subject, rows]) => (
        <section key={subject} aria-labelledby={`s-${subject}`}>
          <h2 id={`s-${subject}`} className="row" style={{ gap: ".5rem" }}><SubjectBadge subject={subject} label={SUBJECT_NAME[subject] ?? subject} /><span className="small muted" style={{ fontWeight: 500 }}>{t("lessons.count", { n: rows.length })}</span></h2>
          <ul className="lesson-grid">
            {rows.map((l) => (
              <li key={l.id} className="course-card">
                <Link to={`/lessons/${l.id}`} className="title">{l.title}</Link>
                <div className="row" style={{ gap: ".4rem" }}>
                  <span className={"tag " + (l.progress === "COMPLETED" ? "ok" : l.progress ? "info" : "neutral")}>{l.progress ? t(PROGRESS[l.progress]) : t("lessons.notStarted")}</span>
                  <DemoTag status={l.academicStatus} provenance={l.provenance} />
                </div>
              </li>
            ))}
          </ul>
        </section>
      ))}
    </div>
  );
}

type Mode = "quick" | "standard" | "deep";
interface Block { type: string; [k: string]: any }
interface Lesson {
  english?: { title: string; body: { sections: { id: string; title: string; modes: Mode[]; blocks: Block[] }[] } };
  id: string; version: number; title: string; subject: string; conceptCode: string; academicStatus: string; provenance?: string; authorLabel: string; license: string; language?: string; translationNote?: string | null;
  progress?: string; recallCorrect?: boolean; figures: FigureData[];
  body: {
    objectives?: string[]; prerequisites?: { conceptCode: string; title: string }[];
    sections: { id: string; title: string; modes: Mode[]; blocks: Block[] }[];
    recallCheck?: { prompt: string; options: { id: string; text: string }[] };
    flashcards?: { front: string; back: string }[];
  };
}

function BlockView({ b, figures }: { b: Block; figures: Map<string, FigureData> }) {
  switch (b.type) {
    case "p": return <p>{b.text}</p>;
    case "list": return <ul>{b.items.map((t: string, i: number) => <li key={i}>{t}</li>)}</ul>;
    case "definition": return <dl className="definition"><dt>{b.term}</dt><dd>{b.text}</dd></dl>;
    case "analogy": return <aside className="analogy" aria-label={tx("lessons.analogy")}><p style={{ margin: 0 }}>{b.text}</p><small>{b.label ?? tx("lessons.analogyAWayToPicture")}</small></aside>;
    case "equation":
      return (
        <div className="equation">
          <MathBlock latex={b.latex} plain={b.plain} />
          {b.plain ? <p className="visually-hidden">{tx("lessons.plainForm")}{" "}{b.plain}</p> : null}
          {b.symbols?.length ? (
            <div className="table-wrap"><table>
              <caption className="visually-hidden">{tx("lessons.symbolsMeaningsAndUnits")}</caption>
              <thead><tr><th scope="col">{tx("lessons.symbol")}</th><th scope="col">{tx("lessons.meaning")}</th><th scope="col">{tx("lessons.unit")}</th></tr></thead>
              <tbody>{b.symbols.map((s: any, i: number) => <tr key={i}><td>{s.symbol}</td><td>{s.meaning}</td><td>{s.unit}</td></tr>)}</tbody>
            </table></div>
          ) : null}
          {b.assumptions ? <p className="assume"><strong>{tx("lessons.assumptions")}</strong> {b.assumptions}</p> : null}
        </div>
      );
    case "figure": { const f = figures.get(b.figureId); return f ? <Figure f={f} /> : <p className="notice warn">{tx("lessons.figure")}{" "}{b.figureId} {tx("lessons.isUnavailable")}</p>; }
    case "example":
      return (
        <section className="example" aria-label={b.title}>
          <h3>{b.title}</h3>
          <p><strong>{tx("lessons.problem")}</strong> {b.problem}</p>
          <ol>{b.steps.map((s: string, i: number) => <li key={i}>{s}</li>)}</ol>
          <p className="answer">{tx("lessons.answer")}{" "}{b.answer}</p>
        </section>
      );
    case "derivation":
      return <section aria-label={b.title}><h3>{b.title}</h3><ol>{b.steps.map((s: string, i: number) => <li key={i}>{s}</li>)}</ol></section>;
    case "mistake": return <div className="mistake"><p><b>{tx("lessons.mistake")}</b> {b.mistake}</p><p><b style={{ color: "var(--ok)" }}>{tx("lessons.instead")}</b> {b.fix}</p></div>;
    case "check": return <details className="check"><summary>{b.prompt}</summary><p>{b.answer}</p></details>;
    case "image": return <ImageBlock b={b} />;
    case "video": return <VideoBlock b={b} />;
    case "audio": return <AudioBlock b={b} />;
    case "simulation": return b.kind === "projectile" ? <ProjectileSim b={b} /> : <p>{b.textAlternative}</p>;
    default: return null;
  }
}

export function LessonPage({ id }: { id: string }) {
  const { t, lang: uiLang } = useI18n();
  const [lang, setLang] = useState<string>(uiLang);
  const [bilingual, setBilingual] = useState(false);
  const [lesson, error, reload] = useLoad(() => get<Lesson>(`/lessons/${encodeURIComponent(id)}?${new URLSearchParams({ ...(lang === "en" ? {} : { lang }), ...(lang !== "en" && bilingual ? { bilingual: "1" } : {}), ...(document.documentElement.dataset.textFirst === "1" ? { lite: "1" } : {}) })}`), [id, lang, bilingual]);
  const [mode, setMode] = useState<Mode>("standard");
  const [flipped, setFlipped] = useState<Set<number>>(new Set());
  const [recall, setRecall] = useState<string>("");
  const [recallResult, setRecallResult] = useState<{ correct: boolean; correctOption: string; explanation: string } | null>(null);
  const [actionError, setActionError] = useState<unknown>();
  const [rating, setRating] = useState<number | null>(null);
  const isStudent = useAuth().has("STUDENT");
  const [hlTick, setHlTick] = useState(0);

  useEffect(() => { if (lesson && !lesson.progress) post(`/lessons/${id}/progress`, { status: "OPENED" }).catch(() => undefined); }, [lesson, id]);
  // links from the gaps report point at a section (#section-id): open the deep view if needed and scroll there
  useEffect(() => {
    const target = decodeURIComponent(location.hash.slice(1));
    if (!lesson || !target) return;
    const sec = lesson.body.sections.find((x) => x.id === target);
    if (sec && !sec.modes.includes(mode)) { setMode(sec.modes.includes("standard") ? "standard" : sec.modes[0] as Mode); return; }
    const el = document.querySelector(`[data-section="${CSS.escape(target)}"]`)?.closest("section");
    if (el) { el.scrollIntoView({ block: "start" }); (el.querySelector("h2") as HTMLElement | null)?.focus?.(); }
  }, [lesson, mode]);

  if (error) return <ErrorNote error={error} />;
  if (!lesson) return <Loading what={t("common.loading")} />;
  const figures = new Map(lesson.figures.map((f) => [f.id, f]));
  const sections = lesson.body.sections.filter((s) => s.modes.includes(mode));
  const englishOf = (sid: string) => lesson.english?.body.sections.find((x) => x.id === sid); // CNT-09: same structure, checked on review

  const markRead = async () => {
    try { await post(`/lessons/${id}/progress`, rating ? { status: "READ", selfRating: rating } : { status: "READ" }); reload(); }
    catch (e) { setActionError(e); }
  };
  const checkRecall = async () => {
    try { setRecallResult(await post(`/lessons/${id}/recall`, { selected: recall })); }
    catch (e) { setActionError(e); }
  };

  return (
    <article className="page">
      <p className="small"><Link to="/lessons">{t("nav.lessons")}</Link> / {SUBJECT_NAME[lesson.subject]}</p>
      <h1>{lesson.title}</h1>
      <div className="row small muted" style={{ marginBottom: "1rem" }}>
        <DemoTag status={lesson.academicStatus} provenance={lesson.provenance} /> <span>{t("lessons.version", { n: lesson.version })}</span> <span>{lesson.authorLabel}</span>
      </div>
      {lesson.academicStatus !== "HUMAN_REVIEWED" ? (
        <div className="notice warn"><p>{lesson.provenance === "AI_DRAFT" ? ((lesson.body as { kind?: string; authorNote?: string }).kind === "BUILDER" ? (lesson.body as { authorNote?: string }).authorNote : t("lessons.aiDraftWarning")) : t("lessons.demoWarning")}</p></div>
      ) : null}

      <div className="row">
        <div className="field" style={{ maxWidth: "18rem" }}>
          <label htmlFor="lang">{t("common.contentLanguage")}</label>
          <select id="lang" value={lang} onChange={(e) => setLang(e.target.value)}><option value="en">{tx("lessons.english")}</option><option value="hi">{tx("lessons.hindi")}</option><option value="te">{tx("lessons.telugu")}</option></select>
        </div>
        {lang !== "en" ? <label className="check"><input type="checkbox" checked={bilingual} onChange={(e) => setBilingual(e.target.checked)} /> {t("cbt.showEnglish")}</label> : null}
      </div>
      {lesson.translationNote ? <div className="notice"><p>{lesson.translationNote}</p></div> : null}
      <div className="row no-print" style={{ marginBottom: "1rem" }}>
        {isStudent ? <><BookmarkButton itemType="LESSON" itemId={lesson.id} /><CopyFormulas lessonId={lesson.id} /></> : null}
        <a className="btn quiet" href={`/api/v1/lessons/${encodeURIComponent(lesson.id)}/notes`} download={`${lesson.id}-notes.md`}>{t("lessons.downloadNotes")}</a>
        <button className="btn quiet" onClick={() => window.print()}>{t("lessons.print")}</button>
        {isStudent ? <QuickNote itemType="LESSON" itemId={lesson.id} /> : null}
      </div>
      <div className="modes" role="group" aria-label={t("lessons.detail")}>
        {(["quick", "standard", "deep"] as Mode[]).map((m) => (
          <button key={m} type="button" aria-pressed={mode === m} onClick={() => setMode(m)}>
            {m === "quick" ? t("lessons.quick") : m === "standard" ? t("lessons.standard") : t("lessons.deep")}
          </button>
        ))}
      </div>

      <div className="reader">
        {mode !== "quick" && lesson.body.objectives?.length ? (
          <div className="objectives">
            <h3>{t("lessons.objectives")}</h3>
            <ul>{lesson.body.objectives.map((o, i) => <li key={i}>{o}</li>)}</ul>
            {lesson.body.prerequisites?.length ? <p className="small muted">{t("lessons.buildsOn")} {lesson.body.prerequisites.map((p) => p.title).join("; ")}</p> : null}
          </div>
        ) : null}
        {isStudent ? <HighlightBar lessonId={lesson.id} onSaved={() => setHlTick((t) => t + 1)} /> : null}
        {sections.map((s) => (
          <section key={s.id} aria-labelledby={`sec-${s.id}`}>
            <h2 id={`sec-${s.id}`}>{s.title}</h2>
            {englishOf(s.id) ? (
              <div className="bilingual">
                <div data-section={s.id} lang={lesson.language}>{s.blocks.map((b, i) => <BlockView key={i} b={b} figures={figures} />)}</div>
                <div className="en" lang="en"><p className="small muted">{englishOf(s.id)!.title}</p>{englishOf(s.id)!.blocks.map((b, i) => <BlockView key={i} b={b} figures={figures} />)}</div>
              </div>
            ) : <div data-section={s.id}>{s.blocks.map((b, i) => <BlockView key={i} b={b} figures={figures} />)}</div>}
            {isStudent ? <ExplainButton lessonId={lesson.id} sectionId={s.id} /> : null}
          </section>
        ))}

        {isStudent ? <MyHighlights lessonId={lesson.id} tick={hlTick} /> : null}
        {lesson.body.flashcards?.length ? (
          <section aria-labelledby="fc">
            <h2 id="fc">{t("lessons.flashcards")}</h2>
            <p className="small muted">{t("lessons.flashcardsHelp")}</p>
            <div className="flashcards">
              {lesson.body.flashcards.map((c, i) => (
                <button key={i} type="button" className="flashcard" aria-pressed={flipped.has(i)}
                        onClick={() => setFlipped((f) => { const n = new Set(f); n.has(i) ? n.delete(i) : n.add(i); return n; })}>
                  {flipped.has(i) ? <><span className="visually-hidden">{tx("lessons.answer")}{" "}</span>{c.back}</> : c.front}
                </button>
              ))}
            </div>
          </section>
        ) : null}
      </div>

      <section aria-labelledby="recall" className="question" style={{ marginTop: "2rem" }}>
        <h2 id="recall">{t("lessons.recall")}</h2>
        {lesson.body.recallCheck ? (
          <>
            <p className="stem">{lesson.body.recallCheck.prompt}</p>
            <fieldset className="options">
              <legend className="visually-hidden">{tx("lessons.recallOptions")}</legend>
              {lesson.body.recallCheck.options.map((o) => (
                <label key={o.id} className={"opt" + (recallResult ? (o.id === recallResult.correctOption ? " correct" : o.id === recall ? " wrong" : "") : "")}>
                  <input type="radio" name="recall" value={o.id} checked={recall === o.id} disabled={!!recallResult} onChange={() => setRecall(o.id)} />
                  <span><b>{o.id}.</b> {o.text}</span>
                </label>
              ))}
            </fieldset>
            {recallResult ? (
              <div className={"notice " + (recallResult.correct ? "ok" : "bad")} role="status">
                <p><strong>{recallResult.correct ? t("practice.outCorrect") : t("lessons.notQuite")}</strong> {recallResult.explanation}</p>
              </div>
            ) : <button className="btn" disabled={!recall} onClick={checkRecall}>{t("practice.check")}</button>}
          </>
        ) : <p className="muted">{t("lessons.noRecall")}</p>}
      </section>

      <section aria-labelledby="next" style={{ marginTop: "2rem" }}>
        <h2 id="next">{t("lessons.nextStep")}</h2>
        <p className="muted small">{t("lessons.readNote")}</p>
        <div className="field" style={{ maxWidth: "20rem" }}>
          <label htmlFor="rating">{tx("lessons.howWellDoYouFeel")}</label>
          <select id="rating" value={rating ?? ""} onChange={(e) => setRating(e.target.value ? Number(e.target.value) : null)}>
            <option value="">{tx("lessons.preferNotToSay")}</option>
            <option value="1">{tx("lessons.lost")}</option><option value="2">{tx("lessons.shaky")}</option><option value="3">{tx("lessons.gettingThere")}</option>
            <option value="4">{tx("lessons.mostlyClear")}</option><option value="5">{tx("lessons.veryClear")}</option>
          </select>
        </div>
        <div className="row">
          <button className="btn quiet" onClick={markRead} disabled={lesson.progress === "READ" || lesson.progress === "RECALL_CHECKED"}>
            {lesson.progress === "READ" || lesson.progress === "RECALL_CHECKED" ? t("lessons.markedRead") : t("lessons.markRead")}
          </button>
          <Link className="btn" to={`/practice?concept=${encodeURIComponent(lesson.conceptCode)}`}>{t("lessons.practise")}</Link>
        </div>
        <ErrorNote error={actionError} />
        {isStudent ? <ClarityAsk itemType="LESSON" itemId={lesson.id} /> : null}
        <ReportProblem itemType="LESSON" itemId={lesson.id} />
        <p className="small muted" style={{ marginTop: "1.5rem" }}>{tx("lessons.licence")}{" "}{lesson.license}</p>
      </section>
    </article>
  );
}

function CopyFormulas({ lessonId }: { lessonId: string }) {
  const [msg, setMsg] = useState(""); const [act, err, busy] = useAct();
  return <span><button className="btn quiet" disabled={busy} onClick={() => act(async () => { const r = await post<{ equationsInLesson: number; added: number }>("/me/formulas/from-lesson", { lessonId }); setMsg(r.equationsInLesson === 0 ? "This lesson has no formulas." : r.added ? `Copied ${r.added} formula(s) to your notebook.` : "Already in your notebook."); })}>{tx("lessons.copyFormulas")}</button>
    {msg ? <span role="status" className="small"> {msg}</span> : null}<ErrorNote error={err} /></span>;
}

/** One highlighter for the whole lesson (update 11; it used to repeat under every section): saves the selected text as a
 *  private highlight of the section it was selected in. */
function HighlightBar({ lessonId, onSaved }: { lessonId: string; onSaved(): void }) {
  const [colour, setColour] = useState("YELLOW"); const [msg, setMsg] = useState(""); const [act, err, busy] = useAct(onSaved);
  const swatch: Record<string, string> = { YELLOW: "#fde68a", GREEN: "#bbf7d0", BLUE: "#bfdbfe", PINK: "#fbcfe8" };
  const save = () => {
    const sel = window.getSelection(); const text = sel?.toString().trim() ?? "";
    const node = sel?.anchorNode; const el = node ? (node.nodeType === 1 ? (node as Element) : node.parentElement) : null;
    const sectionId = el?.closest("[data-section]")?.getAttribute("data-section");
    if (!text || !sel || !sectionId) { setMsg(tx("lessons.selectTextFirst")); return; }
    act(async () => { await post("/me/highlights", { lessonId, sectionId, excerpt: text.slice(0, 500), colour }); setMsg(tx("lessons.highlightSaved")); sel.removeAllRanges(); });
  };
  return (
    <div className="hl-bar no-print" role="group" aria-label={tx("lessons.highlighter")}>
      <span className="small muted">{tx("lessons.highlightHelp")}</span>
      <span className="row" style={{ gap: ".35rem" }}>
        {Object.keys(swatch).map((c) => (
          <button key={c} type="button" className="swatch" style={{ background: swatch[c] }} aria-pressed={colour === c} aria-label={c[0] + c.slice(1).toLowerCase()}
            onMouseDown={(e) => e.preventDefault()} onClick={() => setColour(c)} />
        ))}
        <button className="btn quiet sm" disabled={busy} onMouseDown={(e) => e.preventDefault()} onClick={save}>{tx("lessons.highlightSelectedText")}</button>
      </span>
      {msg ? <span role="status" className="small">{msg}</span> : null}<ErrorNote error={err} />
    </div>
  );
}

function MyHighlights({ lessonId, tick }: { lessonId: string; tick: number }) {
  const [d, , reload] = useLoad(() => get<{ highlights: { id: number; sectionId: string; excerpt: string; colour: string }[] }>(`/me/highlights?lessonId=${encodeURIComponent(lessonId)}`), [lessonId, tick]);
  const [act, err] = useAct(reload);
  if (!d || d.highlights.length === 0) return null;
  const bg: Record<string, string> = { YELLOW: "#fff3b0", GREEN: "#d6f5d6", BLUE: "#d6e8ff", PINK: "#ffd9ec" };
  return (
    <section aria-labelledby="hl"><h2 id="hl">{tx("lessons.yourHighlights")}</h2>
      <ul className="list">{d.highlights.map((h) => <li key={h.id}><mark style={{ background: bg[h.colour], color: "#1a2530" }}>{h.excerpt}</mark>
        <button className="btn quiet" onClick={() => act(() => del(`/me/highlights/${h.id}`))}>{tx("lessons.remove")}</button></li>)}</ul>
      <ErrorNote error={err} />
    </section>
  );
}
