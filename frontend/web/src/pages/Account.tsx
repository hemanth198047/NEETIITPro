import { useId, useState } from "react";
import { ChannelSettings, SharingSettings } from "../components/AccountExtras";
import { AiAdminCard } from "../components/Ai";
import { ApiError, get, post, put, uuid } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { Link, navigate, query } from "../router";

const when = (s?: string | null) => s ? new Date(s).toLocaleString("en-IN", { timeZone: "Asia/Kolkata", dateStyle: "medium", timeStyle: "short" }) + " IST" : "—";
function Field({ label, value, onChange, type = "text", hint, inputMode, autoComplete }: { label: string; value: string; onChange(v: string): void; type?: string; hint?: string; inputMode?: "numeric"; autoComplete?: string }) {
  const id = useId();
  return <div className="field"><label htmlFor={id}>{label}</label>{hint ? <p className="small muted" id={id + "-h"} style={{ margin: "0 0 .3rem" }}>{hint}</p> : null}
    <input id={id} type={type} value={value} inputMode={inputMode} autoComplete={autoComplete} aria-describedby={hint ? id + "-h" : undefined} onChange={(e) => onChange(e.target.value)} style={{ maxWidth: "28rem" }} /></div>;
}
/** Runs an action, shows its error, and reloads on success. */
function useAct(reload?: () => void): [(fn: () => Promise<unknown>) => Promise<boolean>, unknown, boolean] {
  const [err, setErr] = useState<unknown>(); const [busy, setBusy] = useState(false);
  const act = async (fn: () => Promise<unknown>) => { setErr(undefined); setBusy(true); try { await fn(); reload?.(); return true; } catch (x) { setErr(x); return false; } finally { setBusy(false); } };
  return [act, err, busy];
}

// ------------------------------------------------------------------ signed-out: forgot / reset password
function Plain({ title, children }: { title: string; children: React.ReactNode }) {
  return <div className="login"><div className="login-art"><h1>NEETIITPro</h1><p>Account recovery</p></div><main className="login-form" id="main"><h2 style={{ marginTop: 0 }}>{title}</h2>{children}</main></div>;
}

export function ForgotPage() {
  const [email, setEmail] = useState(""); const [msg, setMsg] = useState<string>(); const [act, err, busy] = useAct();
  const send = (e: React.FormEvent) => { e.preventDefault(); act(async () => setMsg((await post<any>("/auth/forgot", { email })).message)); };
  return (
    <Plain title="Reset your password">
      {msg ? <><p className="notice" role="status">{msg}</p>
        {location.hostname === "localhost" ? <p className="small muted">Development: no email is really sent. The message is recorded in the development outbox (<code>/api/v1/dev/outbox?to=…</code>).</p> : null}</> : (
        <form onSubmit={send}><p>Enter the email address you sign in with. If it has an account, we send a link that works for 30 minutes.</p>
          <Field label="Email" type="email" autoComplete="username" value={email} onChange={setEmail} /><ErrorNote error={err} />
          <button className="btn" disabled={busy || !email.includes("@")}>Send the link</button></form>)}
      <p><Link to="/">Back to sign in</Link></p>
    </Plain>
  );
}

/** ID-06: the link from the verification email. Public: the token itself proves the mailbox. */
export function VerifyEmailPage({ onDone }: { onDone(): void }) {
  const token = query("token") ?? ""; const [done, setDone] = useState<string>(); const [act, err, busy] = useAct(onDone);
  return (
    <Plain title="Confirm your email address">
      {done ? <><p className="notice ok" role="status">{done}</p><p><a href="/" className="btn">Continue</a></p></> : !token ? <p>This link is incomplete. Sign in and ask for a new one on your Account page.</p> : (
        <><p>Press the button to confirm that this email address belongs to you.</p>
          <button className="btn" disabled={busy} onClick={() => act(async () => setDone((await post<any>("/auth/verify-email", { token })).message))}>Confirm my email address</button>
          <ErrorNote error={err} /></>)}
    </Plain>
  );
}

function EmailVerification() {
  const [me, , reload] = useLoad(() => get<any>("/me"), []); const [msg, setMsg] = useState<string>(); const [act, err, busy] = useAct(reload);
  if (!me) return null;
  return (
    <section aria-labelledby="ev-h"><h2 id="ev-h">Email address</h2>
      <p><strong>{me.email}</strong>: {me.emailVerified ? <span className="tag ok">Confirmed</span> : <span className="tag neutral">Not confirmed yet</span>}</p>
      {me.emailVerified ? <p className="small muted">Email reminders and summaries go to this address.</p> : <>
        <p className="small">Until you confirm it, no reminder or summary is emailed to this address (password-reset links still are, and using one also confirms it).</p>
        <button className="btn quiet" disabled={busy} onClick={() => act(async () => { const r = await post<any>("/me/email/verify-request"); setMsg(r.message + (r.deliveryNote ? " " + r.deliveryNote : "")); })}>Send me a confirmation link</button>
        {msg ? <p className="notice" role="status">{msg}</p> : null}<ErrorNote error={err} /></>}
    </section>
  );
}

export function ResetPage() {
  const token = query("token") ?? ""; const [pw, setPw] = useState(""); const [pw2, setPw2] = useState(""); const [done, setDone] = useState<string>(); const [act, err, busy] = useAct();
  const save = (e: React.FormEvent) => { e.preventDefault(); act(async () => setDone((await post<any>("/auth/reset", { token, newPassword: pw })).message)); };
  return (
    <Plain title="Choose a new password">
      {done ? <><p className="notice" role="status">{done}</p><p><a href="/" className="btn">Sign in</a></p></> : !token ? <p>This link is incomplete. <Link to="/forgot">Ask for a new one</Link>.</p> : (
        <form onSubmit={save}><p>At least 10 characters, with a letter and a number. Every device signed in to your account will be signed out.</p>
          <Field label="New password" type="password" autoComplete="new-password" value={pw} onChange={setPw} />
          <Field label="Type it again" type="password" autoComplete="new-password" value={pw2} onChange={setPw2} />
          {pw2 && pw !== pw2 ? <p className="small" role="alert">The two passwords are different.</p> : null}
          <ErrorNote error={err} />
          {err instanceof ApiError && err.code === "RESET_LINK_INVALID" ? <p><Link to="/forgot">Ask for a new link</Link></p> : null}
          <button className="btn" disabled={busy || pw.length < 10 || pw !== pw2}>Save the new password</button></form>)}
    </Plain>
  );
}

// ------------------------------------------------------------------ two-step sign-in set-up (also the forced screen for privileged roles)
export function MfaSetup({ onDone, forced }: { onDone(): void; forced?: boolean }) {
  const [setup, setSetup] = useState<{ secret: string; otpauthUri: string; note: string }>(); const [code, setCode] = useState(""); const [codes, setCodes] = useState<string[]>();
  const [act, err, busy] = useAct(); const { signOut } = useAuth();
  if (codes) return (
    <section aria-labelledby="bc-h"><h2 id="bc-h">Save your backup codes</h2>
      <p>Two-step sign-in is on. Each backup code works once if you lose your phone. <strong>They are shown only now.</strong> Print them or keep them in a password manager.</p>
      <ul className="list" aria-label="Backup codes" style={{ fontFamily: "monospace", columns: 2, maxWidth: "24rem" }}>{codes.map((c) => <li key={c}>{c}</li>)}</ul>
      <button className="btn" onClick={onDone}>I have saved them</button></section>
  );
  return (
    <section aria-labelledby="mfa-h"><h2 id="mfa-h">Set up two-step sign-in</h2>
      {forced ? <p className="notice">Your role can see other people's data, so your institute requires a second sign-in step before you continue.</p> : null}
      {!setup ? <><p>You will need an authenticator app on your phone (for example Google Authenticator, Microsoft Authenticator, Authy or 1Password).</p>
        <button className="btn" disabled={busy} onClick={() => act(async () => setSetup(await post<any>("/me/mfa/setup")))}>Start</button></> : (
        <form onSubmit={(e) => { e.preventDefault(); act(async () => setCodes((await post<any>("/me/mfa/enable", { code: code.trim() })).backupCodes)); }}>
          <ol><li>In the app, choose "add account" and "enter a setup key".</li>
            <li>Account name: your email. Key: <code data-testid="mfa-secret" style={{ wordBreak: "break-all" }}>{setup.secret}</code> (time-based).</li>
            <li>Type the 6-digit code the app shows.</li></ol>
          <details><summary className="small">Setup link for apps that accept one</summary><code className="small" style={{ wordBreak: "break-all" }}>{setup.otpauthUri}</code></details>
          <Field label="6-digit code" inputMode="numeric" autoComplete="one-time-code" value={code} onChange={setCode} />
          <button className="btn" disabled={busy || code.trim().length !== 6}>Turn it on</button></form>)}
      <ErrorNote error={err} />
      {forced ? <p><button className="btn quiet" onClick={signOut}>Sign out</button></p> : null}
    </section>
  );
}

export function MfaRequiredPage({ onDone }: { onDone(): void }) {
  return <main className="page" id="main" style={{ padding: "2rem" }}><h1>One more step</h1><MfaSetup forced onDone={onDone} /></main>;
}

// ------------------------------------------------------------------ account: security and privacy
const EVENT: Record<string, string> = { EMAIL_VERIFICATION_SENT: "Email confirmation link sent", EMAIL_VERIFIED: "Email address confirmed", LOGIN: "Signed in", PASSWORD_CHANGED: "Password changed", PASSWORD_RESET: "Password reset by email link", PASSWORD_RESET_REQUESTED: "Reset link requested",
  MFA_ENABLED: "Two-step sign-in turned on", MFA_DISABLED: "Two-step sign-in turned off", MFA_FAILED: "Wrong two-step code", MFA_BACKUP_USED: "Backup code used" };
const CONSENT: [string, string][] = [["TERMS", "Terms of use"], ["PRIVACY", "Privacy notice"], ["AI_HELPERS", "Optional AI helpers may process my questions"], ["MARKETING", "Occasional news about NEETIITPro"]];
const NOTICE_VERSION = "draft-2026-10"; // used only until the platform admin publishes reviewed notices (Platform page)
const GST_STATES: [string, string][] = [["01","Jammu and Kashmir"],["02","Himachal Pradesh"],["03","Punjab"],["04","Chandigarh"],["05","Uttarakhand"],["06","Haryana"],["07","Delhi"],["08","Rajasthan"],["09","Uttar Pradesh"],["10","Bihar"],["11","Sikkim"],["12","Arunachal Pradesh"],["13","Nagaland"],["14","Manipur"],["15","Mizoram"],["16","Tripura"],["17","Meghalaya"],["18","Assam"],["19","West Bengal"],["20","Jharkhand"],["21","Odisha"],["22","Chhattisgarh"],["23","Madhya Pradesh"],["24","Gujarat"],["26","Dadra and Nagar Haveli and Daman and Diu"],["27","Maharashtra"],["29","Karnataka"],["30","Goa"],["31","Lakshadweep"],["32","Kerala"],["33","Tamil Nadu"],["34","Puducherry"],["35","Andaman and Nicobar Islands"],["36","Telangana"],["37","Andhra Pradesh"],["38","Ladakh"],["97","Other Territory"]];
/** The published version of a notice kind, or the draft placeholder before any is published. */
function useNoticeVersions() { const [n] = useLoad(() => get<any>("/legal/notices"), []); return (k: string) => n?.notices?.[k]?.version ?? NOTICE_VERSION; }

export function AccountPage() {
  const { has, signOut } = useAuth();
  const ver = useNoticeVersions();
  const [sec, secErr, reloadSec] = useLoad(() => get<any>("/me/security"), []);
  const [cons, consErr, reloadCons] = useLoad(() => get<any>("/me/consents"), []);
  const [setupOpen, setSetupOpen] = useState(false); const [off, setOff] = useState({ password: "", code: "" });
  const [act, err, busy] = useAct(() => { reloadSec(); reloadCons(); });
  const [delReason, setDelReason] = useState(""); const [delMsg, setDelMsg] = useState<string>();
  const [pending, setPending] = useState<Record<string, boolean>>({});
  const download = () => act(async () => {
    const data = await get<any>("/me/export");
    const url = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], { type: "application/json" }));
    const a = document.createElement("a"); a.href = url; a.download = "neetiitpro-my-data.json"; a.click(); setTimeout(() => URL.revokeObjectURL(url), 1000);
  });
  if (secErr || consErr) return <ErrorNote error={secErr ?? consErr} />;
  if (!sec || !cons) return <Loading what="Loading your account" />;
  return (
    <div className="page"><h1>Account, security and privacy</h1>
      <ErrorNote error={err} />
      <EmailVerification />
      {has("STUDENT") ? <SharingSettings /> : null}
      <ChannelSettings student={has("STUDENT")} />
      <section aria-labelledby="s-h"><h2 id="s-h">Two-step sign-in</h2>
        {sec.mfaEnabled ? <><p>On. Backup codes left: <strong>{sec.backupCodesLeft}</strong>.{sec.backupCodesLeft <= 3 ? " Turn it off and on again to get new codes." : ""}</p>
          {sec.mfaRequiredForYou ? <p className="small muted">Your role requires it, so it cannot be turned off.</p> : (
            <details><summary>Turn it off</summary><form onSubmit={(e) => { e.preventDefault(); act(() => post("/me/mfa/disable", off)).then((ok) => ok && setOff({ password: "", code: "" })); }}>
              <Field label="Your password" type="password" autoComplete="current-password" value={off.password} onChange={(v) => setOff({ ...off, password: v })} />
              <Field label="Current code or a backup code" value={off.code} onChange={(v) => setOff({ ...off, code: v })} />
              <button className="btn quiet" disabled={busy || !off.password || !off.code}>Turn off two-step sign-in</button></form></details>)}</>
          : setupOpen ? <MfaSetup onDone={() => { setSetupOpen(false); reloadSec(); }} />
          : <><p>Off. A code from your phone after your password makes it much harder for someone else to get in.</p><button className="btn" onClick={() => setSetupOpen(true)}>Set up two-step sign-in</button></>}
      </section>
      <section aria-labelledby="h-h"><h2 id="h-h">Recent sign-in activity</h2>
        <p>Signed in on <strong>{sec.activeSessions}</strong> device(s) or browser(s). <button className="btn quiet" disabled={busy} onClick={() => act(async () => { await post("/auth/sessions/revoke-all"); await signOut(); })}>Sign out everywhere</button></p>
        {sec.events.length === 0 ? <p className="muted">No activity recorded yet.</p> : (
          <div className="table-wrap"><table><caption className="visually-hidden">Security events, newest first</caption><thead><tr><th scope="col">When</th><th scope="col">What</th><th scope="col">From</th></tr></thead>
            <tbody>{sec.events.map((e: any, i: number) => <tr key={i}><td>{when(e.at)}</td><td>{EVENT[e.kind] ?? e.kind}{e.detail ? ` (${e.detail})` : ""}</td><td>{e.ip ?? "—"}</td></tr>)}</tbody></table></div>)}
        <p className="small muted">Something you don't recognise? Change your password now and tell your institute administrator.</p>
      </section>
      <section aria-labelledby="c-h"><h2 id="c-h">Your choices</h2>
        <p className="small muted">The notice texts are drafts awaiting legal review. Each change is recorded with the notice version and time.</p>
        <ul className="list">{CONSENT.map(([k, label]) => { const c = cons.consents[k]; const on = k in pending ? pending[k] : !!c?.granted; return (
          <li key={k}><label><input type="checkbox" checked={on} disabled={busy} onChange={(e) => { const v = e.target.checked; setPending((x) => ({ ...x, [k]: v })); // shows the choice at once; reverted if saving fails
            act(() => post("/me/consents", { kind: k, version: ver(k), granted: v })).then((ok) => { if (!ok) setPending((x) => { const y = { ...x }; delete y[k]; return y; }); }); }} /> {label}</label>
            <span className="small muted"> {c?.at ? `· ${c.granted ? "agreed" : "withdrawn"} ${when(c.at)}` : "· not answered"}</span></li>); })}</ul>
        {has("STUDENT") ? <p className="small">Parent or guardian consent: <strong>{cons.consents.GUARDIAN?.granted ? `given ${when(cons.consents.GUARDIAN.at)}` : "not recorded"}</strong>. A linked parent records it from their own account.</p> : null}
      </section>
      {has("PARENT") ? <GuardianConsent /> : null}
      <section aria-labelledby="e-h"><h2 id="e-h">Your data</h2>
        <p>Download a copy of everything linked to your account (only your own data, as a JSON file).</p>
        <button className="btn quiet" disabled={busy} onClick={download}>Download my data</button>
        <h3>Delete my account</h3>
        {delMsg ? <p className="notice" role="status">{delMsg}</p> : <>
          <p>Your institute administrator reviews the request. When approved, your learning data is erased and your account is closed. Payment records are kept as the law may require, without your name.</p>
          <Field label="Reason (optional)" value={delReason} onChange={setDelReason} />
          <button className="btn quiet" disabled={busy} onClick={() => { if (confirm("Ask your institute to delete your account and learning data? This cannot be undone once approved.")) act(async () => setDelMsg((await post<any>("/me/deletion-request", { reason: delReason })).note)); }}>Request deletion</button></>}
      </section>
    </div>
  );
}

function GuardianConsent() {
  const ver = useNoticeVersions();
  const [links, e] = useLoad(() => get<any>("/parent/links"), []); const [state, setState] = useState<Record<string, boolean>>({}); const [act, err, busy] = useAct();
  if (e) return <ErrorNote error={e} />; if (!links) return null;
  const kids = links.links.filter((l: any) => l.status === "APPROVED" && l.studentId);
  return (
    <section aria-labelledby="g-h"><h2 id="g-h">Consent for your children</h2>
      {kids.length === 0 ? <p className="muted">No approved child links yet (see Family access).</p> : <ul className="list">{kids.map((k: any) => (
        <li key={k.studentId}>{k.studentName}{" "}
          <button className="btn quiet" disabled={busy} onClick={() => act(async () => { const r = await post<any>(`/parent/children/${k.studentId}/consent`, { version: ver("GUARDIAN"), granted: true }); setState((s) => ({ ...s, [k.studentId]: r.consents.GUARDIAN.granted })); })}>I consent as parent or guardian</button>{" "}
          <button className="btn quiet" disabled={busy} onClick={() => act(async () => { const r = await post<any>(`/parent/children/${k.studentId}/consent`, { version: ver("GUARDIAN"), granted: false }); setState((s) => ({ ...s, [k.studentId]: r.consents.GUARDIAN.granted })); })}>Withdraw</button>
          {k.studentId in state ? <span className="small" role="status"> {state[k.studentId] ? "Consent recorded." : "Consent withdrawn."}</span> : null}</li>))}</ul>}
      <ErrorNote error={err} />
    </section>
  );
}

// ------------------------------------------------------------------ plans and purchases
export function BillingPage() {
  const { has } = useAuth();
  const [plans, pe] = useLoad(() => get<any>("/billing/plans"), []);
  const [ent, ee, reloadEnt] = useLoad(() => get<any>("/me/entitlement"), []);
  const [orders, oe, reloadOrders] = useLoad(() => get<any>("/billing/orders"), []);
  const [coupon, setCoupon] = useState(""); const [reason, setReason] = useState<Record<string, string>>({}); const [state, setState] = useState("");
  const [act, err, busy] = useAct(() => { reloadEnt(); reloadOrders(); });
  if (pe || ee || oe) return <ErrorNote error={pe ?? ee ?? oe} />;
  if (!plans || !ent || !orders) return <Loading what="Loading plans" />;
  const buy = (planId: string) => act(async () => {
    const r = await post<any>("/billing/checkout", { planId, idempotencyKey: uuid(), couponCode: coupon.trim() || undefined, billingState: state || undefined });
    if (r.status === "PAID") return; // a full-discount coupon needs no payment
    if (r.checkoutUrl) navigate(new URL(r.checkoutUrl, location.origin).pathname); else navigate(`/billing/sandbox/${r.orderId}`);
  });
  return (
    <div className="page"><h1>Plans</h1>
      <p className="notice"><strong>Test mode.</strong> {plans.note} Payments go to a sandbox: no money moves.</p>
      <section aria-labelledby="st-h"><h2 id="st-h">Your access</h2>
        <p>{ent.note}</p>
        {ent.enforced ? <p>{ent.entitled ? <>Active: <strong>{ent.planId}</strong> until {when(ent.endsAt)}.</> : <>The extras ({ent.paidFeatures}) need a plan.</>}</p> : null}
        {ent.trialAvailable ? <button className="btn quiet" disabled={busy} onClick={() => act(() => post("/billing/trial"))}>Start the free 14-day trial</button> : null}
      </section>
      <section aria-labelledby="p-h"><h2 id="p-h">Choose a plan</h2>
        <Field label="Coupon code (optional)" value={coupon} onChange={(v) => setCoupon(v.toUpperCase())} />
        {plans.taxMode === "REGISTERED" ? <div className="field"><label htmlFor="bill-state">Your state (for the tax invoice)</label>
          <select id="bill-state" value={state} onChange={(e) => setState(e.target.value)}><option value="">Choose your state</option>{GST_STATES.map(([c, n]) => <option key={c} value={c}>{n}</option>)}</select></div> : null}
        <ul className="list">{plans.plans.filter((p: any) => p.audience !== "FREE" && p.audience !== "INSTITUTE").map((p: any) => (
          <li key={p.id}><strong>{p.name}</strong> · {p.price}{p.description ? <span className="muted"> · {p.description}</span> : null}{" "}
            {(p.audience === "FAMILY" ? has("PARENT") : has("STUDENT")) ? <button className="btn" disabled={busy} onClick={() => buy(p.id)}>Buy</button> : <span className="small muted">({p.audience === "FAMILY" ? "for parents" : "for students"})</span>}</li>))}</ul>
        {has("PARENT") ? <p className="small muted">A family plan covers your children with approved links. Plans do not renew by themselves.</p> : null}
      </section>
      <ErrorNote error={err} />
      <section aria-labelledby="o-h"><h2 id="o-h">Orders and receipts</h2>
        {orders.orders.length === 0 ? <p className="muted">No orders yet.</p> : <div className="table-wrap"><table><caption className="visually-hidden">Your orders</caption>
          <thead><tr><th scope="col">Date</th><th scope="col">Plan</th><th scope="col">Amount</th><th scope="col">Status</th><th scope="col">Receipt</th><th scope="col">Refund</th></tr></thead>
          <tbody>{orders.orders.map((o: any) => (
            <tr key={o.orderId}><td>{when(o.createdAt)}</td><td>{o.planId}</td><td>{o.amount}</td><td>{o.status}</td>
              <td>{o.invoiceNumber ? <>{o.documentKind === "TAX_INVOICE" ? "Tax invoice " : "Receipt "}{o.invoiceNumber}<br /><span className="small muted">{o.taxNote}</span>
                {o.tax ? <><br /><span className="small">Taxable ₹{(o.tax.taxableMinor / 100).toFixed(2)}{o.tax.igstMinor ? ` · IGST ₹${(o.tax.igstMinor / 100).toFixed(2)}` : ` · CGST ₹${(o.tax.cgstMinor / 100).toFixed(2)} · SGST ₹${(o.tax.sgstMinor / 100).toFixed(2)}`} ({o.tax.ratePercent}%, SAC {o.tax.sacCode}) · Place of supply {o.tax.placeOfSupply} · {o.tax.supplier?.legalName}, GSTIN {o.tax.supplier?.gstin}</span></> : null}
                {o.creditNote ? <><br /><span className="small">Credit note {o.creditNote}</span></> : null}</> : "—"}</td>
              <td>{o.refundStatus ? o.refundStatus : o.status === "PAID" && o.amountMinor > 0 && new Date(o.refundableUntil) > new Date() ? (
                <form onSubmit={(e) => { e.preventDefault(); act(() => post(`/billing/orders/${o.orderId}/refund-request`, { reason: reason[o.orderId] ?? "" })); }}>
                  <label className="small">Reason <input value={reason[o.orderId] ?? ""} onChange={(e) => setReason({ ...reason, [o.orderId]: e.target.value })} /></label>{" "}
                  <button className="btn quiet" disabled={busy || (reason[o.orderId] ?? "").trim().length < 5}>Ask for a refund</button></form>) : o.status === "CREATED" ? <Link to={`/billing/sandbox/${o.orderId}`}>Finish payment</Link> : "—"}</td></tr>))}</tbody></table></div>}
      </section>
    </div>
  );
}

/** Stands in for a payment provider's hosted page in development. Each button sends a signed webhook, which is the only thing that can mark an order paid. */
export function SandboxCheckoutPage({ orderId }: { orderId: string }) {
  const [orders, e] = useLoad(() => get<any>("/billing/orders"), [orderId]); const [result, setResult] = useState<string>(); const [act, err, busy] = useAct();
  if (e) return <ErrorNote error={e} />; if (!orders) return <Loading />;
  const o = orders.orders.find((x: any) => x.orderId === orderId);
  if (!o) return <div className="page"><h1>Order not found</h1><p><Link to="/billing">Back to plans</Link></p></div>;
  const send = (outcome: string) => act(async () => { const r = await post<any>(`/billing/sandbox/${orderId}/${outcome}`); setResult(r.webhookResult?.outcome ?? r.sent); });
  return (
    <div className="page"><h1>Sandbox payment</h1>
      <p className="notice"><strong>This is not a real payment page.</strong> In production the payment provider shows its own page. Here you choose what the provider reports. No money moves.</p>
      <p>Order for <strong>{o.planId}</strong>: <strong>{o.amount}</strong>. Status: {o.status}.</p>
      {result ? <><p role="status">Provider reported: <strong>{result === "PAID_AND_GRANTED" ? "payment succeeded, access granted" : result === "FAILED_RECORDED" ? "payment failed" : result}</strong>.</p><p><Link to="/billing">Back to plans and receipts</Link></p></> : o.status !== "CREATED" ? <p><Link to="/billing">Back to plans</Link></p> : <>
        <button className="btn" disabled={busy} onClick={() => send("succeed")}>Simulate a successful payment</button>{" "}
        <button className="btn quiet" disabled={busy} onClick={() => send("fail")}>Simulate a failed payment</button></>}
      <ErrorNote error={err} />
    </div>
  );
}

// ------------------------------------------------------------------ institute admin: billing and privacy
export function AdminBillingPage() {
  const [sum, se, reloadSum] = useLoad(() => get<any>("/admin/billing/summary"), []);
  const [coupons, ce, reloadC] = useLoad(() => get<any>("/admin/billing/coupons"), []);
  const [refunds, re, reloadR] = useLoad(() => get<any>("/admin/billing/refunds"), []);
  const [priv, pe, reloadP] = useLoad(() => get<any>("/admin/privacy/requests"), []);
  const [act, err, busy] = useAct(() => { reloadSum(); reloadC(); reloadR(); reloadP(); });
  const [cp, setCp] = useState({ code: "", percentOff: "", maxRedemptions: "" }); const [sch, setSch] = useState({ studentEmail: "", months: "12", reason: "" }); const [msg, setMsg] = useState<string>();
  if (se || ce || re || pe) return <ErrorNote error={se ?? ce ?? re ?? pe} />;
  if (!sum || !coupons || !refunds || !priv) return <Loading what="Loading billing" />;
  return (
    <div className="page"><h1>Billing and privacy requests</h1>
      <p className="notice">Payment provider: <strong>{sum.provider}</strong>{sum.realPayments ? "" : " (sandbox, no real payments)"}. Prices are placeholders and tax is not configured.</p>
      <ErrorNote error={err} />{msg ? <p role="status" className="notice">{msg}</p> : null}
      <section aria-labelledby="sum-h"><h2 id="sum-h">Summary</h2><p className="small muted">{sum.note}</p>
        <div className="stats">
          <div className="stat"><strong>{sum.ordersPaid}</strong> paid orders</div><div className="stat"><strong>{sum.ordersRefunded}</strong> refunded</div>
          <div className="stat"><strong>₹{(sum.revenueMinor / 100).toLocaleString("en-IN")}</strong> collected</div><div className="stat"><strong>{sum.payingSubscriptions}</strong> paying</div>
          <div className="stat"><strong>{sum.trialsRunning}</strong> trials</div><div className="stat"><strong>{sum.scholarshipsRunning}</strong> scholarships</div></div>
        <p><label><input type="checkbox" checked={sum.enforced} disabled={busy} onChange={(e) => act(() => put("/admin/billing/enforcement", { enforced: e.target.checked }))} /> Limit the paid extras (offline downloads, AI tutor) to people with a plan</label></p>
        <p className="small muted">Lessons, practice, tests, doubts and classes are never limited.</p>
      </section>
      <section aria-labelledby="rf-h"><h2 id="rf-h">Refund requests</h2>
        {refunds.refunds.length === 0 ? <p className="muted">None.</p> : <ul className="list">{refunds.refunds.map((r: any) => (
          <li key={r.refundId}><strong>{r.requestedBy}</strong> · {r.planId} · ₹{(r.amountMinor / 100).toLocaleString("en-IN")} · {r.status}<br /><span className="small">“{r.reason}”</span>
            {r.status === "REQUESTED" ? <> <button className="btn" disabled={busy} onClick={() => act(() => post(`/admin/billing/refunds/${r.refundId}/decide`, { approve: true }))}>Approve refund</button>{" "}
              <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/admin/billing/refunds/${r.refundId}/decide`, { approve: false }))}>Reject</button></> : null}</li>))}</ul>}
      </section>
      <section aria-labelledby="cp-h"><h2 id="cp-h">Coupons</h2>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/admin/billing/coupons", { code: cp.code, percentOff: Number(cp.percentOff), maxRedemptions: cp.maxRedemptions ? Number(cp.maxRedemptions) : undefined }); setCp({ code: "", percentOff: "", maxRedemptions: "" }); }); }}>
          <Field label="Code" hint="3-32 capital letters, digits, - or _" value={cp.code} onChange={(v) => setCp({ ...cp, code: v.toUpperCase() })} />
          <Field label="Percent off (1-100)" inputMode="numeric" value={cp.percentOff} onChange={(v) => setCp({ ...cp, percentOff: v })} />
          <Field label="Maximum uses (optional)" inputMode="numeric" value={cp.maxRedemptions} onChange={(v) => setCp({ ...cp, maxRedemptions: v })} />
          <button className="btn quiet" disabled={busy || !cp.code || !cp.percentOff}>Create coupon</button></form>
        {coupons.coupons.length ? <ul className="list">{coupons.coupons.map((c: any) => <li key={c.code}><code>{c.code}</code> · {c.percentOff != null ? `${c.percentOff}% off` : `₹${c.amountOffMinor / 100} off`} · used {c.redeemed}{c.maxRedemptions ? ` of ${c.maxRedemptions}` : ""}</li>)}</ul> : null}
      </section>
      <section aria-labelledby="sc-h"><h2 id="sc-h">Scholarships</h2><p className="small muted">Free access for a student in your institute. The reason is recorded in the audit log.</p>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => { const r = await post<any>("/admin/billing/scholarships", { ...sch, months: Number(sch.months) }); setMsg(`Scholarship granted until ${when(r.endsAt)}.`); setSch({ studentEmail: "", months: "12", reason: "" }); }); }}>
          <Field label="Student email" type="email" value={sch.studentEmail} onChange={(v) => setSch({ ...sch, studentEmail: v })} />
          <Field label="Months (1-24)" inputMode="numeric" value={sch.months} onChange={(v) => setSch({ ...sch, months: v })} />
          <Field label="Reason" value={sch.reason} onChange={(v) => setSch({ ...sch, reason: v })} />
          <button className="btn quiet" disabled={busy || !sch.studentEmail || sch.reason.trim().length < 5}>Grant scholarship</button></form>
      </section>
      <BirthDates />
      <section aria-labelledby="pr-h"><h2 id="pr-h">Account deletion requests</h2>
        <p className="small muted">Approving erases the person's learning data and closes the account. For a minor, confirm with the parent or guardian first. Administrator accounts cannot be erased here.</p>
        {priv.requests.length === 0 ? <p className="muted">None.</p> : <ul className="list">{priv.requests.map((r: any) => (
          <li key={r.requestId}><strong>{r.person}</strong> · {when(r.requestedAt)} · {r.status}{r.reason ? <><br /><span className="small">“{r.reason}”</span></> : null}
            {r.status === "REQUESTED" ? <> <button className="btn" disabled={busy} onClick={() => { if (confirm(`Erase ${r.person}'s learning data and close the account? This cannot be undone.`)) act(() => post(`/admin/privacy/requests/${r.requestId}/decide`, { approve: true })); }}>Approve and erase</button>{" "}
              <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/admin/privacy/requests/${r.requestId}/decide`, { approve: false }))}>Reject</button></> : null}</li>))}</ul>}
      </section>
    </div>
  );
}

/** Platform administrator: tax set-up, real prices, legal notices, and the retention job (it runs across every institute). */
export function PlatformPage() {
  const [res, setRes] = useState<any>(); const [act, err, busy] = useAct();
  return (
    <div className="page"><h1>Platform</h1>
      <AiAdminCard />
      <TaxSettings />
      <PlanPrices />
      <LegalNotices />
      <section aria-labelledby="rt-h"><h2 id="rt-h">Data retention</h2>
        <p>Deletes expired sessions, old reset links, cached AI replies, old outbox messages and old security events across every institute. The periods are placeholders until the privacy review confirms them.</p>
        <button className="btn" disabled={busy} onClick={() => act(async () => setRes(await post<any>("/admin/retention/run")))}>Run the retention job now</button>
        <ErrorNote error={err} />
        {res ? <ul className="list" role="status">{Object.entries(res.deleted).map(([k, v]) => <li key={k}>{k}: {String(v)}</li>)}</ul> : null}
      </section>
    </div>
  );
}

function TaxSettings() {
  const [tax, e, reload] = useLoad(() => get<any>("/admin/tax"), []); const [act, err, busy] = useAct(reload); const [f, setF] = useState<any>(null); const [ok, setOk] = useState(false);
  if (e) return <ErrorNote error={e} />; if (!tax) return <Loading what="Loading tax settings" />;
  const form = f ?? { mode: tax.mode === "NOT_CONFIGURED" ? "REGISTERED" : tax.mode, legalName: tax.legalName ?? "", address: tax.address ?? "", gstin: tax.gstin ?? "", sacCode: tax.sacCode ?? "", ratePercent: tax.ratePercent == null ? "" : String(tax.ratePercent) };
  const set = (k: string, v: string) => setF({ ...form, [k]: v });
  return (
    <section aria-labelledby="tax-h"><h2 id="tax-h">Tax (GST)</h2>
      <p className="notice">Current: <strong>{tax.mode === "NOT_CONFIGURED" ? "not configured: nothing can be sold outside development" : tax.mode === "NOT_REGISTERED" ? "not GST-registered (receipts without GST)" : `registered, GSTIN ${tax.gstin}, ${tax.ratePercent}% , SAC ${tax.sacCode}, ${tax.state}`}</strong>. {tax.note}</p>
      <form onSubmit={(e) => { e.preventDefault(); setOk(false); act(async () => { await put("/admin/tax", { ...form, confirm: true }); setF(null); setOk(true); }); }}>
        <fieldset><legend>Registration</legend>
          <label><input type="radio" name="taxmode" checked={form.mode === "REGISTERED"} onChange={() => set("mode", "REGISTERED")} /> Registered under GST (tax invoices)</label><br />
          <label><input type="radio" name="taxmode" checked={form.mode === "NOT_REGISTERED"} onChange={() => set("mode", "NOT_REGISTERED")} /> Not registered (receipts without GST)</label></fieldset>
        {form.mode === "REGISTERED" ? <>
          <Field label="Legal name of the business" value={form.legalName} onChange={(v) => set("legalName", v)} />
          <Field label="Registered address" value={form.address} onChange={(v) => set("address", v)} />
          <Field label="GSTIN" hint="15 characters; the state is taken from the first two digits" value={form.gstin} onChange={(v) => set("gstin", v.toUpperCase())} />
          <Field label="SAC code" hint="6 digits starting with 99, as advised by your chartered accountant" inputMode="numeric" value={form.sacCode} onChange={(v) => set("sacCode", v)} />
          <Field label="GST rate (%)" hint="As advised by your chartered accountant. Prices are entered including GST." value={form.ratePercent} onChange={(v) => set("ratePercent", v)} />
        </> : null}
        <ErrorNote error={err} />{ok ? <p role="status" className="notice">Saved.</p> : null}
        <button className="btn" disabled={busy}>Save, confirming these details come from our tax adviser</button>
      </form>
    </section>
  );
}

function PlanPrices() {
  const [plans, e, reload] = useLoad(() => get<any>("/admin/plans"), []); const [act, err, busy] = useAct(reload); const [price, setPrice] = useState<Record<string, string>>({});
  if (e) return <ErrorNote error={e} />; if (!plans) return <Loading what="Loading plans" />;
  return (
    <section aria-labelledby="pp-h"><h2 id="pp-h">Plan prices</h2>
      <p className="small muted">Enter the real price in rupees, including GST if you are registered. Placeholder prices are never sold outside development. Orders already placed keep their amounts.</p>
      <div className="table-wrap"><table><caption className="visually-hidden">Plans and prices</caption>
        <thead><tr><th scope="col">Plan</th><th scope="col">Current price</th><th scope="col">Status</th><th scope="col">New price (₹)</th></tr></thead>
        <tbody>{plans.plans.filter((p: any) => p.audience !== "FREE").map((p: any) => (
          <tr key={p.id}><td>{p.name}</td><td>₹{(p.priceMinor / 100).toLocaleString("en-IN")}</td><td>{p.priceConfirmed ? "Confirmed" : "Placeholder"}</td>
            <td><form onSubmit={(e) => { e.preventDefault(); act(() => put(`/admin/plans/${p.id}`, { priceMinor: Math.round(Number(price[p.id]) * 100), confirm: true })); }}>
              <label className="visually-hidden" htmlFor={`price-${p.id}`}>New price for {p.name} in rupees</label>
              <input id={`price-${p.id}`} inputMode="decimal" value={price[p.id] ?? ""} onChange={(e) => setPrice({ ...price, [p.id]: e.target.value })} style={{ width: "8rem" }} />{" "}
              <button className="btn quiet" disabled={busy || !(Number(price[p.id]) >= 1)}>Confirm price</button></form></td></tr>))}</tbody></table></div>
      <ErrorNote error={err} />
    </section>
  );
}

function LegalNotices() {
  const [cur, e, reload] = useLoad(() => get<any>("/legal/notices"), []); const [act, err, busy] = useAct(reload);
  const [f, setF] = useState({ kind: "TERMS", version: "", url: "https://", summary: "" }); const [reviewed, setReviewed] = useState(false);
  if (e) return <ErrorNote error={e} />; if (!cur) return <Loading what="Loading notices" />;
  return (
    <section aria-labelledby="ln-h"><h2 id="ln-h">Legal notices</h2>
      <ul className="list">{(["TERMS", "PRIVACY", "GUARDIAN"] as const).map((k) => <li key={k}>{k === "TERMS" ? "Terms of use" : k === "PRIVACY" ? "Privacy notice" : "Guardian consent notice"}: {cur.notices[k] ? <><a href={cur.notices[k].url} target="_blank" rel="noopener noreferrer">version {cur.notices[k].version}</a></> : <strong>none published (a draft placeholder is used)</strong>}</li>)}</ul>
      <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/admin/legal-notices", { ...f, legallyReviewed: reviewed }); setF({ kind: f.kind, version: "", url: "https://", summary: "" }); setReviewed(false); }); }}>
        <div className="field"><label htmlFor="ln-kind">Notice</label><select id="ln-kind" value={f.kind} onChange={(e) => setF({ ...f, kind: e.target.value })}><option value="TERMS">Terms of use</option><option value="PRIVACY">Privacy notice</option><option value="GUARDIAN">Guardian consent notice</option></select></div>
        <Field label="Version" hint="For example 2026-11. Never reused." value={f.version} onChange={(v) => setF({ ...f, version: v })} />
        <Field label="Address of the published text" value={f.url} onChange={(v) => setF({ ...f, url: v })} />
        <Field label="Short summary" value={f.summary} onChange={(v) => setF({ ...f, summary: v })} />
        <p><label><input type="checkbox" checked={reviewed} onChange={(e) => setReviewed(e.target.checked)} /> This text has been reviewed by our legal adviser</label></p>
        <p className="small muted">Publishing a new guardian notice version means minors need fresh consent from a parent or guardian.</p>
        <ErrorNote error={err} />
        <button className="btn" disabled={busy || !reviewed || !f.version || f.summary.length < 10}>Publish notice</button>
      </form>
    </section>
  );
}

/** Institute admin: record a student's date of birth. Used only to decide whether a parent's or guardian's consent is needed. */
function BirthDates() {
  const [users, e] = useLoad(() => get<any>("/admin/users"), []); const [act, err, busy] = useAct(); const [uid, setUid] = useState(""); const [dob, setDob] = useState(""); const [msg, setMsg] = useState<string>();
  if (e) return <ErrorNote error={e} />; if (!users) return null;
  const students = (users.users ?? []).filter((u: any) => (u.roles ?? []).includes("STUDENT"));
  return (
    <section aria-labelledby="dob-h"><h2 id="dob-h">Students' dates of birth</h2>
      <p className="small muted">Students under 18, and students with no date recorded, need consent from a linked parent or guardian before they can use learning features where that rule is switched on. The date is not shown to teachers.</p>
      <form onSubmit={(e) => { e.preventDefault(); setMsg(undefined); act(async () => { const r = await put<any>(`/admin/users/${uid}/date-of-birth`, { dateOfBirth: dob || null }); setMsg(r.dateOfBirthRecorded ? (r.adult ? "Recorded: adult, no guardian consent needed." : "Recorded: under 18, guardian consent needed.") : "Date of birth cleared."); }); }}>
        <div className="field"><label htmlFor="dob-student">Student</label><select id="dob-student" value={uid} onChange={(e) => setUid(e.target.value)}><option value="">Choose a student</option>{students.map((u: any) => <option key={u.id} value={u.id}>{u.name} ({u.email})</option>)}</select></div>
        <div className="field"><label htmlFor="dob-date">Date of birth</label><input id="dob-date" type="date" value={dob} onChange={(e) => setDob(e.target.value)} /></div>
        <ErrorNote error={err} />{msg ? <p role="status" className="notice">{msg}</p> : null}
        <button className="btn quiet" disabled={busy || !uid}>{dob ? "Save date of birth" : "Clear date of birth"}</button>
      </form>
    </section>
  );
}

/** Shown instead of the app to a student who needs a parent's or guardian's consent first. */
export function GuardianNeededPage() {
  const { signOut } = useAuth(); const [links, e, reload] = useLoad(() => get<any>("/me/parent-links"), []); const [act, err, busy] = useAct(reload);
  const pending = (links?.links ?? []).filter((l: any) => l.status === "PENDING");
  return (
    <main className="page" id="main" style={{ padding: "2rem", maxWidth: "44rem" }}>
      <h1>A parent or guardian needs to agree first</h1>
      <p>Because you are under 18 (or your date of birth has not been recorded by your institute), a parent or guardian must give consent before you use NEETIITPro.</p>
      <ol><li>Your parent or guardian signs in with their own parent account and asks to link to you (Family access).</li>
        <li>You approve their request below.</li>
        <li>They open <strong>Account and privacy</strong> and give consent for you.</li></ol>
      <p className="small muted">If you are 18 or older, ask your institute administrator to record your date of birth.</p>
      {e ? <ErrorNote error={e} /> : !links ? <Loading /> : pending.length === 0 ? <p className="empty">No link request from a parent yet.</p> :
        <ul className="list">{pending.map((l: any) => <li key={l.id}>{l.parentName ?? l.parentEmail ?? "A parent"} asks to link to your account{" "}
          <button className="btn" disabled={busy} onClick={() => act(() => post(`/me/parent-links/${l.id}/decision`, { approve: true }))}>Approve</button>{" "}
          <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/me/parent-links/${l.id}/decision`, { approve: false }))}>Decline</button></li>)}</ul>}
      <ErrorNote error={err} />
      <p><button className="btn quiet" onClick={() => location.reload()}>I have consent now: check again</button>{" "}<button className="btn quiet" onClick={signOut}>Sign out</button></p>
    </main>
  );
}
