import { useId, useState } from "react";
import { post } from "../api";
import { ErrorNote } from "./ui";
import { tx } from "../i18n";

/** Pilot evidence (Phase 9): a student says whether a lesson or question was clear. One current answer per item; can be changed. */
export function ClarityAsk({ itemType, itemId }: { itemType: "LESSON" | "QUESTION"; itemId: string }) {
  const [state, setState] = useState<"ask" | "note" | "done">("ask"); const [note, setNote] = useState(""); const [err, setErr] = useState<unknown>(); const nid = useId();
  const send = async (clear: boolean) => { setErr(undefined); try { await post("/clarity", { itemType, itemId, clear, note: clear ? undefined : note.trim() || undefined }); setState("done"); } catch (e) { setErr(e); } };
  if (state === "done") return <p className="small" role="status">{tx("clarity.thankYouYourAnswerHelps")}{" "}{itemType === "LESSON" ? tx("clarity.lesson") : tx("clarity.question")}.</p>;
  return (
    <div className="clarity" role="group" aria-label={`Was this ${itemType === "LESSON" ? "lesson" : "question"} clear?`}>
      <span className="small">{tx("clarity.wasThisClear")}</span>{" "}
      <button className="btn quiet" onClick={() => send(true)}>{tx("clarity.yesClear")}</button>{" "}
      {state === "ask" ? <button className="btn quiet" onClick={() => setState("note")}>{tx("clarity.noConfusing")}</button> : <>
        <label htmlFor={nid} className="small">{tx("clarity.whatWasConfusingOptional")}</label>{" "}
        <input id={nid} value={note} maxLength={500} onChange={(e) => setNote(e.target.value)} />{" "}
        <button className="btn quiet" onClick={() => send(false)}>{tx("clarity.send")}</button></>}
      <ErrorNote error={err} />
    </div>
  );
}
