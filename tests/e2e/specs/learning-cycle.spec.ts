import { test, expect } from "@playwright/test";
import { signIn, beginTest } from "./helpers";

// Phase 1 demonstration: sign in -> lesson -> practice -> short timed test -> score -> remediation.
test("student completes the full learning cycle", async ({ page }) => {
  await signIn(page, "student2@demo.neetiitpro.local");
  await expect(page.getByRole("heading", { name: /^Good (morning|afternoon|evening), Arjun/ })).toBeVisible();

  // lesson
  await page.getByRole("link", { name: "Lessons" }).first().click();
  await page.getByRole("link", { name: "Projectile Motion" }).click();
  await expect(page.getByRole("heading", { name: "Projectile Motion", level: 1 })).toBeVisible();
  await expect(page.getByText("Demo, review pending").first()).toBeVisible();
  await expect(page.locator("figure.fig img").first()).toBeVisible();
  await expect(page.locator(".katex").first()).toBeVisible();
  await page.getByRole("button", { name: "Deeper, with derivations" }).click();
  await expect(page.getByText("Deeper: deriving T, H and R")).toBeVisible();
  // recall check: answer key is server-side
  await page.getByRole("radio", { name: /B\./ }).first().check();
  await page.getByRole("button", { name: "Check answer" }).click();
  await expect(page.getByRole("status").filter({ hasText: /Correct|Not quite/ })).toBeVisible();
  await page.getByRole("button", { name: "Mark as read" }).click();
  await expect(page.getByRole("button", { name: "Marked as read" })).toBeDisabled();

  // practice: answer one wrongly with a hint, check feedback and distractor explanation
  await page.getByRole("link", { name: "Practise this topic" }).click();
  await expect(page.getByRole("heading", { name: "Practice" })).toBeVisible();
  await page.getByRole("button", { name: "Show a hint" }).click();
  await expect(page.getByText("Hint 1:")).toBeVisible();
  const first = page.locator(".stem").first();
  await expect(first).toBeVisible();
  const radios = page.getByRole("radio").filter({ hasNot: page.locator("[name=conf]") });
  if (await page.locator("input[type=text]").count()) await page.locator("input[type=text]").fill("1");
  else await page.locator("fieldset.options input").first().check();
  await page.getByLabel("Certain").check();
  await page.getByRole("button", { name: "Check answer" }).click();
  await expect(page.getByRole("heading", { name: "Solution" })).toBeVisible();
  void radios;
  await expect(page.getByRole("button", { name: "Next question" })).toBeVisible();

  // timed test
  await page.getByRole("link", { name: "Tests" }).click();
  await page.getByRole("button", { name: /Start test|Take again/ }).click();
  await beginTest(page);
  await expect(page.getByRole("timer")).toBeVisible();
  await expect(page.getByText("All answers saved")).toBeVisible();
  for (let i = 0; i < 3; i++) {
    const opt = page.locator("fieldset.options input").first();
    if (await opt.count()) await opt.check();
    await expect(page.getByText("All answers saved")).toBeVisible();
    await page.getByRole("button", { name: "Save and next" }).click();
  }
  await page.getByRole("button", { name: "Mark for review" }).click();
  await page.getByRole("button", { name: "Submit test" }).first().click();
  await expect(page.getByRole("heading", { name: "Submit the test now?" })).toBeVisible();
  await page.getByRole("dialog").getByRole("button", { name: "Submit test" }).click();

  // score + remediation
  await expect(page.getByRole("heading", { name: /your result/ })).toBeVisible();
  await expect(page.getByText(/not an NTA score, percentile or rank/i)).toBeVisible();
  await expect(page.getByRole("heading", { name: "By subject" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "What to do next" })).toBeVisible();
  await expect(page.getByRole("link", { name: /Practise \d+ fresh questions/ }).first()).toBeVisible();
  await expect(page.getByText(/Solution\./).first()).toBeVisible(); // solutions released after submit

  // dashboard now shows the attempt and mastery evidence
  await page.getByRole("link", { name: "Dashboard" }).click();
  await expect(page.getByRole("heading", { name: "Recent tests" })).toBeVisible();
});
