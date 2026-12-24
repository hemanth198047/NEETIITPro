import { test, expect, APIRequestContext } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn, PW } from "./helpers";

// Update 8: page text comes from approved interface strings, so an approved Hindi string replaces the English on the page.
const STUDENT = "student2@demo.neetiitpro.local", AUTHOR = "author@neetiitpro.local", REVIEWER = "reviewer@neetiitpro.local";
async function token(request: APIRequestContext, email: string) {
  const r = await request.post("/api/v1/auth/login", { headers: { "X-NeetIITPro-Client": "mobile" }, data: { email, password: PW } });
  expect(r.status()).toBe(200); return (await r.json()).token as string;
}

test("an approved Hindi string replaces the English page text, and the rest falls back to English", async ({ page, request }) => {
  const a = await token(request, AUTHOR), r = await token(request, REVIEWER);
  const put = await request.put("/api/v1/studio/ui-strings/hi/study.studyTools", { headers: { Authorization: `Bearer ${a}` }, data: { text: "अध्ययन उपकरण" } });
  expect(put.status(), await put.text()).toBe(200);
  const ok = await request.post("/api/v1/studio/ui-strings/hi/study.studyTools/approve", { headers: { Authorization: `Bearer ${r}` }, data: {} });
  expect(ok.status(), await ok.text()).toBe(200);
  await signIn(page, STUDENT);
  await page.goto("/study");
  await expect(page.getByRole("heading", { name: "Study tools", level: 1 })).toBeVisible();
  await page.getByLabel("Menu language").selectOption("hi");
  await expect(page.getByRole("heading", { name: "अध्ययन उपकरण", level: 1 })).toBeVisible();
  await expect(page.getByText(/Your own notes, bookmarks and revision/)).toBeVisible(); // not translated yet: English, never blank
  const res = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa"]).analyze();
  expect(res.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);
  await page.getByLabel("Menu language").selectOption("en");
  await expect(page.getByRole("heading", { name: "Study tools", level: 1 })).toBeVisible();
});
