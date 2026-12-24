import { useEffect, useState } from "react";
import { ApiError } from "../api";
import { tx } from "../i18n";

type Katex = typeof import("katex").default;
let katexPromise: Promise<Katex> | null = null;
/** KaTeX (about 250 kB) is fetched only when a page actually shows an equation. */
function loadKatex(): Promise<Katex> {
  if (!katexPromise) katexPromise = Promise.all([import("katex"), import("katex/dist/katex.min.css")]).then(([m]) => m.default);
  return katexPromise;
}

/** Renders LaTeX with KaTeX (HTML + MathML for screen readers). Shows the plain form first and whenever rendering fails. */
export function MathBlock({ latex, plain }: { latex?: string; plain?: string }) {
  const [html, setHtml] = useState<string | null>(null);
  useEffect(() => {
    let live = true;
    if (!latex) return;
    loadKatex().then((k) => {
      try { const out = k.renderToString(latex, { displayMode: true, throwOnError: true, output: "htmlAndMathml", trust: false, strict: "ignore" }); if (live) setHtml(out); }
      catch { if (live) setHtml(null); }
    }).catch(() => undefined);
    return () => { live = false; };
  }, [latex]);
  if (!html) return <div className="math">{plain ?? latex}</div>;
  return <div className="math" dangerouslySetInnerHTML={{ __html: html }} />;
}

export interface FigureData { id: string; title: string; svg?: string; omitted?: boolean; altText: string; caption: string; unitsNote?: string; attribution: string; license: string }

/** Figures are rendered through <img> so any script inside an SVG can never execute. */
export function Figure({ f }: { f: FigureData }) {
  if (f.omitted || !f.svg) return (
    <figure className="fig"><p className="analogy" style={{ margin: 0 }}><strong>{tx("ui.figureNotLoadedTextFirst")}</strong> {f.altText}</p>
      <figcaption><strong>{f.title}.</strong> {f.caption} <span className="muted">{tx("ui.turnOffTextFirstMode")}</span></figcaption></figure>
  );
  const src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(f.svg);
  return (
    <figure className="fig">
      <img src={src} alt={f.altText} />
      <figcaption>
        <strong>{f.title}.</strong> {f.caption} {f.unitsNote ? <span>{f.unitsNote} </span> : null}
        <span className="muted">{tx("ui.source")}{" "}{f.attribution}. {f.license}.</span>
      </figcaption>
    </figure>
  );
}

export function Loading({ what = "Loading" }: { what?: string }) {
  return <p className="loading" role="status" aria-live="polite">{what}…</p>;
}

export function ErrorNote({ error }: { error: unknown }) {
  if (!error) return null;
  const msg = error instanceof ApiError ? error.message : "Something went wrong. Reload the page to try again.";
  const ref = error instanceof ApiError && error.requestId ? ` (reference ${error.requestId.slice(0, 8)})` : "";
  return <div className="notice bad" role="alert"><p>{msg}{ref}</p></div>;
}

export function DemoTag({ status, provenance }: { status?: string; provenance?: string }) {
  if (status === "HUMAN_REVIEWED") return <span className="tag ok">{tx("ui.reviewed")}</span>;
  if (provenance === "AI_DRAFT") return <span className="tag demo" title={tx("ui.aiDraftNotesTitle")}>{tx("ui.aiDraftNotes")}</span>;
  return <span className="tag demo" title={tx("ui.originalDemoContentWrittenFor")}>{tx("ui.demoReviewPending")}</span>;
}

/** Generic async loader hook: returns [data, error, reload]. */
export function useLoad<T>(fn: () => Promise<T>, deps: unknown[]): [T | undefined, unknown, () => void] {
  const [data, setData] = useState<T>();
  const [error, setError] = useState<unknown>();
  const [n, setN] = useState(0);
  useEffect(() => {
    let live = true;
    setError(undefined);
    fn().then((d) => { if (live) setData(d); }).catch((e) => { if (live) setError(e); });
    return () => { live = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, n]);
  return [data, error, () => setN((x) => x + 1)];
}

export interface ClientQuestion {
  language?: string; translationNote?: string;
  id: string; version: number; qtype: "SINGLE" | "MULTI" | "NUMERIC"; stem: string; difficulty: number; expectedTimeSec: number;
  options: { id: string; text: string }[]; hintCount: number; subject?: string; conceptCode?: string; academicStatus?: string;
  passageId?: string; passage?: { id: string; title: string; body: string; language?: string; english?: { title: string; body: string } };
  english?: { stem: string; options?: { id: string; text: string }[] };
}
export type Answer = { selected: string[] } | { value: string } | null;

export interface OptionFeedback { id: string; isCorrect?: boolean; explanation?: string }

/** Question body shared by practice and tests. When `feedback` is given, options show correctness and reasons. */
export function QuestionInputs(props: {
  q: ClientQuestion; answer: Answer; onChange(a: Answer): void; disabled?: boolean;
  feedback?: { key: Set<string>; notes: Record<string, string | undefined> };
}) {
  const { q, answer, onChange, disabled, feedback } = props;
  if (q.qtype === "NUMERIC") {
    const v = answer && "value" in answer ? answer.value : "";
    return (
      <div className="field">
        <label htmlFor={`num-${q.id}`}>{tx("ui.yourAnswerANumber")}</label>
        <input id={`num-${q.id}`} type="text" inputMode="decimal" autoComplete="off" value={v} disabled={disabled}
               onChange={(e) => onChange(e.target.value.trim() === "" ? null : { value: e.target.value })} aria-describedby={`num-help-${q.id}`} />
        <p className="hint-text" id={`num-help-${q.id}`}>{tx("ui.useDigitsADecimalPoint")}</p>
      </div>
    );
  }
  const selected = answer && "selected" in answer ? answer.selected : [];
  const multi = q.qtype === "MULTI";
  const toggle = (id: string) => {
    if (multi) { const s = selected.includes(id) ? selected.filter((x) => x !== id) : [...selected, id]; onChange(s.length ? { selected: s.sort() } : null); }
    else onChange({ selected: [id] });
  };
  return (
    <fieldset className="options">
      <legend>{multi ? tx("ui.selectAllCorrectOptions") : tx("ui.chooseOneOption")}</legend>
      {q.options.map((o) => {
        const fbCls = feedback ? (feedback.key.has(o.id) ? " correct" : selected.includes(o.id) ? " wrong" : "") : "";
        return (
          <label key={o.id} className={"opt" + fbCls}>
            <input type={multi ? "checkbox" : "radio"} name={`q-${q.id}`} value={o.id} checked={selected.includes(o.id)} disabled={disabled} onChange={() => toggle(o.id)} />
            <span className="opt-letter" aria-hidden="true">{o.id}</span>
            <span>
              <span className="visually-hidden">{o.id}.</span> {o.text}
              {feedback && feedback.key.has(o.id) ? <span className="why"><strong>{tx("ui.correctOption")}</strong></span> : null}
              {feedback && !feedback.key.has(o.id) && feedback.notes[o.id] ? <span className="why">{selected.includes(o.id) ? (tx("ui.yourChoice") + " ") : ""}{feedback.notes[o.id]}</span> : null}
            </span>
          </label>
        );
      })}
    </fieldset>
  );
}

export function pct(n: number, d: number) { return d === 0 ? "—" : `${Math.round((100 * n) / d)}%`; }
