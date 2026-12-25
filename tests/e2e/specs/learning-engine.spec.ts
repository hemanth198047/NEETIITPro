import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { execFileSync } from "node:child_process";
import { signIn } from "./helpers";

const psql = (sql: string) => execFileSync("psql", ["-h", "localhost", "-U", process.env.DB_USER ?? "neetiitpro", "-d", process.env.E2E_DB_NAME ?? "neetiitpro", "-v", "ON_ERROR_STOP=1", "-Atq", "-c", sql],
  { env: { ...process.env, PGPASSWORD: process.env.DB_PASSWORD ?? "neetiitpro_dev_only" } }).toString().trim();
/** A fresh student (same password as the demo student) so these tests never change what other specs see. */
function newStudent(tag: string): string {
  const email = `${tag}-${Date.now().toString(36)}@demo.neetiitpro.local`;
  psql(`INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, '${email}', 'Learner ${tag}', password_hash, 'ACTIVE' FROM users WHERE email = 'student@demo.neetiitpro.local'`);
  psql(`INSERT INTO user_roles(user_id, role) SELECT id, 'STUDENT' FROM users WHERE email = '${email}'`);
  return email;
}

const axe = async (page: import("@playwright/test").Page) => {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  expect(r.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);
};

// Learning engine (26 Dec 2026): Find my gaps -> diagnosis -> learn/practise; wrong answer -> one-tap cause -> mistake journal.
test("a student runs the Maths for Physics check and gets a fix-first list", async ({ page }) => {
  test.setTimeout(120_000);
  await signIn(page, newStudent("gaps"));
  await page.goto("/gaps");
  await expect(page.getByRole("heading", { name: "My gaps", level: 1 })).toBeVisible();
  await axe(page);
  await page.getByRole("link", { name: "Check: Maths for Physics" }).click();
  await expect(page.getByRole("heading", { name: /Find my gaps: Maths for Physics/ })).toBeVisible();
  await page.getByRole("button", { name: "Start the check" }).click();
  // first question: choose the option a student who swaps powers of ten would choose; the rest: "I don't know"
  await expect(page.getByText("Question 1 of")).toBeVisible();
  let first = true;
  for (;;) {
    const submit = page.getByRole("button", { name: "Submit" });
    if (first) {
      await page.getByRole("radio").first().check();
      await submit.click(); first = false;
    } else {
      await page.getByRole("button", { name: "I don't know" }).click();
    }
    const next = page.getByRole("button", { name: /^(Next question|See my diagnosis)$/ });
    await expect(next).toBeVisible();
    const label = await next.textContent();
    await next.click();
    if (label?.includes("See my diagnosis")) break;
  }
  await expect(page.getByRole("heading", { name: "Fix these first" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Skill by skill" })).toBeVisible();
  await expect(page.getByText("Needs work").first()).toBeVisible();
  await axe(page);
  const learn = page.getByRole("link", { name: "Learn this" }).first();
  await learn.click();
  await expect(page.getByRole("heading", { name: "Maths for Physics: the tools you need", level: 1 })).toBeVisible();
  await expect(page).toHaveURL(/learn-phy-mfp#/);
});

test("a wrong practice answer gets a one-tap cause and shows up in the mistake journal for redoing", async ({ page }) => {
  await signIn(page, newStudent("journal"));
  await page.goto("/practice?q=kin-024");
  await page.getByRole("radio", { name: /100 km\/h/ }).check();
  await page.getByRole("button", { name: "Check answer" }).click();
  await expect(page.getByText("Why did this go wrong?")).toBeVisible();
  // the misconception behind that option is named, with the idea and a link to the exact section
  await expect(page.getByText("You may be thinking:")).toBeVisible();
  await expect(page.getByRole("link", { name: "Re-learn this part" })).toHaveAttribute("href", /\/lessons\/learn-phy-kinematics#/);
  await page.getByLabel("Note for yourself (optional)").fill("added instead of subtracting");
  await page.getByRole("button", { name: "Believed something wrong" }).click();
  await expect(page.getByRole("status").filter({ hasText: "Saved to your journal" })).toBeVisible();
  await page.goto("/notebook");
  await expect(page.getByRole("heading", { name: "Mistake journal", level: 1 })).toBeVisible();
  await expect(page.getByText(/Most of your open mistakes are 'believed something wrong'/)).toBeVisible();
  await axe(page);
  await page.getByRole("link", { name: /Redo my mistakes/ }).click();
  await expect(page.getByRole("heading", { name: "Redo my mistakes" })).toBeVisible();
  await expect(page.locator("#qstem")).toBeVisible();
});

test("growth shows then-and-now from her own answers", async ({ page }) => {
  await signIn(page, newStudent("growthui"));
  await page.getByRole("link", { name: "My growth" }).click();
  await expect(page.getByRole("heading", { name: "My growth", level: 1 })).toBeVisible();
  await expect(page.getByText(/Too few answers yet to show growth/)).toBeVisible();
  await expect(page.getByRole("list", { name: "The last eight weeks" }).getByRole("listitem")).toHaveCount(8);
  await axe(page);
});

test("guide me walks through a question one step at a time", async ({ page }) => {
  await signIn(page, newStudent("guideui"));
  await page.goto("/practice?q=kin-003");
  await page.getByRole("button", { name: "Guide me step by step" }).click();
  const guide = page.getByRole("region", { name: "Step by step" });
  await expect(guide.getByText("What is this question testing?")).toBeVisible();
  await guide.getByRole("button", { name: "Next step" }).click();
  await expect(guide.getByRole("listitem").nth(1)).toBeVisible();
  await expect(guide.getByRole("link", { name: "Open this part of the lesson" }).first()).toHaveAttribute("href", /\/lessons\/learn-phy-kinematics#/);
  await axe(page);
});
