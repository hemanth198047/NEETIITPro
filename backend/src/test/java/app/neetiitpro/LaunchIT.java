package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 9 release gates: nothing is "complete" until every objective, language and piece of evidence passes. */
class LaunchIT {
  static final String PLATFORM = "platform.admin@neetiitpro.local", APPROVER = "approver@neetiitpro.local", REVIEWER = "reviewer@neetiitpro.local", AUTHOR = "author@neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static JsonNode exam(JsonNode report, String code) { for (JsonNode e : report.get("exams")) if (e.get("exam").asText().equals(code)) return e; return null; }
  static boolean gate(JsonNode gates, String name) { for (JsonNode g : gates) if (g.get("gate").asText().equals(name)) return g.get("passed").asBoolean(); throw new AssertionError("no gate " + name); }

  @Test void byDefaultNothingIsCompleteAndThresholdsAreOnlyProposed() throws Exception {
    var s = call("GET", "/api/v1/launch/settings", REVIEWER, null).body();
    assertFalse(s.at("/gates/agreed").asBoolean()); assertTrue(s.at("/gates/note").asText().contains("PROPOSED"));
    assertEquals(3, s.get("scope").size()); assertEquals("en,hi,te", s.get("scope").get(0).get("languages").asText());
    assertEquals(403, call("GET", "/api/v1/launch/settings", "student@demo.neetiitpro.local", null).status());
    assertEquals(403, call("GET", "/api/v1/launch/readiness", REVIEWER, null).status(), "the full report is for approvers and the platform admin");
    var r = call("GET", "/api/v1/launch/readiness", APPROVER, null).body();
    for (JsonNode e : r.get("exams")) assertFalse(e.get("ready").asBoolean(), e.get("exam").asText());
    assertFalse(gate(r.get("platformGates"), "GATES_AGREED"));
    var pub = call("GET", "/api/v1/launch/status", "student@demo.neetiitpro.local", null).body();
    for (JsonNode e : pub.get("exams")) { assertFalse(e.get("complete").asBoolean()); assertTrue(e.get("label").asText().startsWith("In preparation")); }
    assertNull(pub.get("exams").get(0).get("objectivesNotReady"), "learners get no internal detail");
  }

  @Test void settingsChangesAreValidatedAndOnlyForThePlatformAdmin() throws Exception {
    ObjectNode g = o().put("minWorkedExamples", 3).put("minQuestions", 10).put("minMockTests", 3).put("auditSamplePercent", 10).put("auditMaxSubstantivePer100", 1).put("pilotMinLearners", 20).put("pilotMaxUnclearPercent", 25);
    assertEquals("CONFIRMATION_REQUIRED", call("PUT", "/api/v1/launch/gates", PLATFORM, g).body().get("error").asText());
    assertEquals(403, call("PUT", "/api/v1/launch/gates", APPROVER, g.deepCopy().put("agree", true)).status());
    assertEquals(400, call("PUT", "/api/v1/launch/gates", PLATFORM, g.deepCopy().put("minQuestions", 0).put("agree", true)).status());
    assertEquals(400, call("PUT", "/api/v1/launch/sourcing/NEET_UG/PHYSICS", PLATFORM, o().put("source", "LICENSED")).status(), "name the licensor");
    assertEquals(400, call("PUT", "/api/v1/launch/sourcing/NEET_UG/PHYSICS", PLATFORM, o().put("source", "WHATEVER")).status());
    assertEquals(404, call("PUT", "/api/v1/launch/sourcing/NEET_UG/MATHEMATICS", PLATFORM, o().put("source", "EDUCATORS")).status(), "NEET has no mathematics");
    assertEquals(400, call("POST", "/api/v1/launch/attestations", PLATFORM, o().put("kind", "BACKEND_TESTS").put("evidence", "ok")).status(), "evidence must say something");
    assertEquals(400, call("POST", "/api/v1/launch/attestations", PLATFORM, o().put("kind", "VIBES").put("evidence", "trust me, it works")).status());
  }

  /** One objective, in three languages, with every piece of human evidence: only then is it ready; only with the platform evidence too is the exam complete. */
  @Test void anObjectiveIsReadyOnlyWithEveryPieceOfEvidenceAndTheExamOnlyWithThePlatformEvidence() throws Exception {
    String tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase(), concept = "PHY.P9TEST.C" + tag.replaceAll("[^A-Z0-9]", "0"); // its own concept: other tests publish content for shared ones
    PlanningIT.sql("INSERT INTO concepts(code, subject, title) VALUES ('" + concept + "', 'PHYSICS', 'Launch test concept')");
    PlanningIT.sql("INSERT INTO exam_profiles(id, exam_code, edition_year, status, label, rules, rules_sha256) SELECT 'NEET_UG-2027', 'NEET_UG', 2027, 'VERIFIED', 'NEET-UG 2027 (test)', rules, rules_sha256 FROM exam_profiles WHERE exam_code = 'NEET_UG' AND edition_year = 2026 ON CONFLICT DO NOTHING");
    PlanningIT.sql("DELETE FROM syllabus_concept_map WHERE syllabus_node_id IN (SELECT id FROM syllabus_nodes WHERE exam_profile_id = 'NEET_UG-2027')");
    PlanningIT.sql("DELETE FROM syllabus_nodes WHERE exam_profile_id = 'NEET_UG-2027' AND parent_id IS NOT NULL"); PlanningIT.sql("DELETE FROM syllabus_nodes WHERE exam_profile_id = 'NEET_UG-2027'");
    PlanningIT.sql("INSERT INTO syllabus_nodes(id, exam_profile_id, parent_id, level, subject, title, ordinal, verification) VALUES ('NU27-PHY', 'NEET_UG-2027', NULL, 'SUBJECT', 'PHYSICS', 'Physics', 0, 'VERIFIED'), ('NU27-PHY-PROJ', 'NEET_UG-2027', 'NU27-PHY', 'TOPIC', 'PHYSICS', 'Projectile motion', 1, 'VERIFIED')");
    PlanningIT.sql("INSERT INTO syllabus_concept_map VALUES ('NU27-PHY-PROJ', '" + concept + "')");
    PlanningIT.sql("UPDATE launch_gates SET min_worked_examples = 1, min_questions = 1, min_mock_tests = 0, pilot_min_learners = 1, pilot_max_unclear_percent = 25 WHERE id = 1");
    try {
      JsonNode e = exam(call("GET", "/api/v1/launch/readiness", APPROVER, null).body(), "NEET_UG");
      assertEquals(1, e.at("/objectives/total").asInt()); assertEquals(0, e.at("/objectives/ready").asInt());
      assertTrue(e.get("objectivesNotReady").get(0).get("missing").toString().contains("LESSON: no published, human-reviewed lesson"));

      String lid = "lesson-p9-" + tag.toLowerCase(); String uid = PrivacyIT.uid(AUTHOR).toString(), rid = PrivacyIT.uid(REVIEWER).toString();
      String body = "{\"sections\":[{\"id\":\"s1\",\"title\":\"Example\",\"modes\":[],\"blocks\":[{\"type\":\"example\",\"text\":\"worked\"}]}]}";
      PlanningIT.sql("INSERT INTO content_items(item_type, item_id, tenant_id, subject, concept_code, latest_version, published_version, workflow_state, academic_status, author_id, author_label, license, rights_status, provenance) VALUES ('LESSON','" + lid + "',NULL,'PHYSICS','" + concept + "',1,1,'PUBLISHED','HUMAN_REVIEWED','" + uid + "','Author','original','ORIGINAL','EDUCATOR_ORIGINAL')");
      PlanningIT.sql("INSERT INTO lesson_versions(lesson_id, version, title, body, content_sha256) VALUES ('" + lid + "', 1, 'Projectiles', '" + body + "'::jsonb, 'x')");
      String qid = QualityIT.question("PHYSICS", concept, "SINGLE", "{\"correct\":[\"B\"]}");
      var miss = exam(call("GET", "/api/v1/launch/readiness", APPROVER, null).body(), "NEET_UG").get("objectivesNotReady").get(0).get("missing").toString();
      for (String need : new String[] {"PILOT", "TRANSLATION_HI", "TRANSLATION_TE", "QUESTIONS: 0", "QUESTION_TRANSLATION_HI"}) assertTrue(miss.contains(need), need + " in " + miss);
      assertTrue(miss.contains("1 reviewed but key not independently checked"), "the report says why a reviewed question does not count");

      for (String l : new String[] {"hi", "te"}) PlanningIT.sql("INSERT INTO lesson_translations(lesson_id, language, source_version, title, body, origin, status, translator_id, reviewer_id) VALUES ('" + lid + "','" + l + "',1,'t','" + body + "'::jsonb,'HUMAN','APPROVED','" + uid + "','" + rid + "')");
      assertTrue(call("POST", "/api/v1/studio/questions/" + qid + "/key-check", REVIEWER, o().set("answer", o().set("selected", Json.arr().add("B")))).body().get("matches").asBoolean());
      for (String l : new String[] {"hi", "te"}) {
        ObjectNode t = o().put("stem", "stem " + l).put("solution", "sol " + l); t.putArray("hints").add("hint " + l); var op = t.putArray("options"); for (String i : new String[] {"A", "B", "C"}) op.addObject().put("id", i).put("text", i + l);
        assertEquals(200, call("PUT", "/api/v1/studio/questions/" + qid + "/translations/" + l, AUTHOR, t).status());
        assertEquals(200, call("POST", "/api/v1/studio/questions/" + qid + "/translations/" + l + "/approve", REVIEWER, o()).status());
      }
      String s = PlanningIT.newStudent("pilot-" + tag.toLowerCase());
      assertEquals(200, call("POST", "/api/v1/clarity", s, o().put("itemType", "LESSON").put("itemId", lid).put("clear", true)).status());
      e = exam(call("GET", "/api/v1/launch/readiness", APPROVER, null).body(), "NEET_UG");
      assertEquals(1, e.at("/objectives/ready").asInt(), e.toString());
      assertFalse(e.get("ready").asBoolean(), "objectives alone are not enough: " + e.get("summary").asText());

      for (String subj : new String[] {"PHYSICS", "CHEMISTRY", "BIOLOGY"}) assertEquals(200, call("PUT", "/api/v1/launch/sourcing/NEET_UG/" + subj, PLATFORM, o().put("source", "EDUCATORS")).status());
      assertEquals(200, call("PUT", "/api/v1/launch/gates", PLATFORM, o().put("minWorkedExamples", 1).put("minQuestions", 1).put("minMockTests", 0).put("auditSamplePercent", 10).put("auditMaxSubstantivePer100", 1).put("pilotMinLearners", 1).put("pilotMaxUnclearPercent", 25).put("agree", true)).status());
      for (String k : new String[] {"BACKEND_TESTS", "BROWSER_TESTS", "MANUAL_ACCESSIBILITY", "SECURITY_TEST", "LEGAL_REVIEW", "CA_TAX_REVIEW", "PILOT_REPORT", "DEVICE_TEST"})
        assertEquals(201, call("POST", "/api/v1/launch/attestations", PLATFORM, o().put("kind", k).put("evidence", "Test evidence for " + k)).status());
      for (String k : new String[] {"TERMS", "PRIVACY", "GUARDIAN"})
        call("POST", "/api/v1/admin/legal-notices", PLATFORM, o().put("kind", k).put("version", "launch-" + tag).put("url", "https://example.org/" + k).put("summary", "Reviewed notice for testing").put("legallyReviewed", true));
      assertEquals(200, call("PUT", "/api/v1/admin/tax", PLATFORM, o().put("mode", "NOT_REGISTERED").put("confirm", true)).status());
      e = exam(call("GET", "/api/v1/launch/readiness", APPROVER, null).body(), "NEET_UG");
      assertTrue(e.get("ready").asBoolean(), e.toString());
      JsonNode pub = exam(call("GET", "/api/v1/launch/status", "student@demo.neetiitpro.local", null).body(), "NEET_UG");
      assertTrue(pub.get("complete").asBoolean()); assertEquals("Complete for 2027", pub.get("label").asText());
      assertFalse(exam(call("GET", "/api/v1/launch/status", s, null).body(), "JEE_MAIN_P1").get("complete").asBoolean(), "other exams stay in preparation");

      String s2 = PlanningIT.newStudent("pilot2-" + tag.toLowerCase());
      call("POST", "/api/v1/clarity", s2, o().put("itemType", "LESSON").put("itemId", lid).put("clear", false).put("note", "lost me at the second step"));
      e = exam(call("GET", "/api/v1/launch/readiness", APPROVER, null).body(), "NEET_UG");
      assertFalse(e.get("ready").asBoolean()); assertTrue(e.toString().contains("PILOT_UNCLEAR"), e.toString());
    } finally {
      PlanningIT.sql("UPDATE launch_gates SET min_worked_examples = 3, min_questions = 10, min_mock_tests = 3, audit_sample_percent = 10, audit_max_substantive_per_100 = 1, pilot_min_learners = 20, pilot_max_unclear_percent = 25, agreed_by = NULL, agreed_at = NULL WHERE id = 1");
      PlanningIT.sql("UPDATE content_sourcing SET source = 'UNDECIDED', note = NULL, decided_by = NULL, decided_at = NULL");
      PlanningIT.sql("DELETE FROM launch_attestations");
      PlanningIT.sql("UPDATE tax_settings SET mode = 'NOT_CONFIGURED', confirmed_by = NULL, confirmed_at = NULL WHERE id = 1");
      PlanningIT.sql("DELETE FROM syllabus_concept_map WHERE syllabus_node_id IN (SELECT id FROM syllabus_nodes WHERE exam_profile_id = 'NEET_UG-2027')");
      PlanningIT.sql("DELETE FROM syllabus_nodes WHERE exam_profile_id = 'NEET_UG-2027' AND parent_id IS NOT NULL"); PlanningIT.sql("DELETE FROM syllabus_nodes WHERE exam_profile_id = 'NEET_UG-2027'");
      PlanningIT.sql("DELETE FROM exam_profiles WHERE id = 'NEET_UG-2027'");
    }
  }
}
