import { useState } from "react";
import { post } from "../api";
import { ErrorNote } from "../components/ui";
import { useI18n } from "../i18n";

/** Shown under a wrong practice answer: one tap names the cause of the matching mistake-journal (error notebook) entry. */
export const CAUSES = ["KNOWLEDGE_GAP", "MISCONCEPTION", "CALCULATION", "READING", "TIME_PRESSURE", "GUESSING"] as const;
const CAUSE_KEY = {
  KNOWLEDGE_GAP: "mistakes.rConcept", MISCONCEPTION: "mistakes.rMisconception", CALCULATION: "mistakes.rCalculation",
  READING: "mistakes.rMisread", TIME_PRESSURE: "mistakes.rTime", GUESSING: "mistakes.rGuess",
} as const;

export function MistakeReason({ questionId }: { questionId: string }) {
  const { t } = useI18n();
  const [saved, setSaved] = useState<{ cause: string; tip: string } | null>(null);
  const [note, setNote] = useState("");
  const [err, setErr] = useState<unknown>();
  const save = async (cause: string) => {
    setErr(undefined);
    try { const r = await post<{ tip: string }>("/notebook/by-question", { questionId, cause, note: note.trim() || null }); setSaved({ cause, tip: r.tip }); }
    catch (e) { setErr(e); }
  };
  return (
    <div className="panel mistake-ask">
      <p style={{ marginTop: 0 }}><strong>{t("mistakes.whyWrong")}</strong> <span className="small muted">{t("mistakes.whyHelp")}</span></p>
      <div className="field" style={{ margin: "0 0 .6rem" }}><label htmlFor={"mn-" + questionId} className="small">{t("mistakes.noteLabel")}</label>
        <input id={"mn-" + questionId} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} placeholder={t("mistakes.notePlaceholder")} /></div>
      <div className="chips" role="group" aria-label={t("mistakes.whyWrong")}>
        {CAUSES.map((c) => <button key={c} type="button" className="chip" aria-pressed={saved?.cause === c} onClick={() => save(c)}>{t(CAUSE_KEY[c])}</button>)}
      </div>
      {saved ? <p role="status" className="small" style={{ marginBottom: 0 }}>✓ {t("mistakes.saved")} {saved.tip}</p> : null}
      <ErrorNote error={err} />
    </div>
  );
}
