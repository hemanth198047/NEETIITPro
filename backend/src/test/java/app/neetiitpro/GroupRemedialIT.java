package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** TCH-01: work assigned to one group of a class, and generated remedial work. */
class GroupRemedialIT {
  static final String TEACHER = "teacher@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static String tag() { return UUID.randomUUID().toString().substring(0, 6); }

  static String teacherTest(String title, String... qids) throws Exception {
    ArrayNode ids = Json.arr(); for (String q : qids) ids.add(q);
    ObjectNode req = o().put("title", title).put("durationSec", 600).put("schemeSource", "PRACTICE"); req.set("questionIds", ids);
    var t = call("POST", "/api/v1/teacher/tests", TEACHER, req); assertEquals(201, t.status(), t.body().toString());
    return t.body().get("id").asText();
  }
  static ObjectNode window(String testId, String cid) {
    return o().put("testId", testId).put("classId", cid).put("opensAt", Instant.now().minusSeconds(60).toString()).put("closesAt", Instant.now().plus(Duration.ofHours(2)).toString()).put("solutionRelease", "AFTER_SUBMIT");
  }
  static boolean sees(String who, String testId) throws Exception { return call("GET", "/api/v1/tests", who, null).body().toString().contains("\"id\":\"" + testId + "\""); }

  /** Starts the test and answers every question with the given option, then submits. */
  static void take(String who, String testId, String option) throws Exception {
    var st = call("POST", "/api/v1/tests/" + testId + "/attempts", who, o()); assertEquals(201, st.status(), st.body().toString());
    String aid = st.body().get("attemptId").asText(); int seq = 1;
    for (JsonNode it : st.body().get("items")) {
      ObjectNode ans = o(); ans.putArray("selected").add(option);
      assertEquals(200, call("PUT", "/api/v1/attempts/" + aid + "/responses/" + it.at("/question/id").asText(), who, o().put("clientSeq", seq++).set("answer", ans)).status());
    }
    assertEquals(200, call("POST", "/api/v1/attempts/" + aid + "/submit", who, null).status());
  }

  @Test void groupAssignmentReachesOnlyTheGroup() throws Exception {
    String cid = ClassroomIT.newClass(TEACHER, "Groups " + tag()), in = PlanningIT.newStudent("grp-in"), out = PlanningIT.newStudent("grp-out");
    ClassroomIT.roster(TEACHER, cid, in, out);
    var g = call("POST", "/api/v1/classes/" + cid + "/groups", TEACHER, o().put("name", "Extra work " + tag()).set("studentIds", Json.arr().add(PrivacyIT.uid(in).toString())));
    assertEquals(201, g.status(), g.body().toString()); String gid = g.body().get("id").asText();
    var empty = call("POST", "/api/v1/classes/" + cid + "/groups", TEACHER, o().put("name", "Empty " + tag())); String emptyId = empty.body().get("id").asText();
    String tid = teacherTest("Group test " + tag(), QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}"));

    assertEquals(400, call("POST", "/api/v1/teacher/assignments", TEACHER, window(tid, cid).put("groupId", emptyId)).status(), "an empty group gets nothing");
    String other = ClassroomIT.newClass(TEACHER, "Other " + tag());
    assertEquals(400, call("POST", "/api/v1/teacher/assignments", TEACHER, window(tid, other).put("groupId", gid)).status(), "the group must belong to the class");
    var noClass = window(tid, cid); noClass.remove("classId"); noClass.put("groupId", gid);
    assertEquals(400, call("POST", "/api/v1/teacher/assignments", TEACHER, noClass).status());
    var a = call("POST", "/api/v1/teacher/assignments", TEACHER, window(tid, cid).put("groupId", gid));
    assertEquals(201, a.status(), a.body().toString()); String aid = a.body().get("id").asText();

    assertTrue(sees(in, tid), "the group member sees the work");
    assertFalse(sees(out, tid), "a classmate outside the group does not");
    assertEquals(409, call("POST", "/api/v1/tests/" + tid + "/attempts", out, o()).status(), "and cannot start it");
    var res = call("GET", "/api/v1/teacher/assignments/" + aid + "/results", TEACHER, null).body();
    assertEquals(1, res.get("studentCount").asInt(), "the gradebook lists only the group"); assertEquals(gid, res.get("groupId").asText());
    assertTrue(call("GET", "/api/v1/teacher/assignments", TEACHER, null).body().toString().contains("\"groupId\":\"" + gid + "\""));
    assertEquals(409, call("DELETE", "/api/v1/classes/" + cid + "/groups/" + gid, TEACHER, null).status(), "a group with work stays, or the work would reach everyone");
    assertEquals(200, call("DELETE", "/api/v1/classes/" + cid + "/groups/" + emptyId, TEACHER, null).status());
  }

  @Test void remedialWorkTargetsLowScorersAndTheirWeakConcepts() throws Exception {
    String cid = ClassroomIT.newClass(TEACHER, "Remedial " + tag()), low = PlanningIT.newStudent("rem-low"), high = PlanningIT.newStudent("rem-high");
    ClassroomIT.roster(TEACHER, cid, low, high);
    String q1 = QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}"), q2 = QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}");
    for (int i = 0; i < 4; i++) QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"B\"]}"); // the pool for remedial work
    String tid = teacherTest("Projectiles quiz " + tag(), q1, q2);
    var a = call("POST", "/api/v1/teacher/assignments", TEACHER, window(tid, cid)); assertEquals(201, a.status(), a.body().toString());
    String aid = a.body().get("id").asText();

    var none = call("POST", "/api/v1/teacher/assignments/" + aid + "/remedial", TEACHER, o().put("dryRun", true)).body();
    assertEquals(0, none.get("studentCount").asInt(), "nobody has submitted yet"); assertFalse(none.get("created").asBoolean());
    take(low, tid, "A"); take(high, tid, "C");
    assertEquals(400, call("POST", "/api/v1/teacher/assignments/" + aid + "/remedial", TEACHER, o().put("thresholdPercent", 0)).status());
    long before = PrivacyIT.count("SELECT count(*) AS n FROM tests WHERE tenant_id IS NOT NULL") + PrivacyIT.count("SELECT count(*) AS n FROM class_groups");
    var preview = call("POST", "/api/v1/teacher/assignments/" + aid + "/remedial", TEACHER, o().put("dryRun", true).put("questionCount", 4));
    assertEquals(200, preview.status(), preview.body().toString());
    assertEquals(1, preview.body().get("studentCount").asInt(), "only the student below 40%");
    assertEquals(QualityIT.CONCEPT, preview.body().at("/concepts/0/conceptCode").asText());
    Set<String> picked = new HashSet<>(); preview.body().get("questionIds").forEach(q -> picked.add(q.asText()));
    assertEquals(4, picked.size()); assertFalse(picked.contains(q1) || picked.contains(q2), "never the questions of the original test");
    assertEquals(before, PrivacyIT.count("SELECT count(*) AS n FROM tests WHERE tenant_id IS NOT NULL") + PrivacyIT.count("SELECT count(*) AS n FROM class_groups"), "a dry run writes nothing");

    ObjectNode req = o().put("questionCount", 4).put("opensAt", Instant.now().minusSeconds(30).toString()).put("closesAt", Instant.now().plus(Duration.ofDays(2)).toString());
    var made = call("POST", "/api/v1/teacher/assignments/" + aid + "/remedial", TEACHER, req);
    assertEquals(201, made.status(), made.body().toString()); assertTrue(made.body().get("created").asBoolean());
    String rt = made.body().get("testId").asText();
    assertTrue(sees(low, rt), "the low scorer gets the remedial test");
    assertFalse(sees(high, rt), "the high scorer does not");
    assertEquals(aid, call("GET", "/api/v1/teacher/assignments", TEACHER, null).body().findValues("remedialOf").stream().map(JsonNode::asText).filter(aid::equals).findFirst().orElse(null));
    assertEquals(1, PrivacyIT.count("SELECT count(*) AS n FROM audit_log WHERE action = 'assignment.remedial' AND target_id = ?", rt));
    var again = call("POST", "/api/v1/teacher/assignments/" + aid + "/remedial", TEACHER, req);
    assertEquals(201, again.status()); assertNotEquals(made.body().get("groupName").asText(), again.body().get("groupName").asText(), "a second run gets its own group name");
    assertEquals(200, call("POST", "/api/v1/teacher/assignments/" + aid + "/remedial", "admin@demo.neetiitpro.local", o().put("dryRun", true)).status(), "the institute admin may too");
    assertEquals(403, call("POST", "/api/v1/teacher/assignments/" + aid + "/remedial", low, o().put("dryRun", true)).status(), "students may not");
  }
}
