import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn, signOut } from "./helpers";

test("author edits a lesson with the structured editor and every save keeps a version", async ({ page }) => {
  const title = "E2E editor lesson " + Date.now();
  await signIn(page, "author@neetiitpro.local");
  await page.getByRole("link", { name: "Content studio" }).click();
  await page.getByLabel("Title", { exact: true }).fill(title);
  await page.getByLabel("Concept code", { exact: true }).fill("PHY.KIN.PROJECTILE");
  await page.getByLabel("Text", { exact: true }).fill("First draft text.");
  await page.getByRole("button", { name: "Create draft", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Edit lesson" })).toBeVisible();
  await page.getByLabel("Paragraph").fill("Second draft text written in the structured editor.");
  await page.getByRole("button", { name: "Save new version" }).click();
  await expect(page.getByRole("row", { name: /v2/ })).toBeVisible();
  // raw JSON mode round-trips
  await page.getByRole("button", { name: "Edit as raw JSON" }).click();
  await expect(page.getByLabel("Lesson body (JSON)")).toContainText("Second draft text");
});

test("question import: preview first, attestation required, items arrive as drafts pending rights review", async ({ page }) => {
  const tag = Date.now();
  const csv = [
    "subject,conceptCode,qtype,stem,optionA,optionB,optionC,whyWrongB,whyWrongC,correct,hint1,solution,difficulty,expectedTimeSec,cognitiveLevel",
    `PHYSICS,PHY.KIN.PROJECTILE,SINGLE,"E2E import ${tag}: what is the horizontal acceleration of an ideal projectile?","Zero","9.8 m/s2 forward","9.8 m/s2 downward","It would need a horizontal force.","That is the vertical acceleration.",A,Think about forces,"Gravity acts only vertically so horizontal acceleration is zero.",2,45,UNDERSTAND`,
  ].join("\n");
  await signIn(page, "author@neetiitpro.local");
  await page.getByRole("link", { name: "Content studio" }).click();
  await page.getByRole("button", { name: "Import questions" }).click();
  await page.getByLabel("Paste the file contents").fill(csv);
  await expect(page.getByRole("button", { name: "Import as drafts" })).toHaveCount(0); // nothing offered before a preview
  await page.getByRole("button", { name: "Preview" }).click();
  await expect(page.getByText("Ready", { exact: true })).toBeVisible();
  await expect(page.getByText("Preview only: nothing was saved.")).toBeVisible();
  const importBtn = page.getByRole("button", { name: "Import as drafts" });
  await expect(importBtn).toBeDisabled();
  await page.getByLabel(/I wrote this material/).check();
  await page.getByLabel("Source (who wrote it or granted permission)").fill("Own notes, e2e");
  await page.getByLabel("Licence or permission details").fill("Authored by the importer");
  await importBtn.click();
  await expect(page.getByRole("heading", { name: "Import result" })).toBeVisible();
  await expect(page.getByText(/Created q-/)).toBeVisible();
  await signOut(page);
  await signIn(page, "approver@neetiitpro.local");
  await page.getByRole("link", { name: "Content studio" }).click();
  await page.getByRole("button", { name: "Rights" }).click();
  await expect(page.getByText(/attested pending review/i).first()).toBeVisible();
});

test("learner reports a mistake, staff fix it with an explanation, learner sees the outcome", async ({ page }) => {
  const msg = "E2E report " + Date.now() + ": the second example seems to be off by a factor.";
  await signIn(page, "student2@demo.neetiitpro.local");
  await page.goto("/lessons/lesson-phy-projectile");
  await page.getByText("Report a problem with this lesson").click();
  await page.getByLabel(/Describe it/).fill(msg);
  await page.getByRole("button", { name: "Send report" }).click();
  await expect(page.getByText(/Thank you. A content reviewer/)).toBeVisible();
  await signOut(page);

  await signIn(page, "author@neetiitpro.local");
  await page.getByRole("link", { name: "Content studio" }).click();
  await page.getByRole("button", { name: "Learner reports" }).click();
  const row = page.locator("li", { hasText: msg });
  await expect(row).toBeVisible();
  await expect(row).not.toContainText("student2"); // reporter stays anonymous to staff
  await row.getByPlaceholder("Outcome note for the reporter").fill("Checked; corrected in the next revision.");
  await row.getByRole("button", { name: "Mark fixed" }).click();
  await expect(page.locator("li", { hasText: msg })).toHaveCount(0);
  await signOut(page);

  await signIn(page, "student2@demo.neetiitpro.local");
  await page.getByRole("link", { name: "My reports" }).click();
  const mine = page.locator("li", { hasText: msg });
  await expect(mine).toContainText("Fixed");
  await expect(mine).toContainText("corrected in the next revision");
});

test("language choice falls back to English with a clear note when no reviewed translation exists", async ({ page }) => {
  await signIn(page, "student2@demo.neetiitpro.local");
  await page.goto("/lessons/lesson-phy-projectile");
  await page.getByLabel("Language of questions and lessons").selectOption("hi");
  await expect(page.getByText(/no reviewed hi translation/)).toBeVisible();
  await expect(page.getByRole("heading", { name: "Projectile Motion", level: 1 })).toBeVisible();
});

test("only approvers see prerequisite controls", async ({ page }) => {
  await signIn(page, "author@neetiitpro.local");
  await page.goto("/curriculum");
  await expect(page.getByRole("heading", { name: "Concepts and prerequisites" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Add prerequisite" })).toHaveCount(0);
  await signOut(page);
  await signIn(page, "approver@neetiitpro.local");
  await page.goto("/curriculum");
  await expect(page.getByRole("button", { name: "Add prerequisite" })).toBeVisible();
});

test("studio and reports screens pass the automated accessibility scan", async ({ page }) => {
  await signIn(page, "author@neetiitpro.local");
  await page.getByRole("link", { name: "Content studio" }).click();
  for (const tab of ["Items", "Dashboard", "Import questions", "Rights", "Learner reports", "Glossary"]) {
    await page.getByRole("button", { name: tab, exact: true }).click();
    await page.waitForLoadState("networkidle");
    const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
    const serious = r.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
    if (serious.length) console.log(tab, JSON.stringify(serious.map((v) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
    expect(serious, `studio tab ${tab}`).toEqual([]);
  }
  await signOut(page);
  await signIn(page, "student2@demo.neetiitpro.local");
  await page.goto("/reports"); await page.waitForLoadState("networkidle");
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  expect(r.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);
});
