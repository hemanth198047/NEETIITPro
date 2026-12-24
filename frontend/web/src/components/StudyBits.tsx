import { useEffect, useState } from "react";
import { ApiError, del, get, post, put } from "../api";
import { ErrorNote } from "./ui";
import { TextField, useAct } from "./kit";
import { tx } from "../i18n";

type ItemType = "LESSON" | "QUESTION";
let marks: Promise<Set<string>> | null = null; // one fetch per page load; refreshed after each change
const loadMarks = () => (marks ??= get<{ bookmarks: { itemType: string; itemId: string }[] }>("/me/bookmarks").then((r) => new Set(r.bookmarks.map((b) => `${b.itemType}:${b.itemId}`))).catch(() => new Set<string>()));

/** Bookmark toggle for a lesson or question (students only; the server refuses others). */
export function BookmarkButton({ itemType, itemId }: { itemType: ItemType; itemId: string }) {
  const [on, setOn] = useState<boolean | null>(null); const [act, err, busy] = useAct();
  useEffect(() => { let live = true; loadMarks().then((s) => live && setOn(s.has(`${itemType}:${itemId}`))); return () => { live = false; }; }, [itemType, itemId]);
  if (on === null) return null;
  const toggle = () => act(async () => {
    if (on) await del(`/me/bookmarks/${itemType}/${encodeURIComponent(itemId)}`); else await put("/me/bookmarks", { itemType, itemId });
    marks = null; setOn(!on);
  });
  return <span><button className="btn quiet" aria-pressed={on} disabled={busy} onClick={toggle}>{on ? tx("bits.bookmarked") : tx("bits.bookmark")}</button><ErrorNote error={err} /></span>;
}

/** A private note on a lesson or question. Never shared with parents or teachers. */
export function QuickNote({ itemType, itemId }: { itemType: ItemType; itemId: string }) {
  const [open, setOpen] = useState(false); const [body, setBody] = useState(""); const [saved, setSaved] = useState(false); const [act, err, busy] = useAct();
  if (!open) return <button className="btn quiet" onClick={() => { setOpen(true); setSaved(false); }}>{tx("bits.addAPrivateNote")}</button>;
  return (
    <div style={{ flexBasis: "100%" }}>
      <TextField label={tx("bits.privateNoteOnlyYouCan")} value={body} onChange={setBody} multiline maxLength={5000} />
      <ErrorNote error={err} />
      <div className="row">
        <button className="btn" disabled={busy || !body.trim()} onClick={() => act(async () => { await post("/me/notes", { itemType, itemId, body }); setBody(""); setSaved(true); setOpen(false); })}>{tx("bits.saveNote")}</button>
        <button className="btn quiet" onClick={() => setOpen(false)}>{tx("bits.cancel")}</button>
      </div>
      {saved ? <p className="small" role="status">{tx("bits.savedToYourNotes")}</p> : null}
    </div>
  );
}

/** Reviewed alternate methods; the server shows them only after the learner has answered. */
export function AltMethods({ questionId }: { questionId: string }) {
  const [m, setM] = useState<{ methodTitle: string; body: string; author: string; reviewer: string }[] | null>(null); const [err, setErr] = useState<unknown>();
  useEffect(() => {
    let live = true;
    get<{ methods: any[] }>(`/practice/questions/${encodeURIComponent(questionId)}/alt-solutions`).then((r) => live && setM(r.methods))
      .catch((e) => { if (live && !(e instanceof ApiError && e.status === 403)) setErr(e); });
    return () => { live = false; };
  }, [questionId]);
  if (err) return <ErrorNote error={err} />;
  if (!m || m.length === 0) return null;
  return (
    <details><summary>{tx("bits.otherWaysToSolveIt")}{m.length})</summary>
      {m.map((x, i) => <div key={i} className="card"><h4 style={{ margin: 0 }}>{x.methodTitle}</h4><p className="stem">{x.body}</p><p className="small muted">{tx("bits.writtenBy")}{" "}{x.author}{tx("bits.checkedBy")}{" "}{x.reviewer}.</p></div>)}
    </details>
  );
}
