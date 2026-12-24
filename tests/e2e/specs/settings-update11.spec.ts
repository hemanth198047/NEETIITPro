import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn } from "./helpers";

// Update 11: the platform admin's Settings page. Real AI services cannot be reached from the test machine, so this checks the page,
// saving with the restart notice and going back to the file's value; the AI calls themselves are covered by SettingsIT with a fake service.
test("the platform admin changes a setting on the Settings page and puts it back", async ({ page }) => {
  await signIn(page, "platform.admin@neetiitpro.local");
  await page.goto("/settings");
  await expect(page.getByRole("heading", { name: "Settings", level: 1 })).toBeVisible();
  await expect(page.getByRole("radio", { name: /OpenRouter/ })).toBeVisible();
  await expect(page.getByRole("radio", { name: /Google Gemini/ })).toBeVisible();
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  expect(r.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);
  await page.getByRole("tab", { name: "Accounts and security" }).click();
  await page.getByLabel("Sign-in lasts (hours)").fill("24");
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await expect(page.getByRole("status")).toContainText("apply after the next restart");
  await expect(page.getByText(/applies after the next restart: .*SESSION_TTL_HOURS/)).toBeVisible();
  await page.getByRole("tab", { name: "Accounts and security" }).click();
  await page.getByRole("button", { name: "Use the file's value" }).first().click();
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await expect(page.getByRole("status")).toContainText("Saved");
});

test("a student cannot open Settings", async ({ page }) => {
  await signIn(page, "student@demo.neetiitpro.local");
  await page.goto("/settings");
  await expect(page.getByRole("heading", { name: "Settings", level: 1 })).toHaveCount(0);
});
