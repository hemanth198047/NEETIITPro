package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 6: classes, class-targeted assignments, live sessions, attendance and parent-teacher meetings. */
class ClassroomIT {
  static final String TEACHER = "teacher@demo.neetiitpro.local", ADMIN = "admin@demo.neetiitpro.local", S1 = "student@demo.neetiitpro.local", PARENT = "parent@demo.neetiitpro.local", NORTH = "student@north.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static String tag() { return UUID.randomUUID().toString().substring(0, 6); }

  static String newClass(String who, String name) throws Exception {
    var r = call("POST", "/api/v1/classes", who, o().put("name", name).put("campus", "Main").put("academicYear", "2026-27")); assertEquals(201, r.status(), r.body().toString()); return r.body().get("id").asText();
  }
  static JsonNode roster(String who, String cid, String... emails) throws Exception {
    ArrayNode a = Json.arr(); for (String e : emails) a.add(e); var r = call("POST", "/api/v1/classes/" + cid + "/students", who, o().set("emails", a)); assertEquals(200, r.status(), r.body().toString()); return r.body();
  }
  static String session(String who, String cid, Instant start, Instant end) throws Exception {
    var r = call("POST", "/api/v1/classes/" + cid + "/sessions", who, o().put("title", "Kinematics doubt class").put("startsAt", start.toString()).put("endsAt", end.toString()).put("joinUrl", "https://meet.example.org/abc-defg"));
    assertEquals(201, r.status(), r.body().toString()); return r.body().get("id").asText();
  }

  @Test void classesRostersAndVisibilityAreScopedToTheTeachersWhoTeachThem() throws Exception {
    String cid = newClass(TEACHER, "Class A " + tag());
    assertEquals(409, call("POST", "/api/v1/classes", TEACHER, o().put("name", call("GET", "/api/v1/classes/" + cid, TEACHER, null).body().get("name").asText())).status());
    assertEquals(403, call("POST", "/api/v1/classes", S1, o().put("name", "Nope")).status());
    var r = roster(TEACHER, cid, S1, "ghost@nowhere.example", NORTH, S1);
    assertEquals(1, r.get("added").asInt());
    assertEquals("NOT_FOUND", r.get("results").get(1).get("status").asText());
    assertEquals("NOT_FOUND", r.get("results").get(2).get("status").asText(), "another institute's student is indistinguishable from a missing one");
    assertEquals("ALREADY_IN_CLASS", r.get("results").get(3).get("status").asText());
    var member = call("GET", "/api/v1/classes/" + cid, S1, null).body();
    assertFalse(member.has("students"), "students never see the roster"); assertEquals(1, member.get("teachers").size());
    assertEquals(1, call("GET", "/api/v1/classes/" + cid, TEACHER, null).body().get("students").size());
    assertEquals(404, call("GET", "/api/v1/classes/" + cid, "student2@demo.neetiitpro.local", null).status());
    // a class created by an admin has no teacher: this teacher cannot touch it until the admin adds them
    String other = newClass(ADMIN, "Class B " + tag());
    assertEquals(404, call("GET", "/api/v1/classes/" + other, TEACHER, null).status());
    assertEquals(403, call("POST", "/api/v1/classes/" + other + "/teachers", TEACHER, o().put("email", TEACHER)).status());
    assertEquals(200, call("POST", "/api/v1/classes/" + other + "/teachers", ADMIN, o().put("email", TEACHER)).status());
    assertEquals(200, call("GET", "/api/v1/classes/" + other, TEACHER, null).status());
    assertTrue(call("GET", "/api/v1/classes", ADMIN, null).body().get("classes").size() >= 2);
    assertEquals(200, call("DELETE", "/api/v1/classes/" + cid + "/students/" + call("GET", "/api/v1/classes/" + cid, TEACHER, null).body().get("students").get(0).get("id").asText(), TEACHER, null).status());
  }

  @Test void classTargetedAssignmentsReachOnlyThatClassAndTeachersNeedAClass() throws Exception {
    String cid = newClass(TEACHER, "Mock class " + tag()), s = PlanningIT.newStudent("inclass"), outsider = PlanningIT.newStudent("outside");
    roster(TEACHER, cid, s);
    String tid = AssignmentIT.createTest("Class test " + tag(), 300, 2, 2);
    ObjectNode req = o().put("testId", tid).put("opensAt", Instant.now().minusSeconds(60).toString()).put("closesAt", Instant.now().plusSeconds(900).toString());
    assertEquals(400, call("POST", "/api/v1/teacher/assignments", TEACHER, req.deepCopy()).status(), "teachers must pick a class");
    assertEquals(404, call("POST", "/api/v1/teacher/assignments", TEACHER, req.deepCopy().put("classId", newClass(ADMIN, "Not mine " + tag()))).status(), "a class the teacher does not teach");
    var asg = call("POST", "/api/v1/teacher/assignments", TEACHER, req.deepCopy().put("classId", cid)); assertEquals(201, asg.status(), asg.body().toString());
    assertTrue(call("GET", "/api/v1/tests", s, null).body().get("tests").toString().contains(tid));
    assertFalse(call("GET", "/api/v1/tests", outsider, null).body().get("tests").toString().contains(tid), "classmates only");
    assertEquals(409, call("POST", "/api/v1/tests/" + tid + "/attempts", outsider, null).status());
    assertEquals(201, call("POST", "/api/v1/tests/" + tid + "/attempts", s, null).status());
    var g = call("GET", "/api/v1/teacher/assignments/" + asg.body().get("id").asText() + "/results", TEACHER, null).body();
    assertEquals(1, g.get("studentCount").asInt(), "the gradebook lists only the class");
    String second = newClass(TEACHER, "Other class " + tag()); // teacher teaches it but it is not the assignment's class
    assertEquals(200, call("GET", "/api/v1/teacher/assignments/" + asg.body().get("id").asText() + "/results", ADMIN, null).status());
    assertNotNull(second);
    assertTrue(call("GET", "/api/v1/teacher/assignments", TEACHER, null).body().get("assignments").toString().contains(asg.body().get("id").asText()));
  }

  @Test void liveSessionsUseAManualLinkAndReplaysStayHiddenUntilReleased() throws Exception {
    var prov = call("GET", "/api/v1/live/provider", S1, null).body();
    assertFalse(prov.get("integrated").asBoolean()); assertTrue(prov.get("note").asText().contains("No live-streaming provider"));
    String cid = newClass(TEACHER, "Live " + tag()); roster(TEACHER, cid, S1);
    for (String bad : new String[]{"http://insecure.example/x", "javascript:alert(1)", "https://has space.example"})
      assertEquals(400, call("POST", "/api/v1/classes/" + cid + "/sessions", TEACHER, o().put("title", "Bad link").put("startsAt", Instant.now().plusSeconds(3600).toString()).put("endsAt", Instant.now().plusSeconds(7200).toString()).put("joinUrl", bad)).status(), bad);
    assertEquals(400, call("POST", "/api/v1/classes/" + cid + "/sessions", TEACHER, o().put("title", "Backwards").put("startsAt", Instant.now().plusSeconds(7200).toString()).put("endsAt", Instant.now().plusSeconds(3600).toString())).status());
    String sid = session(TEACHER, cid, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
    assertEquals("https://meet.example.org/abc-defg", call("GET", "/api/v1/classes/" + cid + "/sessions", S1, null).body().get("sessions").get(0).get("joinUrl").asText());
    assertEquals(404, call("GET", "/api/v1/classes/" + cid + "/sessions", "student2@demo.neetiitpro.local", null).status());
    assertEquals(400, call("PUT", "/api/v1/sessions/" + sid + "/replay", TEACHER, o().put("replayUrl", "http://x.example")).status());
    assertEquals(200, call("PUT", "/api/v1/sessions/" + sid + "/replay", TEACHER, o().put("replayUrl", "https://replay.example.org/r1").put("captionsAvailable", true).put("replayVisible", false)).status());
    assertFalse(call("GET", "/api/v1/classes/" + cid + "/sessions", S1, null).body().get("sessions").get(0).has("replayUrl"), "hidden until released");
    assertEquals("https://replay.example.org/r1", call("GET", "/api/v1/classes/" + cid + "/sessions", TEACHER, null).body().get("sessions").get(0).get("replayUrl").asText());
    call("PUT", "/api/v1/sessions/" + sid + "/replay", TEACHER, o().put("replayUrl", "https://replay.example.org/r1").put("captionsAvailable", true).put("replayVisible", true));
    var seen = call("GET", "/api/v1/classes/" + cid + "/sessions", S1, null).body().get("sessions").get(0);
    assertEquals("https://replay.example.org/r1", seen.get("replayUrl").asText()); assertTrue(seen.get("captionsAvailable").asBoolean());
    assertEquals(200, call("POST", "/api/v1/sessions/" + sid + "/cancel", TEACHER, o()).status());
    assertEquals(403, call("POST", "/api/v1/sessions/" + sid + "/cancel", S1, o()).status());
  }

  @Test void attendanceIsMarkedByThatClassesTeachersOnlyAfterTheStartAndSummarisedHonestly() throws Exception {
    String cid = newClass(TEACHER, "Attend " + tag()), s = PlanningIT.newStudent("attend"); roster(TEACHER, cid, s);
    String sidStudent = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT id FROM users WHERE email = '" + s + "'").orElseThrow().str("id"));
    String future = session(TEACHER, cid, Instant.now().plusSeconds(7200), Instant.now().plusSeconds(10800));
    ObjectNode rec = o(); rec.putArray("records").addObject().put("studentId", sidStudent).put("status", "PRESENT");
    assertEquals(409, call("PUT", "/api/v1/sessions/" + future + "/attendance", TEACHER, rec).status(), "cannot mark a session that has not started");
    ObjectNode summary = null;
    for (int i = 0; i < 6; i++) {
      String past = session(TEACHER, cid, Instant.now().minusSeconds(3600 + i), Instant.now().plusSeconds(600));
      ObjectNode r = o(); r.putArray("records").addObject().put("studentId", sidStudent).put("status", i == 0 ? "ABSENT" : i == 1 ? "EXCUSED" : "PRESENT").put("note", "n");
      assertEquals(200, call("PUT", "/api/v1/sessions/" + past + "/attendance", TEACHER, r).status());
      if (i == 0) {
        assertEquals(400, call("PUT", "/api/v1/sessions/" + past + "/attendance", TEACHER, o().set("records", Json.arr().add(o().put("studentId", sidStudent).put("status", "SLEEPING")))).status());
        assertEquals(400, call("PUT", "/api/v1/sessions/" + past + "/attendance", TEACHER, o().set("records", Json.arr().add(o().put("studentId", UUID.randomUUID().toString()).put("status", "PRESENT")))).status(), "a student outside the class");
        // the North teacher is created here too, so this test does not depend on PlanningIT or AssignmentIT running first
        PlanningIT.sql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), (SELECT tenant_id FROM users WHERE email = '" + NORTH + "'), 'teacher@north.neetiitpro.local', 'North Teacher', password_hash, 'ACTIVE' FROM users WHERE email = '" + TEACHER + "' ON CONFLICT (email) DO NOTHING");
        PlanningIT.sql("INSERT INTO user_roles(user_id, role) SELECT id, 'TEACHER' FROM users WHERE email = 'teacher@north.neetiitpro.local' ON CONFLICT DO NOTHING");
        assertEquals(404, call("PUT", "/api/v1/sessions/" + past + "/attendance", "teacher@north.neetiitpro.local", r).status());
        assertEquals(1, call("GET", "/api/v1/sessions/" + past + "/attendance", TEACHER, null).body().get("students").size());
        assertEquals(403, call("GET", "/api/v1/sessions/" + past + "/attendance", s, null).status());
      }
    }
    var mine = call("GET", "/api/v1/me/attendance", s, null).body();
    assertEquals(6, mine.get("sessionsMarked").asInt());
    assertEquals("80%", mine.get("attendedPercent").asText(), "4 present of 5 counted sessions; the excused one is left out");
    String other = PlanningIT.newStudent("attend2");
    assertTrue(call("GET", "/api/v1/me/attendance", other, null).body().get("attendedPercent").isNull(), "no percentage on thin data");
    // parents see attendance only for an approved link
    assertEquals(404, call("GET", "/api/v1/parent/children/" + sidStudent + "/attendance", PARENT, null).status());
    PlanningIT.sql("INSERT INTO parent_links(id, tenant_id, parent_id, student_id, status, requested_at, decided_at) SELECT gen_random_uuid(), p.tenant_id, p.id, '" + sidStudent + "', 'APPROVED', now(), now() FROM users p WHERE p.email = '" + PARENT + "' ON CONFLICT DO NOTHING");
    assertEquals(200, call("GET", "/api/v1/parent/children/" + sidStudent + "/attendance", PARENT, null).status());
    assertEquals(403, call("GET", "/api/v1/parent/children/" + sidStudent + "/attendance", s, null).status());
  }

  @Test void meetingsNeedAnApprovedLinkAndATeacherOfTheChildAndFollowAClearStateMachine() throws Exception {
    String cid = newClass(TEACHER, "Meet " + tag()), child = PlanningIT.newStudent("child"); roster(TEACHER, cid, child);
    String childId = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT id FROM users WHERE email = '" + child + "'").orElseThrow().str("id")), teacherId = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT id FROM users WHERE email = '" + TEACHER + "'").orElseThrow().str("id"));
    ObjectNode req = o().put("studentId", childId).put("teacherId", teacherId).put("topic", "How is my child doing in mock tests?");
    assertEquals(404, call("POST", "/api/v1/meetings", PARENT, req).status(), "no approved link yet");
    PlanningIT.sql("INSERT INTO parent_links(id, tenant_id, parent_id, student_id, status, requested_at, decided_at) SELECT gen_random_uuid(), p.tenant_id, p.id, '" + childId + "', 'APPROVED', now(), now() FROM users p WHERE p.email = '" + PARENT + "' ON CONFLICT DO NOTHING");
    assertEquals(400, call("POST", "/api/v1/meetings", PARENT, o().put("studentId", childId).put("teacherId", UUID.randomUUID().toString()).put("topic", "A valid topic here")).status());
    var m = call("POST", "/api/v1/meetings", PARENT, req); assertEquals(201, m.status(), m.body().toString());
    String mid = m.body().get("id").asText();
    assertEquals(403, call("POST", "/api/v1/meetings", TEACHER, req).status());
    assertEquals(409, call("POST", "/api/v1/meetings/" + mid + "/confirm", PARENT, o()).status(), "nothing proposed yet");
    assertEquals(400, call("POST", "/api/v1/meetings/" + mid + "/propose", TEACHER, o().put("proposedAt", Instant.now().minusSeconds(60).toString())).status());
    var prop = call("POST", "/api/v1/meetings/" + mid + "/propose", TEACHER, o().put("proposedAt", Instant.now().plusSeconds(86400).toString()));
    assertEquals("PROPOSED", prop.body().get("status").asText());
    assertEquals(409, call("POST", "/api/v1/meetings/" + mid + "/propose", PARENT, o().put("proposedAt", Instant.now().plusSeconds(90000).toString())).status(), "parents cannot propose times");
    assertEquals("CONFIRMED", call("POST", "/api/v1/meetings/" + mid + "/confirm", PARENT, o()).body().get("status").asText());
    assertEquals(409, call("POST", "/api/v1/meetings/" + mid + "/complete", TEACHER, o()).status(), "cannot complete before it happens");
    assertEquals(404, call("POST", "/api/v1/meetings/" + mid + "/cancel", "student2@demo.neetiitpro.local", o()).status());
    assertTrue(call("GET", "/api/v1/meetings", child, null).body().get("meetings").toString().contains("How is my child"), "the student can see meetings about them");
    assertEquals(1, call("GET", "/api/v1/meetings", TEACHER, null).body().get("meetings").size() >= 1 ? 1 : 0);
    PlanningIT.sql("UPDATE meetings SET proposed_at = now() - interval '1 hour' WHERE id = '" + mid + "'");
    assertEquals("COMPLETED", call("POST", "/api/v1/meetings/" + mid + "/complete", TEACHER, o()).body().get("status").asText());
  }
}
