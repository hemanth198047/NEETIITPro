import { useId, useState } from "react";
import { ChannelSettings, SharingSettings } from "../components/AccountExtras";
import { AiAdminCard } from "../components/Ai";
import { ApiError, get, post, put, uuid } from "../api";
import { useAuth } from "../auth";
import { ErrorNote, Loading, useLoad } from "../components/ui";
import { Link, navigate, query } from "../router";
import { tx } from "../i18n";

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
  return <div className="login"><div className="login-art"><h1>NEETIITPro</h1><p>{tx("account.accountRecovery")}</p></div><main className="login-form" id="main"><h2 style={{ marginTop: 0 }}>{title}</h2>{children}</main></div>;
}

export function ForgotPage() {
  const [email, setEmail] = useState(""); const [msg, setMsg] = useState<string>(); const [act, err, busy] = useAct();
  const send = (e: React.FormEvent) => { e.preventDefault(); act(async () => setMsg((await post<any>("/auth/forgot", { email })).message)); };
  return (
    <Plain title={tx("account.resetYourPassword")}>
      {msg ? <><p className="notice" role="status">{msg}</p>
        {location.hostname === "localhost" ? <p className="small muted">{tx("account.developmentNoEmailIsReally")}<code>/api/v1/dev/outbox?to=…</code>).</p> : null}</> : (
        <form onSubmit={send}><p>{tx("account.enterTheEmailAddressYou")}</p>
          <Field label={tx("account.email")} type="email" autoComplete="username" value={email} onChange={setEmail} /><ErrorNote error={err} />
          <button className="btn" disabled={busy || !email.includes("@")}>{tx("account.sendTheLink")}</button></form>)}
      <p><Link to="/">{tx("account.backToSignIn")}</Link></p>
    </Plain>
  );
}

/** ID-06: the link from the verification email. Public: the token itself proves the mailbox. */
export function VerifyEmailPage({ onDone }: { onDone(): void }) {
  const token = query("token") ?? ""; const [done, setDone] = useState<string>(); const [act, err, busy] = useAct(onDone);
  return (
    <Plain title={tx("account.confirmYourEmailAddress")}>
      {done ? <><p className="notice ok" role="status">{done}</p><p><a href="/" className="btn">{tx("account.continue")}</a></p></> : !token ? <p>{tx("account.thisLinkIsIncompleteSign")}</p> : (
        <><p>{tx("account.pressTheButtonToConfirm")}</p>
          <button className="btn" disabled={busy} onClick={() => act(async () => setDone((await post<any>("/auth/verify-email", { token })).message))}>{tx("account.confirmMyEmailAddress")}</button>
          <ErrorNote error={err} /></>)}
    </Plain>
  );
}

function EmailVerification() {
  const [me, , reload] = useLoad(() => get<any>("/me"), []); const [msg, setMsg] = useState<string>(); const [act, err, busy] = useAct(reload);
  if (!me) return null;
  return (
    <section aria-labelledby="ev-h"><h2 id="ev-h">{tx("account.emailAddress")}</h2>
      <p><strong>{me.email}</strong>: {me.emailVerified ? <span className="tag ok">{tx("account.confirmed")}</span> : <span className="tag neutral">{tx("account.notConfirmedYet")}</span>}</p>
      {me.emailVerified ? <p className="small muted">{tx("account.emailRemindersAndSummariesGo")}</p> : <>
        <p className="small">{tx("account.untilYouConfirmItNo")}</p>
        <button className="btn quiet" disabled={busy} onClick={() => act(async () => { const r = await post<any>("/me/email/verify-request"); setMsg(r.message + (r.deliveryNote ? " " + r.deliveryNote : "")); })}>{tx("account.sendMeAConfirmationLink")}</button>
        {msg ? <p className="notice" role="status">{msg}</p> : null}<ErrorNote error={err} /></>}
    </section>
  );
}

export function ResetPage() {
  const token = query("token") ?? ""; const [pw, setPw] = useState(""); const [pw2, setPw2] = useState(""); const [done, setDone] = useState<string>(); const [act, err, busy] = useAct();
  const save = (e: React.FormEvent) => { e.preventDefault(); act(async () => setDone((await post<any>("/auth/reset", { token, newPassword: pw })).message)); };
  return (
    <Plain title={tx("account.chooseANewPassword")}>
      {done ? <><p className="notice" role="status">{done}</p><p><a href="/" className="btn">{tx("account.signIn")}</a></p></> : !token ? <p>{tx("account.thisLinkIsIncomplete")}{" "}<Link to="/forgot">{tx("account.askForANewOne")}</Link>.</p> : (
        <form onSubmit={save}><p>{tx("account.atLeastCharactersWithA")}</p>
          <Field label={tx("account.newPassword")} type="password" autoComplete="new-password" value={pw} onChange={setPw} />
          <Field label={tx("account.typeItAgain")} type="password" autoComplete="new-password" value={pw2} onChange={setPw2} />
          {pw2 && pw !== pw2 ? <p className="small" role="alert">{tx("account.theTwoPasswordsAreDifferent")}</p> : null}
          <ErrorNote error={err} />
          {err instanceof ApiError && err.code === "RESET_LINK_INVALID" ? <p><Link to="/forgot">{tx("account.askForANewLink")}</Link></p> : null}
          <button className="btn" disabled={busy || pw.length < 10 || pw !== pw2}>{tx("account.saveTheNewPassword")}</button></form>)}
    </Plain>
  );
}

// ------------------------------------------------------------------ two-step sign-in set-up (also the forced screen for privileged roles)
export function MfaSetup({ onDone, forced }: { onDone(): void; forced?: boolean }) {
  const [setup, setSetup] = useState<{ secret: string; otpauthUri: string; note: string }>(); const [code, setCode] = useState(""); const [codes, setCodes] = useState<string[]>();
  const [act, err, busy] = useAct(); const { signOut } = useAuth();
  if (codes) return (
    <section aria-labelledby="bc-h"><h2 id="bc-h">{tx("account.saveYourBackupCodes")}</h2>
      <p>{tx("account.twoStepSignInIs")}{" "}<strong>{tx("account.theyAreShownOnlyNow")}</strong> {tx("account.printThemOrKeepThem")}</p>
      <ul className="list" aria-label={tx("account.backupCodes")} style={{ fontFamily: "monospace", columns: 2, maxWidth: "24rem" }}>{codes.map((c) => <li key={c}>{c}</li>)}</ul>
      <button className="btn" onClick={onDone}>{tx("account.iHaveSavedThem")}</button></section>
  );
  return (
    <section aria-labelledby="mfa-h"><h2 id="mfa-h">{tx("account.setUpTwoStepSign")}</h2>
      {forced ? <p className="notice">{tx("account.yourRoleCanSeeOther")}</p> : null}
      {!setup ? <><p>{tx("account.youWillNeedAnAuthenticator")}</p>
        <button className="btn" disabled={busy} onClick={() => act(async () => setSetup(await post<any>("/me/mfa/setup")))}>{tx("account.start")}</button></> : (
        <form onSubmit={(e) => { e.preventDefault(); act(async () => setCodes((await post<any>("/me/mfa/enable", { code: code.trim() })).backupCodes)); }}>
          <ol><li>{tx("account.inTheAppChooseAdd")}</li>
            <li>{tx("account.accountNameYourEmailKey")}{" "}<code data-testid="mfa-secret" style={{ wordBreak: "break-all" }}>{setup.secret}</code> {tx("account.timeBased")}</li>
            <li>{tx("account.typeTheDigitCodeThe")}</li></ol>
          <details><summary className="small">{tx("account.setupLinkForAppsThat")}</summary><code className="small" style={{ wordBreak: "break-all" }}>{setup.otpauthUri}</code></details>
          <Field label={tx("account.digitCode")} inputMode="numeric" autoComplete="one-time-code" value={code} onChange={setCode} />
          <button className="btn" disabled={busy || code.trim().length !== 6}>{tx("account.turnItOn")}</button></form>)}
      <ErrorNote error={err} />
      {forced ? <p><button className="btn quiet" onClick={signOut}>{tx("account.signOut")}</button></p> : null}
    </section>
  );
}

export function MfaRequiredPage({ onDone }: { onDone(): void }) {
  return <main className="page" id="main" style={{ padding: "2rem" }}><h1>{tx("account.oneMoreStep")}</h1><MfaSetup forced onDone={onDone} /></main>;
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
  if (!sec || !cons) return <Loading what={tx("account.loadingYourAccount")} />;
  return (
    <div className="page"><h1>{tx("account.accountSecurityAndPrivacy")}</h1>
      <ErrorNote error={err} />
      <EmailVerification />
      {has("STUDENT") ? <SharingSettings /> : null}
      <ChannelSettings student={has("STUDENT")} />
      <section aria-labelledby="s-h"><h2 id="s-h">{tx("account.twoStepSignIn")}</h2>
        {sec.mfaEnabled ? <><p>{tx("account.onBackupCodesLeft")}{" "}<strong>{sec.backupCodesLeft}</strong>.{sec.backupCodesLeft <= 3 ? (" " + tx("account.turnItOffAndOn")) : ""}</p>
          {sec.mfaRequiredForYou ? <p className="small muted">{tx("account.yourRoleRequiresItSo")}</p> : (
            <details><summary>{tx("account.turnItOff")}</summary><form onSubmit={(e) => { e.preventDefault(); act(() => post("/me/mfa/disable", off)).then((ok) => ok && setOff({ password: "", code: "" })); }}>
              <Field label={tx("account.yourPassword")} type="password" autoComplete="current-password" value={off.password} onChange={(v) => setOff({ ...off, password: v })} />
              <Field label={tx("account.currentCodeOrABackup")} value={off.code} onChange={(v) => setOff({ ...off, code: v })} />
              <button className="btn quiet" disabled={busy || !off.password || !off.code}>{tx("account.turnOffTwoStepSign")}</button></form></details>)}</>
          : setupOpen ? <MfaSetup onDone={() => { setSetupOpen(false); reloadSec(); }} />
          : <><p>{tx("account.offACodeFromYour")}</p><button className="btn" onClick={() => setSetupOpen(true)}>{tx("account.setUpTwoStepSign")}</button></>}
      </section>
      <section aria-labelledby="h-h"><h2 id="h-h">{tx("account.recentSignInActivity")}</h2>
        <p>{tx("account.signedInOn")}{" "}<strong>{sec.activeSessions}</strong> {tx("account.deviceSOrBrowserS")}{" "}<button className="btn quiet" disabled={busy} onClick={() => act(async () => { await post("/auth/sessions/revoke-all"); await signOut(); })}>{tx("account.signOutEverywhere")}</button></p>
        {sec.events.length === 0 ? <p className="muted">{tx("account.noActivityRecordedYet")}</p> : (
          <div className="table-wrap"><table><caption className="visually-hidden">{tx("account.securityEventsNewestFirst")}</caption><thead><tr><th scope="col">{tx("account.when")}</th><th scope="col">{tx("account.what")}</th><th scope="col">{tx("account.from")}</th></tr></thead>
            <tbody>{sec.events.map((e: any, i: number) => <tr key={i}><td>{when(e.at)}</td><td>{EVENT[e.kind] ?? e.kind}{e.detail ? ` (${e.detail})` : ""}</td><td>{e.ip ?? "—"}</td></tr>)}</tbody></table></div>)}
        <p className="small muted">{tx("account.somethingYouDonTRecognise")}</p>
      </section>
      <section aria-labelledby="c-h"><h2 id="c-h">{tx("account.yourChoices")}</h2>
        <p className="small muted">{tx("account.theNoticeTextsAreDrafts")}</p>
        <ul className="list">{CONSENT.map(([k, label]) => { const c = cons.consents[k]; const on = k in pending ? pending[k] : !!c?.granted; return (
          <li key={k}><label><input type="checkbox" checked={on} disabled={busy} onChange={(e) => { const v = e.target.checked; setPending((x) => ({ ...x, [k]: v })); // shows the choice at once; reverted if saving fails
            act(() => post("/me/consents", { kind: k, version: ver(k), granted: v })).then((ok) => { if (!ok) setPending((x) => { const y = { ...x }; delete y[k]; return y; }); }); }} /> {label}</label>
            <span className="small muted"> {c?.at ? `· ${c.granted ? "agreed" : "withdrawn"} ${when(c.at)}` : tx("account.notAnswered")}</span></li>); })}</ul>
        {has("STUDENT") ? <p className="small">{tx("account.parentOrGuardianConsent")}{" "}<strong>{cons.consents.GUARDIAN?.granted ? `given ${when(cons.consents.GUARDIAN.at)}` : tx("account.notRecorded")}</strong>{tx("account.aLinkedParentRecordsIt")}</p> : null}
      </section>
      {has("PARENT") ? <GuardianConsent /> : null}
      <section aria-labelledby="e-h"><h2 id="e-h">{tx("account.yourData")}</h2>
        <p>{tx("account.downloadACopyOfEverything")}</p>
        <button className="btn quiet" disabled={busy} onClick={download}>{tx("account.downloadMyData")}</button>
        <h3>{tx("account.deleteMyAccount")}</h3>
        {delMsg ? <p className="notice" role="status">{delMsg}</p> : <>
          <p>{tx("account.yourInstituteAdministratorReviewsThe")}</p>
          <Field label={tx("account.reasonOptional")} value={delReason} onChange={setDelReason} />
          <button className="btn quiet" disabled={busy} onClick={() => { if (confirm("Ask your institute to delete your account and learning data? This cannot be undone once approved.")) act(async () => setDelMsg((await post<any>("/me/deletion-request", { reason: delReason })).note)); }}>{tx("account.requestDeletion")}</button></>}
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
    <section aria-labelledby="g-h"><h2 id="g-h">{tx("account.consentForYourChildren")}</h2>
      {kids.length === 0 ? <p className="muted">{tx("account.noApprovedChildLinksYet")}</p> : <ul className="list">{kids.map((k: any) => (
        <li key={k.studentId}>{k.studentName}{" "}
          <button className="btn quiet" disabled={busy} onClick={() => act(async () => { const r = await post<any>(`/parent/children/${k.studentId}/consent`, { version: ver("GUARDIAN"), granted: true }); setState((s) => ({ ...s, [k.studentId]: r.consents.GUARDIAN.granted })); })}>{tx("account.iConsentAsParentOr")}</button>{" "}
          <button className="btn quiet" disabled={busy} onClick={() => act(async () => { const r = await post<any>(`/parent/children/${k.studentId}/consent`, { version: ver("GUARDIAN"), granted: false }); setState((s) => ({ ...s, [k.studentId]: r.consents.GUARDIAN.granted })); })}>{tx("account.withdraw")}</button>
          {k.studentId in state ? <span className="small" role="status"> {state[k.studentId] ? tx("account.consentRecorded") : tx("account.consentWithdrawn")}</span> : null}</li>))}</ul>}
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
  if (!plans || !ent || !orders) return <Loading what={tx("account.loadingPlans")} />;
  const buy = (planId: string) => act(async () => {
    const r = await post<any>("/billing/checkout", { planId, idempotencyKey: uuid(), couponCode: coupon.trim() || undefined, billingState: state || undefined });
    if (r.status === "PAID") return; // a full-discount coupon needs no payment
    if (r.checkoutUrl) navigate(new URL(r.checkoutUrl, location.origin).pathname); else navigate(`/billing/sandbox/${r.orderId}`);
  });
  return (
    <div className="page"><h1>{tx("account.plans")}</h1>
      <p className="notice"><strong>{tx("account.testMode")}</strong> {plans.note} {tx("account.paymentsGoToASandbox")}</p>
      <section aria-labelledby="st-h"><h2 id="st-h">{tx("account.yourAccess")}</h2>
        <p>{ent.note}</p>
        {ent.enforced ? <p>{ent.entitled ? <>{tx("account.active")}{" "}<strong>{ent.planId}</strong> {tx("account.until")}{" "}{when(ent.endsAt)}.</> : <>{tx("account.theExtras")}{ent.paidFeatures}{tx("account.needAPlan")}</>}</p> : null}
        {ent.trialAvailable ? <button className="btn quiet" disabled={busy} onClick={() => act(() => post("/billing/trial"))}>{tx("account.startTheFreeDayTrial")}</button> : null}
      </section>
      <section aria-labelledby="p-h"><h2 id="p-h">{tx("account.chooseAPlan")}</h2>
        <Field label={tx("account.couponCodeOptional")} value={coupon} onChange={(v) => setCoupon(v.toUpperCase())} />
        {plans.taxMode === "REGISTERED" ? <div className="field"><label htmlFor="bill-state">{tx("account.yourStateForTheTax")}</label>
          <select id="bill-state" value={state} onChange={(e) => setState(e.target.value)}><option value="">{tx("account.chooseYourState")}</option>{GST_STATES.map(([c, n]) => <option key={c} value={c}>{n}</option>)}</select></div> : null}
        <ul className="list">{plans.plans.filter((p: any) => p.audience !== "FREE" && p.audience !== "INSTITUTE").map((p: any) => (
          <li key={p.id}><strong>{p.name}</strong> · {p.price}{p.description ? <span className="muted"> · {p.description}</span> : null}{" "}
            {(p.audience === "FAMILY" ? has("PARENT") : has("STUDENT")) ? <button className="btn" disabled={busy} onClick={() => buy(p.id)}>{tx("account.buy")}</button> : <span className="small muted">({p.audience === "FAMILY" ? tx("account.forParents") : tx("account.forStudents")})</span>}</li>))}</ul>
        {has("PARENT") ? <p className="small muted">{tx("account.aFamilyPlanCoversYour")}</p> : null}
      </section>
      <ErrorNote error={err} />
      <section aria-labelledby="o-h"><h2 id="o-h">{tx("account.ordersAndReceipts")}</h2>
        {orders.orders.length === 0 ? <p className="muted">{tx("account.noOrdersYet")}</p> : <div className="table-wrap"><table><caption className="visually-hidden">{tx("account.yourOrders")}</caption>
          <thead><tr><th scope="col">{tx("account.date")}</th><th scope="col">{tx("account.plan")}</th><th scope="col">{tx("account.amount")}</th><th scope="col">{tx("account.status")}</th><th scope="col">{tx("account.receipt")}</th><th scope="col">{tx("account.refund")}</th></tr></thead>
          <tbody>{orders.orders.map((o: any) => (
            <tr key={o.orderId}><td>{when(o.createdAt)}</td><td>{o.planId}</td><td>{o.amount}</td><td>{o.status}</td>
              <td>{o.invoiceNumber ? <>{o.documentKind === "TAX_INVOICE" ? (tx("account.taxInvoice") + " ") : (tx("account.receipt") + " ")}{o.invoiceNumber}<br /><span className="small muted">{o.taxNote}</span>
                {o.tax ? <><br /><span className="small">{tx("account.taxable")}{(o.tax.taxableMinor / 100).toFixed(2)}{o.tax.igstMinor ? ` · IGST ₹${(o.tax.igstMinor / 100).toFixed(2)}` : ` · CGST ₹${(o.tax.cgstMinor / 100).toFixed(2)} · SGST ₹${(o.tax.sgstMinor / 100).toFixed(2)}`} ({o.tax.ratePercent}{tx("account.sac")}{" "}{o.tax.sacCode}{tx("account.placeOfSupply")}{" "}{o.tax.placeOfSupply} · {o.tax.supplier?.legalName}{tx("account.gstin")}{" "}{o.tax.supplier?.gstin}</span></> : null}
                {o.creditNote ? <><br /><span className="small">{tx("account.creditNote")}{" "}{o.creditNote}</span></> : null}</> : "—"}</td>
              <td>{o.refundStatus ? o.refundStatus : o.status === "PAID" && o.amountMinor > 0 && new Date(o.refundableUntil) > new Date() ? (
                <form onSubmit={(e) => { e.preventDefault(); act(() => post(`/billing/orders/${o.orderId}/refund-request`, { reason: reason[o.orderId] ?? "" })); }}>
                  <label className="small">{tx("account.reason")}{" "}<input value={reason[o.orderId] ?? ""} onChange={(e) => setReason({ ...reason, [o.orderId]: e.target.value })} /></label>{" "}
                  <button className="btn quiet" disabled={busy || (reason[o.orderId] ?? "").trim().length < 5}>{tx("account.askForARefund")}</button></form>) : o.status === "CREATED" ? <Link to={`/billing/sandbox/${o.orderId}`}>{tx("account.finishPayment")}</Link> : "—"}</td></tr>))}</tbody></table></div>}
      </section>
    </div>
  );
}

/** Stands in for a payment provider's hosted page in development. Each button sends a signed webhook, which is the only thing that can mark an order paid. */
export function SandboxCheckoutPage({ orderId }: { orderId: string }) {
  const [orders, e] = useLoad(() => get<any>("/billing/orders"), [orderId]); const [result, setResult] = useState<string>(); const [act, err, busy] = useAct();
  if (e) return <ErrorNote error={e} />; if (!orders) return <Loading />;
  const o = orders.orders.find((x: any) => x.orderId === orderId);
  if (!o) return <div className="page"><h1>{tx("account.orderNotFound")}</h1><p><Link to="/billing">{tx("account.backToPlans")}</Link></p></div>;
  const send = (outcome: string) => act(async () => { const r = await post<any>(`/billing/sandbox/${orderId}/${outcome}`); setResult(r.webhookResult?.outcome ?? r.sent); });
  return (
    <div className="page"><h1>{tx("account.sandboxPayment")}</h1>
      <p className="notice"><strong>{tx("account.thisIsNotAReal")}</strong> {tx("account.inProductionThePaymentProvider")}</p>
      <p>{tx("account.orderFor")}{" "}<strong>{o.planId}</strong>: <strong>{o.amount}</strong>{tx("account.statusB")}{" "}{o.status}.</p>
      {result ? <><p role="status">{tx("account.providerReported")}{" "}<strong>{result === "PAID_AND_GRANTED" ? tx("account.paymentSucceededAccessGranted") : result === "FAILED_RECORDED" ? tx("account.paymentFailed") : result}</strong>.</p><p><Link to="/billing">{tx("account.backToPlansAndReceipts")}</Link></p></> : o.status !== "CREATED" ? <p><Link to="/billing">{tx("account.backToPlans")}</Link></p> : <>
        <button className="btn" disabled={busy} onClick={() => send("succeed")}>{tx("account.simulateASuccessfulPayment")}</button>{" "}
        <button className="btn quiet" disabled={busy} onClick={() => send("fail")}>{tx("account.simulateAFailedPayment")}</button></>}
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
  if (!sum || !coupons || !refunds || !priv) return <Loading what={tx("account.loadingBilling")} />;
  return (
    <div className="page"><h1>{tx("account.billingAndPrivacyRequests")}</h1>
      <p className="notice">{tx("account.paymentProvider")}{" "}<strong>{sum.provider}</strong>{sum.realPayments ? "" : (" " + tx("account.sandboxNoRealPayments"))}{tx("account.pricesArePlaceholdersAndTax")}</p>
      <ErrorNote error={err} />{msg ? <p role="status" className="notice">{msg}</p> : null}
      <section aria-labelledby="sum-h"><h2 id="sum-h">{tx("account.summary")}</h2><p className="small muted">{sum.note}</p>
        <div className="stats">
          <div className="stat"><strong>{sum.ordersPaid}</strong> {tx("account.paidOrders")}</div><div className="stat"><strong>{sum.ordersRefunded}</strong> {tx("account.refunded")}</div>
          <div className="stat"><strong>₹{(sum.revenueMinor / 100).toLocaleString("en-IN")}</strong> {tx("account.collected")}</div><div className="stat"><strong>{sum.payingSubscriptions}</strong> {tx("account.paying")}</div>
          <div className="stat"><strong>{sum.trialsRunning}</strong> {tx("account.trials")}</div><div className="stat"><strong>{sum.scholarshipsRunning}</strong> {tx("account.scholarships")}</div></div>
        <p><label><input type="checkbox" checked={sum.enforced} disabled={busy} onChange={(e) => act(() => put("/admin/billing/enforcement", { enforced: e.target.checked }))} /> {tx("account.limitThePaidExtrasOffline")}</label></p>
        <p className="small muted">{tx("account.lessonsPracticeTestsDoubtsAnd")}</p>
      </section>
      <section aria-labelledby="rf-h"><h2 id="rf-h">{tx("account.refundRequests")}</h2>
        {refunds.refunds.length === 0 ? <p className="muted">{tx("account.none")}</p> : <ul className="list">{refunds.refunds.map((r: any) => (
          <li key={r.refundId}><strong>{r.requestedBy}</strong> · {r.planId} · ₹{(r.amountMinor / 100).toLocaleString("en-IN")} · {r.status}<br /><span className="small">“{r.reason}”</span>
            {r.status === "REQUESTED" ? <> <button className="btn" disabled={busy} onClick={() => act(() => post(`/admin/billing/refunds/${r.refundId}/decide`, { approve: true }))}>{tx("account.approveRefund")}</button>{" "}
              <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/admin/billing/refunds/${r.refundId}/decide`, { approve: false }))}>{tx("account.reject")}</button></> : null}</li>))}</ul>}
      </section>
      <section aria-labelledby="cp-h"><h2 id="cp-h">{tx("account.coupons")}</h2>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/admin/billing/coupons", { code: cp.code, percentOff: Number(cp.percentOff), maxRedemptions: cp.maxRedemptions ? Number(cp.maxRedemptions) : undefined }); setCp({ code: "", percentOff: "", maxRedemptions: "" }); }); }}>
          <Field label={tx("account.code")} hint={tx("account.capitalLettersDigitsOr")} value={cp.code} onChange={(v) => setCp({ ...cp, code: v.toUpperCase() })} />
          <Field label={tx("account.percentOff")} inputMode="numeric" value={cp.percentOff} onChange={(v) => setCp({ ...cp, percentOff: v })} />
          <Field label={tx("account.maximumUsesOptional")} inputMode="numeric" value={cp.maxRedemptions} onChange={(v) => setCp({ ...cp, maxRedemptions: v })} />
          <button className="btn quiet" disabled={busy || !cp.code || !cp.percentOff}>{tx("account.createCoupon")}</button></form>
        {coupons.coupons.length ? <ul className="list">{coupons.coupons.map((c: any) => <li key={c.code}><code>{c.code}</code> · {c.percentOff != null ? `${c.percentOff}% off` : `₹${c.amountOffMinor / 100} off`} {tx("account.used")}{" "}{c.redeemed}{c.maxRedemptions ? ` of ${c.maxRedemptions}` : ""}</li>)}</ul> : null}
      </section>
      <section aria-labelledby="sc-h"><h2 id="sc-h">{tx("account.scholarshipsB")}</h2><p className="small muted">{tx("account.freeAccessForAStudent")}</p>
        <form onSubmit={(e) => { e.preventDefault(); act(async () => { const r = await post<any>("/admin/billing/scholarships", { ...sch, months: Number(sch.months) }); setMsg(`Scholarship granted until ${when(r.endsAt)}.`); setSch({ studentEmail: "", months: "12", reason: "" }); }); }}>
          <Field label={tx("account.studentEmail")} type="email" value={sch.studentEmail} onChange={(v) => setSch({ ...sch, studentEmail: v })} />
          <Field label={tx("account.months")} inputMode="numeric" value={sch.months} onChange={(v) => setSch({ ...sch, months: v })} />
          <Field label={tx("account.reason")} value={sch.reason} onChange={(v) => setSch({ ...sch, reason: v })} />
          <button className="btn quiet" disabled={busy || !sch.studentEmail || sch.reason.trim().length < 5}>{tx("account.grantScholarship")}</button></form>
      </section>
      <BirthDates />
      <section aria-labelledby="pr-h"><h2 id="pr-h">{tx("account.accountDeletionRequests")}</h2>
        <p className="small muted">{tx("account.approvingErasesThePersonS")}</p>
        {priv.requests.length === 0 ? <p className="muted">{tx("account.none")}</p> : <ul className="list">{priv.requests.map((r: any) => (
          <li key={r.requestId}><strong>{r.person}</strong> · {when(r.requestedAt)} · {r.status}{r.reason ? <><br /><span className="small">“{r.reason}”</span></> : null}
            {r.status === "REQUESTED" ? <> <button className="btn" disabled={busy} onClick={() => { if (confirm(`Erase ${r.person}'s learning data and close the account? This cannot be undone.`)) act(() => post(`/admin/privacy/requests/${r.requestId}/decide`, { approve: true })); }}>{tx("account.approveAndErase")}</button>{" "}
              <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/admin/privacy/requests/${r.requestId}/decide`, { approve: false }))}>{tx("account.reject")}</button></> : null}</li>))}</ul>}
      </section>
    </div>
  );
}

/** Platform administrator: tax set-up, real prices, legal notices, and the retention job (it runs across every institute). */
export function PlatformPage() {
  const [res, setRes] = useState<any>(); const [act, err, busy] = useAct();
  return (
    <div className="page"><h1>{tx("account.platform")}</h1>
      <AiAdminCard />
      <TaxSettings />
      <PlanPrices />
      <LegalNotices />
      <section aria-labelledby="rt-h"><h2 id="rt-h">{tx("account.dataRetention")}</h2>
        <p>{tx("account.deletesExpiredSessionsOldReset")}</p>
        <button className="btn" disabled={busy} onClick={() => act(async () => setRes(await post<any>("/admin/retention/run")))}>{tx("account.runTheRetentionJobNow")}</button>
        <ErrorNote error={err} />
        {res ? <ul className="list" role="status">{Object.entries(res.deleted).map(([k, v]) => <li key={k}>{k}: {String(v)}</li>)}</ul> : null}
      </section>
    </div>
  );
}

function TaxSettings() {
  const [tax, e, reload] = useLoad(() => get<any>("/admin/tax"), []); const [act, err, busy] = useAct(reload); const [f, setF] = useState<any>(null); const [ok, setOk] = useState(false);
  if (e) return <ErrorNote error={e} />; if (!tax) return <Loading what={tx("account.loadingTaxSettings")} />;
  const form = f ?? { mode: tax.mode === "NOT_CONFIGURED" ? "REGISTERED" : tax.mode, legalName: tax.legalName ?? "", address: tax.address ?? "", gstin: tax.gstin ?? "", sacCode: tax.sacCode ?? "", ratePercent: tax.ratePercent == null ? "" : String(tax.ratePercent) };
  const set = (k: string, v: string) => setF({ ...form, [k]: v });
  return (
    <section aria-labelledby="tax-h"><h2 id="tax-h">{tx("account.taxGst")}</h2>
      <p className="notice">{tx("account.current")}{" "}<strong>{tax.mode === "NOT_CONFIGURED" ? tx("account.notConfiguredNothingCanBe") : tax.mode === "NOT_REGISTERED" ? tx("account.notGstRegisteredReceiptsWithout") : `registered, GSTIN ${tax.gstin}, ${tax.ratePercent}% , SAC ${tax.sacCode}, ${tax.state}`}</strong>. {tax.note}</p>
      <form onSubmit={(e) => { e.preventDefault(); setOk(false); act(async () => { await put("/admin/tax", { ...form, confirm: true }); setF(null); setOk(true); }); }}>
        <fieldset><legend>{tx("account.registration")}</legend>
          <label><input type="radio" name="taxmode" checked={form.mode === "REGISTERED"} onChange={() => set("mode", "REGISTERED")} /> {tx("account.registeredUnderGstTaxInvoices")}</label><br />
          <label><input type="radio" name="taxmode" checked={form.mode === "NOT_REGISTERED"} onChange={() => set("mode", "NOT_REGISTERED")} /> {tx("account.notRegisteredReceiptsWithoutGst")}</label></fieldset>
        {form.mode === "REGISTERED" ? <>
          <Field label={tx("account.legalNameOfTheBusiness")} value={form.legalName} onChange={(v) => set("legalName", v)} />
          <Field label={tx("account.registeredAddress")} value={form.address} onChange={(v) => set("address", v)} />
          <Field label={tx("account.gstinB")} hint={tx("account.charactersTheStateIsTaken")} value={form.gstin} onChange={(v) => set("gstin", v.toUpperCase())} />
          <Field label={tx("account.sacCode")} hint={tx("account.digitsStartingWithAsAdvised")} inputMode="numeric" value={form.sacCode} onChange={(v) => set("sacCode", v)} />
          <Field label={tx("account.gstRate")} hint={tx("account.asAdvisedByYourChartered")} value={form.ratePercent} onChange={(v) => set("ratePercent", v)} />
        </> : null}
        <ErrorNote error={err} />{ok ? <p role="status" className="notice">{tx("account.saved")}</p> : null}
        <button className="btn" disabled={busy}>{tx("account.saveConfirmingTheseDetailsCome")}</button>
      </form>
    </section>
  );
}

function PlanPrices() {
  const [plans, e, reload] = useLoad(() => get<any>("/admin/plans"), []); const [act, err, busy] = useAct(reload); const [price, setPrice] = useState<Record<string, string>>({});
  if (e) return <ErrorNote error={e} />; if (!plans) return <Loading what={tx("account.loadingPlans")} />;
  return (
    <section aria-labelledby="pp-h"><h2 id="pp-h">{tx("account.planPrices")}</h2>
      <p className="small muted">{tx("account.enterTheRealPriceIn")}</p>
      <div className="table-wrap"><table><caption className="visually-hidden">{tx("account.plansAndPrices")}</caption>
        <thead><tr><th scope="col">{tx("account.plan")}</th><th scope="col">{tx("account.currentPrice")}</th><th scope="col">{tx("account.status")}</th><th scope="col">{tx("account.newPrice")}</th></tr></thead>
        <tbody>{plans.plans.filter((p: any) => p.audience !== "FREE").map((p: any) => (
          <tr key={p.id}><td>{p.name}</td><td>₹{(p.priceMinor / 100).toLocaleString("en-IN")}</td><td>{p.priceConfirmed ? tx("account.confirmed") : tx("account.placeholder")}</td>
            <td><form onSubmit={(e) => { e.preventDefault(); act(() => put(`/admin/plans/${p.id}`, { priceMinor: Math.round(Number(price[p.id]) * 100), confirm: true })); }}>
              <label className="visually-hidden" htmlFor={`price-${p.id}`}>{tx("account.newPriceFor")}{" "}{p.name} {tx("account.inRupees")}</label>
              <input id={`price-${p.id}`} inputMode="decimal" value={price[p.id] ?? ""} onChange={(e) => setPrice({ ...price, [p.id]: e.target.value })} style={{ width: "8rem" }} />{" "}
              <button className="btn quiet" disabled={busy || !(Number(price[p.id]) >= 1)}>{tx("account.confirmPrice")}</button></form></td></tr>))}</tbody></table></div>
      <ErrorNote error={err} />
    </section>
  );
}

function LegalNotices() {
  const [cur, e, reload] = useLoad(() => get<any>("/legal/notices"), []); const [act, err, busy] = useAct(reload);
  const [f, setF] = useState({ kind: "TERMS", version: "", url: "https://", summary: "" }); const [reviewed, setReviewed] = useState(false);
  if (e) return <ErrorNote error={e} />; if (!cur) return <Loading what={tx("account.loadingNotices")} />;
  return (
    <section aria-labelledby="ln-h"><h2 id="ln-h">{tx("account.legalNotices")}</h2>
      <ul className="list">{(["TERMS", "PRIVACY", "GUARDIAN"] as const).map((k) => <li key={k}>{k === "TERMS" ? tx("account.termsOfUse") : k === "PRIVACY" ? tx("account.privacyNotice") : tx("account.guardianConsentNotice")}: {cur.notices[k] ? <><a href={cur.notices[k].url} target="_blank" rel="noopener noreferrer">{tx("account.version")}{" "}{cur.notices[k].version}</a></> : <strong>{tx("account.nonePublishedADraftPlaceholder")}</strong>}</li>)}</ul>
      <form onSubmit={(e) => { e.preventDefault(); act(async () => { await post("/admin/legal-notices", { ...f, legallyReviewed: reviewed }); setF({ kind: f.kind, version: "", url: "https://", summary: "" }); setReviewed(false); }); }}>
        <div className="field"><label htmlFor="ln-kind">{tx("account.notice")}</label><select id="ln-kind" value={f.kind} onChange={(e) => setF({ ...f, kind: e.target.value })}><option value="TERMS">{tx("account.termsOfUse")}</option><option value="PRIVACY">{tx("account.privacyNotice")}</option><option value="GUARDIAN">{tx("account.guardianConsentNotice")}</option></select></div>
        <Field label={tx("account.versionB")} hint={tx("account.forExampleNeverReused")} value={f.version} onChange={(v) => setF({ ...f, version: v })} />
        <Field label={tx("account.addressOfThePublishedText")} value={f.url} onChange={(v) => setF({ ...f, url: v })} />
        <Field label={tx("account.shortSummary")} value={f.summary} onChange={(v) => setF({ ...f, summary: v })} />
        <p><label><input type="checkbox" checked={reviewed} onChange={(e) => setReviewed(e.target.checked)} /> {tx("account.thisTextHasBeenReviewed")}</label></p>
        <p className="small muted">{tx("account.publishingANewGuardianNotice")}</p>
        <ErrorNote error={err} />
        <button className="btn" disabled={busy || !reviewed || !f.version || f.summary.length < 10}>{tx("account.publishNotice")}</button>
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
    <section aria-labelledby="dob-h"><h2 id="dob-h">{tx("account.studentsDatesOfBirth")}</h2>
      <p className="small muted">{tx("account.studentsUnderAndStudentsWith")}</p>
      <form onSubmit={(e) => { e.preventDefault(); setMsg(undefined); act(async () => { const r = await put<any>(`/admin/users/${uid}/date-of-birth`, { dateOfBirth: dob || null }); setMsg(r.dateOfBirthRecorded ? (r.adult ? "Recorded: adult, no guardian consent needed." : "Recorded: under 18, guardian consent needed.") : "Date of birth cleared."); }); }}>
        <div className="field"><label htmlFor="dob-student">{tx("account.student")}</label><select id="dob-student" value={uid} onChange={(e) => setUid(e.target.value)}><option value="">{tx("account.chooseAStudent")}</option>{students.map((u: any) => <option key={u.id} value={u.id}>{u.name} ({u.email})</option>)}</select></div>
        <div className="field"><label htmlFor="dob-date">{tx("account.dateOfBirth")}</label><input id="dob-date" type="date" value={dob} onChange={(e) => setDob(e.target.value)} /></div>
        <ErrorNote error={err} />{msg ? <p role="status" className="notice">{msg}</p> : null}
        <button className="btn quiet" disabled={busy || !uid}>{dob ? tx("account.saveDateOfBirth") : tx("account.clearDateOfBirth")}</button>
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
      <h1>{tx("account.aParentOrGuardianNeeds")}</h1>
      <p>{tx("account.becauseYouAreUnderOr")}</p>
      <ol><li>{tx("account.yourParentOrGuardianSigns")}</li>
        <li>{tx("account.youApproveTheirRequestBelow")}</li>
        <li>{tx("account.theyOpen")}{" "}<strong>{tx("account.accountAndPrivacy")}</strong> {tx("account.andGiveConsentForYou")}</li></ol>
      <p className="small muted">{tx("account.ifYouAreOrOlder")}</p>
      {e ? <ErrorNote error={e} /> : !links ? <Loading /> : pending.length === 0 ? <p className="empty">{tx("account.noLinkRequestFromA")}</p> :
        <ul className="list">{pending.map((l: any) => <li key={l.id}>{l.parentName ?? l.parentEmail ?? tx("account.aParent")} {tx("account.asksToLinkToYour")}{" "}
          <button className="btn" disabled={busy} onClick={() => act(() => post(`/me/parent-links/${l.id}/decision`, { approve: true }))}>{tx("account.approve")}</button>{" "}
          <button className="btn quiet" disabled={busy} onClick={() => act(() => post(`/me/parent-links/${l.id}/decision`, { approve: false }))}>{tx("account.decline")}</button></li>)}</ul>}
      <ErrorNote error={err} />
      <p><button className="btn quiet" onClick={() => location.reload()}>{tx("account.iHaveConsentNowCheck")}</button>{" "}<button className="btn quiet" onClick={signOut}>{tx("account.signOut")}</button></p>
    </main>
  );
}
