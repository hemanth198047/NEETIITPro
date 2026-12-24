import { test, expect, Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn, signOut, beginTest } from "./helpers";

// Completion work: study tools, deeper scorecard, announcements, moderated community, support requests, teacher tools,
// operations and content tools. Rows created here (E2E* titles, the e2e student's study data) are removed by global-setup.ts.
const STUDENT = "student2@demo.neetiitpro.local", TEACHER = "teacher@demo.neetiitpro.local", ADMIN = "admin@demo.neetiitpro.local";
const scan = async (page: Page, name: string) => {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  const serious = r.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  if (serious.length) console.log(name, JSON.stringify(serious.map((v) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
  expect(serious, name).toEqual([]);
};
const nav = (page: Page) => page.getByRole("navigation", { name: "Main" });
const go = async (page: Page, label: string) => {
  const menu = page.getByRole("button", { name: "Menu" }); if (await menu.isVisible()) await menu.click();
  await nav(page).getByRole("link", { name: label, exact: true }).click();
};

test("a student bookmarks a lesson, copies its formulas and keeps a private note", async ({ page }) => {
  await signIn(page, STUDENT);
  await page.goto("/lessons/lesson-phy-projectile");
  await page.getByRole("button", { name: "☆ Bookmark" }).click();
  await expect(page.getByRole("button", { name: "★ Bookmarked" })).toBeVisible();
  await page.getByRole("button", { name: "Copy formulas" }).click();
  await expect(page.getByRole("status").filter({ hasText: /formula/ })).toBeVisible();
  await scan(page, "lesson with study actions");
  await go(page, "Study tools");
  await expect(page.getByRole("heading", { name: "Study tools", level: 1 })).toBeVisible();
  await scan(page, "study tools: today's set");
  await page.getByRole("tab", { name: "Bookmarks" }).click();
  await expect(page.getByRole("link", { name: /projectile/i }).first()).toBeVisible();
  await page.getByRole("tab", { name: "Formulas" }).click();
  await expect(page.locator(".katex").first()).toBeVisible();
  await page.getByRole("tab", { name: "Notes" }).click();
  await page.getByLabel("New note").fill("E2E: range is greatest at 45 degrees");
  await page.getByRole("button", { name: "Save note" }).click();
  await expect(page.getByText("E2E: range is greatest at 45 degrees")).toBeVisible();
  await page.getByRole("tab", { name: "Search" }).click();
  await page.getByLabel("Search for").fill("45 degrees");
  await page.getByRole("button", { name: "Search", exact: true }).click();
  await expect(page.getByText("Your notes (1)")).toBeVisible();
  await page.getByRole("tab", { name: "Study timer" }).click();
  await scan(page, "study timer");
});

test("a test result shows the scorecard with time, confidence and reasons for lost marks", async ({ page }) => {
  await signIn(page, STUDENT);
  await go(page, "Tests");
  await page.getByRole("button", { name: /Start test|Take again/ }).first().click();
  await beginTest(page);
  await expect(page.getByRole("timer")).toBeVisible();
  // answer the first question that has options (numeric ones have none), and say how sure we are
  for (let i = 0; i < 8; i++) {
    const opt = page.locator("fieldset.options input").first();
    if (await opt.count()) { await opt.check(); break; }
    await page.getByRole("button", { name: "Save and next" }).click();
  }
  await page.getByLabel("Certain").check();
  await expect(page.getByRole("status").filter({ hasText: "All answers saved" })).toBeVisible();
  await page.getByRole("button", { name: "Submit test" }).first().click();
  await page.getByRole("dialog").getByRole("button", { name: "Submit test" }).click();
  await expect(page.getByRole("heading", { name: "Scorecard" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "How sure you were" })).toBeVisible();
  await expect(page.getByRole("table", { name: "Confidence and accuracy in this test" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Why marks were lost" })).toBeVisible();
  await scan(page, "result with scorecard");
  const firstReason = page.getByLabel("Reason").first();
  await firstReason.selectOption("TIME_PRESSURE");
  await page.getByRole("button", { name: "Save" }).first().click();
  await expect(page.getByText(/Your reason: Ran out of time/).first()).toBeVisible();
});

test("an institute admin announces something and students see it until they dismiss it", async ({ page }) => {
  await signIn(page, ADMIN);
  await go(page, "Operations");
  await scan(page, "operations: announcements");
  await page.getByLabel("Title").fill("E2E mock test on Sunday");
  await page.getByLabel("Message").fill("The full mock starts at 9 am in hall 2.");
  await page.getByRole("button", { name: "Publish" }).click();
  await expect(page.getByText("E2E mock test on Sunday").first()).toBeVisible();
  for (const tab of ["Feature switches", "Campuses and logo", "API keys", "Usage", "Audit trail"]) { await page.getByRole("tab", { name: tab }).click(); await page.waitForLoadState("networkidle"); await scan(page, `operations: ${tab}`); }
  await signOut(page);
  await signIn(page, STUDENT);
  const banner = page.getByRole("region", { name: "Announcements" });
  await expect(banner).toContainText("E2E mock test on Sunday");
  await banner.getByRole("button", { name: /Dismiss: E2E mock test on Sunday/ }).click();
  await expect(page.getByText("E2E mock test on Sunday")).toHaveCount(0);
});

test("a student's community post appears only after a teacher approves it", async ({ page }) => {
  // letters only: a long run of digits would be refused as a phone number (as it should be)
  const title = "E2E why is forty five degrees best " + Math.random().toString(36).replace(/[^a-z]/g, "").slice(0, 8);
  await signIn(page, STUDENT);
  await go(page, "Community");
  await page.getByText("Start a new post").click();
  await page.getByLabel("Title (5-140 characters)").fill(title);
  await page.getByLabel(/Your question or idea/).fill("E2E: I know the formula but not the intuition behind it.");
  await page.getByRole("button", { name: "Post" }).click();
  await expect(page.getByRole("status")).toContainText("A teacher will check it");
  await expect(page.getByRole("listitem").filter({ hasText: title })).toContainText("Waiting for a teacher");
  await scan(page, "community");
  await signOut(page);
  await signIn(page, TEACHER);
  await go(page, "Community");
  await page.getByRole("tab", { name: "Moderation" }).click();
  await scan(page, "community moderation");
  await page.getByRole("listitem").filter({ hasText: title }).getByRole("button", { name: "Approve" }).click();
  await expect(page.getByRole("listitem").filter({ hasText: title })).toHaveCount(0);
  await page.getByRole("tab", { name: "Posts" }).click();
  await expect(page.getByText(title)).toBeVisible();
});

test("a student asks for help and an institute admin replies", async ({ page }) => {
  const subject = "E2E cannot download notes " + Math.random().toString(36).replace(/[^a-z]/g, "").slice(0, 8);
  await signIn(page, STUDENT);
  await go(page, "Help and support");
  await page.getByLabel("Subject (5-140 characters)").fill(subject);
  await page.getByLabel("What happened?").fill("The download button does nothing on my phone.");
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page.getByRole("heading", { name: subject })).toBeVisible();
  await scan(page, "support thread");
  await signOut(page);
  await signIn(page, ADMIN);
  await go(page, "Help and support");
  await page.getByRole("tab", { name: "Requests to answer" }).click();
  await page.getByRole("button", { name: subject }).click();
  await page.getByLabel("Add a message").fill("Please try again; it is fixed now.");
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page.getByText("(support)")).toBeVisible();
});

test("teacher class tools and exam room, and content tools, are reachable and accessible", async ({ page }) => {
  await signIn(page, TEACHER);
  await go(page, "Teaching");
  await page.getByRole("button", { name: "Class tools" }).click();
  await page.waitForLoadState("networkidle"); await scan(page, "class tools");
  await page.getByRole("button", { name: "Exam room" }).click();
  await page.waitForLoadState("networkidle"); await scan(page, "exam room");
  await signOut(page);
  await signIn(page, "reviewer@neetiitpro.local");
  await go(page, "Content tools");
  await page.getByRole("tab", { name: "Unit and formula checks" }).click();
  await page.getByRole("button", { name: "Check" }).click();
  await expect(page.getByRole("status")).toContainText("same dimension");
  await page.getByRole("button", { name: "Compare" }).click();
  await expect(page.getByRole("status").filter({ hasText: "They agree" })).toBeVisible();
  await scan(page, "content tools: checks");
  await page.getByRole("tab", { name: "Interface translations" }).click();
  await page.waitForLoadState("networkidle"); await scan(page, "content tools: translations");
});
