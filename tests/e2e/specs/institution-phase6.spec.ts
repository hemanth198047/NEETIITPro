import { test, expect, Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn, signOut, PW } from "./helpers";

const scan = async (page: Page, name: string) => {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  const serious = r.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  if (serious.length) console.log(name, JSON.stringify(serious.map((v) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
  expect(serious, name).toEqual([]);
};
const PNG = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg==", "base64");
const local = (d: Date) => { const p = (n: number) => String(n).padStart(2, "0"); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`; };

test("admin creates an account, the person must change the temporary password, then joins a class and asks a doubt", async ({ page }) => {
  const ts = Date.now(), email = `e2e-${ts}@demo.neetiitpro.local`, className = "E2E class " + ts, title = "E2E doubt " + ts;
  const nav = () => page.getByRole("navigation", { name: "Main" });

  await signIn(page, "admin@demo.neetiitpro.local");
  await nav().getByRole("link", { name: "Institute" }).click();
  await page.getByLabel("Email", { exact: true }).fill(email);
  await page.getByLabel("Full name").fill("E2E Student");
  await page.getByRole("button", { name: "Create account" }).click();
  const temp = (await page.locator("code").textContent())!.trim();
  expect(temp.length).toBeGreaterThanOrEqual(12);
  await scan(page, "institute page");
  await signOut(page);

  // first sign-in: nothing works until the password is changed
  await page.getByLabel("Email").fill(email); await page.getByLabel("Password").fill(temp); await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("heading", { name: "Choose a new password" })).toBeVisible();
  await page.getByLabel("Temporary password").fill(temp); await page.getByLabel("New password").fill("A-better-passw0rd");
  await page.getByRole("button", { name: "Save password" }).click();
  await expect(nav()).toBeVisible();
  await signOut(page);

  // a teacher makes a class, adds the student, schedules a session already under way and marks attendance
  await signIn(page, "teacher@demo.neetiitpro.local");
  await nav().getByRole("link", { name: "Classes" }).click();
  await page.getByLabel("Class name").fill(className); await page.getByRole("button", { name: "Create class" }).click();
  await page.getByRole("button", { name: className }).click();
  await page.getByLabel(/Add students by email/).fill(email); await page.getByRole("button", { name: "Add to class" }).click();
  await expect(page.getByText("1 added")).toBeVisible();
  await page.getByLabel("Title", { exact: true }).fill("E2E live session");
  await page.getByLabel(/^Starts/).fill(local(new Date(Date.now() - 10 * 60_000))); await page.getByLabel("Ends", { exact: true }).fill(local(new Date(Date.now() + 3600_000)));
  await page.getByLabel(/Meeting link/).fill("https://meet.example.org/e2e");
  await page.getByRole("button", { name: "Schedule" }).click();
  await expect(page.getByRole("link", { name: "Open meeting link" })).toBeVisible();
  await page.getByRole("button", { name: "Attendance" }).click();
  await page.getByLabel("Attendance for E2E Student").selectOption("PRESENT");
  const saved = page.waitForResponse((r) => r.url().includes("/attendance") && r.request().method() === "PUT");
  await page.getByRole("button", { name: "Save attendance" }).click();
  expect((await saved).status()).toBe(200);
  await scan(page, "classes page (teacher)");
  // the teacher answers Physics doubts
  await nav().getByRole("link", { name: "Doubts" }).click();
  await Promise.all([page.waitForResponse((r) => r.url().includes("/me/subjects") && r.status() === 200), page.getByLabel("Physics").check()]);
  await signOut(page);

  await signIn(page, email, "A-better-passw0rd");
  await nav().getByRole("link", { name: "Classes" }).click();
  await expect(page.getByText(/1 session\(s\) marked so far/)).toBeVisible();
  await page.getByRole("button", { name: className }).click();
  await expect(page.getByRole("link", { name: "Open meeting link" })).toBeVisible();
  await expect(page.getByText("Students (")).toHaveCount(0); // a student never sees the roster
  await nav().getByRole("link", { name: "Doubts" }).click();
  await page.getByLabel("Title", { exact: true }).fill(title);
  await page.getByLabel("Describe your doubt").fill("Why does the horizontal velocity of a projectile stay constant?");
  await page.getByLabel(/Photo of your working/).setInputFiles({ name: "working.png", mimeType: "image/png", buffer: PNG });
  await page.getByRole("button", { name: "Send doubt" }).click();
  await expect(page.getByText("A teacher for this subject has been assigned.")).toBeVisible();
  await scan(page, "doubts page (student)");
  await signOut(page);

  await signIn(page, "teacher@demo.neetiitpro.local");
  await nav().getByRole("link", { name: "Doubts" }).click();
  await page.getByRole("button", { name: title }).click();
  await page.getByRole("button", { name: "Show photo" }).click();
  await expect(page.getByAltText("Photo attached to this message")).toBeVisible();
  await page.getByLabel("Your answer").fill("Gravity acts only vertically, so nothing changes the horizontal motion.");
  await page.getByRole("button", { name: "Send", exact: true }).click();
  await expect(page.getByText(/Answered/)).toBeVisible();
  await scan(page, "doubt thread (staff)");
  await signOut(page);

  await signIn(page, email, "A-better-passw0rd");
  await nav().getByRole("link", { name: "Doubts" }).click();
  await expect(page.locator("li", { hasText: title })).toContainText("Answered");
  await signOut(page);

  await signIn(page, "admin@demo.neetiitpro.local");
  await nav().getByRole("link", { name: "Doubts" }).click();
  await expect(page.getByText("Reported messages")).toBeVisible();
  await scan(page, "doubts page (admin)");
});

test("a student cannot see the Institute or open the teaching and admin pages", async ({ page }) => {
  await signIn(page, "student@demo.neetiitpro.local");
  await expect(page.getByRole("link", { name: "Institute" })).toHaveCount(0);
  await page.goto("/institute");
  await expect(page.getByRole("heading", { name: "Not available for your role" })).toBeVisible();
});
