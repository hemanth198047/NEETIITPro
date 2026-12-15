import { useState } from "react";
import { post } from "../api";
import { ErrorNote } from "./ui";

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
  if (sent) return <div className="notice ok" role="status"><p>Thank you. A content reviewer will look at this. You can follow it under My reports.</p></div>;
  return (
    <details className="check" open={open} onToggle={(e) => setOpen((e.target as HTMLDetailsElement).open)}>
      <summary>Report a problem with this {itemType === "LESSON" ? "lesson" : "question"}</summary>
      <form onSubmit={submit} style={{ marginTop: ".75rem" }}>
        <div className="field"><label htmlFor={`rp-c-${itemId}`}>What kind of problem?</label>
          <select id={`rp-c-${itemId}`} value={category} onChange={(e) => setCategory(e.target.value)}>
            <option value="INCORRECT_ANSWER">The answer looks wrong</option><option value="INCORRECT_EXPLANATION">The explanation looks wrong</option>
            <option value="UNCLEAR">It is hard to understand</option><option value="TYPO">Typing or spelling mistake</option><option value="OTHER">Something else</option></select></div>
        <div className="field"><label htmlFor={`rp-m-${itemId}`}>Describe it (at least 10 characters)</label>
          <textarea id={`rp-m-${itemId}`} rows={3} value={message} onChange={(e) => setMessage(e.target.value)} style={{ maxWidth: "36rem" }} /></div>
        <button className="btn" disabled={message.trim().length < 10}>Send report</button>
        <ErrorNote error={err} />
      </form>
    </details>
  );
}
