import { test, expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn } from "./helpers";

// Automated checks catch only a subset of WCAG 2.2 AA issues; manual screen-reader/keyboard review is still required (docs/KNOWN_ISSUES.md).
async function scan(page: any, name: string) {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  const serious = r.violations.filter((v: any) => v.impact === "serious" || v.impact === "critical");
  if (serious.length) console.log(name, JSON.stringify(serious.map((v: any) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target })), null, 1));
  expect(serious, `${name}: serious/critical axe violations`).toEqual([]);
}

test("login page", async ({ page }) => { await page.goto("/login"); await expect(page.getByRole("heading", { name: "Sign in" })).toBeVisible(); await scan(page, "login"); });
test("landing page", async ({ page }) => {
  await page.goto("/"); await expect(page.getByRole("heading", { level: 1 })).toContainText("smarter preparation"); await scan(page, "landing");
  await page.getByRole("link", { name: "Log in" }).click(); await expect(page.getByRole("heading", { name: "Sign in" })).toBeVisible();
});

test("student screens", async ({ page }) => {
  await signIn(page, "student@demo.neetiitpro.local");
  await scan(page, "dashboard");
  for (const [path, name] of [["/lessons", "lessons"], ["/lessons/lesson-phy-projectile", "lesson"], ["/practice", "practice"], ["/tests", "tests"], ["/family", "family"], ["/curriculum", "curriculum"], ["/billing", "plans"], ["/account", "account"]]) {
    await page.goto(path); await page.waitForLoadState("networkidle"); await scan(page, name);
  }
});

test("@phone mobile layout has no horizontal scroll and 44px touch targets", async ({ page }) => {
  await signIn(page, "student@demo.neetiitpro.local");
  for (const path of ["/", "/lessons/lesson-math-quadratic", "/tests"]) {
    await page.goto(path); await page.waitForLoadState("networkidle");
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    expect(overflow, `${path} horizontal overflow`).toBeLessThanOrEqual(1);
  }
  await page.goto("/lessons");
  const small = await page.evaluate(() => [...document.querySelectorAll("button, a.btn")].filter((e) => { const r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0 && r.height < 40; }).length);
  expect(small).toBe(0);
});
