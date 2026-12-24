import { useState } from "react";
import { post } from "../api";
import { ErrorNote } from "./ui";
import { tx } from "../i18n";

/** Lets a learner tell content staff about a mistake or an unclear explanation. */
export function ReportProblem({ itemType, itemId }: { itemType: "LESSON" | "QUESTION"; itemId: string }) {
  const [open, setOpen] = useState(false);
  const [category, setCategory] = useState("INCORRECT_ANSWER");
  const [message, setMessage] = useState("");
  const [err, setErr] = useState<unknown>();
  const [sent, setSent] = useState(false);
  const submit = async (e: React.FormEvent) => {
    e.preventDefault(); setErr(undefined);
    try { await post("/feedback", { itemType, itemId, category, message }); setSent(true); setMessage(""); } catch (x) { setErr(x); }
  };
  if (sent) return <div className="notice ok" role="status"><p>{tx("report.thankYouAContentReviewer")}</p></div>;
  return (
    <details className="check" open={open} onToggle={(e) => setOpen((e.target as HTMLDetailsElement).open)}>
      <summary>{tx("report.reportAProblemWithThis")}{" "}{itemType === "LESSON" ? tx("report.lesson") : tx("report.question")}</summary>
      <form onSubmit={submit} style={{ marginTop: ".75rem" }}>
        <div className="field"><label htmlFor={`rp-c-${itemId}`}>{tx("report.whatKindOfProblem")}</label>
          <select id={`rp-c-${itemId}`} value={category} onChange={(e) => setCategory(e.target.value)}>
            <option value="INCORRECT_ANSWER">{tx("report.theAnswerLooksWrong")}</option><option value="INCORRECT_EXPLANATION">{tx("report.theExplanationLooksWrong")}</option>
            <option value="UNCLEAR">{tx("report.itIsHardToUnderstand")}</option><option value="TYPO">{tx("report.typingOrSpellingMistake")}</option><option value="OTHER">{tx("report.somethingElse")}</option></select></div>
        <div className="field"><label htmlFor={`rp-m-${itemId}`}>{tx("report.describeItAtLeastCharacters")}</label>
          <textarea id={`rp-m-${itemId}`} rows={3} value={message} onChange={(e) => setMessage(e.target.value)} style={{ maxWidth: "36rem" }} /></div>
        <button className="btn" disabled={message.trim().length < 10}>{tx("report.sendReport")}</button>
        <ErrorNote error={err} />
      </form>
    </details>
  );
}
