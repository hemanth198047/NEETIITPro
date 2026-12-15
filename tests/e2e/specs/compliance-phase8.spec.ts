import { test, expect, Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { execFileSync } from "node:child_process";
import { signIn, signOut } from "./helpers";

// Phase 8 follow-up: admission notices, GST set-up with tax invoices and credit notes, confirmed prices, dates of birth and
// legal notice versions. The guardian-consent gate is NOT browser-tested: the dev server runs with that policy off (LegalIT covers it).
const scan = async (page: Page, name: string) => {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  const serious = r.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  if (serious.length) console.log(name, JSON.stringify(serious.map((v) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
  expect(serious, name).toEqual([]);
};
const nav = (page: Page) => page.getByRole("navigation", { name: "Main" });
const psql = (sql: string) => execFileSync("psql", ["-h", "localhost", "-U", process.env.DB_USER ?? "neetiitpro", "-d", process.env.E2E_DB_NAME ?? "neetiitpro", "-v", "ON_ERROR_STOP=1", "-Atq", "-c", sql],
  { env: { ...process.env, PGPASSWORD: process.env.DB_PASSWORD ?? "neetiitpro_dev_only" } }).toString().trim();
function newStudent(tag: string) {
  const ts = Date.now(), email = `e2e-p8b-${tag}-${ts}@demo.neetiitpro.local`, name = `E2E ${tag} ${ts}`;
  psql(`INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, '${email}', '${name}', password_hash, 'ACTIVE' FROM users WHERE email = 'student@demo.neetiitpro.local';
        INSERT INTO user_roles(user_id, role) SELECT id, 'STUDENT' FROM users WHERE email = '${email}';`);
  return { email, name };
}
function gstin(first14: string) {
  const cs = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"; let sum = 0;
  for (let i = 0; i < 14; i++) { const p = cs.indexOf(first14[i]) * (i % 2 === 0 ? 1 : 2); sum += Math.floor(p / 36) + (p % 36); }
  return first14 + cs[(36 - (sum % 36)) % 36];
}
const day = (offset: number) => new Date(Date.now() + 5.5 * 3600000 + offset * 86400000).toISOString().slice(0, 10); // calendar date in IST

test("an author drafts an admission notice, a different approver checks the source and publishes, students see it", async ({ page }) => {
  const title = "E2E NEET-UG application window " + Date.now();
  await signIn(page, "author@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Manage notices" }).click();
  await page.getByLabel("Title").fill(title);
  await page.getByLabel("Notice text").fill("Our guaranteed seat programme opens soon.");
  await page.getByLabel("Source address").fill("https://neet.nta.nic.in/notices");
  await page.getByLabel("Source name").fill("National Testing Agency");
  await page.getByLabel("Date 1: what happens").fill("Last date to apply"); await page.getByLabel("Date 1: day").fill(day(12));
  await page.getByRole("button", { name: "Create draft" }).click();
  await expect(page.getByText(/must not promise admission/)).toBeVisible(); // refused, with the reason
  await page.getByLabel("Notice text").fill("Applications for NEET-UG are open on the official website.");
  await page.getByRole("button", { name: "Create draft" }).click();
  const card = page.getByRole("article").filter({ hasText: title });
  await expect(card).toContainText("DRAFT"); await expect(card).toContainText("(official website)");
  await expect(card.getByRole("button", { name: "Publish" })).toHaveCount(0); // authors cannot publish
  await scan(page, "manage notices");
  await signOut(page);

  await signIn(page, "approver@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Manage notices" }).click();
  const c2 = page.getByRole("article").filter({ hasText: title });
  await expect(c2.getByRole("button", { name: "Publish" })).toBeDisabled();
  await c2.getByLabel("I opened the source and every date and fact matches it").check();
  await c2.getByRole("button", { name: "Publish" }).click();
  await expect(c2).toContainText("PUBLISHED");
  await signOut(page);

  await signIn(page, "student@demo.neetiitpro.local");
  await nav(page).getByRole("link", { name: "Admission notices" }).click();
  await expect(page.getByText("The official website is always the final word")).toBeVisible();
  const c3 = page.getByRole("article").filter({ hasText: title });
  await expect(c3).toContainText("12 days left"); await expect(c3).toContainText("checked by our team on");
  await expect(c3.getByRole("link", { name: "National Testing Agency" })).toHaveAttribute("href", "https://neet.nta.nic.in/notices");
  await scan(page, "notices page");
});

test("the platform admin sets up GST and a real price; a student gets a tax invoice and a credit note after a refund", async ({ page }) => {
  const g = gstin("29AAPFU0939F1Z"), s = newStudent("gst");
  try {
    await signIn(page, "platform.admin@neetiitpro.local");
    await nav(page).getByRole("link", { name: "Platform" }).click();
    await page.getByLabel("Legal name of the business").fill("Sunrise Learning Pvt Ltd");
    await page.getByLabel("Registered address").fill("12 MG Road, Bengaluru 560001");
    await page.getByLabel("GSTIN").fill(g); await page.getByLabel("SAC code").fill("999293"); await page.getByLabel("GST rate (%)").fill("18");
    await page.getByRole("button", { name: /Save, confirming/ }).click();
    await expect(page.getByText(`registered, GSTIN ${g}`)).toBeVisible();
    await page.getByLabel("New price for Student monthly in rupees").fill("599");
    await page.getByRole("row").filter({ hasText: "Student monthly" }).getByRole("button", { name: "Confirm price" }).click();
    await expect(page.getByRole("row").filter({ hasText: "Student monthly" })).toContainText("Confirmed");
    await scan(page, "platform page");
    await signOut(page);

    await signIn(page, s.email);
    await nav(page).getByRole("link", { name: "Plans" }).click();
    await page.getByLabel("Your state (for the tax invoice)").selectOption("29");
    await page.getByRole("listitem").filter({ hasText: "Student monthly" }).getByRole("button", { name: "Buy" }).click();
    await page.getByRole("button", { name: "Simulate a successful payment" }).click();
    await page.getByRole("link", { name: "Back to plans and receipts" }).click();
    const row = page.getByRole("row").filter({ hasText: "student-monthly" });
    await expect(row).toContainText("Tax invoice NP-"); await expect(row).toContainText("CGST ₹45.68"); await expect(row).toContainText("SGST ₹45.69");
    await expect(row).toContainText(`GSTIN ${g}`); await expect(row).toContainText("Karnataka");
    await row.getByLabel("Reason").fill("Bought the wrong plan"); await row.getByRole("button", { name: "Ask for a refund" }).click();
    await signOut(page);
    await signIn(page, "admin@demo.neetiitpro.local");
    await nav(page).getByRole("link", { name: "Billing and privacy" }).click();
    await page.getByRole("listitem").filter({ hasText: s.name }).getByRole("button", { name: "Approve refund" }).click();
    await expect(page.getByRole("listitem").filter({ hasText: s.name })).toContainText("PROCESSED");
    await signOut(page);
    await signIn(page, s.email);
    await nav(page).getByRole("link", { name: "Plans" }).click();
    await expect(page.getByRole("row").filter({ hasText: "student-monthly" })).toContainText(/Credit note CN-\d{4}-\d{6}/);
  } finally {
    // put the dev database back to "not configured" so later specs and runs see the defaults (global-setup does the same)
    psql(`UPDATE tax_settings SET mode = 'NOT_CONFIGURED', legal_name = NULL, address = NULL, gstin = NULL, state_code = NULL, sac_code = NULL, rate_bp = NULL, confirmed_by = NULL, confirmed_at = NULL WHERE id = 1;
          UPDATE plans SET price_confirmed = false, price_minor = 49900 WHERE id = 'student-monthly';`);
  }
});

test("the institute admin records a date of birth, and consents use the published legal notice version", async ({ page }) => {
  const s = newStudent("dob"), version = "e2e-" + Date.now();
  await signIn(page, "admin@demo.neetiitpro.local");
  await nav(page).getByRole("link", { name: "Billing and privacy" }).click();
  await page.getByLabel("Student", { exact: true }).selectOption({ label: `${s.name} (${s.email})` });
  await page.getByLabel("Date of birth").fill("2009-06-15");
  await page.getByRole("button", { name: "Save date of birth" }).click();
  await expect(page.getByRole("status")).toContainText("under 18, guardian consent needed");
  await signOut(page);

  await signIn(page, "platform.admin@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Platform" }).click();
  await page.getByLabel("Notice", { exact: true }).selectOption("PRIVACY");
  await page.getByLabel("Version").fill(version); await page.getByLabel("Address of the published text").fill("https://example.org/privacy");
  await page.getByLabel("Short summary").fill("Privacy notice reviewed by counsel");
  await expect(page.getByRole("button", { name: "Publish notice" })).toBeDisabled();
  await page.getByLabel("This text has been reviewed by our legal adviser").check();
  await page.getByRole("button", { name: "Publish notice" }).click();
  await expect(page.getByRole("link", { name: `version ${version}` })).toBeVisible();
  await signOut(page);

  await signIn(page, s.email); // dev policy is off, so the minor is not blocked here
  await nav(page).getByRole("link", { name: "Account and privacy" }).click();
  await page.getByRole("checkbox", { name: "Privacy notice" }).check();
  await expect(page.getByRole("listitem").filter({ hasText: "Privacy notice" })).toContainText("agreed");
  expect(psql(`SELECT version FROM consents c JOIN users u ON u.id = c.user_id WHERE u.email = '${s.email}' AND c.kind = 'PRIVACY' ORDER BY c.id DESC LIMIT 1`)).toBe(version);
});
