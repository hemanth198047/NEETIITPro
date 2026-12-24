import { useState } from "react";
import { del, get, post, put } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { Check, SelectField, Tabs, TextField, useAct, when } from "../components/kit";
import { fileToBase64 } from "../components/upload";

type T = "assets" | "import" | "pdf" | "passages" | "checks" | "methods" | "pyq" | "strings" | "sources";

/** Content tools [CNT-06/07/08/09/10, CUR-07] for authors, reviewers and approvers. */
export function ContentToolsPage() {
  const { has } = useAuth(); const author = has("CONTENT_AUTHOR"), approver = has("CONTENT_APPROVER"), reviewer = has("CONTENT_REVIEWER");
  const tabs: [T, string][] = [];
  if (author || reviewer || approver) tabs.push(["assets", "Media files"]);
  if (author) tabs.push(["import", "Import Markdown"], ["pdf", "Import PDF"]);
  if (author || reviewer || approver) tabs.push(["passages", "Passages"]);
  if (author || reviewer || approver) tabs.push(["checks", "Unit and formula checks"], ["methods", "Alternate methods"]);
  if (approver) tabs.push(["pyq", "Previous-year marking"]);
  if (author || reviewer || approver) tabs.push(["strings", "Interface translations"]);
  if (approver || reviewer || has("PLATFORM_ADMIN")) tabs.push(["sources", "Official source checks"]);
  const [tab, setTab] = useState<T>(tabs[0]?.[0] ?? "sources");
  return (
    <div className="page"><h1>Content tools</h1>
      <Tabs<T> label="Content tools" tabs={tabs} value={tab} onChange={setTab} />
      {tab === "assets" ? <Assets canUpload={author} /> : tab === "import" ? <MdImport /> : tab === "pdf" ? <PdfImport /> : tab === "passages" ? <Passages author={author} reviewer={reviewer || approver} /> : tab === "checks" ? <Checks /> : tab === "methods" ? <Methods author={author} />
        : tab === "pyq" ? <PyqMark /> : tab === "strings" ? <Strings author={author} /> : <Sources canRun={approver || has("PLATFORM_ADMIN")} canDecide={approver} />}
    </div>
  );
}

const KIND: [string, string, string][] = [["IMAGE", "Image", "image/png,image/jpeg,image/webp"], ["CAPTIONS", "Video captions (WebVTT)", ".vtt,text/vtt"], ["AUDIO", "Audio", "audio/mpeg,audio/ogg"], ["DOCUMENT", "PDF document", "application/pdf"]];
const typeOf = (f: File) => f.type || (f.name.toLowerCase().endsWith(".vtt") ? "text/vtt" : "");

function Assets({ canUpload }: { canUpload: boolean }) {
  const [kind, setKind] = useState("IMAGE"); const [d, err, reload] = useLoad(() => get<any>(`/studio/assets?kind=${kind}`), [kind]);
  const [file, setFile] = useState<File | null>(null); const [alt, setAlt] = useState(""); const [rights, setRights] = useState(""); const [res, setRes] = useState<any>(null); const [act, aerr, busy] = useAct(reload);
  const upload = () => act(async () => { if (!file) return; setRes(await post("/studio/assets", { kind, contentType: typeOf(file), dataBase64: await fileToBase64(file), altText: alt, rightsNote: rights })); setFile(null); setAlt(""); });
  return (
    <section aria-labelledby="as-h"><h2 id="as-h">Media files</h2>
      <p className="small muted">Files are checked by their real contents. SVG and HTML are never accepted. Use the id in a lesson block: image (assetId), video (captionsAssetId), audio (assetId).</p>
      <SelectField label="Kind" value={kind} onChange={(v) => { setKind(v); setRes(null); }} options={KIND.map(([k, l]) => [k, l] as [string, string])} />
      {canUpload ? <div className="card">
        <div className="field"><label htmlFor="af">File</label><input id="af" type="file" accept={KIND.find(([k]) => k === kind)?.[2]} onChange={(e) => setFile(e.target.files?.[0] ?? null)} /></div>
        {kind === "IMAGE" ? <TextField label="Alt text: what the image shows, for people who cannot see it" value={alt} onChange={setAlt} maxLength={300} /> : null}
        <TextField label="Rights: who made it and under what licence" value={rights} onChange={setRights} maxLength={300} />
        <button className="btn" disabled={busy || !file || rights.trim().length < 5 || (kind === "IMAGE" && alt.trim().length < 3)} onClick={upload}>Upload</button>
        {res ? <p className="notice ok" role="status">{res.duplicate ? "That file was already uploaded" : "Uploaded"}. Asset id: <code>{res.id}</code></p> : null}
        <ErrorNote error={aerr} /></div> : null}
      {err ? <ErrorNote error={err} /> : !d ? <Loading what="Loading" /> : d.assets.length === 0 ? <p className="empty">No files of this kind yet.</p> : (
        <ul className="list">{d.assets.map((a: any) => <li key={a.id}><span>{a.kind === "IMAGE" ? <img src={a.url} alt={a.altText ?? ""} style={{ maxHeight: 60, maxWidth: 120, marginRight: ".5rem", verticalAlign: "middle" }} /> : null}
          <code className="small">{a.id}</code><br /><span className="small muted">{a.mime} · {Math.round(a.sizeBytes / 1024)} KB · {a.rightsNote} · by {a.uploadedBy} · {a.scanStatus === "CLEAN" ? "malware scan: clean" : "not malware-scanned (no scanner configured)"}</span>{a.altText ? <><br /><span className="small">Alt: {a.altText}</span></> : null}</span>
          <a className="btn quiet" href={a.url} target="_blank" rel="noreferrer">Open</a></li>)}</ul>)}
    </section>
  );
}

function MdImport() {
  const [md, setMd] = useState("# Title\n\n## First section\nA paragraph.\n\n$$v = u + at$$\n"); const [ok, setOk] = useState(false); const [r, setR] = useState<any>(null); const [act, err, busy] = useAct();
  return (
    <section aria-labelledby="mi-h"><h2 id="mi-h">Import a lesson from Markdown</h2>
      <p className="small muted">A preview only: nothing is saved. Supported: # title, ## sections, paragraphs, - lists, $$ equations $$, **Example: …** with steps and “Answer:”, and “&gt; Mistake: …”.</p>
      <TextField label="Markdown" value={md} onChange={setMd} multiline maxLength={200000} />
      <Check label="I wrote this text, or we are licensed to use it" checked={ok} onChange={setOk} />
      <button className="btn" disabled={busy || !ok || !md.trim()} onClick={() => act(async () => setR(await post("/studio/lessons/import-markdown", { markdown: md, rightsConfirmed: ok })))}>Preview</button>
      <ErrorNote error={err} />
      {r ? <div aria-live="polite">
        <h3>{r.title || "(no title)"}</h3>
        {r.warnings.length ? <div className="notice warn"><ul>{r.warnings.map((w: string, i: number) => <li key={i}>{w}</li>)}</ul></div> : null}
        <p className="small muted">{r.note}</p>
        <details open><summary>Lesson body (copy into a new lesson)</summary><pre style={{ whiteSpace: "pre-wrap", maxHeight: "24rem", overflow: "auto" }}>{JSON.stringify(r.body, null, 2)}</pre></details>
      </div> : null}
    </section>
  );
}

function Checks() {
  const [u, setU] = useState({ unit: "km/h", expectedUnit: "m/s", value: "90" }); const [ur, setUr] = useState<any>(null);
  const [e, setE] = useState({ a: "(x+1)^2", b: "x^2+2x+1" }); const [er, setEr] = useState<any>(null);
  const [act, err, busy] = useAct();
  return (
    <>
      <section aria-labelledby="uc-h" className="card"><h2 id="uc-h">Units</h2>
        <form className="row" onSubmit={(ev) => { ev.preventDefault(); act(async () => setUr(await post("/studio/check/units", { unit: u.unit, expectedUnit: u.expectedUnit || null, ...(u.value ? { value: Number(u.value) } : {}) }))); }}>
          <TextField label="Unit" value={u.unit} onChange={(v) => setU({ ...u, unit: v })} width="10rem" /><TextField label="Should match" value={u.expectedUnit} onChange={(v) => setU({ ...u, expectedUnit: v })} width="10rem" />
          <TextField label="Value (optional)" value={u.value} onChange={(v) => setU({ ...u, value: v })} width="8rem" /><button className="btn" disabled={busy}>Check</button></form>
        {ur ? <p role="status">{ur.unit} is <strong>{ur.dimension}</strong>{ur.expectedDimension ? <> ; expected {ur.expectedDimension}: <strong>{ur.sameDimension ? "same dimension" : "different dimension"}</strong></> : null}{ur.convertedValue !== undefined ? <> ; {u.value} {u.unit} = <strong>{ur.convertedValue}</strong> {u.expectedUnit}</> : null}</p> : null}
      </section>
      <section aria-labelledby="ec-h" className="card"><h2 id="ec-h">Are two formulas the same?</h2>
        <form onSubmit={(ev) => { ev.preventDefault(); act(async () => setEr(await post("/studio/check/expressions", e))); }}>
          <div className="row"><TextField label="First" value={e.a} onChange={(v) => setE({ ...e, a: v })} width="16rem" /><TextField label="Second" value={e.b} onChange={(v) => setE({ ...e, b: v })} width="16rem" /><button className="btn" disabled={busy}>Compare</button></div></form>
        {er ? <p role="status"><strong>{er.equivalent ? "They agree" : "They differ"}</strong> (variables: {er.variables || "none"}). <span className="small muted">{er.method}</span></p> : null}
      </section>
      <ErrorNote error={err} />
    </>
  );
}

function Methods({ author }: { author: boolean }) {
  const [qid, setQid] = useState(""); const [d, setD] = useState<any>(null); const [f, setF] = useState({ methodTitle: "", body: "" }); const [act, err, busy] = useAct();
  const load = () => act(async () => setD(await get(`/studio/questions/${encodeURIComponent(qid.trim())}/alt-solutions`)));
  return (
    <section aria-labelledby="am-h"><h2 id="am-h">Alternate methods</h2>
      <p className="small muted">A second way to solve a question. An author writes it; a different person approves it. Learners see approved methods only after answering.</p>
      <form className="row" onSubmit={(e) => { e.preventDefault(); load(); }}><TextField label="Question id" value={qid} onChange={setQid} width="16rem" /><button className="btn" disabled={busy || !qid.trim()}>Open</button></form>
      <ErrorNote error={err} />
      {d ? <>
        {d.methods.length === 0 ? <p className="muted">No methods yet.</p> : <ul className="list">{d.methods.map((m: any) => <li key={m.id} style={{ display: "block" }}>
          <p className="title" style={{ margin: 0 }}>{m.methodTitle} <span className={"tag " + (m.status === "APPROVED" ? "ok" : "neutral")}>{m.status === "APPROVED" ? "Approved" : "Draft"}</span></p>
          <p className="stem">{m.body}</p><p className="small muted">By {m.author}{m.reviewer ? `; approved by ${m.reviewer}` : ""} · for version {m.questionVersion}</p>
          {m.status !== "APPROVED" ? <button className="btn quiet" disabled={busy} onClick={() => act(async () => { await post(`/studio/alt-solutions/${m.id}/approve`, {}); setD(await get(`/studio/questions/${encodeURIComponent(qid.trim())}/alt-solutions`)); })}>Approve</button> : null}</li>)}</ul>}
        {author ? <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { await post(`/studio/questions/${encodeURIComponent(qid.trim())}/alt-solutions`, f); setF({ methodTitle: "", body: "" }); setD(await get(`/studio/questions/${encodeURIComponent(qid.trim())}/alt-solutions`)); }); }}>
          <TextField label="Method name" value={f.methodTitle} onChange={(v) => setF({ ...f, methodTitle: v })} maxLength={120} />
          <TextField label="Steps" value={f.body} onChange={(v) => setF({ ...f, body: v })} multiline maxLength={5000} />
          <button className="btn" disabled={busy || f.methodTitle.trim().length < 3 || f.body.trim().length < 10}>Add method</button></form> : null}
      </> : null}
    </section>
  );
}

function PyqMark() {
  const [f, setF] = useState({ qid: "", examCode: "NEET_UG", year: String(new Date().getFullYear() - 1), paper: "", rightsReference: "" }); const [r, setR] = useState<any>(null); const [act, err, busy] = useAct();
  return (
    <section aria-labelledby="pq-h"><h2 id="pq-h">Mark a previous-year question</h2>
      <p className="small muted">Only for questions whose rights are recorded as LICENSED. Give the licence reference. Learners then see a label such as “NEET-UG 2024”.</p>
      <form onSubmit={(e) => { e.preventDefault(); act(async () => setR(await put(`/studio/questions/${encodeURIComponent(f.qid.trim())}/pyq`, { examCode: f.examCode, year: Number(f.year), paper: f.paper || null, rightsReference: f.rightsReference }))); }}>
        <TextField label="Question id" value={f.qid} onChange={(v) => setF({ ...f, qid: v })} width="16rem" />
        <SelectField label="Exam" value={f.examCode} onChange={(v) => setF({ ...f, examCode: v })} options={[["NEET_UG", "NEET-UG"], ["JEE_MAIN_P1", "JEE Main"], ["JEE_ADVANCED", "JEE Advanced"]]} />
        <TextField label="Year" value={f.year} onChange={(v) => setF({ ...f, year: v.replace(/\D/g, "") })} width="6rem" />
        <TextField label="Paper or shift (optional)" value={f.paper} onChange={(v) => setF({ ...f, paper: v })} maxLength={40} width="12rem" />
        <TextField label="Licence reference" value={f.rightsReference} onChange={(v) => setF({ ...f, rightsReference: v })} maxLength={200} />
        <button className="btn" disabled={busy || !f.qid.trim() || f.rightsReference.trim().length < 5}>Save</button></form>
      {r ? <p className="notice ok" role="status">Saved: {r.label}</p> : null}<ErrorNote error={err} />
    </section>
  );
}

function Strings({ author }: { author: boolean }) {
  const [lang, setLang] = useState<"hi" | "te">("hi"); const [d, err, reload] = useLoad(() => get<any>(`/studio/ui-strings/${lang}`), [lang]);
  const [edit, setEdit] = useState<Record<string, string>>({}); const [only, setOnly] = useState(true); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  const rows = (d.strings as any[]).filter((s) => !only || s.status !== "APPROVED");
  return (
    <section aria-labelledby="st-h"><h2 id="st-h">Interface translations</h2>
      <p className="small muted">Menus and buttons. A translation shows to users only after a different person approves it; anything missing falls back to English. Keep every {"{placeholder}"} exactly as it is.</p>
      <div className="row"><SelectField label="Language" value={lang} onChange={(v) => { setLang(v); setEdit({}); }} options={[["hi", "हिन्दी (Hindi)"], ["te", "తెలుగు (Telugu)"]]} /><Check label="Only strings not yet approved" checked={only} onChange={setOnly} /></div>
      <p>{d.approved} of {d.total} approved.</p>
      <ErrorNote error={aerr} />
      <div className="table-wrap"><table><caption className="visually-hidden">Strings</caption><thead><tr><th scope="col">English</th><th scope="col">Translation</th><th scope="col">Status</th></tr></thead>
        <tbody>{rows.map((s) => <tr key={s.key}><th scope="row">{s.english}<br /><code className="small muted">{s.key}</code></th>
          <td lang={lang}>{author ? <span className="row"><input aria-label={`Translation of ${s.english}`} value={edit[s.key] ?? s.text ?? ""} onChange={(e) => setEdit({ ...edit, [s.key]: e.target.value })} style={{ minWidth: "14rem" }} />
            <button className="btn quiet" disabled={busy || !(edit[s.key] ?? "").trim()} onClick={() => act(() => put(`/studio/ui-strings/${lang}/${s.key}`, { text: edit[s.key] }))}>Save</button></span> : s.text ?? "—"}</td>
          <td>{s.status === "MISSING" ? "Missing" : s.status === "DRAFT" ? <>Draft by {s.translator} <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/studio/ui-strings/${lang}/${s.key}/approve`, {}))}>Approve</button></> : `Approved by ${s.reviewer}`}</td></tr>)}</tbody></table></div>
    </section>
  );
}

function Sources({ canRun, canDecide }: { canRun: boolean; canDecide: boolean }) {
  const [d, err, reload] = useLoad(() => get<any>("/admin/source-checks"), []); const [run, setRun] = useState<any>(null); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  const O: Record<string, string> = { UNCHANGED: "Unchanged", CHANGED: "Changed", FIRST_HASH: "First check", FAILED: "Could not fetch" };
  return (
    <section aria-labelledby="sc-h"><h2 id="sc-h">Official source checks</h2>
      <p className="small muted">The official bulletins and syllabi are fetched and compared with what was recorded. A change is never applied automatically: an approver compares the new document and decides.</p>
      {canRun ? <button className="btn" disabled={busy} onClick={() => act(async () => setRun(await post("/admin/sources/check", {})))}>Check all sources now</button> : null}
      {run ? <p className="notice" role="status">Checked {run.checked}: {Object.entries(run.outcomes).map(([k, v]) => `${O[k] ?? k} ${v}`).join(", ")}. {run.note}</p> : null}
      <ErrorNote error={aerr} />
      <ul className="list">{d.checks.map((k: any) => <li key={k.id}><span><span className="title">{k.title}</span> <span className={"tag " + (k.outcome === "CHANGED" && !k.decision ? "bad" : k.outcome === "FAILED" ? "demo" : "neutral")}>{O[k.outcome]}</span><br />
        <span className="small muted">{when(k.checkedAt)} · <a href={k.url} target="_blank" rel="noreferrer">source</a>{k.detail ? ` · ${k.detail}` : ""}{k.decision ? ` · decided: ${k.decision === "REIMPORT_NEEDED" ? "re-import needed" : "no syllabus change"} by ${k.decidedBy}` : ""}</span></span>
        {k.outcome === "CHANGED" && !k.decision && canDecide ? <span className="row">
          <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/admin/source-checks/${k.id}/decision`, { decision: "NO_SYLLABUS_CHANGE" }))}>No syllabus change</button>
          <button className="btn danger" disabled={busy} onClick={() => act(() => post(`/admin/source-checks/${k.id}/decision`, { decision: "REIMPORT_NEEDED" }))}>Re-import needed</button></span> : null}</li>)}</ul>
    </section>
  );
}


/** CNT-07: a PDF becomes page text and draft questions; the drafts then go through the normal question import preview. */
function PdfImport() {
  const [file, setFile] = useState<File | null>(null); const [ok, setOk] = useState(false); const [mode, setMode] = useState("questions");
  const [subject, setSubject] = useState("PHYSICS"); const [concept, setConcept] = useState("");
  const [r, setR] = useState<any>(null); const [pv, setPv] = useState<any>(null); const [act, err, busy] = useAct();
  const run = () => act(async () => { if (!file) return; setPv(null);
    setR(await post("/studio/import/pdf", { dataBase64: await fileToBase64(file), rightsConfirmed: ok, mode, defaults: { subject, ...(concept.trim() ? { conceptCode: concept.trim() } : {}) } })); });
  const preview = () => act(async () => { setPv(await post("/studio/import/questions/preview", { format: "json", content: JSON.stringify(r.questions) })); });
  return (
    <section aria-labelledby="pdf-h"><h2 id="pdf-h">Import from a PDF</h2>
      <p className="small muted">Text is read from the PDF itself. Scanned pages need an OCR service, which is only used when the platform has one configured. Questions are recognised when they start with a number ("1." or "Q1."), have options marked (A)–(D) or (1)–(4), and an "Answer:" line; a "Solution:" line is kept as the solution. Nothing is saved here.</p>
      <div className="card">
        <div className="field"><label htmlFor="pdf-f">PDF file (up to 15 MB, 60 pages)</label><input id="pdf-f" type="file" accept="application/pdf" onChange={(e) => setFile(e.target.files?.[0] ?? null)} /></div>
        <SelectField label="What to read" value={mode} onChange={setMode} options={[["questions", "Questions (draft questions and page text)"], ["text", "Page text only"]]} />
        {mode === "questions" ? <div className="row">
          <SelectField label="Subject for the drafts" value={subject} onChange={setSubject} options={[["PHYSICS", "Physics"], ["CHEMISTRY", "Chemistry"], ["BIOLOGY", "Biology"], ["MATHEMATICS", "Mathematics"]]} />
          <TextField label="Concept code for the drafts (optional)" value={concept} onChange={setConcept} width="16rem" /></div> : null}
        <Check label="I wrote this material or am licensed to use it" checked={ok} onChange={setOk} />
        <button className="btn" disabled={busy || !file || !ok} onClick={run}>{busy ? "Reading…" : "Read the PDF"}</button>
        <ErrorNote error={err} />
      </div>
      {r ? <>
        {r.warnings?.length ? <div className="notice warn">{r.warnings.map((w: string, i: number) => <p key={i}>{w}</p>)}</div> : null}
        <p className="small muted">{r.note}</p>
        {r.questions ? <><h3>Draft questions ({r.questions.length})</h3>
          <ol>{r.questions.map((q: any, i: number) => <li key={i} style={{ marginBottom: ".75rem" }}>
            <div>{q.stem || <em>(no text)</em>}</div>
            {q.options?.length ? <ul className="small">{q.options.map((o: any) => <li key={o.id}><b>{o.id}.</b> {o.text}</li>)}</ul> : null}
            <div className="small">Type {q.qtype}{q.answerKey ? ` · answer ${q.answerKey.correct ? q.answerKey.correct.join(", ") : q.answerKey.value}` : ""}</div>
            {q.needsReview?.length ? <ul className="small" style={{ color: "var(--bad)" }}>{q.needsReview.map((x: string, j: number) => <li key={j}>{x}</li>)}</ul> : <div className="small tag ok">Nothing missing found</div>}
          </li>)}</ol>
          <div className="row"><button className="btn quiet" disabled={busy || !r.questions.length} onClick={preview}>Check the drafts with the import rules</button>
            <button className="btn quiet" onClick={() => navigator.clipboard?.writeText(JSON.stringify(r.questions, null, 2))}>Copy drafts as JSON</button></div>
          <p className="small muted">To save drafts, fix them, then paste the JSON into the Studio's question import, which asks for the source and licence.</p>
          {pv ? <ul className="small">{pv.rows.map((x: any) => <li key={x.row}>Row {x.row}: {x.status}{x.errors?.length ? ` — ${x.errors.join("; ")}` : ""}</li>)}</ul> : null}
        </> : null}
        <h3>Pages</h3>
        {r.pages.map((pg: any) => <details key={pg.page}><summary>Page {pg.page}: {pg.source === "TEXT_LAYER" ? "text from the PDF" : pg.source === "OCR" ? "read by OCR (check carefully)" : "no text layer (needs OCR)"} · {pg.characters} characters</summary><pre style={{ whiteSpace: "pre-wrap" }}>{pg.text}</pre></details>)}
      </> : null}
    </section>
  );
}

/** ASM-07: passages shared by several questions. Immutable: a question version pins the exact text a student saw. */
function Passages({ author, reviewer }: { author: boolean; reviewer: boolean }) {
  const [subject, setSubject] = useState("PHYSICS"); const [d, err, reload] = useLoad(() => get<any>(`/studio/passages?subject=${subject}`), [subject]);
  const [title, setTitle] = useState(""); const [body, setBody] = useState(""); const [act, aerr, busy] = useAct(reload);
  const [tr, setTr] = useState<{ id: string; lang: string; title: string; body: string } | null>(null);
  return (
    <section aria-labelledby="pa-h"><h2 id="pa-h">Passages</h2>
      <p className="small muted">A passage (comprehension, data or an experiment description) is shared by several questions. Link it from a question with its id (passageId). Tests keep a passage's questions together, and the test builder takes them as a set.</p>
      <SelectField label="Subject" value={subject} onChange={setSubject} options={[["PHYSICS", "Physics"], ["CHEMISTRY", "Chemistry"], ["BIOLOGY", "Biology"], ["MATHEMATICS", "Mathematics"]]} />
      {author ? <div className="card">
        <TextField label="Title" value={title} onChange={setTitle} maxLength={120} />
        <TextField label="Passage text (40-8000 characters)" value={body} onChange={setBody} multiline maxLength={8000} />
        <button className="btn" disabled={busy || title.trim().length < 3 || body.trim().length < 40} onClick={() => act(async () => { await post("/studio/passages", { subject, title, body }); setTitle(""); setBody(""); })}>Create passage</button>
        <ErrorNote error={aerr} /></div> : null}
      {err ? <ErrorNote error={err} /> : !d ? <Loading /> : <>
        <p className="small muted">{d.note}</p>
        {d.passages.length === 0 ? <p className="empty">No passages for this subject yet.</p> : <ul className="list">{d.passages.map((x: any) => <li key={x.id} style={{ display: "block" }}>
          <div className="title">{x.title} <code className="small">{x.id}</code></div><p className="small">{x.body}</p>
          <div className="small muted">{x.questionCount} question(s) · translations: {x.translations ?? "none"}</div>
          <div className="row">
            {author ? <><button className="btn quiet" onClick={() => setTr({ id: x.id, lang: "hi", title: "", body: "" })}>Translate</button>
              <button className="btn quiet" disabled={x.questionCount > 0} onClick={() => act(() => del(`/studio/passages/${x.id}`))}>Delete</button></> : null}
            {reviewer ? ["hi", "te"].map((l) => (x.translations ?? "").includes(l + ":DRAFT") ? <button key={l} className="btn quiet" onClick={() => act(() => post(`/studio/passages/${x.id}/translations/${l}/approve`))}>Approve {l === "hi" ? "Hindi" : "Telugu"}</button> : null) : null}
          </div>
          {tr?.id === x.id ? <div className="card">
            <SelectField label="Language" value={tr!.lang} onChange={(v) => setTr({ ...tr!, lang: v })} options={[["hi", "Hindi"], ["te", "Telugu"]]} />
            <TextField label="Translated title" value={tr!.title} onChange={(v) => setTr({ ...tr!, title: v })} />
            <TextField label="Translated passage" value={tr!.body} onChange={(v) => setTr({ ...tr!, body: v })} multiline />
            <div className="row"><button className="btn" disabled={busy} onClick={() => act(async () => { await put(`/studio/passages/${x.id}/translations/${tr!.lang}`, { title: tr!.title, body: tr!.body }); setTr(null); })}>Save for review</button>
              <button className="btn quiet" onClick={() => setTr(null)}>Cancel</button></div></div> : null}
        </li>)}</ul>}
      </>}
    </section>
  );
}
