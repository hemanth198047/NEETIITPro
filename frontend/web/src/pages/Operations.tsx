import { useState } from "react";
import { get, post, put } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { Check, SelectField, Tabs, TextField, fromLocal, localInput, useAct, when } from "../components/kit";
import { fileToBase64 } from "../components/upload";

type Tab = "announce" | "flags" | "campus" | "keys" | "usage" | "audit" | "providers" | "weekly";
const AUD: [string, string][] = [["STUDENT", "Students"], ["PARENT", "Parents"], ["TEACHER", "Teachers"], ["INSTITUTE_ADMIN", "Institute admins"], ["CONTENT_AUTHOR", "Content authors"], ["CONTENT_REVIEWER", "Reviewers"], ["CONTENT_APPROVER", "Approvers"]];

/** Operations consoles [BIZ-01, TEN-02]: announcements, feature switches, campuses, branding, API keys, usage, audit trail and provider health. */
export function OperationsPage() {
  const { has } = useAuth(); const inst = has("INSTITUTE_ADMIN"), plat = has("PLATFORM_ADMIN");
  const tabs: [Tab, string][] = [["announce", "Announcements"], ["flags", "Feature switches"]];
  if (inst) tabs.push(["campus", "Campuses and logo"], ["keys", "API keys"], ["weekly", "Weekly summaries"]);
  if (plat) tabs.push(["providers", "Providers"]);
  tabs.push(["usage", "Usage"], ["audit", "Audit trail"]);
  const [tab, setTab] = useState<Tab>("announce");
  return (
    <div className="page"><h1>Operations</h1>
      <Tabs<Tab> label="Operations" tabs={tabs} value={tab} onChange={setTab} />
      {tab === "announce" ? <Announcements platform={plat} /> : tab === "flags" ? <Flags platform={plat} institute={inst} /> : tab === "campus" ? <Campuses /> : tab === "keys" ? <ApiKeys />
        : tab === "weekly" ? <Weekly /> : tab === "providers" ? <Providers /> : tab === "usage" ? <Usage /> : <Audit />}
    </div>
  );
}

function Announcements({ platform }: { platform: boolean }) {
  const [d, err, reload] = useLoad(() => get<any>("/admin/announcements"), []); const [act, aerr, busy] = useAct(reload);
  const [f, setF] = useState({ title: "", body: "", startsAt: localInput(0), endsAt: localInput(60 * 24 * 7), audience: ["STUDENT"] as string[] });
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  const toggle = (a: string, on: boolean) => setF({ ...f, audience: on ? [...f.audience, a] : f.audience.filter((x) => x !== a) });
  return (
    <section aria-labelledby="an"><h2 id="an">Announcements</h2>
      <p className="small muted">{platform ? "Platform announcements reach every institute." : "Shown to the chosen roles in your institute, at the top of every page, until they end or you withdraw them."}</p>
      <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/admin/announcements", { ...f, startsAt: fromLocal(f.startsAt), endsAt: fromLocal(f.endsAt) }); setF({ ...f, title: "", body: "" }); }); }}>
        <TextField label="Title" value={f.title} onChange={(v) => setF({ ...f, title: v })} maxLength={120} />
        <TextField label="Message" value={f.body} onChange={(v) => setF({ ...f, body: v })} multiline maxLength={2000} />
        <div className="row"><TextField label="Starts" type="datetime-local" value={f.startsAt} onChange={(v) => setF({ ...f, startsAt: v })} /><TextField label="Ends (at most 90 days later)" type="datetime-local" value={f.endsAt} onChange={(v) => setF({ ...f, endsAt: v })} /></div>
        <fieldset><legend>Who sees it</legend><div className="row">{AUD.map(([k, l]) => <Check key={k} label={l} checked={f.audience.includes(k)} onChange={(on) => toggle(k, on)} />)}</div></fieldset>
        <button className="btn" disabled={busy || f.title.trim().length < 3 || f.body.trim().length < 3 || f.audience.length === 0}>Publish</button>
      </form>
      <ErrorNote error={aerr} />
      <ul className="list">{d.announcements.map((a: any) => <li key={a.id}><span><span className="title">{a.title}</span><br /><span className="small muted">{a.audience.split(",").map((x: string) => AUD.find(([k]) => k === x)?.[1] ?? x).join(", ")} · {when(a.startsAt)} to {when(a.endsAt)} · by {a.by}</span></span>
        {a.withdrawn ? <span className="tag neutral">Withdrawn</span> : <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/admin/announcements/${a.id}/withdraw`, {}))}>Withdraw</button>}</li>)}</ul>
    </section>
  );
}

function Flags({ platform, institute }: { platform: boolean; institute: boolean }) {
  const [d, err, reload] = useLoad(() => get<any>("/admin/flags"), []); const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  return (
    <section aria-labelledby="fl"><h2 id="fl">Feature switches</h2>
      <p className="small muted">{platform ? "You set the default for every institute. Institutes may override it for themselves." : "Each switch follows the platform default unless you choose otherwise for your institute."}</p>
      <ErrorNote error={aerr} />
      <div className="table-wrap"><table><caption className="visually-hidden">Feature switches</caption>
        <thead><tr><th scope="col">Feature</th><th scope="col">Platform default</th>{institute ? <th scope="col">Your institute</th> : null}<th scope="col">In effect</th></tr></thead>
        <tbody>{d.flags.map((f: any) => <tr key={f.key}><th scope="row">{f.description}<br /><code className="small">{f.key}</code></th>
          <td>{platform ? <button className="btn quiet" disabled={busy} onClick={() => act(() => put(`/admin/flags/${f.key}`, { platformDefault: !f.platformDefault }))}>{f.platformDefault ? "On (switch off)" : "Off (switch on)"}</button> : f.platformDefault ? "On" : "Off"}</td>
          {institute ? <td><select aria-label={`Your institute: ${f.description}`} disabled={busy} value={f.instituteOverride === null ? "" : String(f.instituteOverride)}
            onChange={(e) => act(() => put(`/admin/flags/${f.key}`, { instituteOverride: e.target.value === "" ? null : e.target.value === "true" }))}>
            <option value="">Follow the default</option><option value="true">On</option><option value="false">Off</option></select></td> : null}
          <td><strong>{f.effective ? "On" : "Off"}</strong></td></tr>)}</tbody></table></div>
    </section>
  );
}

function Campuses() {
  const [d, err, reload] = useLoad(() => Promise.all([get<any>("/admin/campuses"), get<any>("/classes"), get<any>("/branding")]), []);
  const [f, setF] = useState({ name: "", city: "" }); const [alt, setAlt] = useState(""); const [rights, setRights] = useState("Our institute's own logo"); const [file, setFile] = useState<File | null>(null);
  const [act, aerr, busy] = useAct(reload);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  const [camps, classes, brand] = d;
  const uploadLogo = () => act(async () => {
    if (!file) return; const a = await post<any>("/studio/assets", { kind: "LOGO", contentType: file.type, dataBase64: await fileToBase64(file), altText: alt, rightsNote: rights });
    await put("/admin/branding/logo", { assetId: a.id }); setFile(null);
  });
  return (
    <>
      <section aria-labelledby="cp"><h2 id="cp">Campuses</h2>
        <form className="row" onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/admin/campuses", { name: f.name, city: f.city || null }); setF({ name: "", city: "" }); }); }}>
          <TextField label="Campus name" value={f.name} onChange={(v) => setF({ ...f, name: v })} maxLength={80} /><TextField label="City" value={f.city} onChange={(v) => setF({ ...f, city: v })} maxLength={80} />
          <button className="btn" disabled={busy || f.name.trim().length < 2}>Add campus</button></form>
        <ul className="list">{camps.campuses.map((k: any) => <li key={k.id}><span>{k.name}{k.city ? `, ${k.city}` : ""}</span><span className="small muted">{k.classes} class(es)</span></li>)}</ul>
        <h3>Which campus each class belongs to</h3>
        <ul className="list">{classes.classes.map((c: any) => <li key={c.id}><span>{c.name}</span>
          <select aria-label={`Campus for ${c.name}`} disabled={busy} value={camps.campuses.find((k: any) => k.name === c.campus)?.id ?? ""} onChange={(e) => act(() => put(`/admin/classes/${c.id}/campus`, { campusId: e.target.value || null }))}>
            <option value="">No campus</option>{camps.campuses.map((k: any) => <option key={k.id} value={k.id}>{k.name}</option>)}</select></li>)}</ul>
      </section>
      <section aria-labelledby="lg"><h2 id="lg">Logo</h2>
        {brand.logoUrl ? <p><img className="brand-logo" src={brand.logoUrl} alt={brand.logoAlt ?? ""} /> <button className="btn quiet" disabled={busy} onClick={() => act(() => put("/admin/branding/logo", { assetId: null }))}>Remove logo</button></p> : <p className="muted">No logo yet.</p>}
        <div className="field"><label htmlFor="logo">Logo file (PNG, JPEG or WebP, at most 512 KB)</label><input id="logo" type="file" accept="image/png,image/jpeg,image/webp" onChange={(e) => setFile(e.target.files?.[0] ?? null)} /></div>
        <TextField label="Describe the logo for people who cannot see it" value={alt} onChange={setAlt} maxLength={300} />
        <TextField label="Who owns it" value={rights} onChange={setRights} maxLength={300} />
        <button className="btn" disabled={busy || !file || alt.trim().length < 3 || rights.trim().length < 5} onClick={uploadLogo}>Upload and use</button>
      </section>
      <ErrorNote error={aerr} />
    </>
  );
}

function ApiKeys() {
  const [d, err, reload] = useLoad(() => get<any>("/admin/api-keys"), []); const [act, aerr, busy] = useAct(reload);
  const [name, setName] = useState(""); const [scopes, setScopes] = useState<string[]>(["roster:read"]); const [fresh, setFresh] = useState<any>(null);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  const S: [string, string][] = [["roster:read", "Classes and student names"], ["gradebook:read", "Test marks"], ["attendance:read", "Attendance"]];
  return (
    <section aria-labelledby="ak"><h2 id="ak">API keys for your own systems</h2>
      <p className="small muted">Read-only access for your student information system. Keys never include emails, phone numbers or answers. Endpoints: /api/v1/integration/roster, /gradebook and /attendance.</p>
      <form className="card" onSubmit={(e) => { e.preventDefault(); act(async () => { setFresh(await post("/admin/api-keys", { name, scopes })); setName(""); }); }}>
        <TextField label="Name (what uses it)" value={name} onChange={setName} maxLength={60} />
        <fieldset><legend>It may read</legend>{S.map(([k, l]) => <Check key={k} label={l} checked={scopes.includes(k)} onChange={(on) => setScopes(on ? [...scopes, k] : scopes.filter((x) => x !== k))} />)}</fieldset>
        <button className="btn" disabled={busy || name.trim().length < 3 || scopes.length === 0}>Create key</button></form>
      {fresh ? <div className="notice warn" role="alert"><p><strong>Copy this key now; it is not shown again.</strong></p><p><code style={{ wordBreak: "break-all" }}>{fresh.key}</code></p><p className="small">{fresh.note}</p></div> : null}
      <ErrorNote error={aerr} />
      <ul className="list">{d.keys.map((k: any) => <li key={k.id}><span><span className="title">{k.name}</span> <code className="small">{k.prefix}…</code><br /><span className="small muted">{k.scopes} · created {when(k.createdAt)} · last used {when(k.lastUsedAt)}</span></span>
        {k.revoked ? <span className="tag neutral">Revoked</span> : <button className="btn danger" disabled={busy} onClick={() => act(() => post(`/admin/api-keys/${k.id}/revoke`, {}))}>Revoke</button>}</li>)}</ul>
    </section>
  );
}

function Weekly() {
  const [r, setR] = useState<any>(null); const [act, err, busy] = useAct();
  return <section aria-labelledby="wk"><h2 id="wk">Weekly summaries for parents</h2>
    <p className="small muted">Queues one short summary for each approved parent link, limited to what each student shares. Each parent's notification settings are respected; sending twice in the same week does nothing.</p>
    <button className="btn" disabled={busy} onClick={() => act(async () => setR(await post("/admin/notifications/weekly-summaries", {})))}>Queue this week's summaries</button>
    {r ? <p className="notice ok" role="status">Queued {r.queued} summary(ies) for {r.week}.</p> : null}<ErrorNote error={err} /></section>;
}

function Providers() {
  const [d, err] = useLoad(() => get<any>("/admin/providers"), []);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  return (
    <section aria-labelledby="pv"><h2 id="pv">Providers</h2><p className="notice">{d.note}</p>
      <div className="table-wrap"><table><caption className="visually-hidden">Providers</caption><thead><tr><th scope="col">Service</th><th scope="col">Adapter</th><th scope="col">Real delivery</th><th scope="col">Last error</th></tr></thead>
        <tbody>{d.providers.map((p: any) => <tr key={p.kind}><th scope="row">{p.kind}</th><td>{p.adapter}<br /><span className="small muted">{p.note}</span></td><td>{p.realDelivery ? "Yes" : "No (development)"}</td><td className="small">{p.lastError ?? "—"}</td></tr>)}</tbody></table></div>
      <h3>Notifications in the last 7 days</h3>
      <ul className="list">{Object.entries(d.queues).map(([k, v]) => <li key={k}><span>{k.replace(":", " · ").toLowerCase()}</span><span>{String(v)}</span></li>)}</ul>
    </section>
  );
}

function Usage() {
  const [d, err] = useLoad(() => get<any>("/admin/usage"), []);
  if (err) return <ErrorNote error={err} />; if (!d) return <Loading what="Loading" />;
  return (
    <section aria-labelledby="us"><h2 id="us">Usage, last 7 days</h2><p className="small muted">{d.note}</p>
      <div className="table-wrap"><table><caption className="visually-hidden">Usage by institute</caption>
        <thead><tr><th scope="col">Institute</th><th scope="col" className="num">Active learners</th><th scope="col" className="num">Practice answers</th><th scope="col" className="num">Tests submitted</th><th scope="col" className="num">Doubts</th><th scope="col" className="num">AI requests</th><th scope="col" className="num">Accounts</th></tr></thead>
        <tbody>{d.institutes.map((i: any) => <tr key={i.institute}><th scope="row">{i.institute}</th><td className="num">{i.activeLearners7d}</td><td className="num">{i.practiceAnswers7d}</td><td className="num">{i.testsSubmitted7d}</td><td className="num">{i.doubtsOpened7d}</td><td className="num">{i.aiRequests7d}</td><td className="num">{i.accounts}</td></tr>)}</tbody></table></div>
    </section>
  );
}

function Audit() {
  const [q, setQ] = useState({ action: "", actor: "", limit: "100" }); const [applied, setApplied] = useState(q);
  const [d, err] = useLoad(() => get<any>(`/admin/audit?${new URLSearchParams(Object.fromEntries(Object.entries(applied).filter(([, v]) => v)))}`), [applied]);
  return (
    <section aria-labelledby="au"><h2 id="au">Audit trail</h2>
      <form className="row" onSubmit={(e) => { e.preventDefault(); setApplied(q); }}>
        <TextField label="Action starts with" value={q.action} onChange={(v) => setQ({ ...q, action: v })} width="12rem" />
        <TextField label="Person's email" value={q.actor} onChange={(v) => setQ({ ...q, actor: v })} width="16rem" />
        <SelectField label="Show" value={q.limit} onChange={(v) => setQ({ ...q, limit: v })} options={[["50", "50"], ["100", "100"], ["500", "500"]]} />
        <button className="btn">Filter</button></form>
      {err ? <ErrorNote error={err} /> : !d ? <Loading what="Loading" /> : <>
        <p className="small muted">Scope: {d.scope}.</p>
        <div className="table-wrap"><table><caption className="visually-hidden">Audit entries</caption><thead><tr><th scope="col">When</th><th scope="col">Who</th><th scope="col">Action</th><th scope="col">On</th><th scope="col">Details</th></tr></thead>
          <tbody>{d.entries.map((e: any) => <tr key={e.id}><td className="small">{when(e.at)}</td><td className="small">{e.actor ?? "system"}</td><td><code className="small">{e.action}</code></td><td className="small">{e.targetType} {e.targetId}</td><td className="small"><code style={{ wordBreak: "break-all" }}>{e.details ? JSON.stringify(e.details) : ""}</code></td></tr>)}</tbody></table></div></>}
    </section>
  );
}
