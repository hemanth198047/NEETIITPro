import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { execFileSync } from "node:child_process";
import { signIn } from "./helpers";

const psql = (sql: string) => execFileSync("psql", ["-h", "localhost", "-U", "neetiitpro", "-d", "neetiitpro", "-Atq", "-c", sql], { env: { ...process.env, PGPASSWORD: "neetiitpro_dev_only" } }).toString().trim();
const scan = async (page: any, name: string) => {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  const serious = r.violations.filter((v: any) => v.impact === "serious" || v.impact === "critical");
  if (serious.length) console.log(name, JSON.stringify(serious.map((v: any) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
  expect(serious, name).toEqual([]);
};

test("student onboards, takes the baseline check, follows the plan and overrides an item with a reason", async ({ page }) => {
  await signIn(page, "student2@demo.neetiitpro.local");
  await page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Today's plan" }).click();
  await expect(page.getByRole("heading", { name: "Your study profile" })).toBeVisible();
  await page.getByLabel("Hours you can study in a week").fill("10");
  // 7 days: with 6, Sunday is a rest day with nothing planned, which made this test fail on every Sunday
  await page.getByLabel("Study days per week").fill("7");
  await page.getByRole("button", { name: "Save profile" }).click();
  await expect(page.getByRole("heading", { name: "Today", level: 1 })).toBeVisible();
  await expect(page.getByText(/baseline check/i).first()).toBeVisible();
  await expect(page.getByText(/No streaks are kept/)).toBeVisible();
  await scan(page, "plan page");

  await page.getByRole("link", { name: "baseline check" }).click();
  await expect(page.getByRole("heading", { name: "Baseline check" })).toBeVisible();
  await page.locator("fieldset.options input").first().check();
  await page.getByLabel("Certain").check();
  await page.getByRole("button", { name: "Check answer" }).click();
  await expect(page.getByRole("button", { name: "Next topic" })).toBeVisible();
  await scan(page, "diagnostic page");

  await page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Today's plan" }).click();
  await expect(page.getByRole("heading", { name: "Due for revision" })).toBeVisible();
  const skipBtn = page.getByRole("button", { name: "Skip" }).first();
  await expect(skipBtn).toBeVisible();
  await skipBtn.click();
  const confirm = page.getByRole("button", { name: "Confirm" });
  await expect(confirm).toBeDisabled(); // a reason is required
  await page.getByLabel(/Why\? \(a few words/).fill("Feeling unwell today");
  await confirm.click();
  await expect(page.getByText("Skipped", { exact: true })).toBeVisible();
  await expect(page.getByText(/Changed: Feeling unwell today/)).toBeVisible();
  await expect(page.getByRole("heading", { name: "Your progress signals" })).toBeVisible();
});

test("error notebook: the student's own cause is separate from the suggestion", async ({ page }) => {
  const wrong = psql("SELECT o->>'id' FROM question_versions q, jsonb_array_elements(q.options) o WHERE q.question_id = 'q-phy-04' AND q.version = 1 AND o->>'id' <> q.answer_key->'correct'->>0 LIMIT 1");
  const stem = psql("SELECT stem FROM question_versions WHERE question_id = 'q-phy-04' AND version = 1").slice(0, 40);
  await signIn(page, "student2@demo.neetiitpro.local");
  const status = await page.evaluate(async (opt) => (await fetch("/api/v1/practice/answer", { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ questionId: "q-phy-04", clientEventId: crypto.randomUUID(), answer: { selected: [opt] }, confidence: "HIGH", hintsUsed: 0, timeMs: 9000 }) })).status, wrong);
  expect(status).toBe(200);
  await page.getByRole("link", { name: "Mistake journal" }).click();
  await expect(page.getByRole("heading", { name: "Mistake journal" })).toBeVisible();
  const entry = page.locator("li", { hasText: stem });
  await expect(entry).toContainText("you were sure");
  await expect(entry.getByLabel(/suggested: I believed something wrong/)).toBeVisible();
  await expect(page.getByText(/Tap why each open mistake happened/)).toBeVisible(); // suggestions are not counted in the pattern
  await entry.getByLabel(/Why did it go wrong/).selectOption("READING");
  await entry.getByLabel("Note to yourself").fill("Missed a word in the question");
  await entry.getByRole("button", { name: "Save", exact: true }).click();
  await expect(page.getByText(/Most of your open mistakes are 'misread the question' mistakes/)).toBeVisible();
  await scan(page, "notebook page");
  await entry.getByRole("button", { name: "Mark reviewed" }).click();
  await expect(entry.getByText("Reviewed", { exact: true })).toBeVisible();
});

test("saved accessibility preferences are applied across the app and text-first mode leaves out figure bytes", async ({ page }) => {
  await signIn(page, "student2@demo.neetiitpro.local");
  const nav = page.getByRole("navigation", { name: "Main" });
  await nav.getByRole("link", { name: "Today's plan" }).click();
  await page.getByRole("button", { name: "Edit study profile" }).click();
  await page.getByLabel("Larger text").check(); await page.getByLabel("Higher contrast").check(); await page.getByLabel("Text-first, lighter pages").check();
  await page.getByRole("button", { name: "Save profile" }).click();
  await expect(page.getByRole("heading", { name: "Today", level: 1 })).toBeVisible();
  const attrs = () => page.evaluate(() => ({ ...document.documentElement.dataset }));
  expect(await attrs()).toMatchObject({ largeText: "1", highContrast: "1", textFirst: "1" });
  expect(await page.evaluate(() => getComputedStyle(document.documentElement).fontSize)).toBe("20px");

  const lite = page.waitForResponse((r) => r.url().includes("/api/v1/lessons/lesson-phy-projectile") && r.status() === 200);
  await page.goto("/lessons/lesson-phy-projectile");
  expect((await lite).url()).toContain("lite=1");
  await expect(page.getByText("Figure not loaded (text-first mode).").first()).toBeVisible();
  await expect(page.locator("figure.fig img")).toHaveCount(0);
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  expect(r.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await nav.getByRole("link", { name: "Today's plan" }).click(); // put everything back for the other tests
  await page.getByRole("button", { name: "Edit study profile" }).click();
  await page.getByLabel("Larger text").uncheck(); await page.getByLabel("Higher contrast").uncheck(); await page.getByLabel("Text-first, lighter pages").uncheck();
  await page.getByRole("button", { name: "Save profile" }).click();
  await expect(page.getByRole("heading", { name: "Today", level: 1 })).toBeVisible();
  expect(await attrs()).toMatchObject({ largeText: "0", highContrast: "0", textFirst: "0" });
});
