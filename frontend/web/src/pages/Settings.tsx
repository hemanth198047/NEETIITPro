import { useEffect, useMemo, useState } from "react";
import { Bot, CheckCircle2, CircleAlert, ExternalLink, KeyRound, RefreshCw, RotateCcw, Save, Sparkles, Zap } from "lucide-react";
import { ApiError, get, post, put } from "../api";
import { useI18n, Key } from "../i18n";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { Tabs } from "../components/kit";
import { AiAdminCard } from "../components/Ai";

interface SettingRow { key: string; group: string; type: "TEXT" | "SECRET" | "BOOL" | "INT" | "CHOICE" | "URL"; label: string; help: string; live: boolean; options?: string[]; min?: number; max?: number; value?: string; isSet?: boolean; source: "page" | "file" | "default" }
interface ProviderRow { id: string; label: string; free: boolean; keyUrl: string; note: string; keySet: boolean }
interface Data { groups: string[]; settings: SettingRow[]; fileOnly: { key: string; isSet: boolean; value?: string }[]; ai: { status: any; providers: ProviderRow[] }; startupProblem: string | null; restartNeeded: string[] }
interface Model { id: string; name: string; free: boolean; vision: boolean; context?: number }

const GROUP_LABEL: Record<string, Key> = { ai: "set.gAi", security: "set.gSecurity", email: "set.gEmail", push: "set.gPush", payments: "set.gPayments", classes: "set.gClasses", jobs: "set.gJobs", file: "set.gFile" };
const BLOCKED: Record<string, Key> = { PLATFORM_DISABLED: "set.blockedOff", NO_PROVIDER: "set.blockedNoProvider", EVAL_GATE_NOT_PASSED: "set.blockedEval" };
const errText = (e: unknown) => (e instanceof ApiError ? e.message : String(e));

export function SettingsPage() {
  const { t } = useI18n();
  const [data, error, reload] = useLoad(() => get<Data>("/admin/settings"), []);
  const [tab, setTab] = useState("ai");
  if (error) return <div className="page"><ErrorNote error={error} /></div>;
  if (!data) return <Loading what={t("common.loading")} />;
  const tabs: [string, string][] = [...data.groups.map((g) => [g, t(GROUP_LABEL[g] ?? "set.gAi")] as [string, string]), ["file", t("set.gFile")]];
  return (
    <div className="page">
      <div className="page-head"><div><h1>{t("nav.settings")}</h1><p className="lede">{t("set.lede")}</p></div></div>
      {data.startupProblem ? <div className="notice bad" role="alert"><p>{data.startupProblem}</p></div> : null}
      {data.restartNeeded.length ? <div className="notice warn"><p><RefreshCw aria-hidden style={{ width: "1rem", verticalAlign: "-3px" }} /> {t("set.restartNeeded", { list: data.restartNeeded.join(", ") })}</p></div> : null}
      <Tabs label={t("nav.settings")} tabs={tabs} value={tab} onChange={setTab} />
      {tab === "ai" ? <AiSettings data={data} onSaved={reload} />
        : tab === "file" ? <FileOnly data={data} />
        : <GroupForm key={tab} rows={data.settings.filter((s) => s.group === tab)} onSaved={reload} />}
    </div>
  );
}

// ------------------------------------------------------------------ AI services
function AiSettings({ data, onSaved }: { data: Data; onSaved(): void }) {
  const { t } = useI18n();
  const val = (k: string) => data.settings.find((s) => s.key === k)?.value ?? "";
  const status = data.ai.status;
  const current = val("AI_PROVIDER");
  const [provider, setProvider] = useState<string>(data.ai.providers.some((p) => p.id === current) ? current : "openrouter");
  const [enabled, setEnabled] = useState(val("AI_ENABLED") === "true");
  const [key, setKey] = useState(""); const [base, setBase] = useState(val("AI_BASE_URL"));
  const [models, setModels] = useState<Model[] | null>(null); const [model, setModel] = useState(provider === current ? val("AI_MODEL") : "");
  const [freeOnly, setFreeOnly] = useState(true);
  const [busy, setBusy] = useState(""); const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);
  const p = data.ai.providers.find((x) => x.id === provider)!;
  const canList = provider === "openrouter" || p.keySet || key.trim() !== "";

  const load = async (prov = provider) => {
    setBusy("models"); setMsg(null);
    try {
      const r = await post<{ models: Model[]; defaultModel?: string; freeCount: number }>("/admin/settings/ai/models", { provider: prov, apiKey: key.trim() || undefined, baseUrl: prov === "custom" ? base : undefined });
      setModels(r.models);
      setFreeOnly(r.freeCount > 0 && data.ai.providers.find((x) => x.id === prov)!.free);
      setModel((m) => (m && r.models.some((x) => x.id === m) ? m : r.defaultModel ?? r.models[0]?.id ?? ""));
    } catch (e) { setModels(null); setMsg({ ok: false, text: errText(e) }); }
    setBusy("");
  };
  useEffect(() => { setModels(null); setMsg(null); setModel(provider === current ? val("AI_MODEL") : ""); setKey(""); if (provider === "openrouter" || data.ai.providers.find((x) => x.id === provider)?.keySet) load(provider); /* eslint-disable-next-line */ }, [provider]);

  const shown = useMemo(() => (models ?? []).filter((m) => !freeOnly || m.free), [models, freeOnly]);
  const chosen = models?.find((m) => m.id === model);

  const test = async () => {
    setBusy("test"); setMsg(null);
    try { const r = await post<any>("/admin/settings/ai/test", { provider, model, apiKey: key.trim() || undefined, baseUrl: provider === "custom" ? base : undefined });
      setMsg(r.ok ? { ok: true, text: t("set.testOk", { ms: r.ms, reply: r.reply || "…" }) } : { ok: false, text: t("set.testFail", { error: r.error }) }); }
    catch (e) { setMsg({ ok: false, text: errText(e) }); }
    setBusy("");
  };
  const save = async () => {
    setBusy("save"); setMsg(null);
    const values: Record<string, string | null> = { AI_ENABLED: String(enabled), AI_PROVIDER: provider, AI_MODEL: model };
    if (key.trim()) values["AI_KEY_" + provider.toUpperCase()] = key.trim();
    if (provider === "custom") values.AI_BASE_URL = base.trim();
    if (chosen) values.AI_VISION = String(chosen.vision);
    if (p.free && chosen?.free !== false) { values.AI_COST_IN_PER_1K_MICROS = "0"; values.AI_COST_OUT_PER_1K_MICROS = "0"; }
    try { const r = await put<any>("/admin/settings", { values }); setKey(""); setMsg({ ok: true, text: t("set.aiSaved", { running: r.ai.running }) }); onSaved(); }
    catch (e) { setMsg({ ok: false, text: errText(e) }); }
    setBusy("");
  };

  return (
    <div className="grid">
      <section className="panel ai-status" aria-labelledby="ai-now">
        <div className="panel-head"><h2 id="ai-now"><Bot aria-hidden style={{ width: "1.2rem", verticalAlign: "-3px" }} /> {t("set.aiNow")}</h2>
          <span className={"tag " + (status.blockedBecause ? "warn" : "ok")}>{status.blockedBecause ? t("set.aiNotRunning") : t("set.aiRunning")}</span></div>
        <p className="small" style={{ margin: 0 }}>{status.running === "none" ? t("set.aiNoService") : t("set.aiService", { name: status.running })}{status.blockedBecause ? " " + t(BLOCKED[status.blockedBecause] ?? "set.blockedOff") : ""}</p>
        <label className="opt" style={{ marginTop: "1rem", maxWidth: "34rem" }}><input type="checkbox" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} /><span>{t("set.aiEnable")}</span></label>
        <p className="hint-text">{t("set.aiPrivacy")}</p>
      </section>

      <section aria-labelledby="ai-pick"><h2 id="ai-pick">{t("set.aiChoose")}</h2>
        <div className="provider-grid" role="radiogroup" aria-labelledby="ai-pick">
          {data.ai.providers.map((x) => (
            <button key={x.id} type="button" role="radio" aria-checked={provider === x.id} className="provider" onClick={() => setProvider(x.id)}>
              <span className="row" style={{ justifyContent: "space-between", width: "100%" }}><b>{x.label}</b><span className={"tag " + (x.free ? "ok" : "neutral")}>{x.free ? t("set.free") : t("set.paid")}</span></span>
              <span className="small muted">{x.note}</span>
              {x.keySet ? <span className="tag info"><KeyRound aria-hidden style={{ width: ".85rem" }} />{t("set.keySaved")}</span> : null}
              {current === x.id ? <span className="tag ok"><CheckCircle2 aria-hidden style={{ width: ".85rem" }} />{t("set.inUse")}</span> : null}
            </button>))}
        </div>
      </section>

      <section className="panel" aria-labelledby="ai-cfg">
        <h2 id="ai-cfg">{p.label}</h2>
        {provider === "custom" ? <div className="field"><label htmlFor="ai-base">{t("set.baseUrl")}</label><input id="ai-base" type="url" value={base} onChange={(e) => setBase(e.target.value)} placeholder="https://…/v1" /></div> : null}
        <div className="field"><label htmlFor="ai-key">{t("set.apiKey")}</label>
          <input id="ai-key" type="password" autoComplete="off" value={key} onChange={(e) => setKey(e.target.value)} placeholder={p.keySet ? t("set.keyKeep") : provider === "openrouter" ? t("set.keyNeededToAnswer") : ""} />
          {p.keyUrl ? <p className="hint-text"><a href={p.keyUrl} target="_blank" rel="noopener noreferrer">{p.free ? t("set.getFreeKey") : t("set.getKey")} <ExternalLink aria-hidden style={{ width: ".85rem", verticalAlign: "-2px" }} /></a> {t("set.keyStored")}</p> : null}
        </div>
        <div className="row" style={{ marginBottom: "1rem" }}><button type="button" className="btn quiet" disabled={!canList || busy !== ""} onClick={() => load()}><RefreshCw aria-hidden />{busy === "models" ? t("set.loading") : t("set.loadModels")}</button>
          {models ? <span className="small muted">{t("set.modelCount", { n: models.length, free: models.filter((m) => m.free).length })}</span> : null}</div>
        {models ? (
          <>
            {models.some((m) => m.free) && models.some((m) => !m.free) ? <label className="opt" style={{ maxWidth: "24rem" }}><input type="checkbox" checked={freeOnly} onChange={(e) => setFreeOnly(e.target.checked)} /><span>{t("set.freeOnly")}</span></label> : null}
            <div className="field"><label htmlFor="ai-model">{t("set.model")}</label>
              <select id="ai-model" value={model} onChange={(e) => setModel(e.target.value)} style={{ maxWidth: "40rem" }}>
                {shown.map((m) => <option key={m.id} value={m.id}>{m.name !== m.id ? `${m.name} (${m.id})` : m.id}{m.free ? ` · ${t("set.free")}` : ""}{m.vision ? ` · ${t("set.readsPhotos")}` : ""}</option>)}
                {model && !shown.some((m) => m.id === model) ? <option value={model}>{model}</option> : null}
              </select>
              <p className="hint-text">{t("set.modelHint")}</p></div>
          </>
        ) : model ? <p className="small">{t("set.modelChosen", { model })}</p> : null}
        {msg ? <div className={"notice " + (msg.ok ? "ok" : "bad")} role="status"><p>{msg.ok ? <CheckCircle2 aria-hidden style={{ width: "1rem", verticalAlign: "-3px" }} /> : <CircleAlert aria-hidden style={{ width: "1rem", verticalAlign: "-3px" }} />} {msg.text}</p></div> : null}
        <div className="row">
          <button type="button" className="btn quiet" disabled={!model || busy !== "" || (!p.keySet && !key.trim())} onClick={test}><Zap aria-hidden />{busy === "test" ? t("set.testing") : t("set.test")}</button>
          <button type="button" className="btn" disabled={!model || busy !== "" || (!p.keySet && !key.trim()) || (provider === "custom" && !base.trim())} onClick={save}><Save aria-hidden />{busy === "save" ? t("set.saving") : t("set.saveAi")}</button>
        </div>
      </section>

      <details className="check"><summary>{t("set.aiAdvanced")}</summary>
        <GroupForm rows={data.settings.filter((s) => s.group === "ai" && ["AI_TIMEOUT_MS", "AI_COST_IN_PER_1K_MICROS", "AI_COST_OUT_PER_1K_MICROS", "AI_EVAL_REPORT", "AI_API_KEY"].includes(s.key))} onSaved={onSaved} />
      </details>
      <section><h2><Sparkles aria-hidden style={{ width: "1.1rem", verticalAlign: "-2px" }} /> {t("set.aiHelpers")}</h2><AiAdminCard /></section>
    </div>
  );
}

// ------------------------------------------------------------------ any other group: a plain form
function GroupForm({ rows, onSaved }: { rows: SettingRow[]; onSaved(): void }) {
  const { t } = useI18n();
  const [draft, setDraft] = useState<Record<string, string | null>>({});
  const [busy, setBusy] = useState(false); const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);
  const changed = Object.keys(draft).length > 0;
  const setV = (k: string, v: string | null) => setDraft((d) => ({ ...d, [k]: v }));
  const save = async () => {
    setBusy(true); setMsg(null);
    try { const r = await put<any>("/admin/settings", { values: draft }); setDraft({}); setMsg({ ok: true, text: r.restartNeeded.length ? t("set.savedRestart") : t("set.saved") }); onSaved(); }
    catch (e) { setMsg({ ok: false, text: errText(e) }); }
    setBusy(false);
  };
  const SRC: Record<string, [string, Key]> = { page: ["info", "set.srcPage"], file: ["neutral", "set.srcFile"], default: ["neutral", "set.srcDefault"] };
  return (
    <div className="panel">
      <div className="settings-form">
        {rows.map((s) => {
          const id = "set-" + s.key; const v = s.key in draft ? draft[s.key] : s.value ?? "";
          return (
            <div className="setting" key={s.key}>
              <div className="setting-head"><label htmlFor={id}>{s.label}</label>
                <span className={"tag " + SRC[s.source][0]}>{t(SRC[s.source][1])}</span>{s.live ? <span className="tag ok">{t("set.live")}</span> : <span className="tag warn">{t("set.afterRestart")}</span>}</div>
              {s.type === "BOOL" ? <select id={id} value={v ?? ""} onChange={(e) => setV(s.key, e.target.value)}><option value="">{t("set.unset")}</option><option value="true">{t("set.yes")}</option><option value="false">{t("set.no")}</option></select>
                : s.type === "CHOICE" ? <select id={id} value={v ?? ""} onChange={(e) => setV(s.key, e.target.value)}><option value="">{t("set.unset")}</option>{s.options!.map((o) => <option key={o} value={o}>{o}</option>)}</select>
                : s.type === "SECRET" ? <input id={id} type="password" autoComplete="off" value={s.key in draft ? draft[s.key] ?? "" : ""} onChange={(e) => setV(s.key, e.target.value)} placeholder={s.isSet ? t("set.keyKeep") : ""} />
                : <input id={id} type={s.type === "INT" ? "number" : s.type === "URL" ? "url" : "text"} min={s.min} max={s.max} value={v ?? ""} onChange={(e) => setV(s.key, e.target.value)} />}
              {s.help ? <p className="hint-text">{s.help}</p> : null}
              <p className="small muted" style={{ margin: ".2rem 0 0" }}><code>{s.key}</code>{s.type === "SECRET" && s.isSet ? " · " + t("set.isSet") : ""}
                {s.source === "page" ? <> · <button type="button" className="linkish" onClick={() => setV(s.key, null)}><RotateCcw aria-hidden style={{ width: ".8rem", verticalAlign: "-1px" }} /> {t("set.backToFile")}</button></> : null}
                {s.key in draft && draft[s.key] === null ? " · " + t("set.willReset") : ""}</p>
            </div>);
        })}
      </div>
      {msg ? <div className={"notice " + (msg.ok ? "ok" : "bad")} role="status"><p>{msg.text}</p></div> : null}
      <div className="row"><button className="btn" disabled={!changed || busy} onClick={save}><Save aria-hidden />{busy ? t("set.saving") : t("set.save")}</button>
        {changed ? <button className="btn quiet" onClick={() => { setDraft({}); setMsg(null); }}>{t("set.discard")}</button> : null}</div>
    </div>
  );
}

function FileOnly({ data }: { data: Data }) {
  const { t } = useI18n();
  return (
    <div className="panel"><p className="muted" style={{ marginTop: 0 }}>{t("set.fileLede")}</p>
      <ul className="list">{data.fileOnly.map((f) => <li key={f.key}><code>{f.key}</code><span>{f.value !== undefined && f.value !== "" ? f.value : f.isSet ? <span className="tag ok">{t("set.isSet")}</span> : <span className="tag neutral">{t("set.notSet")}</span>}</span></li>)}</ul>
    </div>
  );
}
