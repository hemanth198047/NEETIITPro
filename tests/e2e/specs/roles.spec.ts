import { test, expect } from "@playwright/test";
import { signIn, signOut } from "./helpers";

test("parent link needs student approval and can be withdrawn", async ({ page }) => {
  await signIn(page, "parent@demo.neetiitpro.local");
  await page.getByRole("link", { name: "Family access" }).click();
  await page.getByLabel("Your child's NEETIITPro email").fill("student2@demo.neetiitpro.local");
  await page.getByRole("button", { name: "Send request" }).click();
  await expect(page.getByRole("status").filter({ hasText: "If a student with that email" })).toBeVisible();
  await expect(page.getByText("Waiting for your child to approve").first()).toBeVisible();
  await expect(page.getByRole("button", { name: "View progress" })).toHaveCount(0);
  await signOut(page);

  await signIn(page, "student2@demo.neetiitpro.local");
  await page.getByRole("link", { name: "Family access" }).click();
  await page.getByRole("button", { name: "Approve" }).first().click();
  await expect(page.getByText("Approved").first()).toBeVisible();
  await signOut(page);

  await signIn(page, "parent@demo.neetiitpro.local");
  await page.getByRole("link", { name: "Family access" }).click();
  await page.getByRole("button", { name: "View progress" }).first().click();
  await expect(page.getByText(/Supportive summary only/)).toBeVisible();
  await expect(page.getByText(/private notes/i).first()).toBeVisible();
  await signOut(page);

  await signIn(page, "student2@demo.neetiitpro.local");
  await page.getByRole("link", { name: "Family access" }).click();
  await page.getByRole("button", { name: "Withdraw access" }).first().click();
  await expect(page.getByText("Withdrawn").first()).toBeVisible();
});

test("content workflow enforces separation of duties", async ({ page }) => {
  const title = "E2E draft " + Date.now();
  await signIn(page, "author@neetiitpro.local");
  await page.getByRole("link", { name: "Content studio" }).click();
  await page.getByLabel("Title", { exact: true }).fill(title);
  await page.getByLabel("Concept code", { exact: true }).fill("PHY.KIN.PROJECTILE");
  await page.getByLabel("Text", { exact: true }).fill("A short draft written during the end-to-end test.");
  await page.getByRole("button", { name: "Create draft", exact: true }).click();
  await page.getByRole("button", { name: "Submit for review" }).click();
  await expect(page.getByTestId("wf-state")).toHaveText("In review");
  await expect(page.getByText("No action available to your role in this state.")).toBeVisible(); // author cannot review own work
  await signOut(page);

  await signIn(page, "reviewer@neetiitpro.local");
  await page.getByRole("link", { name: "Content studio" }).click();
  await page.getByLabel("Show").selectOption("IN_REVIEW");
  await page.getByRole("button", { name: /^lesson-/ }).first().click();
  await page.getByRole("button", { name: "Approve academically" }).click();
  await expect(page.getByTestId("wf-state")).toHaveText("Approved");
  await expect(page.getByRole("button", { name: "Publish" })).toHaveCount(0); // reviewer cannot publish
  await signOut(page);

  await signIn(page, "approver@neetiitpro.local");
  await page.getByRole("link", { name: "Content studio" }).click();
  await page.getByLabel("Show").selectOption("APPROVED");
  await page.getByRole("button", { name: /^lesson-/ }).first().click();
  await page.getByRole("button", { name: "Publish" }).click();
  await expect(page.getByTestId("wf-state")).toHaveText("Published");
});

test("tenant isolation: a student in another institute cannot read this institute's attempt", async ({ page, request }) => {
  await signIn(page, "student@north.neetiitpro.local");
  await page.goto("/curriculum");
  await expect(page.getByRole("heading", { name: "Exams, syllabus and coverage" })).toBeVisible();
  const me = await page.evaluate(() => fetch("/api/v1/me").then((r) => r.json()));
  expect(me.tenant.slug).toBe("north-campus");
  const r = await page.evaluate(() => fetch("/api/v1/attempts/00000000-0000-0000-0000-000000000001").then((x) => x.status));
  expect(r).toBe(404);
  void request;
});

test("restricted pages are not offered to the wrong role", async ({ page }) => {
  await signIn(page, "teacher@demo.neetiitpro.local");
  await expect(page.getByRole("link", { name: "Content studio" })).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Practice" })).toHaveCount(0);
  await page.goto("/studio");
  await expect(page.getByRole("heading", { name: "Not available for your role" })).toBeVisible();
});
