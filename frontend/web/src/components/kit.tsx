import { useId, useState } from "react";

/** Runs an action, keeps its error for display, and reloads on success. */
export function useAct(reload?: () => void): [(fn: () => Promise<unknown>) => Promise<boolean>, unknown, boolean] {
  const [err, setErr] = useState<unknown>(); const [busy, setBusy] = useState(false);
  return [async (fn) => { setErr(undefined); setBusy(true); try { await fn(); reload?.(); return true; } catch (x) { setErr(x); return false; } finally { setBusy(false); } }, err, busy];
}

/** Accessible tab row; the caller renders the selected panel. */
export function Tabs<K extends string>({ label, tabs, value, onChange }: { label: string; tabs: [K, string][]; value: K; onChange(k: K): void }) {
  return (
    <div role="tablist" aria-label={label} className="tabs">
      {tabs.map(([k, l]) => <button key={k} role="tab" type="button" aria-selected={value === k} className={value === k ? "btn" : "btn quiet"} onClick={() => onChange(k)}>{l}</button>)}
    </div>
  );
}

export function TextField({ label, value, onChange, hint, multiline, type = "text", maxLength, required, width }: {
  label: string; value: string; onChange(v: string): void; hint?: string; multiline?: boolean; type?: string; maxLength?: number; required?: boolean; width?: string;
}) {
  const id = useId(), hid = useId();
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      {hint ? <p id={hid} className="small muted" style={{ margin: ".1rem 0 .3rem" }}>{hint}</p> : null}
      {multiline
        ? <textarea id={id} value={value} onChange={(e) => onChange(e.target.value)} rows={4} maxLength={maxLength} required={required} aria-describedby={hint ? hid : undefined} style={{ width: width ?? "100%", maxWidth: "42rem" }} />
        : <input id={id} type={type} value={value} onChange={(e) => onChange(e.target.value)} maxLength={maxLength} required={required} aria-describedby={hint ? hid : undefined} style={width ? { width } : undefined} />}
    </div>
  );
}

export function SelectField<V extends string>({ label, value, onChange, options }: { label: string; value: V; onChange(v: V): void; options: [V, string][] }) {
  const id = useId();
  return <div className="field"><label htmlFor={id}>{label}</label><select id={id} value={value} onChange={(e) => onChange(e.target.value as V)}>{options.map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></div>;
}

export function Check({ label, checked, onChange }: { label: string; checked: boolean; onChange(v: boolean): void }) {
  const id = useId();
  return <div className="field"><input id={id} type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} /> <label htmlFor={id} style={{ display: "inline" }}>{label}</label></div>;
}

export const when = (iso?: string | null) => (iso ? new Date(iso).toLocaleString("en-IN", { dateStyle: "medium", timeStyle: "short" }) : "—");
export const day = (iso?: string | null) => (iso ? new Date(iso).toLocaleDateString("en-IN", { dateStyle: "medium" }) : "—");
/** A datetime-local input value for a time some minutes from now. */
export const localInput = (minutesFromNow: number) => { const d = new Date(Date.now() + minutesFromNow * 60000); d.setSeconds(0, 0); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16); };
export const fromLocal = (v: string) => new Date(v).toISOString();
