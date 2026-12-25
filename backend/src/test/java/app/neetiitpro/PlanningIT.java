package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Statement;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 4: study profile, diagnostic, revision, daily plan with overrides, error notebook and outcome measures. */
class PlanningIT {
  static final String TEACHER = "teacher@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static void sql(String stmt) throws Exception { ApiSupport.db().tx(c -> { try (Statement s = c.createStatement()) { s.execute(stmt); } return null; }); }

  /** A brand-new student in the demo institute with no profile and no history. */
  static String newStudent(String tag) throws Exception {
    String email = tag + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "@demo.neetiitpro.local"; // 12 random hex digits: hundreds of students per run must not collide
    sql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, '" + email + "', 'Planner " + tag + "', password_hash, 'ACTIVE' FROM users WHERE email = 'student@demo.neetiitpro.local'");
    sql("INSERT INTO user_roles(user_id, role) SELECT id, 'STUDENT' FROM users WHERE email = '" + email + "'");
    return email;
  }

  static ObjectNode profile(int hours, int days) {
    ObjectNode b = o().put("examTrack", "NEET_AND_JEE").put("targetYear", 2027).put("classLevel", "CLASS_12").put("preferredLanguage", "en").put("weeklyStudyHours", hours).put("studyDaysPerWeek", days).put("goalNote", "Aim for a strong score");
    b.putObject("accessibility").put("largeText", true);
    return b;
  }

  static LocalDate next(DayOfWeek d) { LocalDate t = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(1); while (t.getDayOfWeek() != d) t = t.plusDays(1); return t; }

  /** Answers a practice question with its first option (or 1). Returns the response body. */
  static JsonNode answer(String who, JsonNode q, String conf) throws Exception {
    ObjectNode ans = o(); if (q.get("qtype").asText().equals("NUMERIC")) ans.put("value", "1"); else ans.putArray("selected").add(q.get("options").get(0).get("id").asText());
    var r = call("POST", "/api/v1/practice/answer", who, o().put("questionId", q.get("id").asText()).put("clientEventId", UUID.randomUUID().toString()).put("confidence", conf).put("hintsUsed", 0).put("timeMs", 20000).set("answer", ans));
    assertEquals(200, r.status(), r.body().toString());
    return r.body();
  }

  @Test void profileIsValidatedAndRequiredBeforePlanning() throws Exception {
    String s = newStudent("profile");
    assertEquals(409, call("GET", "/api/v1/plan/today", s, null).status());
    assertEquals("ONBOARDING_REQUIRED", call("GET", "/api/v1/diagnostic", s, null).body().get("error").asText());
    assertFalse(call("GET", "/api/v1/me/study-profile", s, null).body().get("onboarded").asBoolean());
    ObjectNode bad = profile(10, 6); bad.put("examTrack", "GATE");
    assertEquals(400, call("PUT", "/api/v1/me/study-profile", s, bad).status());
    assertEquals(400, call("PUT", "/api/v1/me/study-profile", s, profile(0, 6)).status());
    assertEquals(400, call("PUT", "/api/v1/me/study-profile", s, profile(70, 1)).status(), "more than 10 hours a day is refused");
    ObjectNode bad2 = profile(10, 6); bad2.put("targetExamDate", "next year");
    assertEquals(400, call("PUT", "/api/v1/me/study-profile", s, bad2).status());
    var ok = call("PUT", "/api/v1/me/study-profile", s, profile(10, 6));
    assertEquals(200, ok.status(), ok.body().toString());
    assertTrue(ok.body().get("onboarded").asBoolean()); assertTrue(ok.body().get("accessibility").get("largeText").asBoolean());
    assertEquals(403, call("PUT", "/api/v1/me/study-profile", TEACHER, profile(10, 6)).status());
    assertEquals(401, ApiSupport.call("GET", "/api/v1/plan/today", null, null).status());
  }

  @Test void diagnosticAsksOneFreshQuestionPerTopicAndCompletes() throws Exception {
    String s = newStudent("diag");
    call("PUT", "/api/v1/me/study-profile", s, profile(10, 6));
    var first = call("GET", "/api/v1/diagnostic", s, null).body();
    int total = first.get("total").asInt(); assertTrue(total >= 3, "demo content covers several topics");
    assertEquals(0, first.get("done").asInt());
    assertFalse(first.get("question").has("answerKey"), "the diagnostic never reveals the key");
    java.util.Set<String> concepts = new java.util.HashSet<>();
    for (int i = 0; i < total + 2; i++) {
      var d = call("GET", "/api/v1/diagnostic", s, null).body();
      if (d.get("complete").asBoolean()) break;
      assertTrue(concepts.add(d.get("conceptCode").asText()), "each topic is asked once");
      answer(s, d.get("question"), "MEDIUM");
    }
    var done = call("GET", "/api/v1/diagnostic", s, null).body();
    assertTrue(done.get("complete").asBoolean()); assertEquals(total, done.get("done").asInt()); assertEquals(total, concepts.size());
    assertTrue(done.get("note").asText().contains("three or more"));
  }

  @Test void dailyPlanFitsTheTimeBudgetKeepsBreaksIsIdempotentAndExplainsEachItem() throws Exception {
    String s = newStudent("plan");
    call("PUT", "/api/v1/me/study-profile", s, profile(6, 6)); // 60 minutes a day, 51 usable after breaks
    var q = call("GET", "/api/v1/practice/next", s, null).body().get("question");
    answer(s, q, "HIGH");
    LocalDate day = next(DayOfWeek.WEDNESDAY);
    var plan = call("GET", "/api/v1/plan/today?date=" + day, s, null).body();
    assertTrue(plan.get("generated").asBoolean()); assertFalse(plan.get("restDay").asBoolean());
    assertEquals(PlanningModuleVersions.PLANNER, plan.get("algorithmVersion").asText());
    assertTrue(plan.get("plannedMinutes").asInt() <= plan.get("usableMinutes").asInt(), "never plans more than the usable time");
    assertEquals(51, plan.get("usableMinutes").asInt());
    assertEquals(plan.get("plannedMinutes").asInt() / 25 * 5, plan.get("breakMinutes").asInt());
    assertTrue(plan.get("items").size() >= 1);
    for (JsonNode it : plan.get("items")) {
      assertFalse(it.get("why").asText().isBlank(), "every item says why"); assertEquals("PLANNED", it.get("status").asText());
      // PRG-02: the inputs the rule saw are stored with the item, so the recommendation can be explained later
      assertEquals(PlanningModuleVersions.PLANNER, it.at("/evidence/rule").asText(), it.toString());
      assertEquals(it.get("why").asText(), it.at("/evidence/why").asText());
      assertFalse(it.at("/evidence/capturedAt").asText().isBlank());
    }
    assertTrue(plan.get("note").asText().contains("No streaks"));
    var again = call("GET", "/api/v1/plan/today?date=" + day, s, null).body();
    assertFalse(again.get("generated").asBoolean());
    assertEquals(plan.get("items").toString(), again.get("items").toString(), "asking again returns the same plan");
    assertEquals(400, call("GET", "/api/v1/plan/today?date=2031-01-01", s, null).status());
    assertEquals(7, call("GET", "/api/v1/plan/week", s, null).body().get("days").size());
  }

  @Test void restDaysGetOnlyOneOptionalLightItem() throws Exception {
    String s = newStudent("rest");
    call("PUT", "/api/v1/me/study-profile", s, profile(12, 6));
    answer(s, call("GET", "/api/v1/practice/next", s, null).body().get("question"), "LOW");
    var plan = call("GET", "/api/v1/plan/today?date=" + next(DayOfWeek.SUNDAY), s, null).body();
    assertTrue(plan.get("restDay").asBoolean());
    assertTrue(plan.get("plannedMinutes").asInt() <= 15);
    assertTrue(plan.get("messages").toString().contains("rest day"));
  }

  @Test void overridesNeedReasonsAreKeptInHistoryAndMovesCarryForward() throws Exception {
    String s = newStudent("override"), other = newStudent("other");
    call("PUT", "/api/v1/me/study-profile", s, profile(10, 6)); call("PUT", "/api/v1/me/study-profile", other, profile(10, 6));
    LocalDate day = next(DayOfWeek.TUESDAY);
    var items = call("GET", "/api/v1/plan/today?date=" + day, s, null).body().get("items");
    assertTrue(items.size() >= 1);
    long id1 = items.get(0).get("id").asLong();
    assertEquals(400, call("POST", "/api/v1/plan/items/" + id1 + "/override", s, o().put("action", "SKIP")).status(), "skipping needs a reason");
    assertEquals(400, call("POST", "/api/v1/plan/items/" + id1 + "/override", s, o().put("action", "CHANGE_MINUTES").put("minutes", 500).put("reason", "Need much longer")).status());
    assertEquals(404, call("POST", "/api/v1/plan/items/" + id1 + "/override", other, o().put("action", "DONE")).status(), "another student cannot change it");
    var mv = call("POST", "/api/v1/plan/items/" + id1 + "/override", s, o().put("action", "MOVE_TOMORROW").put("reason", "School test tomorrow morning"));
    assertEquals(200, mv.status(), mv.body().toString());
    var tomorrow = call("GET", "/api/v1/plan/today?date=" + day.plusDays(1), s, null).body().get("items");
    boolean moved = false; for (JsonNode it : tomorrow) moved |= it.get("why").asText().contains("Moved from") && it.get("why").asText().contains("School test tomorrow morning");
    assertTrue(moved, "the moved item appears tomorrow with the reason");
    assertEquals(409, call("POST", "/api/v1/plan/items/" + id1 + "/override", s, o().put("action", "DONE")).status(), "already moved");
    // a teacher in the same institute can adjust with a reason; it is recorded as a teacher action
    if (items.size() > 1) {
      long id2 = items.get(1).get("id").asLong();
      assertEquals(403, call("POST", "/api/v1/teacher/plan/items/" + id2 + "/override", s, o().put("action", "SKIP").put("reason", "I would rather not")).status(), "students cannot use the teacher route");
      assertEquals(200, call("POST", "/api/v1/teacher/plan/items/" + id2 + "/override", TEACHER, o().put("action", "CHANGE_MINUTES").put("minutes", 15).put("reason", "Shorter session before the mock")).status());
      var hist = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.query(c, "SELECT actor_role, reason FROM plan_item_history WHERE plan_item_id = ?", id2));
      assertEquals(1, hist.size()); assertEquals("TEACHER", hist.get(0).str("actor_role"));
    }
    sql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), (SELECT tenant_id FROM users WHERE email = 'student@north.neetiitpro.local'), 'teacher@north.neetiitpro.local', 'North Teacher', password_hash, 'ACTIVE' FROM users WHERE email = '" + TEACHER + "' ON CONFLICT (email) DO NOTHING");
    sql("INSERT INTO user_roles(user_id, role) SELECT id, 'TEACHER' FROM users WHERE email = 'teacher@north.neetiitpro.local' ON CONFLICT DO NOTHING");
    assertEquals(404, call("POST", "/api/v1/teacher/plan/items/" + id1 + "/override", "teacher@north.neetiitpro.local", o().put("action", "SKIP").put("reason", "Other institute")).status());
    var done = call("POST", "/api/v1/plan/items/" + tomorrow.get(0).get("id").asLong() + "/override", s, o().put("action", "DONE"));
    assertEquals(200, done.status());
  }

  @Test void unfinishedWorkIsCarriedForwardGentlyAndNeverPilesUp() throws Exception {
    String s = newStudent("carry");
    call("PUT", "/api/v1/me/study-profile", s, profile(10, 7));
    LocalDate d1 = LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(1);
    var first = call("GET", "/api/v1/plan/today?date=" + d1, s, null).body();
    int firstCount = first.get("items").size();
    var today = call("GET", "/api/v1/plan/today", s, null).body();
    int carried = 0; for (JsonNode it : today.get("items")) if (it.get("why").asText().startsWith("Carried over")) carried++;
    assertTrue(carried <= 2, "at most two carried items per day");
    assertEquals(Math.min(2, firstCount), carried, "unfinished items from yesterday come forward");
    long moved = ApiSupport.db().tx(c -> ((Number) app.neetiitpro.platform.Db.one(c, "SELECT count(*) AS n FROM plan_items WHERE user_id = (SELECT id FROM users WHERE email = '" + s + "') AND status = 'MOVED'").get().get("n")).longValue());
    assertEquals(firstCount, moved, "yesterday's items are marked moved, not failed");
  }

  @Test void errorNotebookSeparatesSuggestedCauseFromTheStudentsOwnAndRespectsWithheldSolutions() throws Exception {
    String s = newStudent("book"), other = newStudent("bookother");
    call("PUT", "/api/v1/me/study-profile", s, profile(10, 6));
    var keys = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT (SELECT o->>'id' FROM question_versions q2, jsonb_array_elements(q2.options) o WHERE q2.question_id = 'q-phy-04' AND q2.version = 1 AND o->>'id' <> q2.answer_key->'correct'->>0 LIMIT 1) AS wrong").orElseThrow());
    String wrong = keys.str("wrong");
    var r = call("POST", "/api/v1/practice/answer", s, o().put("questionId", "q-phy-04").put("clientEventId", UUID.randomUUID().toString()).put("confidence", "HIGH").put("hintsUsed", 0).put("timeMs", 15000).set("answer", o().set("selected", Json.arr().add(wrong))));
    assertEquals(200, r.status(), r.body().toString());
    assertEquals("CONFIDENTLY_WRONG", r.body().get("outcome").asText());
    var nb = call("GET", "/api/v1/notebook", s, null).body();
    assertEquals(1, nb.get("entries").size());
    JsonNode e = nb.get("entries").get(0);
    assertEquals("MISCONCEPTION", e.get("suggestedCause").asText()); assertTrue(e.get("cause").isNull(), "the student's own classification starts empty");
    assertEquals(0, nb.get("byCause").size(), "only the student's own classifications are counted");
    long nid = e.get("id").asLong();
    assertEquals(400, call("POST", "/api/v1/notebook/" + nid, s, o().put("cause", "LAZINESS")).status());
    assertEquals(404, call("POST", "/api/v1/notebook/" + nid, other, o().put("cause", "READING")).status());
    assertEquals(200, call("POST", "/api/v1/notebook/" + nid, s, o().put("cause", "READING").put("note", "Missed the word 'not' in the question")).status());
    assertEquals(1, call("GET", "/api/v1/notebook", s, null).body().get("byCause").get("READING").asInt());
    assertEquals(200, call("POST", "/api/v1/notebook/" + nid + "/review", s, null).status());
    assertEquals(0, call("GET", "/api/v1/notebook?show=open", s, null).body().get("entries").size());
    // test results stay out of the notebook, mastery and outcomes while solutions are withheld
    String tid = AssignmentIT.createTest("Notebook test " + UUID.randomUUID().toString().substring(0, 4), 300, 2, 2);
    String asg = AssignmentIT.assign(tid, Instant.now().minusSeconds(60), Instant.now().plusSeconds(600), "AFTER_WINDOW");
    var res = AssignmentIT.takeAndSubmit(s, tid);
    int before = call("GET", "/api/v1/notebook", s, null).body().get("entries").size();
    assertEquals(1, before, "no test errors appear while the window is open");
    assertEquals(0, call("GET", "/api/v1/progress/outcomes", s, null).body().get("accuracyUnderTimePressure").get("timedTestAnswers").asInt());
    sql("UPDATE test_assignments SET opens_at = now() - interval '2 days', closes_at = now() - interval '1 second' WHERE id = '" + asg + "'");
    int wrongInTest = 0; var full = call("GET", "/api/v1/attempts/" + res.get("attemptId").asText(), s, null).body();
    for (JsonNode it : full.get("result").get("items")) if (it.get("outcome").asText().equals("WRONG")) wrongInTest++;
    var nb2 = call("GET", "/api/v1/notebook", s, null).body();
    assertEquals(1 + wrongInTest, nb2.get("entries").size(), "after release every wrong test answer is in the notebook");
    assertTrue(call("GET", "/api/v1/progress/outcomes", s, null).body().get("accuracyUnderTimePressure").get("timedTestAnswers").asInt() > 0);
  }

  @Test void outcomeMeasuresStaySeparateAndRefuseToSpeculateOnThinData() throws Exception {
    String s = newStudent("outcome");
    call("PUT", "/api/v1/me/study-profile", s, profile(10, 6));
    var o1 = call("GET", "/api/v1/progress/outcomes", s, null).body();
    for (String k : new String[]{"syllabusMastery", "recallRetention", "accuracyUnderTimePressure", "consistencyAcrossMocks"}) assertTrue(o1.has(k), k);
    assertTrue(o1.get("recallRetention").get("rate").isNull()); assertTrue(o1.get("accuracyUnderTimePressure").get("timedTestAccuracy").isNull());
    assertFalse(o1.get("consistencyAcrossMocks").has("spreadPercentPoints"));
    assertTrue(o1.get("caution").asText().contains("do not predict"));
    assertTrue(o1.get("syllabusMastery").get("meaning").asText().contains("demo content"));
    assertFalse(o1.toString().toLowerCase().contains("percentile"));
    assertEquals(403, call("GET", "/api/v1/progress/outcomes", TEACHER, null).status());
  }

  @Test void revisionEndpointListsDueTopicsWithTheRuleAndWhy() throws Exception {
    String s = newStudent("rev");
    call("PUT", "/api/v1/me/study-profile", s, profile(10, 6));
    assertEquals(0, call("GET", "/api/v1/revision", s, null).body().get("items").size());
    answer(s, call("GET", "/api/v1/practice/next", s, null).body().get("question"), "HIGH");
    var rev = call("GET", "/api/v1/revision", s, null).body();
    assertEquals("revision-rules-v1", rev.get("algorithmVersion").asText());
    assertEquals(1, rev.get("items").size());
    assertFalse(rev.get("items").get(0).get("why").asText().isBlank());
  }

  /** Keeps the version strings in one place so tests fail loudly if a rule version changes without the docs. */
  static final class PlanningModuleVersions { static final String PLANNER = "planner-rules-v1"; }
}
