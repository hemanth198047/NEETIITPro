import { useState } from "react";
import { del, get, post, put } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { Check, SelectField, Tabs, TextField, useAct, when } from "../components/kit";
import { fileToBase64 } from "../components/upload";
import { tx } from "../i18n";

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
    <div className="page"><h1>{tx("ctools.contentTools")}</h1>
      <Tabs<T> label={tx("ctools.contentTools")} tabs={tabs} value={tab} onChange={setTab} />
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
    <section aria-labelledby="as-h"><h2 id="as-h">{tx("ctools.mediaFiles")}</h2>
      <p className="small muted">{tx("ctools.filesAreCheckedByTheir")}</p>
      <SelectField label={tx("ctools.kind")} value={kind} onChange={(v) => { setKind(v); setRes(null); }} options={KIND.map(([k, l]) => [k, l] as [string, string])} />
      {canUpload ? <div className="card">
        <div className="field"><label htmlFor="af">{tx("ctools.file")}</label><input id="af" type="file" accept={KIND.find(([k]) => k === kind)?.[2]} onChange={(e) => setFile(e.target.files?.[0] ?? null)} /></div>
        {kind === "IMAGE" ? <TextField label={tx("ctools.altTextWhatTheImage")} value={alt} onChange={setAlt} maxLength={300} /> : null}
        <TextField label={tx("ctools.rightsWhoMadeItAnd")} value={rights} onChange={setRights} maxLength={300} />
        <button className="btn" disabled={busy || !file || rights.trim().length < 5 || (kind === "IMAGE" && alt.trim().length < 3)} onClick={upload}>{tx("ctools.upload")}</button>
        {res ? <p className="notice ok" role="status">{res.duplicate ? tx("ctools.thatFileWasAlreadyUploaded") : tx("ctools.uploaded")}{tx("ctools.assetId")}{" "}<code>{res.id}</code></p> : null}
        <ErrorNote error={aerr} /></div> : null}
      {err ? <ErrorNote error={err} /> : !d ? <Loading what={tx("ctools.loading")} /> : d.assets.length === 0 ? <p className="empty">{tx("ctools.noFilesOfThisKind")}</p> : (
        <ul className="list">{d.assets.map((a: any) => <li key={a.id}><span>{a.kind === "IMAGE" ? <img src={a.url} alt={a.altText ?? ""} style={{ maxHeight: 60, maxWidth: 120, marginRight: ".5rem", verticalAlign: "middle" }} /> : null}
          <code className="small">{a.id}</code><br /><span className="small muted">{a.mime} · {Math.round(a.sizeBytes / 1024)} {tx("ctools.kb")}{" "}{a.rightsNote} {tx("ctools.by")}{" "}{a.uploadedBy} · {a.scanStatus === "CLEAN" ? tx("ctools.malwareScanClean") : tx("ctools.notMalwareScannedNoScanner")}</span>{a.altText ? <><br /><span className="small">{tx("ctools.alt")}{" "}{a.altText}</span></> : null}</span>
          <a className="btn quiet" href={a.url} target="_blank" rel="noreferrer">{tx("ctools.open")}</a></li>)}</ul>)}
    </section>
  );
}

function MdImport() {
  const [md, setMd] = useState("# Title\n\n## First section\nA paragraph.\n\n$$v = u + at$$\n"); const [ok, setOk] = useState(false); const [r, setR] = useState<any>(null); const [act, err, busy] = useAct();
  return (
    <section aria-labelledby="mi-h"><h2 id="mi-h">{tx("ctools.importALessonFromMarkdown")}</h2>
      <p className="small muted">{tx("ctools.aPreviewOnlyNothingIs")}</p>
      <TextField label={tx("ctools.markdown")} value={md} onChange={setMd} multiline maxLength={200000} />
      <Check label={tx("ctools.iWroteThisTextOr")} checked={ok} onChange={setOk} />
      <button className="btn" disabled={busy || !ok || !md.trim()} onClick={() => act(async () => setR(await post("/studio/lessons/import-markdown", { markdown: md, rightsConfirmed: ok })))}>{tx("ctools.preview")}</button>
      <ErrorNote error={err} />
      {r ? <div aria-live="polite">
        <h3>{r.title || tx("ctools.noTitle")}</h3>
        {r.warnings.length ? <div className="notice warn"><ul>{r.warnings.map((w: string, i: number) => <li key={i}>{w}</li>)}</ul></div> : null}
        <p className="small muted">{r.note}</p>
        <details open><summary>{tx("ctools.lessonBodyCopyIntoA")}</summary><pre style={{ whiteSpace: "pre-wrap", maxHeight: "24rem", overflow: "auto" }}>{JSON.stringify(r.body, null, 2)}</pre></details>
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
      <section aria-labelledby="uc-h" className="card"><h2 id="uc-h">{tx("ctools.units")}</h2>
        <form className="row" onSubmit={(ev) => { ev.preventDefault(); act(async () => setUr(await post("/studio/check/units", { unit: u.unit, expectedUnit: u.expectedUnit || null, ...(u.value ? { value: Number(u.value) } : {}) }))); }}>
          <TextField label={tx("ctools.unit")} value={u.unit} onChange={(v) => setU({ ...u, unit: v })} width="10rem" /><TextField label={tx("ctools.shouldMatch")} value={u.expectedUnit} onChange={(v) => setU({ ...u, expectedUnit: v })} width="10rem" />
          <TextField label={tx("ctools.valueOptional")} value={u.value} onChange={(v) => setU({ ...u, value: v })} width="8rem" /><button className="btn" disabled={busy}>{tx("ctools.check")}</button></form>
        {ur ? <p role="status">{ur.unit} {tx("ctools.is")}{" "}<strong>{ur.dimension}</strong>{ur.expectedDimension ? <> {tx("ctools.expected")}{" "}{ur.expectedDimension}: <strong>{ur.sameDimension ? tx("ctools.sameDimension") : tx("ctools.differentDimension")}</strong></> : null}{ur.convertedValue !== undefined ? <> ; {u.value} {u.unit} = <strong>{ur.convertedValue}</strong> {u.expectedUnit}</> : null}</p> : null}
      </section>
      <section aria-labelledby="ec-h" className="card"><h2 id="ec-h">{tx("ctools.areTwoFormulasTheSame")}</h2>
        <form onSubmit={(ev) => { ev.preventDefault(); act(async () => setEr(await post("/studio/check/expressions", e))); }}>
          <div className="row"><TextField label={tx("ctools.first")} value={e.a} onChange={(v) => setE({ ...e, a: v })} width="16rem" /><TextField label={tx("ctools.second")} value={e.b} onChange={(v) => setE({ ...e, b: v })} width="16rem" /><button className="btn" disabled={busy}>{tx("ctools.compare")}</button></div></form>
        {er ? <p role="status"><strong>{er.equivalent ? tx("ctools.theyAgree") : tx("ctools.theyDiffer")}</strong> {tx("ctools.variables")}{" "}{er.variables || tx("ctools.none")}). <span className="small muted">{er.method}</span></p> : null}
      </section>
      <ErrorNote error={err} />
    </>
  );
}

function Methods({ author }: { author: boolean }) {
  const [qid, setQid] = useState(""); const [d, setD] = useState<any>(null); const [f, setF] = useState({ methodTitle: "", body: "" }); const [act, err, busy] = useAct();
  const load = () => act(async () => setD(await get(`/studio/questions/${encodeURIComponent(qid.trim())}/alt-solutions`)));
  return (
    <section aria-labelledby="am-h"><h2 id="am-h">{tx("ctools.alternateMethods")}</h2>
      <p className="small muted">{tx("ctools.aSecondWayToSolve")}</p>
      <form className="row" onSubmit={(e) => { e.preventDefault(); load(); }}><TextField label={tx("ctools.questionId")} value={qid} onChange={setQid} width="16rem" /><button className="btn" disabled={busy || !qid.trim()}>{tx("ctools.open")}</button></form>
      <ErrorNote error={err} />
      {d ? <>
        {d.methods.length === 0 ? <p className="muted">{tx("ctools.noMethodsYet")}</p> : <ul className="list">{d.methods.map((m: any) => <li key={m.id} style={{ display: "block" }}>
          <p className="title" style={{ margin: 0 }}>{m.methodTitle} <span className={"tag " + (m.status === "APPROVED" ? "ok" : "neutral")}>{m.status === "APPROVED" ? tx("ctools.approved") : tx("ctools.draft")}</span></p>
          <p className="stem">{m.body}</p><p className="small muted">{tx("ctools.byB")}{" "}{m.author}{m.reviewer ? `; approved by ${m.reviewer}` : ""} {tx("ctools.forVersion")}{" "}{m.questionVersion}</p>
          {m.status !== "APPROVED" ? <button className="btn quiet" disabled={busy} onClick={() => act(async () => { await post(`/studio/alt-solutions/${m.id}/approve`, {}); setD(await get(`/studio/questions/${encodeURIComponent(qid.trim())}/alt-solutions`)); })}>{tx("ctools.approve")}</button> : null}</li>)}</ul>}
        {author ? <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { await post(`/studio/questions/${encodeURIComponent(qid.trim())}/alt-solutions`, f); setF({ methodTitle: "", body: "" }); setD(await get(`/studio/questions/${encodeURIComponent(qid.trim())}/alt-solutions`)); }); }}>
          <TextField label={tx("ctools.methodName")} value={f.methodTitle} onChange={(v) => setF({ ...f, methodTitle: v })} maxLength={120} />
          <TextField label={tx("ctools.steps")} value={f.body} onChange={(v) => setF({ ...f, body: v })} multiline maxLength={5000} />
          <button className="btn" disabled={busy || f.methodTitle.trim().length < 3 || f.body.trim().length < 10}>{tx("ctools.addMethod")}</button></form> : null}
      </> : null}
    </section>
  );
}

function PyqMark() {
  const [f, setF] = useState({ qid: "", examCode: "NEET_UG", year: String(new Date().getFullYear() - 1), paper: "", rightsReference: "" }); const [r, setR] = useState<any>(null); const [act, err, busy] = useAct();
  return (
    <section aria-labelledby="pq-h"><h2 id="pq-h">{tx("ctools.markAPreviousYearQuestion")}</h2>
      <p className="small muted">{tx("ctools.onlyForQuestionsWhoseRights")}</p>
      <form onSubmit={(e) => { e.preventDefault(); act(async () => setR(await put(`/studio/questions/${encodeURIComponent(f.qid.trim())}/pyq`, { examCode: f.examCode, year: Number(f.year), paper: f.paper || null, rightsReference: f.rightsReference }))); }}>
        <TextField label={tx("ctools.questionId")} value={f.qid} onChange={(v) => setF({ ...f, qid: v })} width="16rem" />
        <SelectField label={tx("ctools.exam")} value={f.examCode} onChange={(v) => setF({ ...f, examCode: v })} options={[["NEET_UG", "NEET-UG"], ["JEE_MAIN_P1", "JEE Main"], ["JEE_ADVANCED", "JEE Advanced"]]} />
        <TextField label={tx("ctools.year")} value={f.year} onChange={(v) => setF({ ...f, year: v.replace(/\D/g, "") })} width="6rem" />
        <TextField label={tx("ctools.paperOrShiftOptional")} value={f.paper} onChange={(v) => setF({ ...f, paper: v })} maxLength={40} width="12rem" />
        <TextField label={tx("ctools.licenceReference")} value={f.rightsReference} onChange={(v) => setF({ ...f, rightsReference: v })} maxLength={200} />
        <button className="btn" disabled={busy || !f.qid.trim() || f.rightsReference.trim().length < 5}>{tx("ctools.save")}</button></form>
      {r ? <p className="notice ok" role="status">{tx("ctools.saved")}{" "}{r.label}</p> : null}<ErrorNote error={err} />
    </section>
  );
}

function Strings({ author }: { author: boolean }) {
  const [lang, setLang] = useState<"hi" | "te">("hi"); const [d, err, reload] = useLoad(() => get<any>(`/studio/ui-strings/${lang}`), [lang]);
  const [edit, setEdit] = useState<Record<string, string>>({}); const [only, setOnly] = useState(true); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("ctools.loading")} />;
  const rows = (d.strings as any[]).filter((s) => !only || s.status !== "APPROVED");
  return (
    <section aria-labelledby="st-h"><h2 id="st-h">{tx("ctools.interfaceTranslations")}</h2>
      <p className="small muted">{tx("ctools.menusAndButtonsATranslation")}{" "}{tx("ctools.placeholder")} {tx("ctools.exactlyAsItIs")}</p>
      <div className="row"><SelectField label={tx("ctools.language")} value={lang} onChange={(v) => { setLang(v); setEdit({}); }} options={[["hi", "हिन्दी (Hindi)"], ["te", "తెలుగు (Telugu)"]]} /><Check label={tx("ctools.onlyStringsNotYetApproved")} checked={only} onChange={setOnly} /></div>
      <p>{d.approved} {tx("ctools.of")}{" "}{d.total} {tx("ctools.approvedB")}</p>
      <ErrorNote error={aerr} />
      <div className="table-wrap"><table><caption className="visually-hidden">{tx("ctools.strings")}</caption><thead><tr><th scope="col">{tx("ctools.english")}</th><th scope="col">{tx("ctools.translation")}</th><th scope="col">{tx("ctools.status")}</th></tr></thead>
        <tbody>{rows.map((s) => <tr key={s.key}><th scope="row">{s.english}<br /><code className="small muted">{s.key}</code></th>
          <td lang={lang}>{author ? <span className="row"><input aria-label={`Translation of ${s.english}`} value={edit[s.key] ?? s.text ?? ""} onChange={(e) => setEdit({ ...edit, [s.key]: e.target.value })} style={{ minWidth: "14rem" }} />
            <button className="btn quiet" disabled={busy || !(edit[s.key] ?? "").trim()} onClick={() => act(() => put(`/studio/ui-strings/${lang}/${s.key}`, { text: edit[s.key] }))}>{tx("ctools.save")}</button></span> : s.text ?? "—"}</td>
          <td>{s.status === "MISSING" ? tx("ctools.missing") : s.status === "DRAFT" ? <>{tx("ctools.draftBy")}{" "}{s.translator} <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/studio/ui-strings/${lang}/${s.key}/approve`, {}))}>{tx("ctools.approve")}</button></> : `Approved by ${s.reviewer}`}</td></tr>)}</tbody></table></div>
    </section>
  );
}

function Sources({ canRun, canDecide }: { canRun: boolean; canDecide: boolean }) {
  const [d, err, reload] = useLoad(() => get<any>("/admin/source-checks"), []); const [run, setRun] = useState<any>(null); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what={tx("ctools.loading")} />;
  const O: Record<string, string> = { UNCHANGED: "Unchanged", CHANGED: "Changed", FIRST_HASH: "First check", FAILED: "Could not fetch" };
  return (
    <section aria-labelledby="sc-h"><h2 id="sc-h">{tx("ctools.officialSourceChecks")}</h2>
      <p className="small muted">{tx("ctools.theOfficialBulletinsAndSyllabi")}</p>
      {canRun ? <button className="btn" disabled={busy} onClick={() => act(async () => setRun(await post("/admin/sources/check", {})))}>{tx("ctools.checkAllSourcesNow")}</button> : null}
      {run ? <p className="notice" role="status">{tx("ctools.checked")}{" "}{run.checked}: {Object.entries(run.outcomes).map(([k, v]) => `${O[k] ?? k} ${v}`).join(", ")}. {run.note}</p> : null}
      <ErrorNote error={aerr} />
      <ul className="list">{d.checks.map((k: any) => <li key={k.id}><span><span className="title">{k.title}</span> <span className={"tag " + (k.outcome === "CHANGED" && !k.decision ? "bad" : k.outcome === "FAILED" ? "demo" : "neutral")}>{O[k.outcome]}</span><br />
        <span className="small muted">{when(k.checkedAt)} · <a href={k.url} target="_blank" rel="noreferrer">{tx("ctools.source")}</a>{k.detail ? ` · ${k.detail}` : ""}{k.decision ? ` · decided: ${k.decision === "REIMPORT_NEEDED" ? "re-import needed" : "no syllabus change"} by ${k.decidedBy}` : ""}</span></span>
        {k.outcome === "CHANGED" && !k.decision && canDecide ? <span className="row">
          <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/admin/source-checks/${k.id}/decision`, { decision: "NO_SYLLABUS_CHANGE" }))}>{tx("ctools.noSyllabusChange")}</button>
          <button className="btn danger" disabled={busy} onClick={() => act(() => post(`/admin/source-checks/${k.id}/decision`, { decision: "REIMPORT_NEEDED" }))}>{tx("ctools.reImportNeeded")}</button></span> : null}</li>)}</ul>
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
    <section aria-labelledby="pdf-h"><h2 id="pdf-h">{tx("ctools.importFromAPdf")}</h2>
      <p className="small muted">{tx("ctools.textIsReadFromThe")}</p>
      <div className="card">
        <div className="field"><label htmlFor="pdf-f">{tx("ctools.pdfFileUpToMb")}</label><input id="pdf-f" type="file" accept="application/pdf" onChange={(e) => setFile(e.target.files?.[0] ?? null)} /></div>
        <SelectField label={tx("ctools.whatToRead")} value={mode} onChange={setMode} options={[["questions", "Questions (draft questions and page text)"], ["text", "Page text only"]]} />
        {mode === "questions" ? <div className="row">
          <SelectField label={tx("ctools.subjectForTheDrafts")} value={subject} onChange={setSubject} options={[["PHYSICS", "Physics"], ["CHEMISTRY", "Chemistry"], ["BIOLOGY", "Biology"], ["MATHEMATICS", "Mathematics"]]} />
          <TextField label={tx("ctools.conceptCodeForTheDrafts")} value={concept} onChange={setConcept} width="16rem" /></div> : null}
        <Check label={tx("ctools.iWroteThisMaterialOr")} checked={ok} onChange={setOk} />
        <button className="btn" disabled={busy || !file || !ok} onClick={run}>{busy ? tx("ctools.reading") : tx("ctools.readThePdf")}</button>
        <ErrorNote error={err} />
      </div>
      {r ? <>
        {r.warnings?.length ? <div className="notice warn">{r.warnings.map((w: string, i: number) => <p key={i}>{w}</p>)}</div> : null}
        <p className="small muted">{r.note}</p>
        {r.questions ? <><h3>{tx("ctools.draftQuestions")}{r.questions.length})</h3>
          <ol>{r.questions.map((q: any, i: number) => <li key={i} style={{ marginBottom: ".75rem" }}>
            <div>{q.stem || <em>{tx("ctools.noText")}</em>}</div>
            {q.options?.length ? <ul className="small">{q.options.map((o: any) => <li key={o.id}><b>{o.id}.</b> {o.text}</li>)}</ul> : null}
            <div className="small">{tx("ctools.type")}{" "}{q.qtype}{q.answerKey ? ` · answer ${q.answerKey.correct ? q.answerKey.correct.join(", ") : q.answerKey.value}` : ""}</div>
            {q.needsReview?.length ? <ul className="small" style={{ color: "var(--bad)" }}>{q.needsReview.map((x: string, j: number) => <li key={j}>{x}</li>)}</ul> : <div className="small tag ok">{tx("ctools.nothingMissingFound")}</div>}
          </li>)}</ol>
          <div className="row"><button className="btn quiet" disabled={busy || !r.questions.length} onClick={preview}>{tx("ctools.checkTheDraftsWithThe")}</button>
            <button className="btn quiet" onClick={() => navigator.clipboard?.writeText(JSON.stringify(r.questions, null, 2))}>{tx("ctools.copyDraftsAsJson")}</button></div>
          <p className="small muted">{tx("ctools.toSaveDraftsFixThem")}</p>
          {pv ? <ul className="small">{pv.rows.map((x: any) => <li key={x.row}>{tx("ctools.row")}{" "}{x.row}: {x.status}{x.errors?.length ? ` — ${x.errors.join("; ")}` : ""}</li>)}</ul> : null}
        </> : null}
        <h3>{tx("ctools.pages")}</h3>
        {r.pages.map((pg: any) => <details key={pg.page}><summary>{tx("ctools.page")}{" "}{pg.page}: {pg.source === "TEXT_LAYER" ? tx("ctools.textFromThePdf") : pg.source === "OCR" ? tx("ctools.readByOcrCheckCarefully") : tx("ctools.noTextLayerNeedsOcr")} · {pg.characters} {tx("ctools.characters")}</summary><pre style={{ whiteSpace: "pre-wrap" }}>{pg.text}</pre></details>)}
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
    <section aria-labelledby="pa-h"><h2 id="pa-h">{tx("ctools.passages")}</h2>
      <p className="small muted">{tx("ctools.aPassageComprehensionDataOr")}</p>
      <SelectField label={tx("ctools.subject")} value={subject} onChange={setSubject} options={[["PHYSICS", "Physics"], ["CHEMISTRY", "Chemistry"], ["BIOLOGY", "Biology"], ["MATHEMATICS", "Mathematics"]]} />
      {author ? <div className="card">
        <TextField label={tx("ctools.title")} value={title} onChange={setTitle} maxLength={120} />
        <TextField label={tx("ctools.passageTextCharacters")} value={body} onChange={setBody} multiline maxLength={8000} />
        <button className="btn" disabled={busy || title.trim().length < 3 || body.trim().length < 40} onClick={() => act(async () => { await post("/studio/passages", { subject, title, body }); setTitle(""); setBody(""); })}>{tx("ctools.createPassage")}</button>
        <ErrorNote error={aerr} /></div> : null}
      {err ? <ErrorNote error={err} /> : !d ? <Loading /> : <>
        <p className="small muted">{d.note}</p>
        {d.passages.length === 0 ? <p className="empty">{tx("ctools.noPassagesForThisSubject")}</p> : <ul className="list">{d.passages.map((x: any) => <li key={x.id} style={{ display: "block" }}>
          <div className="title">{x.title} <code className="small">{x.id}</code></div><p className="small">{x.body}</p>
          <div className="small muted">{x.questionCount} {tx("ctools.questionSTranslations")}{" "}{x.translations ?? tx("ctools.none")}</div>
          <div className="row">
            {author ? <><button className="btn quiet" onClick={() => setTr({ id: x.id, lang: "hi", title: "", body: "" })}>{tx("ctools.translate")}</button>
              <button className="btn quiet" disabled={x.questionCount > 0} onClick={() => act(() => del(`/studio/passages/${x.id}`))}>{tx("ctools.delete")}</button></> : null}
            {reviewer ? ["hi", "te"].map((l) => (x.translations ?? "").includes(l + ":DRAFT") ? <button key={l} className="btn quiet" onClick={() => act(() => post(`/studio/passages/${x.id}/translations/${l}/approve`))}>{tx("ctools.approve")}{" "}{l === "hi" ? tx("ctools.hindi") : tx("ctools.telugu")}</button> : null) : null}
          </div>
          {tr?.id === x.id ? <div className="card">
            <SelectField label={tx("ctools.language")} value={tr!.lang} onChange={(v) => setTr({ ...tr!, lang: v })} options={[["hi", "Hindi"], ["te", "Telugu"]]} />
            <TextField label={tx("ctools.translatedTitle")} value={tr!.title} onChange={(v) => setTr({ ...tr!, title: v })} />
            <TextField label={tx("ctools.translatedPassage")} value={tr!.body} onChange={(v) => setTr({ ...tr!, body: v })} multiline />
            <div className="row"><button className="btn" disabled={busy} onClick={() => act(async () => { await put(`/studio/passages/${x.id}/translations/${tr!.lang}`, { title: tr!.title, body: tr!.body }); setTr(null); })}>{tx("ctools.saveForReview")}</button>
              <button className="btn quiet" onClick={() => setTr(null)}>{tx("ctools.cancel")}</button></div></div> : null}
        </li>)}</ul>}
      </>}
    </section>
  );
}
