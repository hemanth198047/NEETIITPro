import { test, expect, Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { execFileSync } from "node:child_process";
import { createHmac } from "node:crypto";
import { readFileSync } from "node:fs";
import { signIn, signOut, PW } from "./helpers";

// Phase 8: account recovery, two-step sign-in, sandbox purchase and refund, consent, data download and erasure.
// Throwaway accounts are e2e-p8-*@demo.neetiitpro.local; global-setup.ts removes them and their billing/privacy rows.
const scan = async (page: Page, name: string) => {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  const serious = r.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  if (serious.length) console.log(name, JSON.stringify(serious.map((v) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
  expect(serious, name).toEqual([]);
};
const nav = (page: Page) => page.getByRole("navigation", { name: "Main" });
const psql = (sql: string) => execFileSync("psql", ["-h", "localhost", "-U", process.env.DB_USER ?? "neetiitpro", "-d", process.env.E2E_DB_NAME ?? "neetiitpro", "-v", "ON_ERROR_STOP=1", "-Atq", "-c", sql],
  { env: { ...process.env, PGPASSWORD: process.env.DB_PASSWORD ?? "neetiitpro_dev_only" } }).toString().trim();
/** A fresh student in the demo institute with the dev password. */
function newStudent(tag: string): { email: string; name: string } {
  const ts = Date.now(), email = `e2e-p8-${tag}-${ts}@demo.neetiitpro.local`, name = `E2E ${tag} ${ts}`;
  psql(`INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, '${email}', '${name}', password_hash, 'ACTIVE' FROM users WHERE email = 'student@demo.neetiitpro.local';
        INSERT INTO user_roles(user_id, role) SELECT id, 'STUDENT' FROM users WHERE email = '${email}';`);
  return { email, name };
}
/** RFC 6238 code, as an authenticator app would compute it. */
function totp(secret: string, at = Date.now()) {
  const alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"; let bits = "";
  for (const ch of secret.replace(/=+$/, "").toUpperCase()) bits += alpha.indexOf(ch).toString(2).padStart(5, "0");
  const key = Buffer.from(bits.match(/.{8}/g)!.map((b) => parseInt(b, 2)));
  const counter = Buffer.alloc(8); counter.writeBigUInt64BE(BigInt(Math.floor(at / 1000 / 30)));
  const h = createHmac("sha1", key).update(counter).digest(); const o = h[h.length - 1] & 15;
  return String((h.readUInt32BE(o) & 0x7fffffff) % 1_000_000).padStart(6, "0");
}

test("a forgotten password is reset through the emailed link", async ({ page }) => {
  const s = newStudent("reset");
  await page.goto("/login");
  await page.getByRole("link", { name: "Forgot your password?" }).click();
  await page.getByLabel("Email").fill(s.email); await page.getByRole("button", { name: "Send the link" }).click();
  await expect(page.getByRole("status")).toContainText("If that address has an account");
  await scan(page, "forgot page");
  // nothing is really sent in development: read the message the dev email adapter recorded
  const box = await (await page.request.get(`/api/v1/dev/outbox?to=${encodeURIComponent(s.email)}`)).json();
  const token = /reset\?token=([\w-]+)/.exec(box.emails[0].body)![1];
  await page.goto(`/reset?token=${token}`);
  await page.getByLabel("New password").fill("Reset-by-link-2026"); await page.getByLabel("Type it again").fill("Reset-by-link-2026");
  await scan(page, "reset page");
  await page.getByRole("button", { name: "Save the new password" }).click();
  await expect(page.getByRole("status")).toContainText("Your password was changed");
  await signIn(page, s.email, "Reset-by-link-2026");
  await signOut(page);
  // the link works once
  await page.goto(`/reset?token=${token}`);
  await page.getByLabel("New password").fill("Another-pass-2026"); await page.getByLabel("Type it again").fill("Another-pass-2026");
  await page.getByRole("button", { name: "Save the new password" }).click();
  await expect(page.getByRole("link", { name: "Ask for a new link" })).toBeVisible();
});

test("two-step sign-in is set up from the account page and then asked for at sign-in", async ({ page }) => {
  const s = newStudent("mfa");
  await signIn(page, s.email);
  await nav(page).getByRole("link", { name: "Account and privacy" }).click();
  await scan(page, "account page");
  await page.getByRole("button", { name: "Set up two-step sign-in" }).click();
  await page.getByRole("button", { name: "Start" }).click();
  const secret = (await page.getByTestId("mfa-secret").textContent())!.trim();
  await page.getByLabel("6-digit code").fill(totp(secret));
  await page.getByRole("button", { name: "Turn it on" }).click();
  await expect(page.getByRole("heading", { name: "Save your backup codes" })).toBeVisible();
  await expect(page.getByRole("list", { name: "Backup codes" }).getByRole("listitem")).toHaveCount(10);
  await page.getByRole("button", { name: "I have saved them" }).click();
  await expect(page.getByText("Backup codes left:")).toBeVisible();
  await expect(page.getByRole("cell", { name: "Two-step sign-in turned on" })).toBeVisible();
  await signOut(page);

  await page.getByLabel("Email").fill(s.email); await page.getByLabel("Password").fill(PW); await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("heading", { name: "Enter your code" })).toBeVisible();
  await scan(page, "code step");
  await page.getByLabel("Code").fill("000000"); await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByText("That code is not correct")).toBeVisible();
  await page.getByLabel("Code").fill(totp(secret, Date.now() + 30_000)); // the next code: the one used to enable is spent
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(nav(page)).toBeVisible();
});

test("a student buys a plan in the sandbox, asks for a refund and the institute approves it", async ({ page }) => {
  const s = newStudent("buyer");
  await signIn(page, s.email);
  await nav(page).getByRole("link", { name: "Plans" }).click();
  await expect(page.getByText("no money moves")).toBeVisible();
  await scan(page, "plans page");
  await page.getByRole("listitem").filter({ hasText: "Student monthly" }).getByRole("button", { name: "Buy" }).click();
  await expect(page.getByRole("heading", { name: "Sandbox payment" })).toBeVisible();
  await scan(page, "sandbox checkout");
  await page.getByRole("button", { name: "Simulate a successful payment" }).click();
  await expect(page.getByRole("status")).toContainText("payment succeeded, access granted");
  await page.getByRole("link", { name: "Back to plans and receipts" }).click();
  const row = page.getByRole("row").filter({ hasText: "student-monthly" });
  await expect(row).toContainText(/NP-\d{4}-\d{6}/); await expect(row).toContainText("PAID"); await expect(row).toContainText("Tax (GST) is not configured");
  await row.getByLabel("Reason").fill("Bought the wrong plan");
  await row.getByRole("button", { name: "Ask for a refund" }).click();
  await expect(row).toContainText("REQUESTED");
  await signOut(page);

  await signIn(page, "admin@demo.neetiitpro.local");
  await nav(page).getByRole("link", { name: "Billing and privacy" }).click();
  await scan(page, "institute billing page");
  await page.getByRole("listitem").filter({ hasText: s.name }).getByRole("button", { name: "Approve refund" }).click();
  await expect(page.getByRole("listitem").filter({ hasText: s.name })).toContainText("PROCESSED");
  await signOut(page);

  await signIn(page, s.email);
  await nav(page).getByRole("link", { name: "Plans" }).click();
  await expect(page.getByRole("row").filter({ hasText: "student-monthly" })).toContainText("REFUNDED");
});

test("consent choices, a download of only my data, and an erasure approved by the institute", async ({ page }) => {
  const s = newStudent("privacy");
  await signIn(page, s.email);
  await nav(page).getByRole("link", { name: "Account and privacy" }).click();
  await page.getByRole("checkbox", { name: "Privacy notice" }).check();
  await expect(page.getByRole("listitem").filter({ hasText: "Privacy notice" })).toContainText("agreed");
  const [dl] = await Promise.all([page.waitForEvent("download"), page.getByRole("button", { name: "Download my data" }).click()]);
  const data = JSON.parse(readFileSync((await dl.path())!, "utf8"));
  expect(data.account.email).toBe(s.email); expect(JSON.stringify(data)).not.toContain("student@demo.neetiitpro.local");
  expect(data.consents.some((c: any) => c.kind === "PRIVACY" && c.granted)).toBe(true);
  page.once("dialog", (d) => d.accept());
  await page.getByLabel("Reason (optional)").fill("E2E erase");
  await page.getByRole("button", { name: "Request deletion" }).click();
  await expect(page.getByRole("status")).toContainText("Your institute administrator will review this");
  await signOut(page);

  await signIn(page, "admin@demo.neetiitpro.local");
  await nav(page).getByRole("link", { name: "Billing and privacy" }).click();
  page.once("dialog", (d) => d.accept());
  await page.getByRole("listitem").filter({ hasText: s.name }).getByRole("button", { name: "Approve and erase" }).click();
  await expect(page.getByRole("listitem").filter({ hasText: "Erased user" }).filter({ hasText: "COMPLETED" }).first()).toBeVisible();
  await signOut(page);

  await page.getByLabel("Email").fill(s.email); await page.getByLabel("Password").fill(PW); await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByText("Email or password is incorrect")).toBeVisible();
});

test("@phone plans and account pages fit a phone screen", async ({ page }) => {
  const s = newStudent("phone");
  await signIn(page, s.email);
  for (const path of ["/billing", "/account"]) {
    await page.goto(path); await page.waitForLoadState("networkidle");
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    expect(overflow, `${path} horizontal overflow`).toBeLessThanOrEqual(1);
  }
});
