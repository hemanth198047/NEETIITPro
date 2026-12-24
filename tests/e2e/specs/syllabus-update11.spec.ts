import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn } from "./helpers";

// Update 11: the complete syllabus as a study map, with a notes page per chapter marked as an unreviewed AI draft.
test("a student browses the full syllabus and opens a chapter's notes", async ({ page }) => {
  await signIn(page, "student@demo.neetiitpro.local");
  await page.goto("/syllabus");
  await expect(page.getByRole("heading", { name: "Syllabus", level: 1 })).toBeVisible();
  await page.getByRole("button", { name: "NEET-UG", exact: true }).click();
  await page.getByRole("button", { name: "Physics" }).click();
  await expect(page.getByText("20 units · 20 chapters")).toBeVisible();
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  expect(r.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.getByRole("searchbox", { name: "Find a topic…" }).fill("Bernoulli");
  const unit = page.locator("details.unit-card").filter({ hasText: "Properties of Solids and Liquids" });
  await expect(unit).toHaveAttribute("open", "");
  await expect(unit.locator("li.hit")).toContainText("Bernoulli");
  await unit.getByRole("link", { name: "Read notes" }).click();
  await expect(page.getByRole("heading", { name: "Properties of Solids and Liquids", level: 1 })).toBeVisible();
  await expect(page.getByText("Draft notes, review pending").first()).toBeVisible();
  await expect(page.getByText(/draft written with AI help/)).toBeVisible();
  await expect(page.getByRole("heading", { name: "Key formulas" })).toBeVisible();

  await page.goto("/syllabus");
  await page.getByRole("button", { name: /^JEE Main( \(2026\))?$/ }).click(); // another spec may add a small 2027 map
  await page.getByRole("button", { name: "Mathematics" }).click();
  await expect(page.getByText("14 units · 14 chapters")).toBeVisible();
  await page.getByRole("button", { name: "JEE Advanced", exact: true }).click();
  await page.getByRole("button", { name: "Chemistry" }).click();
  await expect(page.locator("details.unit-card summary").first()).toContainText("Physical Chemistry");
});
