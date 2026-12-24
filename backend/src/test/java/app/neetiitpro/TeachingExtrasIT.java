package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Teacher, parent and assessment extras [TCH-01, ASM-08/09/10, PAR-02]. */
class TeachingExtrasIT {
  static final String TEACHER = "teacher@demo.neetiitpro.local", ADMIN = "admin@demo.neetiitpro.local", PARENT = "parent@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static String tag() { return UUID.randomUUID().toString().substring(0, 6); }
  static ObjectNode level(String label, int pts) { return o().put("label", label).put("points", pts); }

  @Test void groupsRubricsHeatmapAndTopicPlan() throws Exception {
    String cid = ClassroomIT.newClass(TEACHER, "Extras " + tag()), s1 = PlanningIT.newStudent("ex1"), s2 = PlanningIT.newStudent("ex2"), out = PlanningIT.newStudent("ex-out");
    ClassroomIT.roster(TEACHER, cid, s1, s2);
    String u1 = PrivacyIT.uid(s1).toString(), u2 = PrivacyIT.uid(s2).toString();
    assertEquals(201, call("POST", "/api/v1/classes/" + cid + "/groups", TEACHER, o().put("name", "Needs support").set("studentIds", Json.arr().add(u1))).status());
    assertEquals(409, call("POST", "/api/v1/classes/" + cid + "/groups", TEACHER, o().put("name", "Needs support")).status());
    assertEquals(400, call("POST", "/api/v1/classes/" + cid + "/groups", TEACHER, o().put("name", "Mixed").set("studentIds", Json.arr().add(PrivacyIT.uid(out).toString()))).status(), "only class members");
    assertEquals(403, call("GET", "/api/v1/classes/" + cid + "/groups", s1, null).status());
    assertEquals(1, call("GET", "/api/v1/classes/" + cid + "/groups", TEACHER, null).body().at("/groups/0/students").size());

    ArrayNode bad = Json.arr(); bad.addObject().put("name", "Method").set("levels", Json.arr().add(level("Only", 1)));
    assertEquals(400, call("POST", "/api/v1/teacher/rubrics", TEACHER, o().put("title", "Lab report").set("criteria", bad)).status(), "at least two levels");
    ArrayNode cr = Json.arr();
    cr.addObject().put("name", "Method").set("levels", Json.arr().add(level("Missing", 0)).add(level("Partly", 2)).add(level("Clear", 4)));
    cr.addObject().put("name", "Units").set("levels", Json.arr().add(level("Wrong", 0)).add(level("Right", 3)));
    var rub = call("POST", "/api/v1/teacher/rubrics", TEACHER, o().put("title", "Lab report " + tag()).set("criteria", cr));
    assertEquals(201, rub.status(), rub.body().toString()); assertEquals("7", rub.body().get("maxPoints").asText());
    String rid = rub.body().get("id").asText();
    ObjectNode score = o().put("studentId", u1).put("rubricId", rid).put("workTitle", "Pendulum lab").put("feedback", "Good method; check units");
    score.putObject("scores").put("Method", "Clear");
    assertEquals(400, call("POST", "/api/v1/classes/" + cid + "/rubric-scores", TEACHER, score).status(), "every criterion must be scored");
    ((ObjectNode) score.get("scores")).put("Units", "Perfect");
    assertEquals(400, call("POST", "/api/v1/classes/" + cid + "/rubric-scores", TEACHER, score).status(), "unknown level");
    ((ObjectNode) score.get("scores")).put("Units", "Wrong").put("total", "999");
    var sc = call("POST", "/api/v1/classes/" + cid + "/rubric-scores", TEACHER, score);
    assertEquals(201, sc.status(), sc.body().toString()); assertEquals("4", sc.body().get("total").asText(), "the server computes the total");
    assertEquals(1, call("GET", "/api/v1/me/rubric-scores", s1, null).body().get("scores").size());
    assertEquals(0, call("GET", "/api/v1/me/rubric-scores", s2, null).body().get("scores").size());

    assertEquals(400, call("GET", "/api/v1/classes/" + cid + "/heatmap?days=abc", TEACHER, null).status());
    assertEquals(400, call("GET", "/api/v1/classes/" + cid + "/heatmap?days=99999999999", TEACHER, null).status());
    var q = call("GET", "/api/v1/practice/next", s1, null).body();
    PlanningIT.answer(s1, q.has("question") ? q.get("question") : q, "HIGH");
    var hm = call("GET", "/api/v1/classes/" + cid + "/heatmap?days=30", TEACHER, null).body();
    assertEquals(2, hm.get("students").size()); assertTrue(hm.toString().contains("\"thin\":true"), "one answer is thin evidence");

    LocalDate wed = LocalDate.now().plusWeeks(1).with(DayOfWeek.WEDNESDAY);
    assertEquals(400, call("PUT", "/api/v1/classes/" + cid + "/topic-plan", TEACHER, o().put("weekStart", wed.toString()).set("concepts", Json.arr().add("NOT.A.CONCEPT"))).status());
    var tp = call("PUT", "/api/v1/classes/" + cid + "/topic-plan", TEACHER, o().put("weekStart", wed.toString()).put("note", "Revise before the mock").set("concepts", Json.arr().add("PHY.KIN.PROJECTILE")));
    assertEquals(200, tp.status(), tp.body().toString());
    assertEquals(wed.with(DayOfWeek.MONDAY).toString(), tp.body().at("/weeks/0/weekStart").asText(), "stored against the Monday");
    assertTrue(call("GET", "/api/v1/me/topic-plan", s2, null).body().toString().contains("PHY.KIN.PROJECTILE"));
  }

  @Test void officeHoursRespectCapacityAndCancellationNotifies() throws Exception {
    String cid = ClassroomIT.newClass(TEACHER, "Office " + tag()), s1 = PlanningIT.newStudent("oh1"), s2 = PlanningIT.newStudent("oh2"), out = PlanningIT.newStudent("oh-out");
    ClassroomIT.roster(TEACHER, cid, s1, s2);
    ObjectNode slot = o().put("startsAt", Instant.now().plus(Duration.ofDays(2)).toString()).put("minutes", 30).put("capacity", 1).put("place", "Room 4");
    assertEquals(400, call("POST", "/api/v1/classes/" + cid + "/office-hours", TEACHER, slot.deepCopy().put("startsAt", Instant.now().minusSeconds(60).toString())).status());
    assertEquals(400, call("POST", "/api/v1/classes/" + cid + "/office-hours", TEACHER, slot.deepCopy().put("place", "http://meet.example.org/x")).status(), "links must be https");
    var made = call("POST", "/api/v1/classes/" + cid + "/office-hours", TEACHER, slot); assertEquals(201, made.status(), made.body().toString());
    String oid = made.body().get("id").asText();
    assertEquals(404, call("POST", "/api/v1/office-hours/" + oid + "/book", out, o()).status(), "only class members");
    assertEquals(200, call("POST", "/api/v1/office-hours/" + oid + "/book", s1, o().put("topic", "Projectile range")).status());
    assertEquals(200, call("POST", "/api/v1/office-hours/" + oid + "/book", s1, o()).status(), "booking twice is harmless");
    assertEquals(409, call("POST", "/api/v1/office-hours/" + oid + "/book", s2, o()).status(), "full");
    assertTrue(call("GET", "/api/v1/classes/" + cid + "/office-hours", s1, null).body().at("/slots/0/bookedByMe").asBoolean());
    assertNull(call("GET", "/api/v1/classes/" + cid + "/office-hours", s2, null).body().at("/slots/0").get("bookings"), "students do not see who else booked");
    var cancel = call("POST", "/api/v1/office-hours/" + oid + "/cancel", TEACHER, null).body();
    assertEquals(1, cancel.get("studentsNotified").asInt());
    assertEquals(409, call("POST", "/api/v1/office-hours/" + oid + "/book", s2, o()).status());
  }

  @Test void accommodationsPaperOmrKeyPoliciesAndStatistics() throws Exception {
    String cid = ClassroomIT.newClass(TEACHER, "Exam room " + tag()), s1 = PlanningIT.newStudent("acc1"), s2 = PlanningIT.newStudent("acc2"), out = PlanningIT.newStudent("acc-out");
    ClassroomIT.roster(TEACHER, cid, s1, s2);
    String tid = AssignmentIT.createTest("Paper test " + tag(), 600, 2, 2);
    var asg = call("POST", "/api/v1/teacher/assignments", TEACHER, o().put("testId", tid).put("classId", cid).put("opensAt", Instant.now().minusSeconds(60).toString())
        .put("closesAt", Instant.now().plusSeconds(3600).toString()).put("solutionRelease", "AFTER_SUBMIT"));
    assertEquals(201, asg.status(), asg.body().toString()); String aid = asg.body().get("id").asText();
    String u1 = PrivacyIT.uid(s1).toString(), u2 = PrivacyIT.uid(s2).toString();

    assertEquals(400, call("PUT", "/api/v1/teacher/assignments/" + aid + "/accommodations/" + u1, TEACHER, o().put("extraTimePercent", 150).put("note", "Medical certificate")).status());
    assertEquals(400, call("PUT", "/api/v1/teacher/assignments/" + aid + "/accommodations/" + PrivacyIT.uid(out), TEACHER, o().put("extraTimePercent", 25).put("note", "Medical certificate")).status(), "not assigned");
    assertEquals(200, call("PUT", "/api/v1/teacher/assignments/" + aid + "/accommodations/" + u1, TEACHER, o().put("extraTimePercent", 50).put("note", "Medical certificate on file")).status());
    var st = call("POST", "/api/v1/tests/" + tid + "/attempts", s1, null); assertEquals(201, st.status(), st.body().toString());
    var v = call("GET", "/api/v1/attempts/" + st.body().get("attemptId").asText(), s1, null).body();
    long secs = Duration.between(Instant.parse(v.get("startedAt").asText()), Instant.parse(v.get("deadlineAt").asText())).toSeconds();
    assertTrue(secs >= 899 && secs <= 901, "600 s plus 50% = 900 s, was " + secs);
    assertEquals(409, call("PUT", "/api/v1/teacher/assignments/" + aid + "/accommodations/" + u1, TEACHER, o().put("extraTimePercent", 25).put("note", "Changed after start")).status());

    var paper = call("GET", "/api/v1/teacher/assignments/" + aid + "/paper", TEACHER, null);
    assertEquals(200, paper.status(), paper.body().toString());
    String ptext = paper.body().toString();
    for (String f : new String[] {"answerKey", "solution", "whyWrong", "hint"}) assertFalse(ptext.contains("\"" + f), "the paper has no " + f);
    JsonNode pq = paper.body().at("/questions/0");
    // the student answered this question CORRECTLY on paper, so dropping it later leaves the marks unchanged: the reason must still be shown
    JsonNode key = Json.parse(ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT qv.answer_key::text AS k FROM question_versions qv JOIN content_items ci ON ci.item_id = qv.question_id AND qv.version = ci.published_version WHERE qv.question_id = ?", pq.get("id").asText()).get().str("k")));
    ObjectNode answers = o(); answers.set(pq.get("id").asText(), pq.get("qtype").asText().equals("NUMERIC") ? o().put("value", key.get("value").asText()) : o().set("selected", key.get("correct")));
    assertEquals(400, call("POST", "/api/v1/teacher/assignments/" + aid + "/omr", TEACHER, o().put("studentId", u2).set("answers", o().set("q-not-in-test", o().put("value", "1")))).status());
    assertEquals(409, call("POST", "/api/v1/teacher/assignments/" + aid + "/omr", TEACHER, o().put("studentId", u1).set("answers", answers)).status(), "s1 already sat it online");
    assertEquals(201, call("POST", "/api/v1/teacher/assignments/" + aid + "/omr", TEACHER, o().put("studentId", u2).set("answers", answers)).status());
    var mine = call("GET", "/api/v1/me/omr", s2, null).body().at("/entries/0");
    assertEquals("PENDING_STUDENT", mine.get("status").asText());
    String eid = mine.get("id").asText();
    assertEquals(400, call("POST", "/api/v1/me/omr/" + eid + "/dispute", s2, o()).status(), "a dispute needs a note");
    assertEquals(404, call("POST", "/api/v1/me/omr/" + eid + "/confirm", s1, o()).status(), "only the student it belongs to");
    var conf = call("POST", "/api/v1/me/omr/" + eid + "/confirm", s2, o());
    assertEquals(200, conf.status(), conf.body().toString());
    String paperAttempt = conf.body().get("attemptId").asText();
    var scored = call("GET", "/api/v1/attempts/" + paperAttempt, s2, null).body();
    assertEquals("SUBMITTED", scored.get("status").asText()); assertNotNull(scored.get("result"));
    assertEquals(409, call("POST", "/api/v1/me/omr/" + eid + "/confirm", s2, o()).status());

    String qid = pq.get("id").asText();
    assertEquals(400, call("POST", "/api/v1/teacher/tests/" + tid + "/key-policy", TEACHER, o().put("questionId", qid).put("policy", "DROP_AWARD_ALL").put("reason", "bad")).status(), "reason too short");
    assertEquals(404, call("POST", "/api/v1/teacher/tests/demo-mixed-short-01/key-policy", ADMIN, o().put("questionId", "q-phy-01").put("policy", "DROP_AWARD_ALL").put("reason", "Trying a platform test")).status(),
        "a policy on a shared platform test would change other institutes' marks");
    String before = call("GET", "/api/v1/attempts/" + paperAttempt, s2, null).body().at("/result/total/score").asText();
    var dry = call("POST", "/api/v1/teacher/tests/" + tid + "/key-policy", TEACHER, o().put("questionId", qid).put("policy", "DROP_AWARD_ALL").put("reason", "Two options were correct as printed").put("dryRun", true));
    assertEquals(200, dry.status(), dry.body().toString()); assertTrue(dry.body().get("dryRun").asBoolean());
    assertEquals(before, call("GET", "/api/v1/attempts/" + paperAttempt, s2, null).body().at("/result/total/score").asText(), "a dry run changes nothing");
    assertEquals(200, call("POST", "/api/v1/teacher/tests/" + tid + "/key-policy", TEACHER, o().put("questionId", qid).put("policy", "DROP_AWARD_ALL").put("reason", "Two options were correct as printed")).status());
    var after = call("GET", "/api/v1/attempts/" + paperAttempt, s2, null).body();
    boolean seen = false;
    for (JsonNode it : after.at("/result/items")) if (it.get("questionId").asText().equals(qid)) {
      assertNotNull(it.get("keyPolicyApplied"), "the policy is shown even though the marks did not change: " + it);
      assertEquals("DROPPED_FULL_MARKS", it.get("keyPolicyApplied").asText()); assertEquals("Two options were correct as printed", it.get("keyPolicyReason").asText()); seen = true;
    }
    assertTrue(seen);
    assertEquals(before, after.at("/result/total/score").asText(), "a correct answer keeps its marks");
    for (JsonNode l : call("GET", "/api/v1/attempts/" + paperAttempt + "/scorecard", s2, null).body().at("/errorCauses/items")) assertNotEquals(qid, l.get("questionId").asText(), "a dropped question is not a lost question");

    var stats = call("GET", "/api/v1/teacher/assignments/" + aid + "/statistics", TEACHER, null).body();
    assertTrue(stats.get("withheld").asText().contains("at least 10"), stats.toString()); assertNull(stats.get("mean"));
  }

  @Test void parentsSeeOnlyWhatTheStudentShares() throws Exception {
    String s = PlanningIT.newStudent("share"), other = PlanningIT.newStudent("share-other");
    PrivacyIT.link(PARENT, s);
    String sid = PrivacyIT.uid(s).toString();
    var def = call("GET", "/api/v1/me/sharing", s, null).body();
    assertTrue(def.get("progress").asBoolean()); assertFalse(def.get("studyTime").asBoolean(), "study time is private by default");
    var w = call("GET", "/api/v1/parent/children/" + sid + "/weekly", PARENT, null);
    assertEquals(200, w.status(), w.body().toString()); assertNotNull(w.body().get("practice"));
    assertEquals(400, call("PUT", "/api/v1/me/sharing", s, o().put("progress", false)).status(), "all four choices are required");
    assertEquals(200, call("PUT", "/api/v1/me/sharing", s, o().put("progress", false).put("tests", true).put("attendance", true).put("studyTime", false)).status());
    var hidden = call("GET", "/api/v1/parent/children/" + sid + "/weekly", PARENT, null).body();
    assertNull(hidden.get("practice")); assertTrue(hidden.get("notShared").toString().contains("progress"));
    assertEquals(404, call("GET", "/api/v1/parent/children/" + PrivacyIT.uid(other) + "/weekly", PARENT, null).status(), "only approved links");
    assertEquals(403, call("POST", "/api/v1/admin/notifications/weekly-summaries", TEACHER, null).status());
    assertTrue(call("POST", "/api/v1/admin/notifications/weekly-summaries", ADMIN, null).body().has("queued"));
  }
}
