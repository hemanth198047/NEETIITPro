import { useEffect, useId, useState } from "react";
import { ApiError, api, get, post, put, SUBJECT_NAME } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "./ui";
import { tx } from "../i18n";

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
    case "p": return <Field area label={tx("stools.paragraph")} value={b.text} onChange={(v) => u("text", v)} />;
    case "definition": return <><Field label={tx("stools.term")} value={b.term} onChange={(v) => u("term", v)} /><Field area label={tx("stools.definition")} value={b.text} onChange={(v) => u("text", v)} /></>;
    case "analogy": return <><Field area label={tx("stools.analogy")} value={b.text} onChange={(v) => u("text", v)} /><Field label={tx("stools.cautionLabel")} value={b.label ?? ""} onChange={(v) => u("label", v)} /></>;
    case "list": return <Field area label={tx("stools.itemsOnePerLine")} value={(b.items ?? []).join("\n")} onChange={(v) => u("items", v.split("\n"))} />;
    case "equation": return <><Field label={tx("stools.latex")} value={b.latex ?? ""} onChange={(v) => u("latex", v)} /><Field label={tx("stools.plainTextFormForScreen")} value={b.plain ?? ""} onChange={(v) => u("plain", v)} /><Field area label={tx("stools.assumptions")} value={b.assumptions ?? ""} onChange={(v) => u("assumptions", v)} /><p className="small muted">{tx("stools.symbolTable")}{(b.symbols ?? []).length} {tx("stools.rowsIsKeptAsIs")}</p></>;
    case "example": return <><Field label={tx("stools.title")} value={b.title} onChange={(v) => u("title", v)} /><Field area label={tx("stools.problem")} value={b.problem} onChange={(v) => u("problem", v)} /><Field area label={tx("stools.stepsOnePerLine")} value={(b.steps ?? []).join("\n")} onChange={(v) => u("steps", v.split("\n"))} /><Field label={tx("stools.answer")} value={b.answer} onChange={(v) => u("answer", v)} /></>;
    case "mistake": return <><Field area label={tx("stools.commonMistake")} value={b.mistake} onChange={(v) => u("mistake", v)} /><Field area label={tx("stools.whatToDoInstead")} value={b.fix} onChange={(v) => u("fix", v)} /></>;
    case "check": return <><Field area label={tx("stools.questionToThinkAbout")} value={b.prompt} onChange={(v) => u("prompt", v)} /><Field area label={tx("stools.answer")} value={b.answer} onChange={(v) => u("answer", v)} /></>;
    default: return <p className="small muted">“{b.type}{tx("stools.blocksAreKeptUnchangedHere")}</p>;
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
      <h3 id="ed-h">{tx("stools.editLesson")}</h3>
      <div className="row"><button className="btn quiet" onClick={() => { if (!raw) setRawText(JSON.stringify(body, null, 2)); else { try { setBody(JSON.parse(rawText)); } catch { /* keep */ } } setRaw(!raw); }}>{raw ? tx("stools.backToStructuredEditor") : tx("stools.editAsRawJson")}</button></div>
      <Field label={tx("stools.lessonTitle")} value={title} onChange={setTitle} />
      {raw ? <div className="field"><label htmlFor="rawjson">{tx("stools.lessonBodyJson")}</label><textarea id="rawjson" rows={18} value={rawText} onChange={(e) => setRawText(e.target.value)} style={{ maxWidth: "52rem", fontFamily: "ui-monospace, monospace" }} /></div> :
        (body.sections ?? []).map((s: any, si: number) => (
          <fieldset key={s.id} style={{ border: "1px solid var(--rule)", borderRadius: 6, margin: "0 0 1rem", padding: ".75rem 1rem" }}>
            <legend>{tx("stools.section")}{" "}{s.title}</legend>
            {s.blocks.map((b: Block, bi: number) => (
              <div key={bi} style={{ borderBottom: "1px solid var(--grid)", marginBottom: ".5rem" }}>
                <div className="row small"><strong>{tx("stools.block")}{" "}{bi + 1}: {b.type}</strong>
                  <button className="btn quiet" onClick={() => move(si, bi, -1)} disabled={bi === 0} aria-label={`Move block ${bi + 1} up`}>{tx("stools.up")}</button>
                  <button className="btn quiet" onClick={() => move(si, bi, 1)} disabled={bi === s.blocks.length - 1} aria-label={`Move block ${bi + 1} down`}>{tx("stools.down")}</button>
                  <button className="btn quiet" onClick={() => del(si, bi)} aria-label={`Delete block ${bi + 1}`}>{tx("stools.delete")}</button></div>
                <BlockEditor b={b} set={(nb) => setBlock(si, bi, nb)} />
              </div>
            ))}
            <div className="row"><label htmlFor={`add-${si}`} className="visually-hidden">{tx("stools.blockTypeToAdd")}</label>
              <select id={`add-${si}`} defaultValue="p" onChange={(e) => (e.currentTarget.dataset.t = e.target.value)} style={{ maxWidth: "12rem" }}>{BLOCK_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}</select>
              <button className="btn quiet" onClick={(e) => { const sel = (e.currentTarget.previousElementSibling as HTMLSelectElement); add(si, sel.value); }}>{tx("stools.addBlock")}</button></div>
          </fieldset>
        ))}
      <div className="row"><button className="btn" onClick={save}>{tx("stools.saveNewVersion")}</button></div>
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
    <section aria-labelledby="ver-h"><h3 id="ver-h">{tx("stools.versionHistory")}</h3>
      <ErrorNote error={e ?? err} />
      {!v ? <Loading /> : <div className="table-wrap"><table><thead><tr><th scope="col">{tx("stools.version")}</th><th scope="col">{tx("stools.summary")}</th><th scope="col">{tx("stools.saved")}</th><th scope="col">{tx("stools.learnersSee")}</th></tr></thead>
        <tbody>{v.versions.map((x) => <tr key={x.version}><th scope="row">v{x.version}</th><td>{x.label}</td><td>{when(x.createdAt)}</td><td>{x.current ? tx("stools.yesPublished") : x.everPublishedByWorkflow ? tx("stools.noWasPublished") : tx("stools.no")}</td></tr>)}</tbody></table></div>}
      {canRevise ? <div className="row" style={{ marginTop: ".5rem" }}><button className="btn quiet" onClick={() => act(() => post(`/studio/items/${item.type}/${item.id}/revise`, { expectedRowVersion: item.rowVersion }))}>{tx("stools.startARevision")}</button><span className="small muted">{tx("stools.learnersKeepSeeingThePublished")}</span></div> : null}
      {has("CONTENT_APPROVER") && restorable.length ? (
        <div className="field" style={{ marginTop: "1rem" }}><h4 style={{ margin: "0 0 .5rem" }}>{tx("stools.rollBackToAnEarlier")}</h4>
          <label htmlFor="rb-v">{tx("stools.versionToRestore")}</label>
          <select id="rb-v" value={to} onChange={(e) => setTo(e.target.value)} style={{ maxWidth: "12rem" }}><option value="">{tx("stools.choose")}</option>{restorable.map((x) => <option key={x.version} value={x.version}>v{x.version}</option>)}</select>
          <label htmlFor="rb-r" style={{ marginTop: ".5rem" }}>{tx("stools.reasonRecordedInTheAudit")}</label>
          <textarea id="rb-r" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} style={{ maxWidth: "36rem" }} />
          <div className="row" style={{ marginTop: ".5rem" }}><button className="btn danger" disabled={!to || reason.trim().length < 10} onClick={() => act(() => post(`/studio/items/${item.type}/${item.id}/rollback`, { toVersion: Number(to), reason, expectedRowVersion: item.rowVersion }))}>{tx("stools.rollBack")}</button></div>
          <p className="hint-text">{tx("stools.studentsWhoAlreadyStartedA")}</p></div>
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
  if (item.publishedVersion == null) return <p className="small muted">{tx("stools.translationsFollowThePublishedEnglish")}</p>;
  return (
    <section aria-labelledby="tr-h"><h3 id="tr-h">{tx("stools.translations")}</h3>
      <p className="small muted">{tx("stools.aLanguageCountsAsCovered")}</p>
      <ErrorNote error={e ?? err} />
      {t && t.translations.length ? <ul className="list">{t.translations.map((x) => (
        <li key={x.language}><div><span className="title">{x.language}</span>: {x.title} <span className="small muted">({x.origin === "HUMAN" ? tx("stools.human") : tx("stools.machineAssisted")}{tx("stools.basedOnV")}{x.sourceVersion}{x.stale ? tx("stools.outOfDate") : ""})</span></div>
          <div className="row"><span className={"tag " + (x.status === "APPROVED" && !x.stale ? "ok" : "neutral")}>{x.status === "APPROVED" ? (x.stale ? tx("stools.approvedButStale") : tx("stools.approved")) : x.status === "IN_REVIEW" ? tx("stools.inReview") : tx("stools.draft")}</span>
            {x.status === "DRAFT" && has("CONTENT_AUTHOR") ? <button className="btn quiet" onClick={() => act(() => post(`/studio/lessons/${item.id}/translations/${x.language}/transition`, { to: "IN_REVIEW" }), "Submitted for review.")}>{tx("stools.submitForReview")}</button> : null}
            {x.status === "IN_REVIEW" && has("CONTENT_REVIEWER") ? <button className="btn quiet" onClick={() => act(() => post(`/studio/lessons/${item.id}/translations/${x.language}/transition`, { to: "APPROVED" }), "Approved.")}>{tx("stools.approve")}</button> : null}</div></li>))}</ul> : <p className="muted small">{tx("stools.noTranslationsYet")}</p>}
      {has("CONTENT_AUTHOR") ? (
        <div style={{ marginTop: "1rem" }}><h4 style={{ margin: "0 0 .5rem" }}>{tx("stools.addOrReplaceATranslation")}</h4>
          <div className="row"><div className="field"><label htmlFor="tl">{tx("stools.language")}</label><select id="tl" value={lang} onChange={(e) => setLang(e.target.value)}><option value="hi">{tx("stools.hindi")}</option><option value="te">{tx("stools.telugu")}</option></select></div>
            <div className="field"><label htmlFor="to">{tx("stools.origin")}</label><select id="to" value={origin} onChange={(e) => setOrigin(e.target.value)}><option value="HUMAN">{tx("stools.writtenByAHumanTranslator")}</option><option value="MACHINE_ASSISTED">{tx("stools.machineAssistedDraft")}</option></select></div></div>
          <Field label={tx("stools.translatedTitle")} value={title} onChange={setTitle} />
          <div className="field"><label htmlFor="tb">{tx("stools.translatedBodyJsonWithExactly")}</label><textarea id="tb" rows={8} value={text} onChange={(e) => setText(e.target.value)} style={{ maxWidth: "52rem", fontFamily: "ui-monospace, monospace" }} /></div>
          <div className="row"><button className="btn quiet" onClick={() => { setText(JSON.stringify(item.body ?? {}, null, 2)); setTitle(item.title ?? ""); }}>{tx("stools.startFromTheEnglishText")}</button>
            {aiOn ? <button className="btn quiet" onClick={() => act(async () => {
              const r = await post<any>("/ai/translate-draft", { kind: "LESSON", id: item.id, language: lang });
              if (!r.produced) throw new ApiError(409, r.reason ?? "NO_DRAFT", r.note);
              setTitle(r.draft.title); setText(JSON.stringify(r.draft.body, null, 2)); setOrigin("MACHINE_ASSISTED"); setAiNote([r.note, ...(r.warnings ?? [])].join(" "));
            }, "Machine draft loaded below. Check it, then save.")}>{tx("stools.machineDraftAi")}</button> : null}
            <button className="btn" disabled={!title || !text} onClick={() => act(async () => put(`/studio/lessons/${item.id}/translations/${lang}`, { title, origin, body: JSON.parse(text) }), "Saved as a draft.")}>{tx("stools.saveDraft")}</button></div>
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
      {item.type === "QUESTION" && dups && dups.length ? <div className="notice warn"><p><strong>{tx("stools.possibleDuplicates")}</strong> {dups.map((d) => `${d.id} (${Math.round(d.similarity * 100)}% similar)`).join("; ")}</p></div> : null}
      {item.rightsStatus !== "ORIGINAL" && item.rightsStatus !== "LICENSED" ? <div className="notice warn"><p>{tx("stools.rightsStatusIs")}{" "}{item.rightsStatus.replace(/_/g, " ").toLowerCase()}{tx("stools.thisItemCannotBePublished")}</p></div> : null}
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
        <div className="stat"><b>{d.awaitingReview}</b><span>{tx("stools.waitingForReview")}</span></div>
        <div className="stat"><b>{d.openFeedback}</b><span>{tx("stools.openLearnerReports")}</span></div>
        <div className="stat"><b>{d.unresolvedRights}</b><span>{tx("stools.itemsWithUnresolvedRights")}</span></div>
        <div className="stat"><b>{acad.HUMAN_REVIEWED ?? 0}</b><span>{tx("stools.humanReviewedItems")}</span></div>
        <div className="stat"><b>{acad.DEMO_REVIEW_PENDING ?? 0}</b><span>{tx("stools.demoItemsReviewPending")}</span></div>
      </div>
      <h3>{tx("stools.languageCoverageOfPublishedLessons")}</h3>
      <div className="table-wrap"><table><thead><tr><th scope="col">{tx("stools.language")}</th><th className="num" scope="col">{tx("stools.reviewedAndCurrent")}</th><th className="num" scope="col">{tx("stools.humanWritten")}</th><th className="num" scope="col">{tx("stools.machineAssistedReviewed")}</th><th className="num" scope="col">{tx("stools.inProgress")}</th><th className="num" scope="col">{tx("stools.outOfDateB")}</th><th className="num" scope="col">{tx("stools.lessons")}</th></tr></thead>
        <tbody>{d.languageCoverage.map((l: any) => <tr key={l.language}><th scope="row">{l.name}</th><td className="num">{l.approvedCurrent}</td><td className="num">{l.humanTranslated}</td><td className="num">{l.machineAssistedReviewed}</td><td className="num">{l.inProgress}</td><td className="num">{l.stale}</td><td className="num">{l.lessonsTotal}</td></tr>)}</tbody></table></div>
      <p className="small muted">{d.note}</p>
      <h3>{tx("stools.itemsByState")}</h3>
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
      <p className="lede">{tx("stools.importOnlyQuestionsYouWrote")}</p>
      <div className="row"><div className="field"><label htmlFor="imf">{tx("stools.format")}</label><select id="imf" value={format} onChange={(e) => { setFormat(e.target.value); setPrev(null); }}><option value="csv">{tx("stools.csv")}</option><option value="json">{tx("stools.json")}</option></select></div>
        {format === "csv" ? <button className="btn quiet" onClick={() => setContent((c) => c || csvTemplate)}>{tx("stools.insertCsvHeader")}</button> : null}</div>
      <div className="field"><label htmlFor="imc">{tx("stools.pasteTheFileContents")}</label><textarea id="imc" rows={9} value={content} onChange={(e) => { setContent(e.target.value); setPrev(null); }} style={{ maxWidth: "52rem", fontFamily: "ui-monospace, monospace" }} />
        <p className="hint-text">{tx("stools.csvColumns")}{" "}{csvTemplate.trim()}{tx("stools.forSeveralCorrectOptionsIn")}</p></div>
      <div className="row"><button className="btn" disabled={!content.trim()} onClick={() => run(false)}>{tx("stools.preview")}</button></div>
      <ErrorNote error={err} />
      {res ? (
        <section aria-labelledby="imr-h" style={{ marginTop: "1rem" }}>
          <h3 id="imr-h">{done ? tx("stools.importResult") : tx("stools.preview")}</h3>
          <p>{res.summary.total} {tx("stools.rows")}{" "}{res.summary.ok} {tx("stools.ready")}{" "}{res.summary.duplicateWarnings} {tx("stools.possibleDuplicatesB")}{" "}{res.summary.errors} {tx("stools.withErrors")}{done ? `; ${res.summary.created} imported` : ""}. {res.note}</p>
          <div className="table-wrap"><table><thead><tr><th scope="col">{tx("stools.row")}</th><th scope="col">{tx("stools.status")}</th><th scope="col">{tx("stools.question")}</th><th scope="col">{tx("stools.details")}</th></tr></thead>
            <tbody>{res.rows.map((r: any) => <tr key={r.row}><td>{r.row}</td><td><span className={"tag " + (r.status === "OK" ? "ok" : r.status === "ERROR" ? "bad" : "demo")}>{r.status === "OK" ? tx("stools.readyB") : r.status === "ERROR" ? tx("stools.error") : tx("stools.possibleDuplicate")}</span></td><td>{r.stem}</td>
              <td className="small">{r.errors.join("; ")}{r.duplicates?.length ? ` Similar to: ${r.duplicates.map((d: any) => d.id).join(", ")}. ` : ""}{r.createdId ? `Created ${r.createdId}. ` : ""}{r.skippedReason ?? ""}</td></tr>)}</tbody></table></div>
          {!done && res.summary.ok + res.summary.duplicateWarnings > 0 ? (
            <div style={{ marginTop: "1rem" }}><h4 style={{ margin: "0 0 .5rem" }}>{tx("stools.confirmYourRightToImport")}</h4>
              <label className="opt" style={{ maxWidth: "40rem" }}><input type="checkbox" checked={att.authorised} onChange={(e) => setAtt({ ...att, authorised: e.target.checked })} /><span>{tx("stools.iWroteThisMaterialOr")}</span></label>
              <Field label={tx("stools.sourceWhoWroteItOr")} value={att.source} onChange={(v) => setAtt({ ...att, source: v })} />
              <Field label={tx("stools.licenceOrPermissionDetails")} value={att.licenseText} onChange={(v) => setAtt({ ...att, licenseText: v })} />
              {res.summary.duplicateWarnings ? <label className="opt" style={{ maxWidth: "40rem" }}><input type="checkbox" checked={allowDup} onChange={(e) => setAllowDup(e.target.checked)} /><span>{tx("stools.alsoImportTheRowsFlagged")}</span></label> : null}
              <button className="btn" disabled={!att.authorised || att.source.trim().length < 5 || att.licenseText.trim().length < 5} onClick={() => run(true)}>{tx("stools.importAsDrafts")}</button></div>) : null}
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
    <div><p className="lede">{tx("stools.itemsWhosePermissionToPublish")}</p>
      {q.items.length === 0 ? <p className="empty">{tx("stools.noUnresolvedRightsEveryItem")}</p> : (
        <ul className="list">{q.items.map((i) => <li key={i.type + i.id}><div style={{ maxWidth: "42rem" }}><div className="title">{i.type === "QUESTION" ? tx("stools.question") : tx("stools.lesson")} {i.id}</div><div className="small muted">{tx("stools.statusB")}{" "}{i.rightsStatus.replace(/_/g, " ").toLowerCase()}{tx("stools.source")}{" "}{i.sourceNote ?? tx("stools.notRecorded")}{tx("stools.licence")}{" "}{i.licenseText}.</div></div>
          {has("CONTENT_APPROVER") ? <button className="btn quiet" onClick={() => setSel(i)}>{tx("stools.resolve")}</button> : null}</li>)}</ul>)}
      {sel ? <section aria-labelledby="rs-h" style={{ marginTop: "1rem" }}><h3 id="rs-h">{tx("stools.resolveRightsFor")}{" "}{sel.id}</h3>
        <div className="field"><label htmlFor="rs-s">{tx("stools.decision")}</label><select id="rs-s" value={status} onChange={(e) => setStatus(e.target.value)}><option value="LICENSED">{tx("stools.licensedPermissionConfirmed")}</option><option value="ORIGINAL">{tx("stools.originalWorkOfTheAuthor")}</option><option value="REJECTED">{tx("stools.rejectedCannotBeUsed")}</option><option value="UNRESOLVED">{tx("stools.stillUnresolved")}</option></select></div>
        <div className="field"><label htmlFor="rs-n">{tx("stools.howRightsWereVerified")}</label><textarea id="rs-n" rows={3} value={note} onChange={(e) => setNote(e.target.value)} style={{ maxWidth: "36rem" }} /></div>
        <div className="row"><button className="btn" disabled={note.trim().length < 10} onClick={resolve}>{tx("stools.recordDecision")}</button><button className="btn quiet" onClick={() => setSel(null)}>{tx("stools.cancel")}</button></div><ErrorNote error={err} /></section> : null}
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
    <div><p className="lede">{tx("stools.reportsFromLearnersAboutMistakes")}</p>
      <div className="field" style={{ maxWidth: "14rem" }}><label htmlFor="fs">{tx("stools.show")}</label><select id="fs" value={status} onChange={(e) => setStatus(e.target.value)}><option value="OPEN">{tx("stools.open")}</option><option value="ACKNOWLEDGED">{tx("stools.acknowledged")}</option><option value="FIXED">{tx("stools.fixed")}</option><option value="DISMISSED">{tx("stools.dismissed")}</option></select></div>
      <ErrorNote error={e ?? err} />
      {!d ? <Loading /> : d.reports.length === 0 ? <p className="empty">{tx("stools.noReportsWithThisStatus")}</p> : (
        <ul className="list">{d.reports.map((r) => (
          <li key={r.id} style={{ display: "block" }}><div className="title">{r.itemType === "LESSON" ? tx("stools.lesson") : tx("stools.question")} {r.itemId} (v{r.itemVersion}): {r.category.replace(/_/g, " ").toLowerCase()}</div>
            <p style={{ margin: ".25rem 0" }}>{r.message}</p><div className="small muted">{when(r.createdAt)}{r.resolutionNote ? `. Outcome: ${r.resolutionNote}` : ""}</div>
            {r.status === "OPEN" || r.status === "ACKNOWLEDGED" ? <div className="row" style={{ marginTop: ".5rem" }}><label htmlFor={`fn-${r.id}`} className="visually-hidden">{tx("stools.outcomeNoteForReport")}{" "}{r.id}</label><input id={`fn-${r.id}`} type="text" placeholder={tx("stools.outcomeNoteForTheReporter")} value={note[r.id] ?? ""} onChange={(e) => setNote({ ...note, [r.id]: e.target.value })} style={{ maxWidth: "24rem" }} />
              {r.status === "OPEN" ? <button className="btn quiet" onClick={() => resolve(r.id, "ACKNOWLEDGED")}>{tx("stools.acknowledge")}</button> : null}<button className="btn quiet" onClick={() => resolve(r.id, "FIXED")}>{tx("stools.markFixed")}</button><button className="btn quiet" onClick={() => resolve(r.id, "DISMISSED")}>{tx("stools.dismiss")}</button></div> : null}</li>))}</ul>)}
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
    <div><p className="lede">{tx("stools.agreedTranslationsOfTechnicalTerms")}</p>
      <div className="field" style={{ maxWidth: "14rem" }}><label htmlFor="gl">{tx("stools.language")}</label><select id="gl" value={lang} onChange={(e) => setLang(e.target.value)}><option value="hi">{tx("stools.hindi")}</option><option value="te">{tx("stools.telugu")}</option></select></div>
      <ErrorNote error={e ?? err} />
      {!g ? <Loading /> : g.terms.length === 0 ? <p className="empty">{tx("stools.noTermsYet")}</p> : <div className="table-wrap"><table><thead><tr><th scope="col">{tx("stools.english")}</th><th scope="col">{tx("stools.translation")}</th><th scope="col">{tx("stools.note")}</th><th scope="col">{tx("stools.status")}</th><th scope="col"><span className="visually-hidden">{tx("stools.actions")}</span></th></tr></thead>
        <tbody>{g.terms.map((t) => <tr key={t.id}><td>{t.termEn}</td><td>{t.termLocal}</td><td>{t.note}</td><td>{t.status === "APPROVED" ? tx("stools.approved") : tx("stools.proposed")}</td><td>{t.status === "PROPOSED" && has("CONTENT_REVIEWER") ? <button className="btn quiet" onClick={() => act(() => post(`/studio/glossary/${t.id}/approve`))}>{tx("stools.approve")}</button> : null}</td></tr>)}</tbody></table></div>}
      {has("CONTENT_AUTHOR") ? <form onSubmit={(ev) => { ev.preventDefault(); act(async () => { await post("/studio/glossary", { ...f, language: lang }); setF({ termEn: "", termLocal: "", note: "" }); }); }} style={{ marginTop: "1rem" }}>
        <h3>{tx("stools.proposeATerm")}</h3><Field label={tx("stools.englishTerm")} value={f.termEn} onChange={(v) => setF({ ...f, termEn: v })} /><Field label={tx("stools.translation")} value={f.termLocal} onChange={(v) => setF({ ...f, termLocal: v })} /><Field label={tx("stools.noteOptional")} value={f.note} onChange={(v) => setF({ ...f, note: v })} />
        <button className="btn" disabled={!f.termEn || !f.termLocal}>{tx("stools.proposeTerm")}</button></form> : null}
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
    <form onSubmit={submit} aria-labelledby="nq-h"><h2 id="nq-h">{tx("stools.newQuestion")}</h2>
      <div className="row"><div className="field"><label htmlFor="q-s">{tx("stools.subject")}</label><select id="q-s" value={f.subject} onChange={(e) => setF({ ...f, subject: e.target.value, conceptCode: "" })}>{Object.entries(SUBJECT_NAME).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></div>
        <div className="field"><label htmlFor="q-c">{tx("stools.concept")}</label><select id="q-c" value={f.conceptCode} onChange={(e) => u("conceptCode", e.target.value)}><option value="">{tx("stools.choose")}</option>{subj.map((c) => <option key={c.code} value={c.code}>{c.title} ({c.code})</option>)}</select></div>
        <div className="field"><label htmlFor="q-t">{tx("stools.type")}</label><select id="q-t" value={f.qtype} onChange={(e) => u("qtype", e.target.value)}><option value="SINGLE">{tx("stools.singleCorrectOption")}</option><option value="MULTI">{tx("stools.severalCorrectOptions")}</option><option value="NUMERIC">{tx("stools.numericalAnswer")}</option></select></div></div>
      {st?.features?.QUESTION_DRAFT ? <div className="row"><button type="button" className="btn quiet" disabled={aiBusy || !f.conceptCode} onClick={aiDraft}>{aiBusy ? tx("stools.drafting") : tx("stools.draftWithAiFromThe")}</button>
        <span className="small muted">{tx("stools.fillsTheFormFromThis")}</span></div> : null}
      {ai ? <div className={"notice " + (ai.produced ? "warn" : "")} role="status"><p>{ai.note}</p>{ai.problems?.length ? <p className="small">{tx("stools.stillNeeds")}{" "}{ai.problems.join("; ")}</p> : null}</div> : null}
      <Field area label={tx("stools.question")} value={f.stem} onChange={(v) => u("stem", v)} />
      {f.qtype === "NUMERIC" ? <div className="row"><Field label={tx("stools.correctValue")} value={f.value} onChange={(v) => u("value", v)} /><Field label={tx("stools.allowedAbsoluteError")} value={f.absTol} onChange={(v) => u("absTol", v)} /></div> : (
        <fieldset className="options"><legend>{tx("stools.optionsTickTheCorrectOne")}</legend>
          {opts.map((o, i) => <div key={o.id} className="row" style={{ alignItems: "flex-start" }}>
            <label className="opt" style={{ flex: "0 0 auto" }}><input type={f.qtype === "MULTI" ? "checkbox" : "radio"} name="correct" aria-label={`Option ${o.id} is correct`} checked={correct.includes(o.id)} onChange={() => setCorrect(f.qtype === "MULTI" ? (correct.includes(o.id) ? correct.filter((x) => x !== o.id) : [...correct, o.id]) : [o.id])} /><b>{o.id}</b></label>
            <div style={{ flex: "1 1 18rem" }}><label htmlFor={`o-${o.id}`} className="visually-hidden">{tx("stools.option")}{" "}{o.id} {tx("stools.text")}</label><input id={`o-${o.id}`} type="text" placeholder={`Option ${o.id}`} value={o.text} onChange={(e) => setOpts(opts.map((x, j) => (j === i ? { ...x, text: e.target.value } : x)))} style={{ maxWidth: "none", marginBottom: ".25rem" }} />
              {!correct.includes(o.id) ? <><label htmlFor={`w-${o.id}`} className="visually-hidden">{tx("stools.whyOption")}{" "}{o.id} {tx("stools.isWrong")}</label><input id={`w-${o.id}`} type="text" placeholder={tx("stools.whyThisOptionIsWrong")} value={o.why} onChange={(e) => setOpts(opts.map((x, j) => (j === i ? { ...x, why: e.target.value } : x)))} style={{ maxWidth: "none" }} /></> : null}</div></div>)}</fieldset>)}
      <Field label={tx("stools.firstHintOptional")} value={f.hint1} onChange={(v) => u("hint1", v)} />
      <Field area label={tx("stools.fullSolution")} value={f.solution} onChange={(v) => u("solution", v)} />
      <div className="row"><div className="field"><label htmlFor="q-d">{tx("stools.difficultyEasyToHard")}</label><input id="q-d" type="text" inputMode="numeric" value={f.difficulty} onChange={(e) => u("difficulty", e.target.value)} style={{ maxWidth: "6rem" }} /></div>
        <div className="field"><label htmlFor="q-e">{tx("stools.expectedTimeSeconds")}</label><input id="q-e" type="text" inputMode="numeric" value={f.expectedTimeSec} onChange={(e) => u("expectedTimeSec", e.target.value)} style={{ maxWidth: "6rem" }} /></div>
        <div className="field"><label htmlFor="q-l">{tx("stools.thinkingLevel")}</label><select id="q-l" value={f.cognitiveLevel} onChange={(e) => u("cognitiveLevel", e.target.value)}>{["REMEMBER", "UNDERSTAND", "APPLY", "ANALYSE", "EVALUATE", "CREATE"].map((x) => <option key={x}>{x}</option>)}</select></div></div>
      <label className="opt" style={{ maxWidth: "40rem" }}><input type="checkbox" checked={f.thirdParty} onChange={(e) => u("thirdParty", e.target.checked)} /><span>{tx("stools.thisQuestionIsNotEntirely")}</span></label>
      {f.thirdParty ? <Field area label={tx("stools.sourceAndPermission")} value={f.sourceNote} onChange={(v) => u("sourceNote", v)} /> : null}
      <button className="btn" disabled={!f.conceptCode || !f.stem || !f.solution}>{tx("stools.createDraftQuestion")}</button>
      <ErrorNote error={err} />
      {res ? <div className="notice ok" role="status"><p>{tx("stools.createdDraft")}{" "}{res.id}.{res.duplicateWarnings?.length ? ` Possible duplicates: ${res.duplicateWarnings.map((d: any) => d.id).join(", ")}.` : ""}</p></div> : null}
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
    <section aria-labelledby="pre-h"><h2 id="pre-h">{tx("stools.conceptsAndPrerequisites")}</h2>
      <p className="small muted">{tx("stools.prerequisitesDecideWhichConceptTo")}</p>
      <div className="table-wrap"><table><thead><tr><th scope="col">{tx("stools.concept")}</th><th scope="col">{tx("stools.subject")}</th><th scope="col">{tx("stools.needsFirst")}</th>{has("CONTENT_APPROVER") ? <th scope="col"><span className="visually-hidden">{tx("stools.remove")}</span></th> : null}</tr></thead>
        <tbody>{d.concepts.map((c) => <tr key={c.code}><th scope="row">{c.title}<div className="small muted">{c.code}</div></th><td>{SUBJECT_NAME[c.subject]}</td><td>{c.requires.length ? c.requires.map((r: string) => <span key={r} style={{ display: "block" }}>{title(r)}{has("CONTENT_APPROVER") ? <button className="btn quiet" style={{ minHeight: 32, padding: ".1rem .5rem", marginLeft: ".5rem" }} aria-label={`Remove prerequisite ${title(r)} from ${c.title}`} onClick={() => act(() => api("DELETE", `/studio/concepts/${c.code}/prerequisites?requires=${encodeURIComponent(r)}`))}>{tx("stools.remove")}</button> : null}</span>) : <span className="muted">{tx("stools.noneRecorded")}</span>}</td>{has("CONTENT_APPROVER") ? <td /> : null}</tr>)}</tbody></table></div>
      {has("CONTENT_APPROVER") ? <div className="row" style={{ marginTop: ".75rem", alignItems: "flex-end" }}>
        <div className="field"><label htmlFor="pc">{tx("stools.concept")}</label><select id="pc" value={code} onChange={(e) => setCode(e.target.value)}><option value="">{tx("stools.choose")}</option>{d.concepts.map((c) => <option key={c.code} value={c.code}>{c.title}</option>)}</select></div>
        <div className="field"><label htmlFor="pr">{tx("stools.needsFirst")}</label><select id="pr" value={req} onChange={(e) => setReq(e.target.value)}><option value="">{tx("stools.choose")}</option>{d.concepts.filter((c) => c.code !== code).map((c) => <option key={c.code} value={c.code}>{c.title}</option>)}</select></div>
        <button className="btn" disabled={!code || !req} onClick={() => act(async () => { await post(`/studio/concepts/${code}/prerequisites`, { requires: req }); setCode(""); setReq(""); })}>{tx("stools.addPrerequisite")}</button></div> : null}
      <ErrorNote error={err} />
    </section>
  );
}
