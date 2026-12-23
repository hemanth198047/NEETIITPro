import { test, expect, Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { execFileSync } from "node:child_process";
import { signIn, signOut } from "./helpers";

// Phase 9: blind answer-key check, question translation with second-person approval, pilot clarity -> gap report,
// syllabus checking and sign-off, launch readiness. Fixtures (q-e2e-p9-*, profile JEE_MAIN_P1-2027) are removed by global-setup.ts.
const scan = async (page: Page, name: string) => {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"]).analyze();
  const serious = r.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  if (serious.length) console.log(name, JSON.stringify(serious.map((v) => ({ id: v.id, n: v.nodes.length, t: v.nodes[0].target }))));
  expect(serious, name).toEqual([]);
};
const nav = (page: Page) => page.getByRole("navigation", { name: "Main" });
const psql = (sql: string) => execFileSync("psql", ["-h", "localhost", "-U", process.env.DB_USER ?? "neetiitpro", "-d", process.env.E2E_DB_NAME ?? "neetiitpro", "-v", "ON_ERROR_STOP=1", "-Atq", "-c", sql],
  { env: { ...process.env, PGPASSWORD: process.env.DB_PASSWORD ?? "neetiitpro_dev_only" } }).toString().trim();
function question(): string {
  const qid = "q-e2e-p9-" + Date.now();
  psql(`INSERT INTO content_items(item_type, item_id, tenant_id, subject, concept_code, latest_version, published_version, workflow_state, academic_status, author_id, author_label, license, rights_status, provenance)
        SELECT 'QUESTION', '${qid}', NULL, 'PHYSICS', 'PHY.KIN.PROJECTILE', 1, 1, 'PUBLISHED', 'HUMAN_REVIEWED', id, 'Author', 'original', 'ORIGINAL', 'EDUCATOR_ORIGINAL' FROM users WHERE email = 'author@neetiitpro.local';
        INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256)
        VALUES ('${qid}', 1, 'SINGLE', 'E2E: which quantity stays constant for a projectile without air resistance?', '[{"id":"A","text":"Vertical velocity","whyWrong":"gravity changes it"},{"id":"B","text":"Horizontal velocity","whyWrong":""},{"id":"C","text":"Speed","whyWrong":"it changes"}]', '{"correct":["B"]}', '["No horizontal force acts."]', 'No horizontal force, so the horizontal velocity is constant.', 2, 60, 'UNDERSTAND', 'e2e');`);
  return qid;
}

test("a reviewer checks an answer key blind; an author translates a question and a reviewer approves it", async ({ page }) => {
  const qid = question();
  await signIn(page, "reviewer@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Quality checks" }).click();
  await scan(page, "quality page");
  await page.getByRole("listitem").filter({ hasText: qid }).getByRole("button", { name: "Check" }).click();
  await expect(page.getByText("The key, hints and solution are hidden")).toBeVisible();
  await expect(page.getByText("gravity changes it")).toHaveCount(0);
  await page.getByLabel("B. Horizontal velocity").check();
  await page.getByRole("button", { name: "Submit my answer" }).click();
  await expect(page.getByRole("status")).toContainText("Agrees with the key");
  await signOut(page);

  await signIn(page, "author@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Quality checks" }).click();
  await page.getByRole("tab", { name: "Question translations" }).click();
  await page.getByLabel("Question id").fill(qid); await page.getByLabel("Language", { exact: true }).selectOption("te");
  await page.getByRole("button", { name: "Open" }).click();
  await page.getByLabel("Question (te)").fill("గాలి నిరోధం లేనప్పుడు ఏ రాశి స్థిరంగా ఉంటుంది?");
  await page.getByLabel("Option A").fill("నిలువు వేగం"); await page.getByLabel("Option B").fill("క్షితిజ సమాంతర వేగం"); await page.getByLabel("Option C").fill("వడి");
  await page.getByLabel("Hints, one per line (same number as English)").fill("క్షితిజ సమాంతర బలం లేదు.");
  await page.getByLabel("Solution (te)").fill("క్షితిజ సమాంతర బలం లేనందున ఆ వేగం స్థిరం.");
  await page.getByRole("button", { name: "Save draft translation" }).click();
  await expect(page.getByRole("listitem").filter({ hasText: "te: DRAFT" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Approve" })).toHaveCount(0);
  await signOut(page);

  await signIn(page, "reviewer@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Quality checks" }).click();
  await page.getByRole("tab", { name: "Question translations" }).click();
  await page.getByLabel("Question id").fill(qid); await page.getByLabel("Language", { exact: true }).selectOption("te");
  await page.getByRole("button", { name: "Open" }).click();
  await page.getByRole("button", { name: "Approve" }).click();
  await expect(page.getByRole("listitem").filter({ hasText: "te: APPROVED" })).toContainText("approved by");
});

test("a student says a lesson was confusing and the subject team sees it in the pilot gaps", async ({ page }) => {
  const note = "E2E: the second example skipped a step " + Date.now();
  await signIn(page, "student2@demo.neetiitpro.local");
  await page.goto("/lessons/lesson-phy-projectile");
  await page.getByRole("group", { name: "Was this lesson clear?" }).getByRole("button", { name: "No, confusing" }).click();
  await page.getByLabel("What was confusing? (optional)").fill(note);
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page.getByText("Your answer helps the teachers improve this lesson")).toBeVisible();
  await signOut(page);
  await signIn(page, "reviewer@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Quality checks" }).click();
  await page.getByRole("tab", { name: "Pilot gaps" }).click();
  const row = page.getByRole("row").filter({ hasText: "lesson-phy-projectile" });
  await expect(row).toContainText(note); await expect(row).not.toContainText("student2");
});

test("a reviewer checks a syllabus map against the official document and an approver signs it off", async ({ page }) => {
  psql(`INSERT INTO sources(id, title, url, publisher, exam_code, edition_year, retrieved_on, sha256, retrieval_status, verification_status) VALUES ('src-e2e-jm27', 'E2E JEE Main 2027 syllabus', 'https://jeemain.nta.nic.in/e2e.pdf', 'NTA', 'JEE_MAIN_P1', 2027, current_date, repeat('b', 64), 'RETRIEVED', 'UNVERIFIED') ON CONFLICT DO NOTHING;
        INSERT INTO exam_profiles(id, exam_code, edition_year, status, label, rules, rules_sha256, source_ids) SELECT 'JEE_MAIN_P1-2027', 'JEE_MAIN_P1', 2027, 'DRAFT', 'JEE Main Paper 1 2027 (e2e)', rules, rules_sha256, '{src-e2e-jm27}' FROM exam_profiles WHERE exam_code = 'JEE_MAIN_P1' AND edition_year = 2026 ON CONFLICT DO NOTHING;
        INSERT INTO syllabus_nodes(id, exam_profile_id, parent_id, level, subject, title, ordinal, verification, source_id, imported_by) SELECT x.id, 'JEE_MAIN_P1-2027', x.p, x.l, 'MATHEMATICS', x.t, x.o, 'EXTRACTED_PENDING_REVIEW', 'src-e2e-jm27', u.id
          FROM users u, (VALUES ('JEE_MAIN_P1-2027:E2E-MATH', NULL, 'SUBJECT', 'Mathematics', 0), ('JEE_MAIN_P1-2027:E2E-QUAD', 'JEE_MAIN_P1-2027:E2E-MATH', 'TOPIC', 'Quadratic equations', 1)) AS x(id, p, l, t, o)
          WHERE u.email = 'platform.admin@neetiitpro.local' ON CONFLICT DO NOTHING;`);
  await signIn(page, "reviewer@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Quality checks" }).click();
  await page.getByRole("tab", { name: "Syllabus checking" }).click();
  await page.getByLabel("Exam profile").selectOption("JEE_MAIN_P1-2027"); await page.getByRole("button", { name: "Open" }).click();
  await expect(page.getByText("0 of 2 entries checked")).toBeVisible();
  await page.getByRole("checkbox", { name: "Mathematics" }).check(); await page.getByRole("checkbox", { name: "Quadratic equations" }).check();
  await expect(page.getByRole("button", { name: "Mark 2 entries as checked" })).toBeDisabled();
  await page.getByLabel("I compared the ticked entries with the official document").check();
  await page.getByRole("button", { name: "Mark 2 entries as checked" }).click();
  await expect(page.getByText("2 of 2 entries checked")).toBeVisible();
  await scan(page, "syllabus checking");
  await signOut(page);
  await signIn(page, "approver@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Quality checks" }).click();
  await page.getByRole("tab", { name: "Syllabus checking" }).click();
  await page.getByLabel("Exam profile").selectOption("JEE_MAIN_P1-2027"); await page.getByRole("button", { name: "Open" }).click();
  await page.getByRole("button", { name: "Sign off the whole map" }).click();
  await expect(page.getByText("status VERIFIED")).toBeVisible();
});

test("launch readiness: nothing is complete; the platform admin agrees thresholds, decides sourcing and records evidence", async ({ page }) => {
  await signIn(page, "platform.admin@neetiitpro.local");
  await nav(page).getByRole("link", { name: "Launch readiness" }).click();
  for (const e of ["NEET-UG 2027", "JEE Main 2027", "JEE Advanced 2027"]) await expect(page.getByRole("heading", { name: new RegExp(`${e}.*Not yet`) })).toBeVisible();
  await expect(page.getByText(/PROPOSED defaults/)).toBeVisible();
  await scan(page, "launch page");
  await page.getByRole("button", { name: "Agree these thresholds (with the academic lead)" }).click();
  await expect(page.getByText("Agreed by the owner.")).toBeVisible();
  const bio = () => page.getByRole("row").filter({ hasText: "NEET-UG" }).filter({ hasText: "biology" });
  await page.getByLabel("Source for NEET-UG biology").selectOption("LICENSED");
  await bio().getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Name the licence or licensor")).toBeVisible();
  await bio().getByLabel("Note").fill("E2E Licensor Pvt Ltd");
  await bio().getByRole("button", { name: "Save" }).click();
  await expect(bio()).toContainText("Licensed content");
  await page.getByLabel("Evidence for").selectOption("BACKEND_TESTS");
  await page.getByLabel("Evidence (link, report name, date)").fill("E2E: backend tests on the release build");
  await page.getByRole("button", { name: "Record evidence" }).click();
  await expect(page.getByRole("listitem").filter({ hasText: "Backend test run" })).toContainText("Passes");
  await signOut(page);
  await signIn(page, "student@demo.neetiitpro.local");
  await page.goto("/curriculum");
  await expect(page.getByRole("list", { name: "Launch status" })).toContainText("In preparation");
});
