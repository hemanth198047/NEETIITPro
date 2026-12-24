import { useEffect, useId, useState } from "react";
import { ApiError, api, get, post, put, SUBJECT_NAME } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "./ui";

const when = (s: string) => new Date(s).toLocaleString("en-IN", { timeZone: "Asia/Kolkata" }) + " IST";
const csvTemplate = "subject,conceptCode,qtype,stem,optionA,optionB,optionC,optionD,whyWrongB,whyWrongC,whyWrongD,correct,hint1,hint2,solution,difficulty,expectedTimeSec,cognitiveLevel\n";

// ------------------------------------------------------------------ structured lesson editor
type Block = { type: string; [k: string]: any };
const BLOCK_TYPES = ["p", "definition", "analogy", "list", "equation", "example", "mistake", "check"];
const blank = (t: string): Block => ({ p: { type: "p", text: "" }, definition: { type: "definition", term: "", text: "" }, analogy: { type: "analogy", text: "", label: "Analogy: a way to picture the idea, not a scientific statement." },
  list: { type: "list", items: [""] }, equation: { type: "equation", latex: "", plain: "", symbols: [], assumptions: "" }, example: { type: "example", title: "", problem: "", steps: [""], answer: "" },
  mistake: { type: "mistake", mistake: "", fix: "" }, check: { type: "check", prompt: "", answer: "" } } as Record<string, Block>)[t];

function Field({ label, value, onChange, area }: { label: string; value: string; onChange(v: string): void; area?: boolean }) {
  const id = useId();
  return <div className="field"><label htmlFor={id}>{label}</label>{area ? <textarea id={id} rows={3} value={value} onChange={(e) => onChange(e.target.value)} style={{ maxWidth: "40rem" }} /> : <input id={id} type="text" value={value} onChange={(e) => onChange(e.target.value)} style={{ maxWidth: "40rem" }} />}</div>;
}
function BlockEditor({ b, set }: { b: Block; set(b: Block): void }) {
  const u = (k: string, v: any) => set({ ...b, [k]: v });
  switch (b.type) {
    case "p": return <Field area label="Paragraph" value={b.text} onChange={(v) => u("text", v)} />;
    case "definition": return <><Field label="Term" value={b.term} onChange={(v) => u("term", v)} /><Field area label="Definition" value={b.text} onChange={(v) => u("text", v)} /></>;
    case "analogy": return <><Field area label="Analogy" value={b.text} onChange={(v) => u("text", v)} /><Field label="Caution label" value={b.label ?? ""} onChange={(v) => u("label", v)} /></>;
    case "list": return <Field area label="Items (one per line)" value={(b.items ?? []).join("\n")} onChange={(v) => u("items", v.split("\n"))} />;
    case "equation": return <><Field label="LaTeX" value={b.latex ?? ""} onChange={(v) => u("latex", v)} /><Field label="Plain-text form (for screen readers and fallback)" value={b.plain ?? ""} onChange={(v) => u("plain", v)} /><Field area label="Assumptions" value={b.assumptions ?? ""} onChange={(v) => u("assumptions", v)} /><p className="small muted">Symbol table ({(b.symbols ?? []).length} rows) is kept as is; edit it in raw JSON mode.</p></>;
    case "example": return <><Field label="Title" value={b.title} onChange={(v) => u("title", v)} /><Field area label="Problem" value={b.problem} onChange={(v) => u("problem", v)} /><Field area label="Steps (one per line)" value={(b.steps ?? []).join("\n")} onChange={(v) => u("steps", v.split("\n"))} /><Field label="Answer" value={b.answer} onChange={(v) => u("answer", v)} /></>;
    case "mistake": return <><Field area label="Common mistake" value={b.mistake} onChange={(v) => u("mistake", v)} /><Field area label="What to do instead" value={b.fix} onChange={(v) => u("fix", v)} /></>;
    case "check": return <><Field area label="Question to think about" value={b.prompt} onChange={(v) => u("prompt", v)} /><Field area label="Answer" value={b.answer} onChange={(v) => u("answer", v)} /></>;
    default: return <p className="small muted">“{b.type}” blocks are kept unchanged here. Switch to raw JSON to edit them.</p>;
  }
}

function LessonEditor({ item, onSaved }: { item: any; onSaved(): void }) {
  const [title, setTitle] = useState<string>(item.title ?? "");
  const [body, setBody] = useState<any>(() => JSON.parse(JSON.stringify(item.body ?? { sections: [] })));
  const [raw, setRaw] = useState(false); const [rawText, setRawText] = useState("");
  const [err, setErr] = useState<unknown>(); const [msg, setMsg] = useState("");
  const setBlock = (si: number, bi: number, nb: Block) => setBody((b: any) => { const c = JSON.parse(JSON.stringify(b)); c.sections[si].blocks[bi] = nb; return c; });
  const move = (si: number, bi: number, d: number) => setBody((b: any) => { const c = JSON.parse(JSON.stringify(b)); const a = c.sections[si].blocks; const j = bi + d; if (j < 0 || j >= a.length) return c; [a[bi], a[j]] = [a[j], a[bi]]; return c; });
  const del = (si: number, bi: number) => setBody((b: any) => { const c = JSON.parse(JSON.stringify(b)); c.sections[si].blocks.splice(bi, 1); return c; });
  const add = (si: number, t: string) => setBody((b: any) => { const c = JSON.parse(JSON.stringify(b)); c.sections[si].blocks.push(blank(t)); return c; });
  const save = async () => {
    setErr(undefined); setMsg("");
    try {
      const payload = raw ? JSON.parse(rawText) : body;
      await put(`/studio/lessons/${item.id}`, { title, body: payload, expectedRowVersion: item.rowVersion });
      setMsg("Saved as a new version. Earlier versions are kept."); onSaved();
    } catch (e) { setErr(e instanceof SyntaxError ? new ApiError(0, "JSON", "The raw JSON is not valid: " + e.message) : e); }
  };
  return (
    <section aria-labelledby="ed-h">
      <h3 id="ed-h">Edit lesson</h3>
      <div className="row"><button className="btn quiet" onClick={() => { if (!raw) setRawText(JSON.stringify(body, null, 2)); else { try { setBody(JSON.parse(rawText)); } catch { /* keep */ } } setRaw(!raw); }}>{raw ? "Back to structured editor" : "Edit as raw JSON"}</button></div>
      <Field label="Lesson title" value={title} onChange={setTitle} />
      {raw ? <div className="field"><label htmlFor="rawjson">Lesson body (JSON)</label><textarea id="rawjson" rows={18} value={rawText} onChange={(e) => setRawText(e.target.value)} style={{ maxWidth: "52rem", fontFamily: "ui-monospace, monospace" }} /></div> :
        (body.sections ?? []).map((s: any, si: number) => (
          <fieldset key={s.id} style={{ border: "1px solid var(--rule)", borderRadius: 6, margin: "0 0 1rem", padding: ".75rem 1rem" }}>
            <legend>Section: {s.title}</legend>
            {s.blocks.map((b: Block, bi: number) => (
              <div key={bi} style={{ borderBottom: "1px solid var(--grid)", marginBottom: ".5rem" }}>
                <div className="row small"><strong>Block {bi + 1}: {b.type}</strong>
                  <button className="btn quiet" onClick={() => move(si, bi, -1)} disabled={bi === 0} aria-label={`Move block ${bi + 1} up`}>Up</button>
                  <button className="btn quiet" onClick={() => move(si, bi, 1)} disabled={bi === s.blocks.length - 1} aria-label={`Move block ${bi + 1} down`}>Down</button>
                  <button className="btn quiet" onClick={() => del(si, bi)} aria-label={`Delete block ${bi + 1}`}>Delete</button></div>
                <BlockEditor b={b} set={(nb) => setBlock(si, bi, nb)} />
              </div>
            ))}
            <div className="row"><label htmlFor={`add-${si}`} className="visually-hidden">Block type to add</label>
              <select id={`add-${si}`} defaultValue="p" onChange={(e) => (e.currentTarget.dataset.t = e.target.value)} style={{ maxWidth: "12rem" }}>{BLOCK_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}</select>
              <button className="btn quiet" onClick={(e) => { const sel = (e.currentTarget.previousElementSibling as HTMLSelectElement); add(si, sel.value); }}>Add block</button></div>
          </fieldset>
        ))}
      <div className="row"><button className="btn" onClick={save}>Save new version</button></div>
      {msg ? <div className="notice ok" role="status"><p>{msg}</p></div> : null}<ErrorNote error={err} />
    </section>
  );
}

// ------------------------------------------------------------------ versions, revise, rollback
function Versions({ item, onChanged }: { item: any; onChanged(): void }) {
  const { has } = useAuth();
  const [v, e, reload] = useLoad(() => get<{ versions: any[] }>(`/studio/items/${item.type}/${item.id}/versions`), [item.id, item.latestVersion, item.publishedVersion, item.rowVersion]);
  const [to, setTo] = useState(""); const [reason, setReason] = useState(""); const [err, setErr] = useState<unknown>();
  const act = async (fn: () => Promise<unknown>) => { setErr(undefined); try { await fn(); reload(); onChanged(); } catch (x) { setErr(x); } };
  const restorable = v?.versions.filter((x) => x.everPublishedByWorkflow && !x.current) ?? [];
  const canRevise = has("CONTENT_AUTHOR") && (item.workflowState === "PUBLISHED" || item.workflowState === "PUBLISHED_DEMO");
  return (
    <section aria-labelledby="ver-h"><h3 id="ver-h">Version history</h3>
      <ErrorNote error={e ?? err} />
      {!v ? <Loading /> : <div className="table-wrap"><table><thead><tr><th scope="col">Version</th><th scope="col">Summary</th><th scope="col">Saved</th><th scope="col">Learners see</th></tr></thead>
        <tbody>{v.versions.map((x) => <tr key={x.version}><th scope="row">v{x.version}</th><td>{x.label}</td><td>{when(x.createdAt)}</td><td>{x.current ? "Yes (published)" : x.everPublishedByWorkflow ? "No (was published)" : "No"}</td></tr>)}</tbody></table></div>}
      {canRevise ? <div className="row" style={{ marginTop: ".5rem" }}><button className="btn quiet" onClick={() => act(() => post(`/studio/items/${item.type}/${item.id}/revise`, { expectedRowVersion: item.rowVersion }))}>Start a revision</button><span className="small muted">Learners keep seeing the published version until the revision is approved and published.</span></div> : null}
      {has("CONTENT_APPROVER") && restorable.length ? (
        <div className="field" style={{ marginTop: "1rem" }}><h4 style={{ margin: "0 0 .5rem" }}>Roll back to an earlier reviewed version</h4>
          <label htmlFor="rb-v">Version to restore</label>
          <select id="rb-v" value={to} onChange={(e) => setTo(e.target.value)} style={{ maxWidth: "12rem" }}><option value="">Choose…</option>{restorable.map((x) => <option key={x.version} value={x.version}>v{x.version}</option>)}</select>
          <label htmlFor="rb-r" style={{ marginTop: ".5rem" }}>Reason (recorded in the audit trail)</label>
          <textarea id="rb-r" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} style={{ maxWidth: "36rem" }} />
          <div className="row" style={{ marginTop: ".5rem" }}><button className="btn danger" disabled={!to || reason.trim().length < 10} onClick={() => act(() => post(`/studio/items/${item.type}/${item.id}/rollback`, { toVersion: Number(to), reason, expectedRowVersion: item.rowVersion }))}>Roll back</button></div>
          <p className="hint-text">Students who already started a test keep the versions they started with.</p></div>
      ) : null}
    </section>
  );
}

// ------------------------------------------------------------------ translations
function Translations({ item }: { item: any }) {
  const { has } = useAuth();
  const [t, e, reload] = useLoad(() => get<{ translations: any[] }>(`/studio/lessons/${item.id}/translations`), [item.id, item.publishedVersion]);
  const [lang, setLang] = useState("hi"); const [origin, setOrigin] = useState("HUMAN"); const [title, setTitle] = useState(""); const [text, setText] = useState("");
  const [err, setErr] = useState<unknown>(); const [msg, setMsg] = useState(""); const [aiNote, setAiNote] = useState("");
  const [st] = useLoad(() => get<any>("/ai/status").catch(() => null), []); const aiOn = !!st?.features?.TRANSLATE_DRAFT;
  const act = async (fn: () => Promise<unknown>, ok: string) => { setErr(undefined); setMsg(""); try { await fn(); setMsg(ok); reload(); } catch (x) { setErr(x instanceof SyntaxError ? new ApiError(0, "JSON", "Body is not valid JSON") : x); } };
  if (item.publishedVersion == null) return <p className="small muted">Translations follow the published English version. Publish the lesson first.</p>;
  return (
    <section aria-labelledby="tr-h"><h3 id="tr-h">Translations</h3>
      <p className="small muted">A language counts as covered only when a different person reviewed and approved the translation of the current published version. Machine-assisted drafts must say so.</p>
      <ErrorNote error={e ?? err} />
      {t && t.translations.length ? <ul className="list">{t.translations.map((x) => (
        <li key={x.language}><div><span className="title">{x.language}</span>: {x.title} <span className="small muted">({x.origin === "HUMAN" ? "human" : "machine-assisted"}, based on v{x.sourceVersion}{x.stale ? ", OUT OF DATE" : ""})</span></div>
          <div className="row"><span className={"tag " + (x.status === "APPROVED" && !x.stale ? "ok" : "neutral")}>{x.status === "APPROVED" ? (x.stale ? "Approved but stale" : "Approved") : x.status === "IN_REVIEW" ? "In review" : "Draft"}</span>
            {x.status === "DRAFT" && has("CONTENT_AUTHOR") ? <button className="btn quiet" onClick={() => act(() => post(`/studio/lessons/${item.id}/translations/${x.language}/transition`, { to: "IN_REVIEW" }), "Submitted for review.")}>Submit for review</button> : null}
            {x.status === "IN_REVIEW" && has("CONTENT_REVIEWER") ? <button className="btn quiet" onClick={() => act(() => post(`/studio/lessons/${item.id}/translations/${x.language}/transition`, { to: "APPROVED" }), "Approved.")}>Approve</button> : null}</div></li>))}</ul> : <p className="muted small">No translations yet.</p>}
      {has("CONTENT_AUTHOR") ? (
        <div style={{ marginTop: "1rem" }}><h4 style={{ margin: "0 0 .5rem" }}>Add or replace a translation</h4>
          <div className="row"><div className="field"><label htmlFor="tl">Language</label><select id="tl" value={lang} onChange={(e) => setLang(e.target.value)}><option value="hi">Hindi</option><option value="te">Telugu</option></select></div>
            <div className="field"><label htmlFor="to">Origin</label><select id="to" value={origin} onChange={(e) => setOrigin(e.target.value)}><option value="HUMAN">Written by a human translator</option><option value="MACHINE_ASSISTED">Machine-assisted draft</option></select></div></div>
          <Field label="Translated title" value={title} onChange={setTitle} />
          <div className="field"><label htmlFor="tb">Translated body (JSON with exactly the same structure as the English body)</label><textarea id="tb" rows={8} value={text} onChange={(e) => setText(e.target.value)} style={{ maxWidth: "52rem", fontFamily: "ui-monospace, monospace" }} /></div>
          <div className="row"><button className="btn quiet" onClick={() => { setText(JSON.stringify(item.body ?? {}, null, 2)); setTitle(item.title ?? ""); }}>Start from the English text</button>
            {aiOn ? <button className="btn quiet" onClick={() => act(async () => {
              const r = await post<any>("/ai/translate-draft", { kind: "LESSON", id: item.id, language: lang });
              if (!r.produced) throw new ApiError(409, r.reason ?? "NO_DRAFT", r.note);
              setTitle(r.draft.title); setText(JSON.stringify(r.draft.body, null, 2)); setOrigin("MACHINE_ASSISTED"); setAiNote([r.note, ...(r.warnings ?? [])].join(" "));
            }, "Machine draft loaded below. Check it, then save.")}>Machine draft (AI)</button> : null}
            <button className="btn" disabled={!title || !text} onClick={() => act(async () => put(`/studio/lessons/${item.id}/translations/${lang}`, { title, origin, body: JSON.parse(text) }), "Saved as a draft.")}>Save draft</button></div>
        </div>) : null}
      {aiNote ? <div className="notice warn"><p>{aiNote}</p></div> : null}
      {msg ? <div className="notice ok" role="status"><p>{msg}</p></div> : null}
    </section>
  );
}

export function ItemTools({ item, onChanged }: { item: any; onChanged(): void }) {
  const { has } = useAuth();
  const editable = item.type === "LESSON" && has("CONTENT_AUTHOR") && item.youAreAuthor && (item.workflowState === "DRAFT" || item.workflowState === "CHANGES_REQUESTED") && item.body;
  const [dups, setDups] = useState<any[] | null>(null);
  useEffect(() => { setDups(null); if (item.type === "QUESTION") get<{ duplicates: any[] }>(`/studio/items/QUESTION/${item.id}/duplicates`).then((r) => setDups(r.duplicates)).catch(() => setDups([])); }, [item.id, item.type, item.latestVersion]);
  return (
    <>
      {item.type === "QUESTION" && dups && dups.length ? <div className="notice warn"><p><strong>Possible duplicates:</strong> {dups.map((d) => `${d.id} (${Math.round(d.similarity * 100)}% similar)`).join("; ")}</p></div> : null}
      {item.rightsStatus !== "ORIGINAL" && item.rightsStatus !== "LICENSED" ? <div className="notice warn"><p>Rights status is {item.rightsStatus.replace(/_/g, " ").toLowerCase()}. This item cannot be published until an approver other than its author confirms the rights.</p></div> : null}
      <Versions item={item} onChanged={onChanged} />
      {editable ? <LessonEditor key={item.id + item.latestVersion} item={item} onSaved={onChanged} /> : null}
      {item.type === "LESSON" ? <Translations item={item} /> : null}
    </>
  );
}

// ------------------------------------------------------------------ dashboard
export function DashboardPanel() {
  const [d, e] = useLoad(() => get<any>("/studio/dashboard"), []);
  if (e) return <ErrorNote error={e} />;
  if (!d) return <Loading />;
  const acad = d.itemsByAcademicStatus ?? {};
  return (
    <div>
      <div className="stats">
        <div className="stat"><b>{d.awaitingReview}</b><span>Waiting for review</span></div>
        <div className="stat"><b>{d.openFeedback}</b><span>Open learner reports</span></div>
        <div className="stat"><b>{d.unresolvedRights}</b><span>Items with unresolved rights</span></div>
        <div className="stat"><b>{acad.HUMAN_REVIEWED ?? 0}</b><span>Human-reviewed items</span></div>
        <div className="stat"><b>{acad.DEMO_REVIEW_PENDING ?? 0}</b><span>Demo items, review pending</span></div>
      </div>
      <h3>Language coverage of published lessons</h3>
      <div className="table-wrap"><table><thead><tr><th scope="col">Language</th><th className="num" scope="col">Reviewed and current</th><th className="num" scope="col">Human-written</th><th className="num" scope="col">Machine-assisted, reviewed</th><th className="num" scope="col">In progress</th><th className="num" scope="col">Out of date</th><th className="num" scope="col">Lessons</th></tr></thead>
        <tbody>{d.languageCoverage.map((l: any) => <tr key={l.language}><th scope="row">{l.name}</th><td className="num">{l.approvedCurrent}</td><td className="num">{l.humanTranslated}</td><td className="num">{l.machineAssistedReviewed}</td><td className="num">{l.inProgress}</td><td className="num">{l.stale}</td><td className="num">{l.lessonsTotal}</td></tr>)}</tbody></table></div>
      <p className="small muted">{d.note}</p>
      <h3>Items by state</h3>
      <ul>{Object.entries(d.itemsByState).map(([k, v]) => <li key={k}>{k.replace(":", ": ").replace(/_/g, " ").toLowerCase()}: {String(v)}</li>)}</ul>
    </div>
  );
}

// ------------------------------------------------------------------ import
export function ImportPanel() {
  const [format, setFormat] = useState("csv"); const [content, setContent] = useState("");
  const [prev, setPrev] = useState<any>(null); const [done, setDone] = useState<any>(null); const [err, setErr] = useState<unknown>();
  const [att, setAtt] = useState({ authorised: false, source: "", licenseText: "" }); const [allowDup, setAllowDup] = useState(false);
  const run = async (commit: boolean) => {
    setErr(undefined);
    try { const r = await post(`/studio/import/questions/${commit ? "commit" : "preview"}`, { format, content, attestation: att, allowDuplicates: allowDup }); commit ? setDone(r) : (setPrev(r), setDone(null)); } catch (x) { setErr(x); }
  };
  const res = done ?? prev;
  return (
    <div>
      <p className="lede">Import only questions you wrote or have written permission to use. Nothing is saved until you preview and confirm, and imported items need a rights check by an approver before they can be published.</p>
      <div className="row"><div className="field"><label htmlFor="imf">Format</label><select id="imf" value={format} onChange={(e) => { setFormat(e.target.value); setPrev(null); }}><option value="csv">CSV</option><option value="json">JSON</option></select></div>
        {format === "csv" ? <button className="btn quiet" onClick={() => setContent((c) => c || csvTemplate)}>Insert CSV header</button> : null}</div>
      <div className="field"><label htmlFor="imc">Paste the file contents</label><textarea id="imc" rows={9} value={content} onChange={(e) => { setContent(e.target.value); setPrev(null); }} style={{ maxWidth: "52rem", fontFamily: "ui-monospace, monospace" }} />
        <p className="hint-text">CSV columns: {csvTemplate.trim()}. For several correct options in a multi-select question separate them with ; in the correct column. For numeric answers use qtype NUMERIC, value and absTol.</p></div>
      <div className="row"><button className="btn" disabled={!content.trim()} onClick={() => run(false)}>Preview</button></div>
      <ErrorNote error={err} />
      {res ? (
        <section aria-labelledby="imr-h" style={{ marginTop: "1rem" }}>
          <h3 id="imr-h">{done ? "Import result" : "Preview"}</h3>
          <p>{res.summary.total} rows: {res.summary.ok} ready, {res.summary.duplicateWarnings} possible duplicates, {res.summary.errors} with errors{done ? `; ${res.summary.created} imported` : ""}. {res.note}</p>
          <div className="table-wrap"><table><thead><tr><th scope="col">Row</th><th scope="col">Status</th><th scope="col">Question</th><th scope="col">Details</th></tr></thead>
            <tbody>{res.rows.map((r: any) => <tr key={r.row}><td>{r.row}</td><td><span className={"tag " + (r.status === "OK" ? "ok" : r.status === "ERROR" ? "bad" : "demo")}>{r.status === "OK" ? "Ready" : r.status === "ERROR" ? "Error" : "Possible duplicate"}</span></td><td>{r.stem}</td>
              <td className="small">{r.errors.join("; ")}{r.duplicates?.length ? ` Similar to: ${r.duplicates.map((d: any) => d.id).join(", ")}. ` : ""}{r.createdId ? `Created ${r.createdId}. ` : ""}{r.skippedReason ?? ""}</td></tr>)}</tbody></table></div>
          {!done && res.summary.ok + res.summary.duplicateWarnings > 0 ? (
            <div style={{ marginTop: "1rem" }}><h4 style={{ margin: "0 0 .5rem" }}>Confirm your right to import this material</h4>
              <label className="opt" style={{ maxWidth: "40rem" }}><input type="checkbox" checked={att.authorised} onChange={(e) => setAtt({ ...att, authorised: e.target.checked })} /><span>I wrote this material or have written permission to use it on this platform.</span></label>
              <Field label="Source (who wrote it or granted permission)" value={att.source} onChange={(v) => setAtt({ ...att, source: v })} />
              <Field label="Licence or permission details" value={att.licenseText} onChange={(v) => setAtt({ ...att, licenseText: v })} />
              {res.summary.duplicateWarnings ? <label className="opt" style={{ maxWidth: "40rem" }}><input type="checkbox" checked={allowDup} onChange={(e) => setAllowDup(e.target.checked)} /><span>Also import the rows flagged as possible duplicates.</span></label> : null}
              <button className="btn" disabled={!att.authorised || att.source.trim().length < 5 || att.licenseText.trim().length < 5} onClick={() => run(true)}>Import as drafts</button></div>) : null}
        </section>) : null}
    </div>
  );
}

// ------------------------------------------------------------------ rights queue
export function RightsPanel() {
  const { has } = useAuth();
  const [q, e, reload] = useLoad(() => get<{ items: any[] }>("/studio/rights"), []);
  const [sel, setSel] = useState<any>(null); const [status, setStatus] = useState("LICENSED"); const [note, setNote] = useState(""); const [err, setErr] = useState<unknown>();
  const resolve = async () => { setErr(undefined); try { await post(`/studio/items/${sel.type}/${sel.id}/rights`, { status, note }); setSel(null); setNote(""); reload(); } catch (x) { setErr(x); } };
  if (e) return <ErrorNote error={e} />;
  if (!q) return <Loading />;
  return (
    <div><p className="lede">Items whose permission to publish has not been confirmed. They cannot be published until an approver other than the author records how rights were verified.</p>
      {q.items.length === 0 ? <p className="empty">No unresolved rights. Every item is marked original or licensed.</p> : (
        <ul className="list">{q.items.map((i) => <li key={i.type + i.id}><div style={{ maxWidth: "42rem" }}><div className="title">{i.type === "QUESTION" ? "Question" : "Lesson"} {i.id}</div><div className="small muted">Status: {i.rightsStatus.replace(/_/g, " ").toLowerCase()}. Source: {i.sourceNote ?? "not recorded"}. Licence: {i.licenseText}.</div></div>
          {has("CONTENT_APPROVER") ? <button className="btn quiet" onClick={() => setSel(i)}>Resolve</button> : null}</li>)}</ul>)}
      {sel ? <section aria-labelledby="rs-h" style={{ marginTop: "1rem" }}><h3 id="rs-h">Resolve rights for {sel.id}</h3>
        <div className="field"><label htmlFor="rs-s">Decision</label><select id="rs-s" value={status} onChange={(e) => setStatus(e.target.value)}><option value="LICENSED">Licensed: permission confirmed</option><option value="ORIGINAL">Original work of the author</option><option value="REJECTED">Rejected: cannot be used</option><option value="UNRESOLVED">Still unresolved</option></select></div>
        <div className="field"><label htmlFor="rs-n">How rights were verified</label><textarea id="rs-n" rows={3} value={note} onChange={(e) => setNote(e.target.value)} style={{ maxWidth: "36rem" }} /></div>
        <div className="row"><button className="btn" disabled={note.trim().length < 10} onClick={resolve}>Record decision</button><button className="btn quiet" onClick={() => setSel(null)}>Cancel</button></div><ErrorNote error={err} /></section> : null}
    </div>
  );
}

// ------------------------------------------------------------------ learner reports inbox
export function FeedbackPanel() {
  const [status, setStatus] = useState("OPEN");
  const [d, e, reload] = useLoad(() => get<{ reports: any[] }>(`/studio/feedback?status=${status}`), [status]);
  const [note, setNote] = useState<Record<number, string>>({}); const [err, setErr] = useState<unknown>();
  const resolve = async (id: number, st: string) => { setErr(undefined); try { await post(`/studio/feedback/${id}/resolve`, { status: st, note: note[id] ?? "" }); reload(); } catch (x) { setErr(x); } };
  return (
    <div><p className="lede">Reports from learners about mistakes or unclear explanations. Reporters are not identified to you; your outcome note is shown to them.</p>
      <div className="field" style={{ maxWidth: "14rem" }}><label htmlFor="fs">Show</label><select id="fs" value={status} onChange={(e) => setStatus(e.target.value)}><option value="OPEN">Open</option><option value="ACKNOWLEDGED">Acknowledged</option><option value="FIXED">Fixed</option><option value="DISMISSED">Dismissed</option></select></div>
      <ErrorNote error={e ?? err} />
      {!d ? <Loading /> : d.reports.length === 0 ? <p className="empty">No reports with this status.</p> : (
        <ul className="list">{d.reports.map((r) => (
          <li key={r.id} style={{ display: "block" }}><div className="title">{r.itemType === "LESSON" ? "Lesson" : "Question"} {r.itemId} (v{r.itemVersion}): {r.category.replace(/_/g, " ").toLowerCase()}</div>
            <p style={{ margin: ".25rem 0" }}>{r.message}</p><div className="small muted">{when(r.createdAt)}{r.resolutionNote ? `. Outcome: ${r.resolutionNote}` : ""}</div>
            {r.status === "OPEN" || r.status === "ACKNOWLEDGED" ? <div className="row" style={{ marginTop: ".5rem" }}><label htmlFor={`fn-${r.id}`} className="visually-hidden">Outcome note for report {r.id}</label><input id={`fn-${r.id}`} type="text" placeholder="Outcome note for the reporter" value={note[r.id] ?? ""} onChange={(e) => setNote({ ...note, [r.id]: e.target.value })} style={{ maxWidth: "24rem" }} />
              {r.status === "OPEN" ? <button className="btn quiet" onClick={() => resolve(r.id, "ACKNOWLEDGED")}>Acknowledge</button> : null}<button className="btn quiet" onClick={() => resolve(r.id, "FIXED")}>Mark fixed</button><button className="btn quiet" onClick={() => resolve(r.id, "DISMISSED")}>Dismiss</button></div> : null}</li>))}</ul>)}
    </div>
  );
}

// ------------------------------------------------------------------ glossary
export function GlossaryPanel() {
  const { has } = useAuth();
  const [lang, setLang] = useState("hi");
  const [g, e, reload] = useLoad(() => get<{ terms: any[] }>(`/glossary?lang=${lang}`), [lang]);
  const [f, setF] = useState({ termEn: "", termLocal: "", note: "" }); const [err, setErr] = useState<unknown>();
  const act = async (fn: () => Promise<unknown>) => { setErr(undefined); try { await fn(); reload(); } catch (x) { setErr(x); } };
  return (
    <div><p className="lede">Agreed translations of technical terms keep every lesson consistent. A term is used only after a different reviewer approves it.</p>
      <div className="field" style={{ maxWidth: "14rem" }}><label htmlFor="gl">Language</label><select id="gl" value={lang} onChange={(e) => setLang(e.target.value)}><option value="hi">Hindi</option><option value="te">Telugu</option></select></div>
      <ErrorNote error={e ?? err} />
      {!g ? <Loading /> : g.terms.length === 0 ? <p className="empty">No terms yet.</p> : <div className="table-wrap"><table><thead><tr><th scope="col">English</th><th scope="col">Translation</th><th scope="col">Note</th><th scope="col">Status</th><th scope="col"><span className="visually-hidden">Actions</span></th></tr></thead>
        <tbody>{g.terms.map((t) => <tr key={t.id}><td>{t.termEn}</td><td>{t.termLocal}</td><td>{t.note}</td><td>{t.status === "APPROVED" ? "Approved" : "Proposed"}</td><td>{t.status === "PROPOSED" && has("CONTENT_REVIEWER") ? <button className="btn quiet" onClick={() => act(() => post(`/studio/glossary/${t.id}/approve`))}>Approve</button> : null}</td></tr>)}</tbody></table></div>}
      {has("CONTENT_AUTHOR") ? <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { await post("/studio/glossary", { ...f, language: lang }); setF({ termEn: "", termLocal: "", note: "" }); }); }} style={{ marginTop: "1rem" }}>
        <h3>Propose a term</h3><Field label="English term" value={f.termEn} onChange={(v) => setF({ ...f, termEn: v })} /><Field label="Translation" value={f.termLocal} onChange={(v) => setF({ ...f, termLocal: v })} /><Field label="Note (optional)" value={f.note} onChange={(v) => setF({ ...f, note: v })} />
        <button className="btn" disabled={!f.termEn || !f.termLocal}>Propose term</button></form> : null}
    </div>
  );
}

// ------------------------------------------------------------------ question authoring form
export function QuestionForm({ onCreated }: { onCreated(id: string): void }) {
  const [concepts] = useLoad(() => get<{ concepts: any[] }>("/curriculum/concepts"), []);
  const [f, setF] = useState<any>({ subject: "PHYSICS", conceptCode: "", qtype: "SINGLE", stem: "", solution: "", difficulty: 2, expectedTimeSec: 60, cognitiveLevel: "APPLY", hint1: "", value: "", absTol: "0.01", thirdParty: false, sourceNote: "" });
  const [opts, setOpts] = useState([{ id: "A", text: "", why: "" }, { id: "B", text: "", why: "" }, { id: "C", text: "", why: "" }, { id: "D", text: "", why: "" }]);
  const [correct, setCorrect] = useState<string[]>([]); const [err, setErr] = useState<unknown>(); const [res, setRes] = useState<any>(null);
  const [st] = useLoad(() => get<any>("/ai/status").catch(() => null), []); const [ai, setAi] = useState<any>(null); const [aiBusy, setAiBusy] = useState(false);
  const u = (k: string, v: any) => setF({ ...f, [k]: v });
  const aiDraft = async () => { // AI-02: fills the form; nothing is saved until the author creates the question
    setErr(undefined); setAiBusy(true);
    try {
      const r = await post<any>("/ai/question-draft", { conceptCode: f.conceptCode, qtype: f.qtype, difficulty: Number(f.difficulty) }); setAi(r);
      if (r.produced) { const q = r.draft;
        setF({ ...f, stem: q.stem ?? "", solution: q.solution ?? "", hint1: q.hints?.[0] ?? "", value: q.answerKey?.value ?? f.value, absTol: q.answerKey?.absTol ?? f.absTol, expectedTimeSec: q.expectedTimeSec ?? f.expectedTimeSec, aiDraft: true });
        if (q.options) setOpts(["A", "B", "C", "D"].map((id) => { const o = q.options.find((x: any) => x.id === id); return { id, text: o?.text ?? "", why: o?.whyWrong ?? "" }; }));
        setCorrect(q.answerKey?.correct ?? []); }
    } catch (x) { setErr(x); } finally { setAiBusy(false); }
  };
  const submit = async (ev: React.FormEvent) => {
    ev.preventDefault(); setErr(undefined); setRes(null);
    const body: any = { subject: f.subject, conceptCode: f.conceptCode, qtype: f.qtype, stem: f.stem, solution: f.solution, difficulty: Number(f.difficulty), expectedTimeSec: Number(f.expectedTimeSec), cognitiveLevel: f.cognitiveLevel, hints: f.hint1 ? [f.hint1] : [], thirdParty: f.thirdParty, sourceNote: f.sourceNote, aiDraft: !!f.aiDraft };
    if (f.qtype === "NUMERIC") body.answerKey = { value: f.value, absTol: f.absTol };
    else { const used = opts.filter((o) => o.text.trim()); body.options = used.map((o) => ({ id: o.id, text: o.text, ...(correct.includes(o.id) ? {} : { whyWrong: o.why }) })); body.answerKey = { correct: correct.filter((c) => used.some((o) => o.id === c)) }; }
    try { const r = await post<any>("/studio/questions", body); setRes(r); onCreated(r.id); } catch (x) { setErr(x); }
  };
  const subj = (concepts?.concepts ?? []).filter((c) => c.subject === f.subject);
  return (
    <form onSubmit={submit} aria-labelledby="nq-h"><h2 id="nq-h">New question</h2>
      <div className="row"><div className="field"><label htmlFor="q-s">Subject</label><select id="q-s" value={f.subject} onChange={(e) => setF({ ...f, subject: e.target.value, conceptCode: "" })}>{Object.entries(SUBJECT_NAME).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
        <div className="field"><label htmlFor="q-c">Concept</label><select id="q-c" value={f.conceptCode} onChange={(e) => u("conceptCode", e.target.value)}><option value="">Choose…</option>{subj.map((c) => <option key={c.code} value={c.code}>{c.title} ({c.code})</option>)}</select></div>
        <div className="field"><label htmlFor="q-t">Type</label><select id="q-t" value={f.qtype} onChange={(e) => u("qtype", e.target.value)}><option value="SINGLE">Single correct option</option><option value="MULTI">Several correct options</option><option value="NUMERIC">Numerical answer</option></select></div></div>
      {st?.features?.QUESTION_DRAFT ? <div className="row"><button type="button" className="btn quiet" disabled={aiBusy || !f.conceptCode} onClick={aiDraft}>{aiBusy ? "Drafting…" : "Draft with AI from the lessons"}</button>
        <span className="small muted">Fills the form from this concept's approved lessons. Check every fact, the key and each wrong option; it is saved only when you create it, marked as an AI draft.</span></div> : null}
      {ai ? <div className={"notice " + (ai.produced ? "warn" : "")} role="status"><p>{ai.note}</p>{ai.problems?.length ? <p className="small">Still needs: {ai.problems.join("; ")}</p> : null}</div> : null}
      <Field area label="Question" value={f.stem} onChange={(v) => u("stem", v)} />
      {f.qtype === "NUMERIC" ? <div className="row"><Field label="Correct value" value={f.value} onChange={(v) => u("value", v)} /><Field label="Allowed absolute error" value={f.absTol} onChange={(v) => u("absTol", v)} /></div> : (
        <fieldset className="options"><legend>Options. Tick the correct one(s); give a reason for each wrong option.</legend>
          {opts.map((o, i) => <div key={o.id} className="row" style={{ alignItems: "flex-start" }}>
            <label className="opt" style={{ flex: "0 0 auto" }}><input type={f.qtype === "MULTI" ? "checkbox" : "radio"} name="correct" aria-label={`Option ${o.id} is correct`} checked={correct.includes(o.id)} onChange={() => setCorrect(f.qtype === "MULTI" ? (correct.includes(o.id) ? correct.filter((x) => x !== o.id) : [...correct, o.id]) : [o.id])} /><b>{o.id}</b></label>
            <div style={{ flex: "1 1 18rem" }}><label htmlFor={`o-${o.id}`} className="visually-hidden">Option {o.id} text</label><input id={`o-${o.id}`} type="text" placeholder={`Option ${o.id}`} value={o.text} onChange={(e) => setOpts(opts.map((x, j) => (j === i ? { ...x, text: e.target.value } : x)))} style={{ maxWidth: "none", marginBottom: ".25rem" }} />
              {!correct.includes(o.id) ? <><label htmlFor={`w-${o.id}`} className="visually-hidden">Why option {o.id} is wrong</label><input id={`w-${o.id}`} type="text" placeholder="Why this option is wrong" value={o.why} onChange={(e) => setOpts(opts.map((x, j) => (j === i ? { ...x, why: e.target.value } : x)))} style={{ maxWidth: "none" }} /></> : null}</div></div>)}</fieldset>)}
      <Field label="First hint (optional)" value={f.hint1} onChange={(v) => u("hint1", v)} />
      <Field area label="Full solution" value={f.solution} onChange={(v) => u("solution", v)} />
      <div className="row"><div className="field"><label htmlFor="q-d">Difficulty (1 easy to 5 hard)</label><input id="q-d" type="text" inputMode="numeric" value={f.difficulty} onChange={(e) => u("difficulty", e.target.value)} style={{ maxWidth: "6rem" }} /></div>
        <div className="field"><label htmlFor="q-e">Expected time (seconds)</label><input id="q-e" type="text" inputMode="numeric" value={f.expectedTimeSec} onChange={(e) => u("expectedTimeSec", e.target.value)} style={{ maxWidth: "6rem" }} /></div>
        <div className="field"><label htmlFor="q-l">Thinking level</label><select id="q-l" value={f.cognitiveLevel} onChange={(e) => u("cognitiveLevel", e.target.value)}>{["REMEMBER", "UNDERSTAND", "APPLY", "ANALYSE", "EVALUATE", "CREATE"].map((x) => <option key={x}>{x}</option>)}</select></div></div>
      <label className="opt" style={{ maxWidth: "40rem" }}><input type="checkbox" checked={f.thirdParty} onChange={(e) => u("thirdParty", e.target.checked)} /><span>This question is not entirely my own work (rights must be confirmed before it can be published).</span></label>
      {f.thirdParty ? <Field area label="Source and permission" value={f.sourceNote} onChange={(v) => u("sourceNote", v)} /> : null}
      <button className="btn" disabled={!f.conceptCode || !f.stem || !f.solution}>Create draft question</button>
      <ErrorNote error={err} />
      {res ? <div className="notice ok" role="status"><p>Created draft {res.id}.{res.duplicateWarnings?.length ? ` Possible duplicates: ${res.duplicateWarnings.map((d: any) => d.id).join(", ")}.` : ""}</p></div> : null}
    </form>
  );
}

// ------------------------------------------------------------------ prerequisite mapping (used on the Curriculum page)
export function PrerequisitePanel() {
  const { has } = useAuth();
  const [d, e, reload] = useLoad(() => get<{ concepts: any[] }>("/curriculum/concepts"), []);
  const [code, setCode] = useState(""); const [req, setReq] = useState(""); const [err, setErr] = useState<unknown>();
  const act = async (fn: () => Promise<unknown>) => { setErr(undefined); try { await fn(); reload(); } catch (x) { setErr(x); } };
  const title = (c: string) => d?.concepts.find((x) => x.code === c)?.title ?? c;
  if (e) return <ErrorNote error={e} />;
  if (!d) return <Loading />;
  return (
    <section aria-labelledby="pre-h"><h2 id="pre-h">Concepts and prerequisites</h2>
      <p className="small muted">Prerequisites decide which concept to repair first. The system refuses links that would create a loop.</p>
      <div className="table-wrap"><table><thead><tr><th scope="col">Concept</th><th scope="col">Subject</th><th scope="col">Needs first</th>{has("CONTENT_APPROVER") ? <th scope="col"><span className="visually-hidden">Remove</span></th> : null}</tr></thead>
        <tbody>{d.concepts.map((c) => <tr key={c.code}><th scope="row">{c.title}<div className="small muted">{c.code}</div></th><td>{SUBJECT_NAME[c.subject]}</td><td>{c.requires.length ? c.requires.map((r: string) => <span key={r} style={{ display: "block" }}>{title(r)}{has("CONTENT_APPROVER") ? <button className="btn quiet" style={{ minHeight: 32, padding: ".1rem .5rem", marginLeft: ".5rem" }} aria-label={`Remove prerequisite ${title(r)} from ${c.title}`} onClick={() => act(() => api("DELETE", `/studio/concepts/${c.code}/prerequisites?requires=${encodeURIComponent(r)}`))}>Remove</button> : null}</span>) : <span className="muted">None recorded</span>}</td>{has("CONTENT_APPROVER") ? <td /> : null}</tr>)}</tbody></table></div>
      {has("CONTENT_APPROVER") ? <div className="row" style={{ marginTop: ".75rem", alignItems: "flex-end" }}>
        <div className="field"><label htmlFor="pc">Concept</label><select id="pc" value={code} onChange={(e) => setCode(e.target.value)}><option value="">Choose…</option>{d.concepts.map((c) => <option key={c.code} value={c.code}>{c.title}</option>)}</select></div>
        <div className="field"><label htmlFor="pr">Needs first</label><select id="pr" value={req} onChange={(e) => setReq(e.target.value)}><option value="">Choose…</option>{d.concepts.filter((c) => c.code !== code).map((c) => <option key={c.code} value={c.code}>{c.title}</option>)}</select></div>
        <button className="btn" disabled={!code || !req} onClick={() => act(async () => { await post(`/studio/concepts/${code}/prerequisites`, { requires: req }); setCode(""); setReq(""); })}>Add prerequisite</button></div> : null}
      <ErrorNote error={err} />
    </section>
  );
}
