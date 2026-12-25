package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Learning engine (26 Dec 2026): diagnostic run, diagnosis from misconception tags and skills, skill practice, mistake journal. */
class LearningEngineIT {
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }

  static JsonNode answer(String who, String qid, String option) throws Exception {
    ObjectNode b = o().put("questionId", qid).put("clientEventId", UUID.randomUUID().toString());
    b.putObject("answer").putArray("selected").add(option);
    var r = call("POST", "/api/v1/practice/answer", who, b);
    assertEquals(200, r.status(), r.body().toString());
    return r.body();
  }

  static List<String> skillsOf(String qid) throws Exception {
    return ApiSupport.db().tx(c -> {
      var r = app.neetiitpro.platform.Db.one(c, "SELECT skills FROM question_versions WHERE question_id = ? ORDER BY version DESC LIMIT 1", qid).orElseThrow();
      return Arrays.asList((String[]) ((java.sql.Array) r.get("skills")).getArray());
    });
  }

  static Set<String> fixCodes(JsonNode d) { Set<String> s = new HashSet<>(); d.get("fixFirst").forEach(i -> s.add(i.get("code").asText())); return s; }

  @Test void catalogueAndDiagnosticAreSeeded() throws Exception {
    String s = PlanningIT.newStudent("diag");
    var d = call("GET", "/api/v1/gaps/check/PHY.U.KINEMATICS", s, null);
    assertEquals(200, d.status(), d.body().toString());
    List<String> ids = new ArrayList<>(); d.body().get("questionIds").forEach(x -> ids.add(x.asText()));
    assertTrue(ids.size() >= 10 && ids.contains("kin-001"), ids.toString());
    // the first questions cover different skills (round robin), so a short run already touches the whole chapter
    Set<String> firstSkills = new HashSet<>();
    for (String q : ids.subList(0, 6)) firstSkills.add(skillsOf(q).get(0));
    assertEquals(6, firstSkills.size(), "first six questions test six different skills");
    assertEquals(404, call("GET", "/api/v1/gaps/check/NO.SUCH.CONCEPT", s, null).status());
    var chapters = call("GET", "/api/v1/gaps/chapters", s, null).body().get("chapters");
    assertEquals("PHY.U.MFP", chapters.get(0).get("concept").asText(), "foundations first: " + chapters);
    int kin = -1, che = -1, bio = -1;
    for (int i = 0; i < chapters.size(); i++) { String code = chapters.get(i).get("concept").asText();
      if (code.equals("PHY.U.KINEMATICS")) kin = i; if (code.equals("CHE.U.BASIC")) che = i; if (code.equals("BIO.C.CELL")) bio = i; }
    assertTrue(kin >= 0 && che > kin && bio > che, "physics, then chemistry, then biology all have checks: " + chapters);
    assertEquals(403, call("GET", "/api/v1/gaps/check/PHY.U.KINEMATICS", "parent@demo.neetiitpro.local", null).status());
  }

  @Test void wrongAnswersBecomeAFixFirstListThatClearsWhenFixed() throws Exception {
    String s = PlanningIT.newStudent("gap");
    assertEquals(0, call("GET", "/api/v1/me/diagnosis?concept=PHY.U.KINEMATICS", s, null).body().get("answered").asInt());
    // kin-003 B = the plain-mean average speed; kin-004 C repeats the same misconception; kin-001 B = distance taken as displacement
    var fb = answer(s, "kin-003", "B"); answer(s, "kin-004", "C"); answer(s, "kin-001", "B");
    // the answer itself names the belief behind the wrong choice, the correct idea and the section to re-learn
    assertEquals("PHY.KIN.M.AVG_MEAN", fb.at("/misconceptions/0/code").asText(), fb.toString());
    assertFalse(fb.at("/misconceptions/0/fix").asText().isBlank());
    assertEquals("learn-phy-kinematics", fb.at("/misconceptions/0/lessonId").asText());
    assertEquals(skillsOf("kin-003").get(0), fb.at("/skill/code").asText());
    assertEquals("learn-phy-kinematics", fb.at("/relatedLesson/id").asText(), "the concept builder is offered before the notes");
    var right = answer(s, "es-005", "A");
    assertTrue(!right.has("misconceptions") || right.get("misconceptions").isEmpty(), right.toString());
    var d = call("GET", "/api/v1/me/diagnosis?concept=PHY.U.KINEMATICS", s, null).body();
    assertEquals(3, d.get("answered").asInt()); assertEquals(0, d.get("correct").asInt());
    JsonNode first = d.get("fixFirst").get(0);
    assertEquals("PHY.KIN.M.AVG_MEAN", first.get("code").asText(), "a misconception shown twice comes first: " + d);
    assertEquals(2, first.get("times").asInt());
    assertEquals("learn-phy-kinematics", first.get("lessonId").asText()); assertEquals("describe", first.get("section").asText());
    assertTrue(fixCodes(d).contains("PHY.KIN.M.DIST_DISP"));
    JsonNode skill = null; for (JsonNode k : d.get("skills")) if (k.get("code").asText().equals("PHY.KIN.DISP")) skill = k;
    assertNotNull(skill); assertEquals("WEAK", skill.get("status").asText()); assertEquals(3, skill.get("answered").asInt());

    // practise that skill: questions come only from it
    var next = call("GET", "/api/v1/practice/next?skill=PHY.KIN.DISP", s, null).body();
    assertTrue(skillsOf(next.at("/question/id").asText()).contains("PHY.KIN.DISP"), next.toString());

    // answering the same questions correctly removes the misconception (the diagnosis uses the latest answer per question)
    answer(s, "kin-003", "A"); answer(s, "kin-004", "A");
    var after = call("GET", "/api/v1/me/diagnosis?concept=PHY.U.KINEMATICS", s, null).body();
    assertFalse(fixCodes(after).contains("PHY.KIN.M.AVG_MEAN"), after.toString());
    assertTrue(fixCodes(after).contains("PHY.KIN.M.DIST_DISP"));
  }

  @Test void notebookIsTheMistakeJournalWithRedoAndResolve() throws Exception {
    String s = PlanningIT.newStudent("mistake");
    answer(s, "kin-012", "B"); // wrong: arrives in the error notebook automatically
    assertEquals(400, call("POST", "/api/v1/notebook/by-question", s, o().put("questionId", "kin-012").put("cause", "LAZY")).status());
    var tap = call("POST", "/api/v1/notebook/by-question", s, o().put("questionId", "kin-012").put("cause", "CALCULATION").put("note", "forgot the 2 in u²/2a"));
    assertEquals(200, tap.status(), tap.body().toString());
    assertTrue(tap.body().get("tip").asText().contains("arithmetic"));
    var nb = call("GET", "/api/v1/notebook", s, null).body();
    assertEquals(1, nb.at("/summary/open").asInt()); assertEquals(1, nb.at("/openByCause/CALCULATION").asInt());
    assertEquals("forgot the 2 in u²/2a", nb.get("entries").get(0).get("note").asText());
    assertFalse(nb.get("entries").get(0).get("fixed").asBoolean());
    assertTrue(nb.get("pattern").asText().contains("calculation"), nb.get("pattern").asText());

    var redo = call("GET", "/api/v1/practice/next?mode=mistakes", s, null).body();
    assertEquals("kin-012", redo.at("/question/id").asText(), redo.toString());
    answer(s, "kin-012", "A"); // right this time: the entry is marked fixed
    var nb2 = call("GET", "/api/v1/notebook", s, null).body();
    assertEquals(0, nb2.at("/summary/open").asInt()); assertEquals(1, nb2.at("/summary/fixedAll").asInt()); assertEquals(1, nb2.at("/summary/fixedWeek").asInt());
    assertTrue(nb2.get("entries").get(0).get("fixed").asBoolean());
    assertTrue(call("GET", "/api/v1/practice/next?mode=mistakes", s, null).body().get("question").isNull());
    assertEquals(404, call("POST", "/api/v1/notebook/by-question", s, o().put("questionId", "kin-012").put("cause", "READING")).status(), "nothing open for a fixed question");
  }

  @Test void parentsSeeTheDiagnosisOnlyWhenLinked() throws Exception {
    String parent = "parent@demo.neetiitpro.local";
    String other = PlanningIT.newStudent("unlinked");
    String sid = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT id FROM users WHERE email = ?", other).get().get("id").toString());
    assertEquals(404, call("GET", "/api/v1/parent/children/" + sid + "/diagnosis", parent, null).status());
  }

  @Test void growthComparesNowWithFourWeeksAgoFromRealAnswersOnly() throws Exception {
    String s = PlanningIT.newStudent("growth");
    var empty = call("GET", "/api/v1/me/growth", s, null);
    assertEquals(200, empty.status(), empty.body().toString());
    assertEquals(8, empty.body().get("weeks").size());
    assertTrue(empty.body().get("message").asText().startsWith("Too few answers"), empty.body().toString());
    // five weeks ago: three wrong answers showing two misconceptions
    answer(s, "kin-003", "B"); answer(s, "kin-004", "C"); answer(s, "kin-001", "B");
    PlanningIT.sql("UPDATE practice_responses SET created_at = now() - interval '35 days' WHERE user_id = (SELECT id FROM users WHERE email = '" + s + "')");
    // now: the same questions right, plus enough answers for the message to judge
    answer(s, "kin-003", "A"); answer(s, "kin-004", "A"); answer(s, "kin-001", "A");
    for (String q : List.of("es-001", "es-002", "es-003", "es-005", "es-006", "es-007", "es-008")) answer(s, q, "A");
    var g = call("GET", "/api/v1/me/growth", s, null).body();
    assertTrue(g.get("then").get("misconceptions").asInt() >= 2, g.toString());
    Set<String> cleared = new HashSet<>(); g.get("misconceptionsCleared").forEach(x -> cleared.add(x.get("code").asText()));
    assertTrue(cleared.contains("PHY.KIN.M.AVG_MEAN") && cleared.contains("PHY.KIN.M.DIST_DISP"), g.toString());
    Set<String> gained = new HashSet<>(); g.get("skillsGained").forEach(x -> gained.add(x.get("code").asText()));
    assertTrue(gained.contains("PHY.KIN.DISP"), g.toString());
    JsonNode week = g.get("weeks").get(7);
    assertEquals(10, week.get("answered").asInt()); assertTrue(week.has("minutes"));
    assertEquals(0, g.get("weeks").get(0).get("answered").asInt(), "older weeks show what happened, zero included");
    assertTrue(g.get("message").asText().contains("in the last four weeks"), g.toString());
    // a parent who is not linked sees nothing
    String sid = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT id FROM users WHERE email = ?", s).orElseThrow().str("id"));
    assertEquals(404, call("GET", "/api/v1/parent/children/" + sid + "/growth", "parent@demo.neetiitpro.local", null).status());
  }

  @Test void guideMeWalksThroughAQuestionWithoutGivingAwayTheAnswer() throws Exception {
    String s = PlanningIT.newStudent("guide");
    var g = call("GET", "/api/v1/practice/questions/kin-003/guide", s, null);
    assertEquals(200, g.status(), g.body().toString());
    List<String> kinds = new ArrayList<>(); g.body().get("steps").forEach(x -> kinds.add(x.get("kind").asText()));
    assertEquals("SKILL", kinds.get(0), kinds.toString());
    assertTrue(kinds.contains("HINT") && kinds.contains("TRAPS") && kinds.contains("TRY"), kinds.toString());
    assertFalse(kinds.contains("SOLUTION"), "no solution before an answer");
    assertTrue(g.body().at("/steps/0/lessonId").asText().startsWith("learn-phy-kinematics"));
    // no step states the correct option before the student has answered
    var key = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT qv.options, qv.answer_key FROM question_versions qv JOIN content_items ci ON ci.item_id = qv.question_id AND ci.published_version = qv.version WHERE qv.question_id = 'kin-003'").orElseThrow());
    String correctId = key.json("answer_key").get("correct").get(0).asText(), correct = null;
    for (JsonNode o : key.json("options")) if (o.get("id").asText().equals(correctId)) correct = o.get("text").asText();
    for (JsonNode st : g.body().get("steps")) assertFalse(app.neetiitpro.ai.Guardrails.leaks(st.toString(), List.of(correct)), "leaked in " + st);
    answer(s, "kin-003", "B");
    var after = call("GET", "/api/v1/practice/questions/kin-003/guide", s, null).body();
    boolean sol = false; for (JsonNode st : after.get("steps")) sol |= st.get("kind").asText().equals("SOLUTION");
    assertTrue(sol && after.get("answered").asBoolean(), after.toString());
    assertEquals(403, call("GET", "/api/v1/practice/questions/kin-003/guide", "teacher@demo.neetiitpro.local", null).status());
  }
}
