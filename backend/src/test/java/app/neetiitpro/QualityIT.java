package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 9 quality workflow: blind key checks, question translations, sample audits, pilot clarity and provenance labels. */
class QualityIT {
  static final String AUTHOR = "author@neetiitpro.local", REVIEWER = "reviewer@neetiitpro.local", APPROVER = "approver@neetiitpro.local", CONCEPT = "PHY.KIN.PROJECTILE";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }

  /** A published, human-reviewed (non-demo) question written by the author. Returns its id. */
  static String question(String subject, String concept, String qtype, String key) throws Exception {
    String qid = "q-p9-" + UUID.randomUUID().toString().substring(0, 8); UUID author = PrivacyIT.uid(AUTHOR);
    String opts = qtype.equals("NUMERIC") ? null : "[{\"id\":\"A\",\"text\":\"one\",\"whyWrong\":\"x\"},{\"id\":\"B\",\"text\":\"two\",\"whyWrong\":\"y\"},{\"id\":\"C\",\"text\":\"three\",\"whyWrong\":\"z\"}]";
    ApiSupport.db().tx(c -> {
      Db.update(c, "INSERT INTO content_items(item_type, item_id, tenant_id, subject, concept_code, latest_version, published_version, workflow_state, academic_status, author_id, author_label, license, rights_status, provenance) VALUES ('QUESTION',?,NULL,?,?,1,1,'PUBLISHED','HUMAN_REVIEWED',?,'Author','original','ORIGINAL','EDUCATOR_ORIGINAL')", qid, subject, concept, author);
      return Db.update(c, "INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256) VALUES (?,1,?,?,?::jsonb,?::jsonb,'[\"Think about it\"]','Because.',2,60,'APPLY','x')",
          qid, qtype, "Phase 9 test stem " + qid, opts, key);
    });
    return qid;
  }

  @Test void keyChecksAreBlindIndependentAndRecordMismatches() throws Exception {
    String qid = question("PHYSICS", CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}");
    var task = call("GET", "/api/v1/studio/questions/" + qid + "/key-check", REVIEWER, null);
    assertEquals(200, task.status());
    for (String f : new String[] {"answerKey", "answer_key", "key", "correct", "solution", "hints"}) assertNull(task.body().get(f), "field " + f + " must not be sent");
    for (JsonNode op : task.body().get("options")) { assertNull(op.get("whyWrong"), "option explanations give the answer away"); assertEquals(2, op.size(), "only id and text"); }
    assertEquals(403, call("GET", "/api/v1/studio/questions/" + qid + "/key-check", AUTHOR, null).status(), "authors do not check their own keys");
    assertEquals(403, call("POST", "/api/v1/studio/questions/" + qid + "/key-check", "student@demo.neetiitpro.local", o()).status());
    assertTrue(call("GET", "/api/v1/studio/key-checks", REVIEWER, null).body().toString().contains(qid), "unchecked questions are queued");
    var wrong = call("POST", "/api/v1/studio/questions/" + qid + "/key-check", REVIEWER, o().set("answer", o().set("selected", Json.arr().add("A"))));
    assertEquals(200, wrong.status(), wrong.body().toString()); assertFalse(wrong.body().get("matches").asBoolean()); assertEquals("C", wrong.body().at("/key/correct/0").asText(), "the key is shown only after a mismatch");
    assertTrue(call("GET", "/api/v1/studio/key-checks", REVIEWER, null).body().toString().contains("MISMATCH_TO_RESOLVE"));
    var right = call("POST", "/api/v1/studio/questions/" + qid + "/key-check", APPROVER, o().set("answer", o().set("selected", Json.arr().add("C"))));
    assertTrue(right.body().get("matches").asBoolean()); assertNull(right.body().get("key"));
    assertFalse(call("GET", "/api/v1/studio/key-checks", REVIEWER, null).body().toString().contains(qid), "matched questions leave the queue");
    String num = question("PHYSICS", CONCEPT, "NUMERIC", "{\"value\":\"9.8\",\"absTol\":\"0.05\"}");
    assertTrue(call("POST", "/api/v1/studio/questions/" + num + "/key-check", REVIEWER, o().set("answer", o().put("value", "9.81"))).body().get("matches").asBoolean(), "within tolerance");
    assertFalse(call("POST", "/api/v1/studio/questions/" + num + "/key-check", REVIEWER, o().set("answer", o().put("value", "9.9"))).body().get("matches").asBoolean());
    assertEquals(400, call("POST", "/api/v1/studio/questions/" + num + "/key-check", REVIEWER, o().set("answer", o().put("value", ""))).status(), "an empty answer is not a check");
  }

  @Test void questionTranslationsAreStructureLockedReviewedByAnotherPersonAndExpire() throws Exception {
    String qid = question("PHYSICS", CONCEPT, "SINGLE", "{\"correct\":[\"B\"]}");
    ObjectNode hi = o().put("stem", "प्रश्न").put("solution", "क्योंकि"); hi.putArray("hints").add("सोचिए");
    var opts = hi.putArray("options"); for (String id : new String[] {"A", "B", "C"}) opts.addObject().put("id", id).put("text", "विकल्प " + id);
    ObjectNode bad = hi.deepCopy(); ((ArrayNode) bad.get("options")).remove(2);
    assertEquals("STRUCTURE_MISMATCH", call("PUT", "/api/v1/studio/questions/" + qid + "/translations/hi", AUTHOR, bad).body().get("error").asText());
    ObjectNode noHint = hi.deepCopy(); noHint.putArray("hints");
    assertEquals("STRUCTURE_MISMATCH", call("PUT", "/api/v1/studio/questions/" + qid + "/translations/hi", AUTHOR, noHint).body().get("error").asText());
    assertEquals(400, call("PUT", "/api/v1/studio/questions/" + qid + "/translations/fr", AUTHOR, hi).status());
    assertEquals(200, call("PUT", "/api/v1/studio/questions/" + qid + "/translations/hi", AUTHOR, hi).status());
    PlanningIT.sql("INSERT INTO user_roles(user_id, role) SELECT id, 'CONTENT_REVIEWER' FROM users WHERE email = '" + AUTHOR + "' ON CONFLICT DO NOTHING");
    try { ApiSupport.forget(AUTHOR); assertEquals(403, call("POST", "/api/v1/studio/questions/" + qid + "/translations/hi/approve", AUTHOR, o()).status(), "the translator cannot approve their own work"); }
    finally { PlanningIT.sql("DELETE FROM user_roles WHERE role = 'CONTENT_REVIEWER' AND user_id = (SELECT id FROM users WHERE email = '" + AUTHOR + "')"); ApiSupport.forget(AUTHOR); }
    assertEquals("APPROVED", call("POST", "/api/v1/studio/questions/" + qid + "/translations/hi/approve", REVIEWER, o()).body().get("status").asText());
    var en = call("GET", "/api/v1/studio/questions/" + qid + "/translations", AUTHOR, null).body().get("english");
    assertNotNull(en, "the question's own author gets the English source to translate (the blind key check is not for them)");
    assertTrue(en.get("options").size() >= 2); assertFalse(en.get("stem").asText().isBlank()); assertEquals(en.get("hints").size(), en.get("hintCount").asInt());
    var list = call("GET", "/api/v1/studio/questions/" + qid + "/translations", REVIEWER, null).body().get("translations").get(0);
    assertTrue(list.get("current").asBoolean()); assertEquals("प्रश्न", list.get("stem").asText());
    PlanningIT.sql("INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256) SELECT question_id, 2, qtype, stem || ' (edited)', options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, 'y' FROM question_versions WHERE question_id = '" + qid + "' AND version = 1");
    PlanningIT.sql("UPDATE content_items SET latest_version = 2, published_version = 2 WHERE item_id = '" + qid + "'");
    assertFalse(call("GET", "/api/v1/studio/questions/" + qid + "/translations", REVIEWER, null).body().at("/translations/0/current").asBoolean(), "an English change makes it out of date");
  }

  @Test void learnersSeeOnlyReviewedCurrentTranslationsAndOptionIdsNeverChange() throws Exception {
    String qid = question("PHYSICS", CONCEPT, "SINGLE", "{\"correct\":[\"A\"]}"), s = PlanningIT.newStudent("lang");
    ObjectNode te = o().put("stem", "తెలుగు ప్రశ్న").put("solution", "వివరణ"); te.putArray("hints").add("సూచన");
    var opts = te.putArray("options"); for (String id : new String[] {"A", "B", "C"}) opts.addObject().put("id", id).put("text", "ఎంపిక " + id);
    assertEquals(200, call("PUT", "/api/v1/studio/questions/" + qid + "/translations/te", AUTHOR, te).status());
    var draft = call("GET", "/api/v1/practice/questions/" + qid + "/hints/0?lang=te", s, null).body();
    assertEquals("en", draft.get("language").asText(), "a draft is never shown to learners"); assertEquals("Think about it", draft.get("hint").asText());
    assertEquals(200, call("POST", "/api/v1/studio/questions/" + qid + "/translations/te/approve", REVIEWER, o()).status());
    var hint = call("GET", "/api/v1/practice/questions/" + qid + "/hints/0?lang=te", s, null).body();
    assertEquals("te", hint.get("language").asText()); assertEquals("సూచన", hint.get("hint").asText());
    ObjectNode view = ApiSupport.db().tx(c -> app.neetiitpro.practice.PracticeModule.localize(c,
        app.neetiitpro.practice.PracticeModule.clientQuestion(Db.one(c, "SELECT * FROM question_versions WHERE question_id = ? AND version = 1", qid).get()), "te"));
    assertEquals("తెలుగు ప్రశ్న", view.get("stem").asText()); assertEquals("A", view.get("options").get(0).get("id").asText()); assertEquals("ఎంపిక A", view.get("options").get(0).get("text").asText());
    ObjectNode hiView = ApiSupport.db().tx(c -> app.neetiitpro.practice.PracticeModule.localize(c,
        app.neetiitpro.practice.PracticeModule.clientQuestion(Db.one(c, "SELECT * FROM question_versions WHERE question_id = ? AND version = 1", qid).get()), "hi"));
    assertEquals("en", hiView.get("language").asText()); assertTrue(hiView.get("translationNote").asText().contains("no reviewed Hindi translation"));
    var ans = call("POST", "/api/v1/practice/answer", s, o().put("questionId", qid).put("clientEventId", UUID.randomUUID().toString()).put("confidence", "HIGH").put("hintsUsed", 1).put("timeMs", 5000).set("answer", o().set("selected", Json.arr().add("A"))));
    assertEquals(200, ans.status(), ans.body().toString()); assertTrue(ans.body().toString().contains("CORRECT"), "the key is shared across languages: " + ans.body());
  }

  @Test void sampleAuditsHoldABatchWithSubstantiveErrors() throws Exception {
    PlanningIT.sql("UPDATE launch_gates SET audit_sample_percent = 100, audit_max_substantive_per_100 = 1 WHERE id = 1");
    try {
      String a = question("MATHEMATICS", CONCEPT, "SINGLE", "{\"correct\":[\"A\"]}"), b = question("MATHEMATICS", CONCEPT, "SINGLE", "{\"correct\":[\"B\"]}");
      assertEquals(403, call("POST", "/api/v1/studio/audits", REVIEWER, o().put("subject", "MATHEMATICS")).status(), "approvers start audits");
      var batch = call("POST", "/api/v1/studio/audits", APPROVER, o().put("subject", "MATHEMATICS")); assertEquals(201, batch.status(), batch.body().toString());
      String bid = batch.body().get("id").asText(); int n = batch.body().get("sampleSize").asInt();
      assertEquals(n, batch.body().get("population").asInt(), "100% sample"); assertTrue(batch.body().toString().contains(a) && batch.body().toString().contains(b));
      assertEquals(403, call("PUT", "/api/v1/studio/audits/" + bid + "/items/QUESTION/" + a, AUTHOR, o().put("outcome", "OK")).status());
      assertEquals(409, call("POST", "/api/v1/studio/audits/" + bid + "/close", APPROVER, o()).status(), "every sampled item first");
      assertEquals(400, call("PUT", "/api/v1/studio/audits/" + bid + "/items/QUESTION/" + a, REVIEWER, o().put("outcome", "SUBSTANTIVE")).status(), "findings need a description");
      for (JsonNode it : batch.body().get("items")) {
        boolean bad = it.get("itemId").asText().equals(a);
        assertEquals(200, call("PUT", "/api/v1/studio/audits/" + bid + "/items/" + it.get("itemType").asText() + "/" + it.get("itemId").asText(), REVIEWER,
            bad ? o().put("outcome", "SUBSTANTIVE").put("note", "Key is wrong: B is correct") : o().put("outcome", "OK")).status());
      }
      var closed = call("POST", "/api/v1/studio/audits/" + bid + "/close", APPROVER, o()); assertEquals("HELD", closed.body().get("status").asText(), closed.body().toString());
      assertEquals(409, call("PUT", "/api/v1/studio/audits/" + bid + "/items/QUESTION/" + b, REVIEWER, o().put("outcome", "OK")).status(), "closed audits are final");
    } finally { PlanningIT.sql("UPDATE launch_gates SET audit_sample_percent = 10, audit_max_substantive_per_100 = 1 WHERE id = 1"); }
  }

  @Test void pilotClarityIsAnsweredByStudentsAndReportedWithoutNames() throws Exception {
    String qid = question("CHEMISTRY", CONCEPT, "SINGLE", "{\"correct\":[\"A\"]}");
    String s1 = PlanningIT.newStudent("clar1"), s2 = PlanningIT.newStudent("clar2");
    assertEquals(403, call("POST", "/api/v1/clarity", REVIEWER, o().put("itemType", "QUESTION").put("itemId", qid).put("clear", true)).status(), "students only");
    assertEquals(200, call("POST", "/api/v1/clarity", s1, o().put("itemType", "QUESTION").put("itemId", qid).put("clear", false).put("note", "Option wording is confusing")).status());
    assertEquals(200, call("POST", "/api/v1/clarity", s2, o().put("itemType", "QUESTION").put("itemId", qid).put("clear", true)).status());
    assertEquals(200, call("POST", "/api/v1/clarity", s2, o().put("itemType", "QUESTION").put("itemId", qid).put("clear", true)).status(), "answering again replaces the earlier answer");
    assertEquals(404, call("POST", "/api/v1/clarity", s1, o().put("itemType", "QUESTION").put("itemId", "no-such-q").put("clear", true)).status());
    var rep = call("GET", "/api/v1/studio/pilot-report", REVIEWER, null).body(); JsonNode row = null;
    for (JsonNode r : rep.get("items")) if (r.get("itemId").asText().equals(qid)) row = r;
    assertNotNull(row); assertEquals(2, row.get("learners").asInt()); assertEquals(50, row.get("unclearPercent").asInt());
    assertEquals("Option wording is confusing", row.get("notes").get(0).asText());
    assertFalse(rep.toString().contains(s1) || rep.toString().contains("clar1"), "no learner names or emails");
  }

  @Test void provenanceLabelsAreHonestAndAiDraftsStayLabelled() throws Exception {
    String qid = question("PHYSICS", CONCEPT, "SINGLE", "{\"correct\":[\"A\"]}");
    assertEquals(409, call("PUT", "/api/v1/studio/items/QUESTION/" + qid + "/provenance", AUTHOR, o().put("provenance", "LICENSED")).status(), "a licence must be recorded first");
    assertEquals(200, call("PUT", "/api/v1/studio/items/QUESTION/" + qid + "/provenance", AUTHOR, o().put("provenance", "AI_DRAFT")).status());
    assertEquals("LABEL_IS_PERMANENT", call("PUT", "/api/v1/studio/items/QUESTION/" + qid + "/provenance", APPROVER, o().put("provenance", "EDUCATOR_ORIGINAL")).body().get("error").asText());
    assertEquals("DEMO_CONTENT", call("PUT", "/api/v1/studio/items/QUESTION/q-phy-01/provenance", APPROVER, o().put("provenance", "EDUCATOR_ORIGINAL")).body().get("error").asText(), "demo content keeps its label");
    assertEquals(400, call("PUT", "/api/v1/studio/items/QUESTION/" + qid + "/provenance", AUTHOR, o().put("provenance", "DEMO")).status());
  }
}
