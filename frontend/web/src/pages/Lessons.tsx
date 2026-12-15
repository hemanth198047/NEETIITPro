import { ClarityAsk } from "../components/Clarity";
import { useAuth } from "../auth";
import { useEffect, useState } from "react";
import { get, post, SUBJECT_NAME } from "../api";
import { DemoTag, ErrorNote, Figure, FigureData, Loading, MathBlock, useLoad } from "../components/ui";
import { Link } from "../router";
import { ReportProblem } from "../components/ReportProblem";

interface LessonRow { id: string; title: string; subject: string; conceptCode: string; version: number; academicStatus: string; progress: string | null }
const PROGRESS: Record<string, string> = { OPENED: "Started", READ: "Read", RECALL_CHECKED: "Recall checked" };

export function LessonsPage() {
  const [data, error] = useLoad(() => get<{ lessons: LessonRow[] }>("/lessons"), []);
  if (error) return <ErrorNote error={error} />;
  if (!data) return <Loading what="Loading lessons" />;
  const bySubject = new Map<string, LessonRow[]>();
  data.lessons.forEach((l) => bySubject.set(l.subject, [...(bySubject.get(l.subject) ?? []), l]));
  return (
    <div className="page">
      <h1>Lessons</h1>
      <p className="lede">Each lesson explains one idea with worked examples and pictures, then asks you to recall it. Practice afterwards is what builds mastery.</p>
      {data.lessons.length === 0 ? <p className="empty">No lessons are available for your institute yet.</p> : null}
      {[...bySubject.entries()].map(([subject, rows]) => (
        <section key={subject} aria-labelledby={`s-${subject}`}>
          <h2 id={`s-${subject}`}>{SUBJECT_NAME[subject] ?? subject}</h2>
          <ul className="list">
            {rows.map((l) => (
              <li key={l.id}>
                <div>
                  <Link to={`/lessons/${l.id}`} className="title">{l.title}</Link>
                  <div className="small muted">{l.progress ? PROGRESS[l.progress] : "Not started"}</div>
                </div>
                <DemoTag status={l.academicStatus} />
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
  id: string; version: number; title: string; subject: string; conceptCode: string; academicStatus: string; authorLabel: string; license: string; language?: string; translationNote?: string | null;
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
    case "analogy": return <aside className="analogy" aria-label="Analogy"><p style={{ margin: 0 }}>{b.text}</p><small>{b.label ?? "Analogy: a way to picture the idea, not a scientific statement."}</small></aside>;
    case "equation":
      return (
        <div className="equation">
          <MathBlock latex={b.latex} plain={b.plain} />
          {b.plain ? <p className="visually-hidden">Plain form: {b.plain}</p> : null}
          {b.symbols?.length ? (
            <div className="table-wrap"><table>
              <caption className="visually-hidden">Symbols, meanings and units</caption>
              <thead><tr><th scope="col">Symbol</th><th scope="col">Meaning</th><th scope="col">Unit</th></tr></thead>
              <tbody>{b.symbols.map((s: any, i: number) => <tr key={i}><td>{s.symbol}</td><td>{s.meaning}</td><td>{s.unit}</td></tr>)}</tbody>
            </table></div>
          ) : null}
          {b.assumptions ? <p className="assume"><strong>Assumptions:</strong> {b.assumptions}</p> : null}
        </div>
      );
    case "figure": { const f = figures.get(b.figureId); return f ? <Figure f={f} /> : <p className="notice warn">Figure {b.figureId} is unavailable.</p>; }
    case "example":
      return (
        <section className="example" aria-label={b.title}>
          <h3>{b.title}</h3>
          <p><strong>Problem.</strong> {b.problem}</p>
          <ol>{b.steps.map((s: string, i: number) => <li key={i}>{s}</li>)}</ol>
          <p className="answer">Answer: {b.answer}</p>
        </section>
      );
    case "derivation":
      return <section aria-label={b.title}><h3>{b.title}</h3><ol>{b.steps.map((s: string, i: number) => <li key={i}>{s}</li>)}</ol></section>;
    case "mistake": return <div className="mistake"><p><b>Mistake:</b> {b.mistake}</p><p><b style={{ color: "var(--ok)" }}>Instead:</b> {b.fix}</p></div>;
    case "check": return <details className="check"><summary>{b.prompt}</summary><p>{b.answer}</p></details>;
    default: return null;
  }
}

export function LessonPage({ id }: { id: string }) {
  const [lang, setLang] = useState("en");
  const [lesson, error, reload] = useLoad(() => get<Lesson>(`/lessons/${encodeURIComponent(id)}?${new URLSearchParams({ ...(lang === "en" ? {} : { lang }), ...(document.documentElement.dataset.textFirst === "1" ? { lite: "1" } : {}) })}`), [id, lang]);
  const [mode, setMode] = useState<Mode>("standard");
  const [flipped, setFlipped] = useState<Set<number>>(new Set());
  const [recall, setRecall] = useState<string>("");
  const [recallResult, setRecallResult] = useState<{ correct: boolean; correctOption: string; explanation: string } | null>(null);
  const [actionError, setActionError] = useState<unknown>();
  const [rating, setRating] = useState<number | null>(null);
  const isStudent = useAuth().has("STUDENT");

  useEffect(() => { if (lesson && !lesson.progress) post(`/lessons/${id}/progress`, { status: "OPENED" }).catch(() => undefined); }, [lesson, id]);

  if (error) return <ErrorNote error={error} />;
  if (!lesson) return <Loading what="Loading lesson" />;
  const figures = new Map(lesson.figures.map((f) => [f.id, f]));
  const sections = lesson.body.sections.filter((s) => s.modes.includes(mode));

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
      <p className="small"><Link to="/lessons">Lessons</Link> / {SUBJECT_NAME[lesson.subject]}</p>
      <h1>{lesson.title}</h1>
      <div className="row small muted" style={{ marginBottom: "1rem" }}>
        <DemoTag status={lesson.academicStatus} /> <span>Version {lesson.version}</span> <span>{lesson.authorLabel}</span>
      </div>
      {lesson.academicStatus !== "HUMAN_REVIEWED" ? (
        <div className="notice warn"><p>This is original demo content written to test the platform. A subject expert has not reviewed it yet, so report anything that looks wrong to your teacher.</p></div>
      ) : null}

      <div className="field" style={{ maxWidth: "14rem" }}>
        <label htmlFor="lang">Language</label>
        <select id="lang" value={lang} onChange={(e) => setLang(e.target.value)}><option value="en">English</option><option value="hi">हिन्दी (Hindi)</option><option value="te">తెలుగు (Telugu)</option></select>
      </div>
      {lesson.translationNote ? <div className="notice"><p>{lesson.translationNote}</p></div> : null}
      <div className="modes" role="group" aria-label="How much detail">
        {(["quick", "standard", "deep"] as Mode[]).map((m) => (
          <button key={m} type="button" aria-pressed={mode === m} onClick={() => setMode(m)}>
            {m === "quick" ? "Quick revision" : m === "standard" ? "Standard" : "Deeper, with derivations"}
          </button>
        ))}
      </div>

      <div className="reader">
        {mode !== "quick" && lesson.body.objectives?.length ? (
          <div className="objectives">
            <h3>By the end you should be able to</h3>
            <ul>{lesson.body.objectives.map((o, i) => <li key={i}>{o}</li>)}</ul>
            {lesson.body.prerequisites?.length ? <p className="small muted">Builds on: {lesson.body.prerequisites.map((p) => p.title).join("; ")}</p> : null}
          </div>
        ) : null}
        {sections.map((s) => (
          <section key={s.id} aria-labelledby={`sec-${s.id}`}>
            <h2 id={`sec-${s.id}`}>{s.title}</h2>
            {s.blocks.map((b, i) => <BlockView key={i} b={b} figures={figures} />)}
          </section>
        ))}

        {lesson.body.flashcards?.length ? (
          <section aria-labelledby="fc">
            <h2 id="fc">Flashcards</h2>
            <p className="small muted">Say the answer to yourself, then turn the card.</p>
            <div className="flashcards">
              {lesson.body.flashcards.map((c, i) => (
                <button key={i} type="button" className="flashcard" aria-pressed={flipped.has(i)}
                        onClick={() => setFlipped((f) => { const n = new Set(f); n.has(i) ? n.delete(i) : n.add(i); return n; })}>
                  {flipped.has(i) ? <><span className="visually-hidden">Answer: </span>{c.back}</> : c.front}
                </button>
              ))}
            </div>
          </section>
        ) : null}
      </div>

      <section aria-labelledby="recall" className="question" style={{ marginTop: "2rem" }}>
        <h2 id="recall">Check your recall</h2>
        {lesson.body.recallCheck ? (
          <>
            <p className="stem">{lesson.body.recallCheck.prompt}</p>
            <fieldset className="options">
              <legend className="visually-hidden">Recall options</legend>
              {lesson.body.recallCheck.options.map((o) => (
                <label key={o.id} className={"opt" + (recallResult ? (o.id === recallResult.correctOption ? " correct" : o.id === recall ? " wrong" : "") : "")}>
                  <input type="radio" name="recall" value={o.id} checked={recall === o.id} disabled={!!recallResult} onChange={() => setRecall(o.id)} />
                  <span><b>{o.id}.</b> {o.text}</span>
                </label>
              ))}
            </fieldset>
            {recallResult ? (
              <div className={"notice " + (recallResult.correct ? "ok" : "bad")} role="status">
                <p><strong>{recallResult.correct ? "Correct." : "Not quite."}</strong> {recallResult.explanation}</p>
              </div>
            ) : <button className="btn" disabled={!recall} onClick={checkRecall}>Check answer</button>}
          </>
        ) : <p className="muted">This lesson has no recall check yet.</p>}
      </section>

      <section aria-labelledby="next" style={{ marginTop: "2rem" }}>
        <h2 id="next">Next step</h2>
        <p className="muted small">Marking a lesson as read records progress only; mastery comes from answering fresh questions.</p>
        <div className="field" style={{ maxWidth: "20rem" }}>
          <label htmlFor="rating">How well do you feel you understood it? (optional)</label>
          <select id="rating" value={rating ?? ""} onChange={(e) => setRating(e.target.value ? Number(e.target.value) : null)}>
            <option value="">Prefer not to say</option>
            <option value="1">1: lost</option><option value="2">2: shaky</option><option value="3">3: getting there</option>
            <option value="4">4: mostly clear</option><option value="5">5: very clear</option>
          </select>
        </div>
        <div className="row">
          <button className="btn quiet" onClick={markRead} disabled={lesson.progress === "READ" || lesson.progress === "RECALL_CHECKED"}>
            {lesson.progress === "READ" || lesson.progress === "RECALL_CHECKED" ? "Marked as read" : "Mark as read"}
          </button>
          <Link className="btn" to={`/practice?concept=${encodeURIComponent(lesson.conceptCode)}`}>Practise this topic</Link>
        </div>
        <ErrorNote error={actionError} />
        {isStudent ? <ClarityAsk itemType="LESSON" itemId={lesson.id} /> : null}
        <ReportProblem itemType="LESSON" itemId={lesson.id} />
        <p className="small muted" style={{ marginTop: "1.5rem" }}>Licence: {lesson.license}</p>
      </section>
    </article>
  );
}
