import { test, expect, Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn, signOut } from "./helpers";

// Needs the server started with AI_ENABLED=true AI_PROVIDER=extractive (the rule-based adapter: no external AI is involved).
const nav = (p: Page) => p.getByRole("navigation", { name: "Main" });
const scan = async (page: Page, name: string) => {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  const serious = r.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  if (serious.length) console.log(name, JSON.stringify(serious.map((v) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
  expect(serious, name).toEqual([]);
};

test("AI is off until the institute turns it on, then the tutor gives a cited hint that can be reported to a teacher", async ({ page }) => {
  // off by default: no tutor button, and the student is told why
  await signIn(page, "student2@demo.neetiitpro.local");
  await expect(page.getByText("Your institute has not turned AI helpers on.")).toBeVisible();
  await page.goto("/practice?concept=PHY.KIN.PROJECTILE");
  await expect(page.getByRole("heading", { name: "Practice" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Ask the tutor for a hint" })).toHaveCount(0);
  await signOut(page);

  await signIn(page, "admin@demo.neetiitpro.local");
  await nav(page).getByRole("link", { name: "Institute" }).click();
  await expect(page.getByRole("heading", { name: "AI helpers" })).toBeVisible();
  await expect(page.getByText("no external model")).toBeVisible();
  await page.getByLabel("Turn AI helpers on for this institute").check();
  await page.getByRole("button", { name: "Save AI settings" }).click();
  await expect(page.getByText("Saved.")).toBeVisible();
  await scan(page, "institute AI card");
  await signOut(page);

  await signIn(page, "student2@demo.neetiitpro.local");
  await page.goto("/practice?concept=PHY.KIN.PROJECTILE");
  await page.getByRole("button", { name: "Ask the tutor for a hint" }).click();
  await expect(page.getByText("not an AI model").first()).toBeVisible();
  await expect(page.getByText("Where this comes from:")).toBeVisible();
  await expect(page.getByText(/version \d+/).first()).toBeVisible();
  await page.getByRole("button", { name: "Another nudge" }).click();
  await scan(page, "practice with tutor reply");
  await page.getByRole("button", { name: "This looks wrong: ask a teacher" }).click();
  await page.getByLabel("What looks wrong?").fill("The hint does not match my lesson");
  await page.getByRole("button", { name: "Send to a teacher" }).click();
  await expect(page.getByText(/added to your Doubts/)).toBeVisible();

  // the student's own switch
  await nav(page).getByRole("link", { name: "Dashboard" }).click();
  await expect(page.getByRole("heading", { name: "AI helpers" })).toBeVisible();
  await page.getByLabel("Use AI helpers").uncheck();
  await page.goto("/practice?concept=PHY.KIN.PROJECTILE");
  await expect(page.getByRole("heading", { name: "Practice" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Ask the tutor for a hint" })).toHaveCount(0);
  await nav(page).getByRole("link", { name: "Dashboard" }).click();
  await page.getByLabel("Use AI helpers").check();
  await scan(page, "dashboard AI card");
});

test("a teacher can ask for suggestions from approved material, and the result is only a draft", async ({ page }) => {
  const title = "E2E doubt ai " + Date.now();
  // the teacher answers Physics BEFORE the doubt is asked: a doubt asked while nobody covers its subject is routed elsewhere,
  // so doing this afterwards only worked on databases left over from an earlier run (global-setup now resets teacher subjects)
  await signIn(page, "teacher@demo.neetiitpro.local");
  await nav(page).getByRole("link", { name: "Doubts" }).click();
  await Promise.all([page.waitForResponse((r) => r.url().includes("/me/subjects") && r.status() === 200), page.getByLabel("Physics").check()]);
  await signOut(page);
  await signIn(page, "student2@demo.neetiitpro.local");
  const status = await page.evaluate(async (t) => (await fetch("/api/v1/doubts", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ subject: "PHYSICS", title: t, body: "Why does the horizontal velocity of a projectile stay constant while it is in the air?" }) })).status, title);
  expect(status).toBe(201);
  await signOut(page);
  await signIn(page, "admin@demo.neetiitpro.local");
  await nav(page).getByRole("link", { name: "Institute" }).click();
  await page.getByLabel("Turn AI helpers on for this institute").check();
  await page.getByRole("button", { name: "Save AI settings" }).click();
  await expect(page.getByText("Saved.")).toBeVisible();
  await signOut(page);

  await signIn(page, "teacher@demo.neetiitpro.local");
  await nav(page).getByRole("link", { name: "Doubts" }).click();
  await page.getByRole("button", { name: title }).click();
  await page.getByRole("button", { name: "Suggest from approved material" }).click();
  await expect(page.getByText(/Draft only: not sent to the student/)).toBeVisible();
  await expect(page.getByText("Where this comes from:")).toBeVisible();
  await page.getByRole("button", { name: "Put this in my answer box to edit" }).click();
  await expect(page.getByLabel("Your answer")).not.toHaveValue("");
  await scan(page, "doubt thread with AI suggestion");
});
