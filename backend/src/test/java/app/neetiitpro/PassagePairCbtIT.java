package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** ASM-07: linked passages, JEE Advanced paired papers, CBT language and visited state; CNT-09 bilingual view. */
class PassagePairCbtIT {
  static final String AUTHOR = QualityIT.AUTHOR, REVIEWER = QualityIT.REVIEWER, TEACHER = "teacher@demo.neetiitpro.local", ADMIN = "admin@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static String tag() { return UUID.randomUUID().toString().substring(0, 6); }
  static final String PASSAGE_BODY = "A ball is thrown from the top of a 20 m tower with speed 10 m/s at 30 degrees above the horizontal. Take g = 10 m/s^2.";

  static String passage(String subject) throws Exception {
    var r = call("POST", "/api/v1/studio/passages", AUTHOR, o().put("subject", subject).put("title", "Tower throw " + tag()).put("body", PASSAGE_BODY));
    assertEquals(201, r.status(), r.body().toString()); return r.body().get("id").asText();
  }
  /** A published platform question linked to the passage, with a unique concept-free stem. */
  static String linked(String pid, int difficulty) throws Exception {
    String qid = QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}");
    ApiSupport.db().tx(c -> Db.update(c, "UPDATE question_versions SET passage_id = ?, difficulty = ? WHERE question_id = ?", pid, difficulty, qid));
    return qid;
  }

  @Test void passagesAreImmutableSetsThatStayTogether() throws Exception {
    assertEquals(400, call("POST", "/api/v1/studio/passages", AUTHOR, o().put("subject", "PHYSICS").put("title", "Short").put("body", "too short")).status());
    assertEquals(403, call("POST", "/api/v1/studio/passages", "student@demo.neetiitpro.local", o()).status());
    String pid = passage("PHYSICS"), spare = passage("PHYSICS");
    String a = linked(pid, 1), b = linked(pid, 5), lone = QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}");

    // a question may link only a passage of its own subject
    ObjectNode q = o().put("qtype", "SINGLE").put("stem", "Using the passage, find the time of flight.").put("solution", "Solve the vertical motion equation for t.")
        .put("difficulty", 3).put("expectedTimeSec", 90).put("cognitiveLevel", "APPLY").put("subject", "CHEMISTRY").put("conceptCode", "CHEM.ATOM.MASS").put("passageId", pid);
    q.putArray("options").add(o().put("id", "A").put("text", "1 s").put("whyWrong", "That ignores the tower height.")).add(o().put("id", "B").put("text", "2 s"));
    q.putObject("answerKey").putArray("correct").add("B"); q.putArray("hints").add("Use the vertical motion only.");
    var wrong = call("POST", "/api/v1/studio/questions", AUTHOR, q);
    assertEquals(400, wrong.status(), wrong.body().toString()); assertTrue(wrong.body().toString().contains("passageId"), "refused for the passage, not something else: " + wrong.body());
    q.put("subject", "PHYSICS").put("conceptCode", QualityIT.CONCEPT);
    var ok = call("POST", "/api/v1/studio/questions", AUTHOR, q); assertEquals(201, ok.status(), ok.body().toString());
    assertEquals(pid, call("GET", "/api/v1/studio/items/QUESTION/" + ok.body().get("id").asText(), AUTHOR, null).body().get("passageId").asText());

    // the teacher's order is regrouped so the passage's questions sit together
    ArrayNode ids = Json.arr().add(a).add(lone).add(b);
    ObjectNode req = o().put("title", "Passage test " + tag()).put("durationSec", 600).put("schemeSource", "PRACTICE"); req.set("questionIds", ids);
    var t = call("POST", "/api/v1/teacher/tests", TEACHER, req); assertEquals(201, t.status(), t.body().toString());
    String tid = t.body().get("id").asText();
    List<String> order = new ArrayList<>(); ApiSupport.db().tx(c -> { Db.one(c, "SELECT question_ids FROM tests WHERE id = ?", tid).get().json("question_ids").forEach(x -> order.add(x.asText())); return null; });
    assertEquals(List.of(a, b, lone), order);

    // a student sees the passage with each linked question
    AssignmentIT.assign(tid, java.time.Instant.now().minusSeconds(60), java.time.Instant.now().plusSeconds(7200), "AFTER_SUBMIT");
    String s = PlanningIT.newStudent("psg");
    var st = call("POST", "/api/v1/tests/" + tid + "/attempts", s, o()); assertEquals(201, st.status(), st.body().toString());
    assertEquals(PASSAGE_BODY, st.body().at("/items/0/question/passage/body").asText());
    assertEquals(pid, st.body().at("/items/1/question/passageId").asText());
    assertTrue(st.body().at("/items/2/question/passage").isMissingNode());

    // the assembler takes a passage set whole or not at all
    ObjectNode bp = o().put("schemeSource", "PRACTICE").put("seed", 3);
    bp.putArray("subjects").addObject().put("subject", "PHYSICS").put("count", 200).set("conceptCodes", Json.arr().add(QualityIT.CONCEPT));
    var asm = call("POST", "/api/v1/teacher/tests/assemble", TEACHER, bp).body();
    List<String> sel = new ArrayList<>(); asm.get("selected").forEach(x -> sel.add(x.get("id").asText()));
    assertTrue(sel.contains(a) && sel.contains(b), asm.toString());
    assertEquals(1, Math.abs(sel.indexOf(a) - sel.indexOf(b)), "next to each other");

    assertEquals(409, call("DELETE", "/api/v1/studio/passages/" + pid, AUTHOR, null).status(), "in use");
    assertEquals(200, call("DELETE", "/api/v1/studio/passages/" + spare, AUTHOR, null).status());
    assertTrue(call("GET", "/api/v1/studio/passages?subject=PHYSICS", AUTHOR, null).body().toString().contains(pid));
  }

  @Test void pairedPapersRunInOrderAndAddUp() throws Exception {
    String q1 = QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}"), q2 = QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}");
    String p1 = "it-p1-" + tag(), p2 = "it-p2-" + tag();
    ApiSupport.createTest(p1, 600, q1); ApiSupport.createTest(p2, 600, q2);
    assertEquals(400, call("POST", "/api/v1/teacher/test-pairs", TEACHER, o().put("title", "JEE Adv mock").put("paper1TestId", p1).put("paper2TestId", p1)).status());
    var pair = call("POST", "/api/v1/teacher/test-pairs", TEACHER, o().put("title", "JEE Advanced mock " + tag()).put("paper1TestId", p1).put("paper2TestId", p2));
    assertEquals(201, pair.status(), pair.body().toString()); String pid = pair.body().get("id").asText();
    assertEquals(409, call("POST", "/api/v1/teacher/test-pairs", ADMIN, o().put("title", "Twice " + tag()).put("paper1TestId", p1).put("paper2TestId", "demo-mixed-short-01")).status(), "a paper is in one pair only");

    String s = PlanningIT.newStudent("pair");
    var early = call("POST", "/api/v1/tests/" + p2 + "/attempts", s, o());
    assertEquals(409, early.status()); assertEquals("PAPER1_FIRST", early.body().get("error").asText());
    var mine = call("GET", "/api/v1/me/test-pairs", s, null).body();
    assertFalse(mine.toString().contains("\"complete\":true"));
    AssignmentIT.takeAndSubmit(s, p1);
    var at2 = call("POST", "/api/v1/tests/" + p2 + "/attempts", s, o());
    assertEquals(201, at2.status(), at2.body().toString()); assertEquals(2, at2.body().at("/pair/paper").asInt());
    AssignmentIT.takeAndSubmit(s, p2);
    JsonNode res = null;
    for (JsonNode p : call("GET", "/api/v1/me/test-pairs", s, null).body().get("pairs")) if (p.get("id").asText().equals(pid)) res = p.get("result");
    assertNotNull(res); assertTrue(res.get("complete").asBoolean(), res.toString());
    assertEquals(2, res.get("papers").size());
    double sum = 0; for (JsonNode pp : res.get("papers")) sum += pp.get("score").asDouble();
    assertEquals(sum, res.get("total").asDouble(), 1e-9, "the total is the sum of both papers");
    assertTrue(res.has("bySubject") && res.get("bySubject").has("PHYSICS"));
    String cid = ClassroomIT.newClass(TEACHER, "Pair class " + tag()); ClassroomIT.roster(TEACHER, cid, s);
    var cr = call("GET", "/api/v1/teacher/test-pairs/" + pid + "/results?classId=" + cid, TEACHER, null);
    assertEquals(200, cr.status(), cr.body().toString()); assertTrue(cr.body().at("/rows/0/result/complete").asBoolean());
    assertEquals(200, call("DELETE", "/api/v1/teacher/test-pairs/" + pid, TEACHER, null).status());
  }

  @Test void cbtLanguageVisitsAndBilingualView() throws Exception {
    String qid = QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}");
    ApiSupport.db().tx(c -> Db.update(c, """
        INSERT INTO question_translations(question_id, language, source_version, stem, options, solution, status, translator_id, reviewer_id)
        SELECT ?, 'hi', 1, 'हिंदी प्रश्न ' || ?, '[{"id":"A","text":"एक"},{"id":"B","text":"दो"},{"id":"C","text":"तीन"}]'::jsonb, 'क्योंकि', 'APPROVED', a.id, r.id
        FROM users a, users r WHERE a.email = ? AND r.email = ?""", qid, qid, AUTHOR, REVIEWER));
    String tid = "it-cbt-" + tag(); ApiSupport.createTest(tid, 600, qid);
    String s = PlanningIT.newStudent("cbt");
    assertEquals(400, call("POST", "/api/v1/tests/" + tid + "/attempts", s, o().put("language", "fr")).status());
    var st = call("POST", "/api/v1/tests/" + tid + "/attempts", s, o().put("language", "hi").put("bilingual", true));
    assertEquals(201, st.status(), st.body().toString());
    JsonNode item = st.body().at("/items/0");
    assertEquals("hi", st.body().get("language").asText());
    assertTrue(item.at("/question/stem").asText().startsWith("हिंदी"), item.toString());
    assertEquals("Phase 9 test stem " + qid, item.at("/question/english/stem").asText(), "both languages side by side");
    assertEquals("तीन", item.at("/question/options/2/text").asText()); assertEquals("C", item.at("/question/options/2/id").asText(), "option ids never change");
    assertFalse(item.get("visited").asBoolean());
    String aid = st.body().get("attemptId").asText();
    var v = call("POST", "/api/v1/attempts/" + aid + "/visits/" + qid, s, o()); assertEquals(200, v.status()); assertTrue(v.body().get("first").asBoolean());
    assertFalse(call("POST", "/api/v1/attempts/" + aid + "/visits/" + qid, s, o()).body().get("first").asBoolean(), "idempotent");
    assertEquals(404, call("POST", "/api/v1/attempts/" + aid + "/visits/not-in-test", s, o()).status());
    var en = call("GET", "/api/v1/attempts/" + aid + "?lang=en", s, null).body();
    assertTrue(en.at("/items/0/visited").asBoolean(), "the palette state survives a reload");
    assertEquals("Phase 9 test stem " + qid, en.at("/items/0/question/stem").asText());
    assertEquals("en", call("GET", "/api/v1/attempts/" + aid, s, null).body().get("language").asText(), "the switch is remembered");
    assertEquals(400, call("GET", "/api/v1/attempts/" + aid + "?lang=xx", s, null).status());
    var pr = call("GET", "/api/v1/practice/questions/" + qid + "?lang=hi&bilingual=1", PlanningIT.newStudent("bil"), null).body();
    assertEquals("Phase 9 test stem " + qid, pr.at("/question/english/stem").asText());
    assertEquals(200, call("POST", "/api/v1/attempts/" + aid + "/submit", s, null).status());
    assertEquals(409, call("POST", "/api/v1/attempts/" + aid + "/visits/" + qid, s, o()).status());

    // bilingual lesson: English kept beside an approved translation of the current version
    var lesson = ApiSupport.db().tx(c -> Db.one(c, "SELECT item_id, published_version FROM content_items WHERE item_type = 'LESSON' AND workflow_state IN ('PUBLISHED','PUBLISHED_DEMO') AND tenant_id IS NULL ORDER BY item_id LIMIT 1").get());
    ApiSupport.db().tx(c -> Db.update(c, """
        INSERT INTO lesson_translations(lesson_id, language, source_version, title, body, origin, status, translator_id, reviewer_id)
        SELECT ci.item_id, 'te', ci.published_version, 'తెలుగు పాఠం', lv.body, 'HUMAN', 'APPROVED', a.id, r.id FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version, users a, users r
        WHERE ci.item_type = 'LESSON' AND ci.item_id = ? AND a.email = ? AND r.email = ? ON CONFLICT (lesson_id, language) DO UPDATE SET source_version = EXCLUDED.source_version, status = 'APPROVED'""", lesson.str("item_id"), AUTHOR, REVIEWER));
    var both = call("GET", "/api/v1/lessons/" + lesson.str("item_id") + "?lang=te&bilingual=1", s, null);
    assertEquals(200, both.status(), both.body().toString());
    assertEquals("te", both.body().get("language").asText());
    assertTrue(both.body().has("english") && both.body().at("/english/body").isObject());
    assertNull(both.body().at("/english/body").get("recallCheck"), "the recall answer key stays on the server in both languages");
    assertFalse(call("GET", "/api/v1/lessons/" + lesson.str("item_id") + "?lang=te", s, null).body().has("english"), "only when asked");
  }
}
