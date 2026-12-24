import { Page, expect } from "@playwright/test";
export const PW = "NEETIITPro#Dev2026";
export async function signIn(page: Page, email: string, password: string = PW) {
  await page.goto("/login"); // the sign-in form moved here when / became the public landing page
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Password").fill(password);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();
}
export async function signOut(page: Page) {
  const menu = page.getByRole("button", { name: "Menu" });
  if (await menu.isVisible()) await menu.click();
  await page.getByRole("button", { name: "Sign out", exact: true }).click(); await expect(page.getByRole("heading", { name: "Sign in" })).toBeVisible(); }
/** After "Start test": the CBT instructions screen needs the declaration ticked before the clock starts (a resumed test skips it). */
export async function beginTest(page: Page) {
  const begin = page.getByRole("button", { name: "I am ready to begin" });
  await expect(begin.or(page.getByRole("timer"))).toBeVisible();
  if (await begin.isVisible()) {
    await expect(begin).toBeDisabled();
    await page.getByLabel("I have read and understood the instructions.").check();
    await begin.click();
  }
  await expect(page.getByRole("timer")).toBeVisible();
}
