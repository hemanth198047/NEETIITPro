package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 3: blueprint assembly, assignments with windows, delayed solutions, gradebook and audited regrading. */
class AssignmentIT {
  static final String TEACHER = "teacher@demo.neetiitpro.local", ADMIN = "admin@demo.neetiitpro.local", S1 = "student@demo.neetiitpro.local", S2 = "student2@demo.neetiitpro.local", NORTH = "student@north.neetiitpro.local";

  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }

  static ObjectNode blueprint(int physics, int chemistry, String scheme, long seed) {
    ObjectNode b = o().put("schemeSource", scheme).put("seed", seed);
    ArrayNode subj = b.putArray("subjects");
    subj.addObject().put("subject", "PHYSICS").put("count", physics);
    subj.addObject().put("subject", "CHEMISTRY").put("count", chemistry);
    b.putObject("difficultyMix").put("easy", 0.4).put("medium", 0.3).put("hard", 0.3);
    return b;
  }

  static String createTest(String title, int durationSec, int physics, int chemistry) throws Exception {
    var a = call("POST", "/api/v1/teacher/tests/assemble", TEACHER, blueprint(physics, chemistry, "PRACTICE", 7));
    assertEquals(200, a.status(), a.body().toString());
    ArrayNode ids = Json.arr(); a.body().get("selected").forEach(s -> ids.add(s.get("id").asText()));
    ObjectNode req = o().put("title", title).put("durationSec", durationSec).put("schemeSource", "PRACTICE"); req.set("questionIds", ids);
    var t = call("POST", "/api/v1/teacher/tests", TEACHER, req);
    assertEquals(201, t.status(), t.body().toString());
    return t.body().get("id").asText();
  }

  static String assign(String testId, Instant opens, Instant closes, String release) throws Exception {
    var r = call("POST", "/api/v1/teacher/assignments", ADMIN, o().put("testId", testId).put("opensAt", opens.toString()).put("closesAt", closes.toString()).put("solutionRelease", release)); // institute-wide: admins only
    assertEquals(201, r.status(), r.body().toString());
    return r.body().get("id").asText();
  }

  static void sql(String stmt) throws Exception { ApiSupport.db().tx(c -> { try (Statement s = c.createStatement()) { s.execute(stmt); } return null; }); }

  /** Answers every question with its first option / a number, then submits. */
  static JsonNode takeAndSubmit(String who, String testId) throws Exception {
    var st = call("POST", "/api/v1/tests/" + testId + "/attempts", who, null);
    assertTrue(st.status() == 201 || st.status() == 200, st.body().toString());
    String aid = st.body().get("attemptId").asText(); int seq = 1;
    for (JsonNode it : st.body().get("items")) {
      JsonNode q = it.get("question"); ObjectNode ans = o();
      if (q.get("qtype").asText().equals("NUMERIC")) ans.put("value", "1"); else ans.putArray("selected").add(q.get("options").get(0).get("id").asText());
      var r = call("PUT", "/api/v1/attempts/" + aid + "/responses/" + q.get("id").asText(), who, o().put("clientSeq", seq++).put("clientEventId", UUID.randomUUID().toString()).set("answer", ans));
      assertEquals(200, r.status(), r.body().toString());
    }
    var sub = call("POST", "/api/v1/attempts/" + aid + "/submit", who, null);
    assertEquals(200, sub.status(), sub.body().toString());
    return sub.body();
  }

  @Test void assemblerIsDeterministicReportsShortfallAndRespectsTheScheme() throws Exception {
    var a1 = call("POST", "/api/v1/teacher/tests/assemble", TEACHER, blueprint(3, 3, "PRACTICE", 11));
    var a2 = call("POST", "/api/v1/teacher/tests/assemble", TEACHER, blueprint(3, 3, "PRACTICE", 11));
    assertEquals(200, a1.status(), a1.body().toString());
    assertEquals(a1.body().get("selected").toString(), a2.body().get("selected").toString(), "same blueprint and seed give the same paper");
    assertEquals(6, a1.body().get("selected").size());
    assertTrue(a1.body().get("complete").asBoolean());
    for (JsonNode r : a1.body().get("report")) assertEquals(0, r.get("shortfall").asInt());
    // asking for more than exists reports the shortfall instead of padding
    // (the bank grows as content is added and a section is capped at 200, so narrow the section to one
    // physics chapter and ask for five more of its questions than are stored)
    int physics = ApiSupport.db().tx(c -> ((Number) app.neetiitpro.platform.Db.one(c,
        "SELECT count(*) AS n FROM content_items WHERE item_type = 'QUESTION' AND subject = 'PHYSICS' AND concept_code = 'PHY.U.KINEMATICS' AND published_version IS NOT NULL").orElseThrow().get("n")).intValue());
    int ask = physics + 5;
    assertTrue(ask <= 200, "the chapter used for the shortfall check must stay under the section cap");
    ObjectNode bigBp = blueprint(ask, 1, "PRACTICE", 1);
    ((ObjectNode) bigBp.get("subjects").get(0)).putArray("conceptCodes").add("PHY.U.KINEMATICS");
    var big = call("POST", "/api/v1/teacher/tests/assemble", TEACHER, bigBp);
    assertEquals(200, big.status(), big.body().toString());
    assertFalse(big.body().get("complete").asBoolean());
    assertEquals(ask, big.body().get("report").get(0).get("shortfall").asInt() + big.body().get("report").get(0).get("selected").asInt());
    assertTrue(big.body().get("report").get(0).get("shortfall").asInt() > 0);
    assertTrue(big.body().get("warnings").toString().contains("PHYSICS"));
    // NEET draft scheme only defines SINGLE: numeric and multi questions must not be selected
    var neet = call("POST", "/api/v1/teacher/tests/assemble", TEACHER, blueprint(10, 10, "profile:NEET_UG-2026", 3));
    assertEquals(200, neet.status(), neet.body().toString());
    for (JsonNode s : neet.body().get("selected")) assertEquals("SINGLE", s.get("type").asText());
    assertTrue(neet.body().get("schemeLabel").asText().contains("DRAFT"));
    assertTrue(neet.body().get("schemeLabel").asText().contains("Not an official simulation"));
    // JEE Advanced has no extracted scheme: refuse rather than guess
    var adv = call("POST", "/api/v1/teacher/tests/assemble", TEACHER, blueprint(2, 2, "profile:JEE_ADVANCED-2026", 3));
    assertEquals(409, adv.status()); assertEquals("NO_VERIFIED_SCHEME", adv.body().get("error").asText());
    // exposure control: once used, a question is skipped when maxQuestionUses=1
    String tid = createTest("Exposure probe " + UUID.randomUUID().toString().substring(0, 4), 600, 2, 2);
    assertNotNull(tid);
    ObjectNode limited = blueprint(2, 2, "PRACTICE", 7); limited.put("maxQuestionUses", 1);
    var lim = call("POST", "/api/v1/teacher/tests/assemble", TEACHER, limited);
    for (JsonNode s : lim.body().get("selected")) assertEquals(0, s.get("previousUses").asInt());
    // roles
    assertEquals(403, call("POST", "/api/v1/teacher/tests/assemble", S1, blueprint(1, 1, "PRACTICE", 1)).status());
    assertEquals(401, ApiSupport.call("POST", "/api/v1/teacher/tests/assemble", null, blueprint(1, 1, "PRACTICE", 1)).status());
  }

  @Test void createTestValidatesQuestionsAndSchemeCompatibility() throws Exception {
    ObjectNode dup = o().put("title", "Dup test").put("durationSec", 600).put("schemeSource", "PRACTICE"); dup.putArray("questionIds").add("q-phy-04").add("q-phy-04");
    assertEquals(400, call("POST", "/api/v1/teacher/tests", TEACHER, dup).status());
    ObjectNode numericUnderNeet = o().put("title", "Bad scheme test").put("durationSec", 600).put("schemeSource", "profile:NEET_UG-2026"); numericUnderNeet.putArray("questionIds").add("q-phy-02");
    var r = call("POST", "/api/v1/teacher/tests", TEACHER, numericUnderNeet);
    assertEquals(400, r.status()); assertTrue(r.body().get("message").asText().contains("does not define"));
    ObjectNode unknown = o().put("title", "Unknown q").put("durationSec", 600).put("schemeSource", "PRACTICE"); unknown.putArray("questionIds").add("nope");
    assertEquals(400, call("POST", "/api/v1/teacher/tests", TEACHER, unknown).status());
    ObjectNode shortDur = o().put("title", "Too short").put("durationSec", 10).put("schemeSource", "PRACTICE"); shortDur.putArray("questionIds").add("q-phy-04");
    assertEquals(400, call("POST", "/api/v1/teacher/tests", TEACHER, shortDur).status());
  }

  @Test void assignmentWindowsAreEnforcedAndGiveOneAttempt() throws Exception {
    String tid = createTest("Window test " + UUID.randomUUID().toString().substring(0, 4), 300, 2, 2);
    // not visible and not startable before any assignment exists
    assertEquals(409, call("POST", "/api/v1/tests/" + tid + "/attempts", S1, null).status());
    assertFalse(call("GET", "/api/v1/tests", S1, null).body().get("tests").toString().contains(tid));
    // window shorter than the test is refused
    assertEquals(400, call("POST", "/api/v1/teacher/assignments", ADMIN, o().put("testId", tid).put("opensAt", Instant.now().toString()).put("closesAt", Instant.now().plusSeconds(100).toString())).status());
    assertEquals(400, call("POST", "/api/v1/teacher/assignments", ADMIN, o().put("testId", tid).put("opensAt", "tomorrow").put("closesAt", "later")).status());
    // an upcoming window does not open yet
    assign(tid, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200), "AFTER_WINDOW");
    var early = call("POST", "/api/v1/tests/" + tid + "/attempts", S1, null);
    assertEquals(409, early.status()); assertEquals("NOT_OPEN", early.body().get("error").asText());
    assertTrue(call("GET", "/api/v1/tests", S1, null).body().get("tests").toString().contains(tid), "assigned tests are listed so students can see the schedule");
    // an open window: attempt starts, deadline is capped by the window close, one attempt only
    String aid = assign(tid, Instant.now().minusSeconds(60), Instant.now().plusSeconds(400), "AFTER_WINDOW");
    var st = call("POST", "/api/v1/tests/" + tid + "/attempts", S1, null);
    assertEquals(201, st.status(), st.body().toString());
    assertTrue(Instant.parse(st.body().get("deadlineAt").asText()).isBefore(Instant.now().plusSeconds(401)), "window close is a hard stop");
    String attempt = st.body().get("attemptId").asText();
    assertEquals(200, call("POST", "/api/v1/attempts/" + attempt + "/submit", S1, null).status());
    var again = call("POST", "/api/v1/tests/" + tid + "/attempts", S1, null);
    assertEquals(409, again.status()); assertEquals("ALREADY_ATTEMPTED", again.body().get("error").asText());
    // a different student can still take it; another institute cannot see or start it
    assertEquals(201, call("POST", "/api/v1/tests/" + tid + "/attempts", S2, null).status());
    assertEquals(404, call("POST", "/api/v1/tests/" + tid + "/attempts", NORTH, null).status());
    assertNotNull(aid);
  }

  @Test void solutionsAndRepairPlanAreWithheldUntilTheWindowCloses() throws Exception {
    String tid = createTest("Delayed test " + UUID.randomUUID().toString().substring(0, 4), 300, 2, 2);
    String asg = assign(tid, Instant.now().minusSeconds(60), Instant.now().plusSeconds(600), "AFTER_WINDOW");
    var res = takeAndSubmit(S1, tid);
    assertEquals("SUBMITTED", res.get("status").asText());
    assertTrue(res.get("result").get("total").has("score"), "the total is visible");
    assertTrue(res.get("solutionsWithheld").asBoolean());
    assertFalse(res.get("result").has("items"), "per-question outcomes would leak the key");
    for (JsonNode it : res.get("items")) { assertFalse(it.has("answerKey")); assertFalse(it.has("solution")); assertFalse(it.has("scored")); }
    String aid = res.get("attemptId").asText();
    var plan = call("GET", "/api/v1/attempts/" + aid + "/remediation", S1, null);
    assertEquals(409, plan.status()); assertEquals("SOLUTIONS_WITHHELD", plan.body().get("error").asText());
    // the window closes: now everything is released
    sql("UPDATE test_assignments SET opens_at = now() - interval '2 days', closes_at = now() - interval '1 second' WHERE id = '" + asg + "'");
    var after = call("GET", "/api/v1/attempts/" + aid, S1, null).body();
    assertFalse(after.has("solutionsWithheld") && after.get("solutionsWithheld").asBoolean());
    assertTrue(after.get("result").has("items"));
    assertTrue(after.get("items").get(0).has("solution"));
    assertEquals(200, call("GET", "/api/v1/attempts/" + aid + "/remediation", S1, null).status());
    // AFTER_SUBMIT assignments release immediately
    String t2 = createTest("Immediate test " + UUID.randomUUID().toString().substring(0, 4), 300, 2, 2);
    assign(t2, Instant.now().minusSeconds(60), Instant.now().plusSeconds(600), "AFTER_SUBMIT");
    assertTrue(takeAndSubmit(S1, t2).get("items").get(0).has("solution"));
  }

  @Test void gradebookShowsOnlyThisInstitutesStudentsAndRawMarks() throws Exception {
    String tid = createTest("Gradebook test " + UUID.randomUUID().toString().substring(0, 4), 300, 2, 2);
    String asg = assign(tid, Instant.now().minusSeconds(60), Instant.now().plusSeconds(600), "AFTER_WINDOW");
    takeAndSubmit(S1, tid);
    assertEquals(403, call("GET", "/api/v1/teacher/assignments/" + asg + "/results", TEACHER, null).status(), "institute-wide results are for institute admins");
    var g = call("GET", "/api/v1/teacher/assignments/" + asg + "/results", ADMIN, null);
    assertEquals(200, g.status(), g.body().toString());
    assertEquals(1, g.body().get("submittedCount").asInt());
    assertTrue(g.body().get("studentCount").asInt() >= 2);
    boolean notStarted = false; for (JsonNode r : g.body().get("rows")) notStarted |= r.get("status").asText().equals("NOT_STARTED");
    assertTrue(notStarted);
    assertFalse(g.body().get("rows").toString().toLowerCase().contains("rank"), "no rank or percentile is shown for any student");
    assertTrue(g.body().get("note").asText().contains("not a rank"));
    sql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), (SELECT tenant_id FROM users WHERE email = '" + NORTH + "'), 'teacher@north.neetiitpro.local', 'North Teacher', password_hash, 'ACTIVE' FROM users WHERE email = '" + TEACHER + "' ON CONFLICT (email) DO NOTHING");
    sql("INSERT INTO user_roles(user_id, role) SELECT id, 'TEACHER' FROM users WHERE email = 'teacher@north.neetiitpro.local' ON CONFLICT DO NOTHING");
    assertEquals(403, call("GET", "/api/v1/teacher/assignments/" + asg + "/results", S1, null).status());
    assertEquals(404, call("GET", "/api/v1/teacher/assignments/" + asg + "/results", "teacher@north.neetiitpro.local", null).status(), "another institute's teacher cannot read it");
  }

  @Test void regradingIsExplicitAuditedExplainedToStudentsAndTenantScoped() throws Exception {
    // a corrected version 2 of a seeded SINGLE question whose key moves from its current option to another option
    String qid = "q-phy-04";
    var keys = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT answer_key->'correct'->>0 AS k, (SELECT o->>'id' FROM question_versions q2, jsonb_array_elements(q2.options) o WHERE q2.question_id = 'q-phy-04' AND q2.version = 1 AND o->>'id' <> q2.answer_key->'correct'->>0 LIMIT 1) AS other FROM question_versions WHERE question_id = 'q-phy-04' AND version = 1").orElseThrow());
    String oldKey = keys.str("k"), newKey = keys.str("other");
    sql("INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256) "
        + "SELECT question_id, 2, qtype, stem, options, '{\"correct\":[\"" + newKey + "\"]}'::jsonb, hints, 'Corrected solution text for the regrade test.', difficulty, expected_time_sec, cognitive_level, 'regrade-test-' || gen_random_uuid() FROM question_versions WHERE question_id = '" + qid + "' AND version = 1 ON CONFLICT DO NOTHING");
    ObjectNode req = o().put("title", "Regrade test " + UUID.randomUUID().toString().substring(0, 4)).put("durationSec", 300).put("schemeSource", "PRACTICE"); req.putArray("questionIds").add(qid);
    var t = call("POST", "/api/v1/teacher/tests", TEACHER, req); assertEquals(201, t.status(), t.body().toString());
    String tid = t.body().get("id").asText();
    assign(tid, Instant.now().minusSeconds(60), Instant.now().plusSeconds(600), "AFTER_SUBMIT");
    // the student answers the old key (correct under v1)
    var st = call("POST", "/api/v1/tests/" + tid + "/attempts", S1, null); String aid = st.body().get("attemptId").asText();
    call("PUT", "/api/v1/attempts/" + aid + "/responses/" + qid, S1, o().put("clientSeq", 1).put("clientEventId", UUID.randomUUID().toString()).set("answer", o().set("selected", Json.arr().add(oldKey))));
    var done = call("POST", "/api/v1/attempts/" + aid + "/submit", S1, null).body();
    assertEquals("4", done.get("result").get("total").get("score").asText().replaceAll("\\.00$", ""));
    String reason = "The original answer key was wrong; option a is correct.";
    assertEquals(403, call("POST", "/api/v1/teacher/tests/" + tid + "/regrade", S1, o().put("questionId", qid).put("toVersion", 2).put("reason", reason)).status());
    assertEquals(400, call("POST", "/api/v1/teacher/tests/" + tid + "/regrade", TEACHER, o().put("questionId", qid).put("toVersion", 2).put("reason", "short")).status());
    assertEquals(400, call("POST", "/api/v1/teacher/tests/" + tid + "/regrade", TEACHER, o().put("questionId", qid).put("toVersion", 9).put("reason", reason)).status());
    assertEquals(400, call("POST", "/api/v1/teacher/tests/" + tid + "/regrade", TEACHER, o().put("questionId", "q-chem-01").put("toVersion", 1).put("reason", reason)).status());
    // dry run changes nothing
    var dry = call("POST", "/api/v1/teacher/tests/" + tid + "/regrade", TEACHER, o().put("questionId", qid).put("toVersion", 2).put("reason", reason).put("dryRun", true));
    assertEquals(200, dry.status(), dry.body().toString());
    assertEquals(1, dry.body().get("attemptsAffected").asInt()); assertEquals(1, dry.body().get("scoresDown").asInt());
    assertEquals(0, call("GET", "/api/v1/attempts/" + aid, S1, null).body().get("regrades").size());
    // real regrade: score 4 -> -1, student sees why
    var real = call("POST", "/api/v1/teacher/tests/" + tid + "/regrade", TEACHER, o().put("questionId", qid).put("toVersion", 2).put("reason", reason));
    assertEquals(200, real.status(), real.body().toString());
    var view = call("GET", "/api/v1/attempts/" + aid, S1, null).body();
    assertEquals("-1", view.get("result").get("total").get("score").asText().replaceAll("\\.00$", ""));
    assertEquals(1, view.get("regrades").size());
    assertEquals(reason, view.get("regrades").get(0).get("reason").asText());
    assertEquals(2, view.get("regrades").get(0).get("toVersion").asInt());
    assertEquals(1, view.get("regrades").get(0).get("fromVersion").asInt());
    // repeating is a no-op (attempt already on v2), and the change is in the audit log
    assertEquals(0, call("POST", "/api/v1/teacher/tests/" + tid + "/regrade", TEACHER, o().put("questionId", qid).put("toVersion", 2).put("reason", reason)).body().get("attemptsAffected").asInt());
    // every real (non-dry) request is audited, including the no-op repeat; dry runs are not
    var audits = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.query(c, "SELECT details FROM audit_log WHERE action = 'test.regrade' AND target_id = ? ORDER BY id", tid));
    assertEquals(2, audits.size());
    assertEquals(1, audits.get(0).json("details").get("attempts").asInt());
    assertEquals(0, audits.get(1).json("details").get("attempts").asInt());
    assertEquals(reason, audits.get(0).json("details").get("reason").asText());
  }
}
