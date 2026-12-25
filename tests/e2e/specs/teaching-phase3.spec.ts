import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn, signOut, beginTest } from "./helpers";

const local = (d: Date) => { const p = (n: number) => String(n).padStart(2, "0"); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`; };

test("teacher builds, assigns and reviews a test; student sees section navigation and withheld solutions", async ({ page }) => {
  const title = "E2E paper " + Date.now(), className = "E2E class " + Date.now();
  await signIn(page, "teacher@demo.neetiitpro.local");
  const nav = page.getByRole("navigation", { name: "Main" });
  await nav.getByRole("link", { name: "Classes" }).click();
  await page.getByLabel("Class name").fill(className);
  await page.getByRole("button", { name: "Create class" }).click();
  await page.getByRole("button", { name: className }).click();
  await page.getByLabel(/Add students by email/).fill("student2@demo.neetiitpro.local");
  await page.getByRole("button", { name: "Add to class" }).click();
  await expect(page.getByText("1 added")).toBeVisible();
  await page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Teaching" }).click();
  await page.getByLabel("Test title").fill(title);
  await page.getByRole("button", { name: "Preview paper" }).click();
  await expect(page.getByRole("heading", { name: "Preview" })).toBeVisible();
  await expect(page.getByText(/Practice scheme\. Not an official exam simulation/)).toBeVisible();
  await page.getByRole("button", { name: /^Create test/ }).click();
  await expect(page.getByText(/Students can't see it until you assign it/)).toBeVisible();

  await page.getByRole("button", { name: "Assignments" }).click();
  await page.getByLabel("Test", { exact: true }).selectOption({ label: new RegExp(title) as any }).catch(async () => {
    const opt = page.locator("#as-t option", { hasText: title }); await page.locator("#as-t").selectOption(await opt.getAttribute("value") as string);
  });
  await page.getByLabel("For which class").selectOption({ label: className });
  await page.getByLabel(/^Opens/).fill(local(new Date(Date.now() - 5 * 60_000)));
  await page.getByLabel("Closes").fill(local(new Date(Date.now() + 4 * 3600_000)));
  await page.getByRole("button", { name: "Create assignment" }).click();
  const row = page.getByRole("row", { name: new RegExp(title) });
  await expect(row).toContainText("Open");
  await signOut(page);

  await signIn(page, "student2@demo.neetiitpro.local");
  await page.getByRole("link", { name: "Tests", exact: true }).click();
  const item = page.locator("li", { hasText: title });
  await expect(item).toContainText("Open now");
  await expect(item).toContainText("One attempt");
  await item.getByRole("button", { name: "Start test" }).click();
  await beginTest(page);
  await expect(page.getByRole("group", { name: "Sections" })).toBeVisible();
  // the paper is drawn from the whole bank, so the first question may be multiple choice or numeric
  const numeric = page.getByRole("textbox", { name: "Your answer (a number)" });
  await expect(page.locator("fieldset.options input").first().or(numeric)).toBeVisible();
  if (await numeric.isVisible()) { await numeric.fill("12"); await numeric.blur(); }
  else await page.locator("fieldset.options input").first().check();
  await expect(page.getByText("All answers saved")).toBeVisible();
  await expect(page.getByRole("button", { name: /^Physics \(1\/\d\)$/ })).toBeVisible();
  await page.getByRole("button", { name: /^Chemistry/ }).click();
  await expect(page.getByText(/Chemistry/).first()).toBeVisible();
  await page.getByRole("button", { name: "Submit test" }).first().click();
  await page.getByRole("dialog").getByRole("button", { name: "Submit test" }).click();
  await expect(page.getByRole("heading", { name: /your result/ })).toBeVisible();
  await expect(page.getByText(/released when the test window closes/)).toBeVisible();
  await expect(page.getByText(/Your repair plan unlocks together with the solutions/)).toBeVisible();
  await expect(page.getByText("Solution.")).toHaveCount(0);
  // one attempt only
  await page.getByRole("link", { name: "Tests", exact: true }).first().click();
  await expect(page.locator("li", { hasText: title }).getByRole("button")).toBeDisabled();
  await signOut(page);

  await signIn(page, "teacher@demo.neetiitpro.local");
  await page.getByRole("link", { name: "Teaching" }).click();
  await page.getByRole("button", { name: "Assignments" }).click();
  await page.getByRole("row", { name: new RegExp(title) }).getByRole("button", { name: "Gradebook" }).click();
  await expect(page.getByRole("heading", { name: /Gradebook:/ })).toBeVisible();
  await expect(page.getByText(/1 of \d+ students submitted/)).toBeVisible();
  await expect(page.getByText(/not a rank or percentile/i)).toBeVisible();
});

test("regrade form requires a preview first and reports a missing corrected version clearly", async ({ page }) => {
  await signIn(page, "teacher@demo.neetiitpro.local");
  await page.getByRole("link", { name: "Teaching" }).click();
  await page.getByRole("button", { name: "Regrade" }).click();
  await expect(page.getByRole("button", { name: "Apply regrade" })).toBeDisabled();
  const first = page.locator("#rg-t option").nth(1);
  await page.locator("#rg-t").selectOption(await first.getAttribute("value") as string);
  await page.getByLabel("Question ID").fill("q-phy-04");
  await page.getByLabel("Corrected version number").fill("99");
  await page.getByLabel(/Reason students will see/).fill("The original answer key was wrong.");
  await page.getByRole("button", { name: "Preview changes" }).click();
  await expect(page.getByRole("alert")).toContainText(/does not exist|not part of this test/);
  await expect(page.getByRole("button", { name: "Apply regrade" })).toBeDisabled();
});

test("teaching and tests screens pass the automated accessibility scan; students cannot open Teaching", async ({ page }) => {
  await signIn(page, "teacher@demo.neetiitpro.local");
  await page.getByRole("link", { name: "Teaching" }).click();
  for (const tab of ["Build a test", "Assignments", "Regrade"]) {
    await page.getByRole("button", { name: tab, exact: true }).click(); await page.waitForLoadState("networkidle");
    const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
    const serious = r.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
    if (serious.length) console.log(tab, JSON.stringify(serious.map((v) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
    expect(serious, `teaching tab ${tab}`).toEqual([]);
  }
  await signOut(page);
  await signIn(page, "student@demo.neetiitpro.local");
  await expect(page.getByRole("link", { name: "Teaching" })).toHaveCount(0);
  await page.goto("/teaching");
  await expect(page.getByRole("heading", { name: "Not available for your role" })).toBeVisible();
});
