import { useId, useState } from "react";
import { post } from "../api";
import { ErrorNote } from "./ui";

/** Pilot evidence (Phase 9): a student says whether a lesson or question was clear. One current answer per item; can be changed. */
export function ClarityAsk({ itemType, itemId }: { itemType: "LESSON" | "QUESTION"; itemId: string }) {
  const [state, setState] = useState<"ask" | "note" | "done">("ask"); const [note, setNote] = useState(""); const [err, setErr] = useState<unknown>(); const nid = useId();
  const send = async (clear: boolean) => { setErr(undefined); try { await post("/clarity", { itemType, itemId, clear, note: clear ? undefined : note.trim() || undefined }); setState("done"); } catch (e) { setErr(e); } };
  if (state === "done") return <p className="small" role="status">Thank you. Your answer helps the teachers improve this {itemType === "LESSON" ? "lesson" : "question"}.</p>;
  return (
    <div className="clarity" role="group" aria-label={`Was this ${itemType === "LESSON" ? "lesson" : "question"} clear?`}>
      <span className="small">Was this clear?</span>{" "}
      <button className="btn quiet" onClick={() => send(true)}>Yes, clear</button>{" "}
      {state === "ask" ? <button className="btn quiet" onClick={() => setState("note")}>No, confusing</button> : <>
        <label htmlFor={nid} className="small">What was confusing? (optional)</label>{" "}
        <input id={nid} value={note} maxLength={500} onChange={(e) => setNote(e.target.value)} />{" "}
        <button className="btn quiet" onClick={() => send(false)}>Send</button></>}
      <ErrorNote error={err} />
    </div>
  );
}
