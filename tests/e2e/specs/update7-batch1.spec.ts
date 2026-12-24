import { test, expect, Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { signIn } from "./helpers";

// Update 7, batch 1: CBT instructions and NTA palette states, paper language, PDF import and passages, paired papers.
// Rows created here (E2E* titles) are removed by global-setup.ts.
const STUDENT = "student2@demo.neetiitpro.local", TEACHER = "teacher@demo.neetiitpro.local", AUTHOR = "author@neetiitpro.local";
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

test("the CBT shows instructions, NTA palette states and lets the student switch the paper language", async ({ page }) => {
  await signIn(page, STUDENT);
  await go(page, "Tests");
  await page.locator("button:enabled", { hasText: /^(Start test|Take again)$/ }).first().click(); // assigned tests already taken stay disabled
  await expect(page.getByRole("heading", { name: /^Instructions:/ })).toBeVisible();
  await expect(page.getByRole("list", { name: "Palette legend" })).toBeVisible();
  const begin = page.getByRole("button", { name: "I am ready to begin" });
  await expect(begin).toBeDisabled();
  await scan(page, "CBT instructions");
  await page.getByLabel("I have read and understood the instructions.").check();
  await begin.click();
  await expect(page.getByRole("timer")).toBeVisible();
  const palette = page.getByRole("complementary", { name: "Question palette" });
  await expect(palette.getByRole("button", { name: "Question 1, Not answered" })).toBeVisible(); // opened, so no longer "not visited"
  await expect(palette.getByRole("button", { name: "Question 2, Not visited" })).toBeVisible();
  // find a question with options, answer it and mark it for review
  for (let i = 0; i < 8; i++) {
    const opt = page.locator("fieldset.options input").first();
    if (await opt.count()) { await opt.check(); break; }
    await page.getByRole("button", { name: "Save and next" }).click();
  }
  await expect(page.getByRole("status").filter({ hasText: "All answers saved" })).toBeVisible();
  const current = palette.locator("button[aria-current='true']");
  await expect(current).toHaveAttribute("aria-label", /Answered$/);
  await page.getByRole("button", { name: "Mark for review and next" }).click();
  await expect(palette.getByRole("button", { name: /Answered and marked for review/ })).toBeVisible();
  await page.getByLabel("Paper language").selectOption("hi");
  await expect(page.getByText(/no reviewed Hindi translation/).first()).toBeVisible(); // honest fallback to English
  await scan(page, "CBT runner in Hindi mode");
  await page.reload(); // palette state comes from the server, so it survives a reload
  await expect(page.getByRole("complementary", { name: "Question palette" }).getByRole("button", { name: /Answered and marked for review/ })).toBeVisible();
  await page.getByRole("button", { name: "Submit test" }).first().click();
  await expect(page.getByRole("heading", { name: "Submit the test now?" })).toBeVisible();
  await page.getByRole("dialog").getByRole("button", { name: "Submit test" }).click();
  await expect(page.getByRole("heading", { name: /your result/ })).toBeVisible();
});

test("an author reads a PDF into draft questions and creates a passage", async ({ page }) => {
  await signIn(page, AUTHOR);
  await go(page, "Content tools");
  await page.getByRole("tab", { name: "Import PDF" }).click();
  await expect(page.getByRole("heading", { name: "Import from a PDF" })).toBeVisible();
  // a tiny hand-written PDF with one question in its text layer
  const text = "1. A body is thrown up at 20 m/s. With g = 10 m/s^2 the maximum height is (A) 10 m (B) 20 m (C) 30 m (D) 40 m";
  const stream = `BT /F1 9 Tf 20 700 Td (${text}) Tj 0 -14 Td (Answer: B) Tj 0 -14 Td (Solution: h = u^2 / 2g = 400 / 20 = 20 m.) Tj ET`;
  const objs = ["<< /Type /Catalog /Pages 2 0 R >>", "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
    `<< /Length ${stream.length} >>\nstream\n${stream}\nendstream`, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"];
  let pdf = "%PDF-1.4\n"; const offs: number[] = [];
  objs.forEach((o, i) => { offs.push(pdf.length); pdf += `${i + 1} 0 obj\n${o}\nendobj\n`; });
  const xref = pdf.length;
  pdf += `xref\n0 ${objs.length + 1}\n0000000000 65535 f \n` + offs.map((o) => String(o).padStart(10, "0") + " 00000 n \n").join("") + `trailer\n<< /Size ${objs.length + 1} /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`;
  await page.getByLabel(/PDF file/).setInputFiles({ name: "paper.pdf", mimeType: "application/pdf", buffer: Buffer.from(pdf, "latin1") });
  await page.getByLabel("I wrote this material or am licensed to use it").check();
  await page.getByRole("button", { name: "Read the PDF" }).click();
  await expect(page.getByRole("heading", { name: "Draft questions (1)" })).toBeVisible();
  await expect(page.getByText("answer B")).toBeVisible();
  await scan(page, "PDF import result");
  await page.getByRole("tab", { name: "Passages" }).click();
  await page.getByLabel("Title").fill("E2E passage: tower throw");
  await page.getByLabel(/Passage text/).fill("A ball is thrown from the top of a 20 m tower with speed 10 m/s at 30 degrees above the horizontal.");
  await page.getByRole("button", { name: "Create passage" }).click();
  await expect(page.getByText("E2E passage: tower throw")).toBeVisible();
  await scan(page, "passages");
});

test("a teacher pairs two papers as one JEE Advanced exam", async ({ page }) => {
  await signIn(page, TEACHER);
  const made = await page.evaluate(async () => { // a paper of the teacher's own, so there are always two to pair
    const h = { "Content-Type": "application/json" };
    const a = await (await fetch("/api/v1/teacher/tests/assemble", { method: "POST", headers: h, body: JSON.stringify({ schemeSource: "PRACTICE", seed: 5, subjects: [{ subject: "PHYSICS", count: 2 }] }) })).json();
    return (await fetch("/api/v1/teacher/tests", { method: "POST", headers: h, body: JSON.stringify({ title: "E2E paper two", durationSec: 600, schemeSource: "PRACTICE", questionIds: a.selected.map((x: { id: string }) => x.id) }) })).status;
  });
  expect(made).toBe(201);
  await go(page, "Teaching");
  await page.getByRole("button", { name: "Paired papers" }).click();
  await expect(page.getByRole("heading", { name: /Paired papers/ })).toBeVisible();
  await page.getByLabel("Title").fill("E2E JEE Advanced mock");
  const p1 = page.getByLabel("Paper 1"), p2 = page.getByLabel("Paper 2");
  const values = await p1.locator("option").evaluateAll((os) => os.map((o) => (o as HTMLOptionElement).value).filter(Boolean));
  expect(values.length).toBeGreaterThan(1);
  await p1.selectOption(values[0]); await p2.selectOption(values[1]);
  await page.getByRole("button", { name: "Create pair" }).click();
  await expect(page.getByText("E2E JEE Advanced mock")).toBeVisible();
  await scan(page, "paired papers");
  await page.locator("li", { hasText: "E2E JEE Advanced mock" }).getByRole("button", { name: "Remove pair" }).click();
  await expect(page.getByText("E2E JEE Advanced mock")).toHaveCount(0);
});
