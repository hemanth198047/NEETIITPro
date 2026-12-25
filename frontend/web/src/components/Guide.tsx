import { useState } from "react";
import { get } from "../api";
import { ErrorNote, MathBlock } from "./ui";
import { Link } from "../router";
import { useI18n } from "../i18n";

/** "Guide me" (27 Dec 2026): one question-led step at a time, from approved material only, with no AI needed.
 *  Hint steps count as hints used, so the mastery model is told honestly how much help was taken. */
interface Step { kind: string; title: string; text: string; lessonId?: string; section?: string; latex?: string; plain?: string; items?: string[] }

export function GuideMe({ questionId, answered, onHint }: { questionId: string; answered: boolean; onHint: (n: number) => void }) {
  const { t } = useI18n();
  const [steps, setSteps] = useState<Step[] | null>(null);
  const [shown, setShown] = useState(0);
  const [err, setErr] = useState<unknown>();
  const open = async () => {
    setErr(undefined);
    try { const r = await get<{ steps: Step[] }>(`/practice/questions/${questionId}/guide`); setSteps(r.steps); reveal(r.steps, 1); }
    catch (e) { setErr(e); }
  };
  const reveal = (all: Step[], n: number) => {
    const next = Math.min(n, all.length);
    onHint(all.slice(0, next).filter((s) => s.kind === "HINT").length);
    setShown(next);
  };
  if (!steps) return (
    <div className="guide">
      <button type="button" className="btn quiet" onClick={open}>{t("guide.start")}</button>
      <ErrorNote error={err} />
    </div>
  );
  return (
    <section className="guide card" aria-label={t("guide.title")}>
      <h3 style={{ marginTop: 0 }}>{t("guide.title")}</h3>
      <ol className="guide-steps">
        {steps.slice(0, shown).map((s, i) => (
          <li key={i} className={"guide-step " + s.kind.toLowerCase()}>
            <strong>{s.title}</strong>
            <p>{s.text}</p>
            {s.latex ? <MathBlock latex={s.latex} plain={s.plain} /> : null}
            {s.items?.length ? <ul>{s.items.map((x) => <li key={x}>{x}</li>)}</ul> : null}
            {s.lessonId ? <Link className="btn sm" to={`/lessons/${s.lessonId}#${s.section ?? ""}`}>{t("guide.openSection")}</Link> : null}
          </li>
        ))}
      </ol>
      {shown < steps.length
        ? <button type="button" className="btn" onClick={() => reveal(steps, shown + 1)}>{t("guide.next")}</button>
        : <p className="small muted">{answered ? t("guide.doneAnswered") : t("guide.done")}</p>}
    </section>
  );
}
