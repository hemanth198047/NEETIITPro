import { test, expect, Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn } from "./helpers";

// Update 7, batch 2: plan calendar and timetable, email confirmation, translated Plan page. Rows created here (E2E labels) are removed by global-setup.ts.
const STUDENT = "student2@demo.neetiitpro.local";
const scan = async (page: Page, name: string) => {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  const serious = r.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  if (serious.length) console.log(name, JSON.stringify(serious.map((v) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
  expect(serious, name).toEqual([]);
};
const go = async (page: Page, label: string) => {
  const menu = page.getByRole("button", { name: "Menu" }); if (await menu.isVisible()) await menu.click();
  await page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: label, exact: true }).click();
};

test("a student adds coaching hours, sees the calendar around them and removes the entry", async ({ page }) => {
  await signIn(page, STUDENT);
  await go(page, "Today's plan");
  await page.getByRole("tab", { name: "Timetable" }).click();
  await expect(page.getByRole("heading", { name: "Timetable", level: 2 })).toBeVisible();
  const day = String(((new Date().getDay() + 6) % 7) + 1); // today, Monday = 1
  await page.getByLabel("Day", { exact: true }).selectOption(day);
  await page.getByLabel("From", { exact: true }).first().fill("17:00");
  await page.getByLabel("To", { exact: true }).first().fill("18:00");
  await page.getByLabel("Kind", { exact: true }).selectOption("COACHING");
  await page.getByLabel("Label", { exact: true }).first().fill("E2E coaching");
  await page.getByRole("button", { name: "Add to my week" }).click();
  await expect(page.getByRole("cell", { name: /E2E coaching/ })).toBeVisible();
  await scan(page, "timetable");
  await page.getByRole("tab", { name: "Calendar" }).click();
  await expect(page.getByRole("heading", { name: "Calendar", level: 2 })).toBeVisible();
  await expect(page.getByText("E2E coaching").first()).toBeVisible();
  await expect(page.getByRole("link", { name: /calendar app/ })).toHaveAttribute("href", "/api/v1/plan/calendar.ics");
  await scan(page, "calendar");
  await page.getByRole("tab", { name: "Timetable" }).click();
  await page.getByRole("row", { name: /E2E coaching/ }).getByRole("button", { name: "Delete" }).click();
  await expect(page.getByRole("cell", { name: /E2E coaching/ })).toHaveCount(0);
});

test("a student asks for an email confirmation link and confirms the address", async ({ page }) => {
  await signIn(page, STUDENT);
  await go(page, "Account and privacy");
  const section = page.getByRole("region", { name: "Email address" });
  await expect(section).toBeVisible();
  if (await section.getByText("Not confirmed yet").isVisible()) {
    await section.getByRole("button", { name: "Send me a confirmation link" }).click();
    await expect(section.getByRole("status")).toContainText("We sent a link");
    const link = await page.evaluate(async (to) => (await (await fetch(`/api/v1/dev/outbox?to=${encodeURIComponent(to)}`)).json()).emails.find((m: { body: string }) => m.body.includes("verify-email"))?.body.match(/\/verify-email\?token=[A-Za-z0-9_-]+/)?.[0], STUDENT);
    expect(link).toBeTruthy();
    await page.goto(link!);
    await page.getByRole("button", { name: "Confirm my email address" }).click();
    await expect(page.getByRole("status")).toContainText("confirmed");
    await scan(page, "email confirmed");
    await page.goto("/account");
  }
  await expect(page.getByRole("region", { name: "Email address" }).getByText("Confirmed")).toBeVisible();
});
