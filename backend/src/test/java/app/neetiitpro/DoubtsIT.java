package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 6: human doubt support. Structured threads, routing, SLA, escalation, upload validation and moderation. */
class DoubtsIT {
  static final String TEACHER = "teacher@demo.neetiitpro.local", ADMIN = "admin@demo.neetiitpro.local", PARENT = "parent@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0}, JPG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};
  static ObjectNode img(String type, byte[] b) { return o().put("contentType", type).put("dataBase64", Base64.getEncoder().encodeToString(b)); }

  static ObjectNode doubt(String subject, String title) { return o().put("subject", subject).put("title", title).put("body", "I do not understand why the horizontal velocity stays constant."); }
  static void teach(String... subjects) throws Exception { ObjectNode b = o(); var a = b.putArray("subjects"); for (String s : subjects) a.add(s); assertEquals(200, call("PUT", "/api/v1/me/subjects", TEACHER, b).status()); }

  @Test void photosAreCheckedByContentSizeAndCount() throws Exception {
    String s = PlanningIT.newStudent("photo");
    ObjectNode base = doubt("PHYSICS", "Projectile range question");
    assertEquals(400, call("POST", "/api/v1/doubts", s, doubt("ASTROLOGY", "Not a subject here")).status());
    assertEquals(400, call("POST", "/api/v1/doubts", s, o().put("subject", "PHYSICS").put("title", "Too short body").put("body", "short")).status());
    assertEquals(400, call("POST", "/api/v1/doubts", s, base.deepCopy().set("attachment", img("image/svg+xml", "<svg onload=alert(1)/>".getBytes()))).status(), "SVG is refused");
    assertEquals(400, call("POST", "/api/v1/doubts", s, base.deepCopy().set("attachment", img("image/png", JPG))).status(), "declared type must match the bytes");
    assertEquals(400, call("POST", "/api/v1/doubts", s, base.deepCopy().set("attachment", img("image/jpeg", "<?php echo 1;".getBytes()))).status());
    assertEquals(400, call("POST", "/api/v1/doubts", s, base.deepCopy().set("attachment", img("image/png", new byte[2_100_000]))).status(), "over 2 MB");
    byte[] phone = new byte[1_500_000]; byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}; System.arraycopy(sig, 0, phone, 0, sig.length);
    assertEquals(201, call("POST", "/api/v1/doubts", s, base.deepCopy().set("attachment", img("image/png", phone))).status(), "a typical 1.5 MB phone photo is accepted (it used to be cut short at 1 MB)");
    assertEquals(400, call("POST", "/api/v1/doubts", s, base.deepCopy().set("attachment", o().put("contentType", "image/png").put("dataBase64", "***not base64***"))).status());
    var ok = call("POST", "/api/v1/doubts", s, base.deepCopy().set("attachment", img("image/png", PNG)));
    assertEquals(201, ok.status(), ok.body().toString());
    String did = ok.body().get("id").asText();
    for (int i = 0; i < 2; i++) assertEquals(201, call("POST", "/api/v1/doubts/" + did + "/messages", s, o().put("body", "Another photo " + i).set("attachment", img("image/jpeg", JPG))).status());
    assertEquals(400, call("POST", "/api/v1/doubts/" + did + "/messages", s, o().put("body", "A fourth photo").set("attachment", img("image/png", PNG))).status(), "at most 3 photos per doubt");
  }

  @Test void routingUsesTeacherSubjectsAndVisibilityIsStrict() throws Exception {
    teach("PHYSICS");
    String s = PlanningIT.newStudent("route"), other = PlanningIT.newStudent("route2");
    var phys = call("POST", "/api/v1/doubts", s, doubt("PHYSICS", "Range of a projectile launch").deepCopy().set("attachment", img("image/png", PNG)));
    assertEquals("ASSIGNED", phys.body().get("routing").asText()); assertEquals(24, phys.body().get("respondByHours").asInt());
    var bio = call("POST", "/api/v1/doubts", s, doubt("BIOLOGY", "Cell organelle question")); assertEquals("QUEUE", bio.body().get("routing").asText(), "no teacher has chosen Biology");
    String pid = phys.body().get("id").asText(), bid = bio.body().get("id").asText();
    assertEquals(200, call("GET", "/api/v1/doubts/" + pid, s, null).status());
    assertEquals(404, call("GET", "/api/v1/doubts/" + pid, other, null).status(), "another student cannot read it");
    assertEquals(200, call("GET", "/api/v1/doubts/" + pid, TEACHER, null).status());
    assertEquals(404, call("GET", "/api/v1/doubts/" + bid, TEACHER, null).status(), "a subject this teacher does not cover, for a student outside their classes");
    assertEquals(200, call("GET", "/api/v1/doubts/" + bid, ADMIN, null).status());
    assertEquals(403, call("GET", "/api/v1/doubts", PARENT, null).status(), "parents never see doubts");
    assertEquals(401, ApiSupport.call("GET", "/api/v1/doubts", null, null).status());
    var list = call("GET", "/api/v1/doubts", s, null).body().get("doubts"); assertEquals(2, list.size());
    assertFalse(list.get(0).has("student"), "the student's own list does not repeat their name");
    var att = call("GET", "/api/v1/doubts/" + pid, s, null).body().get("messages").get(0).get("attachments").get(0);
    var data = call("GET", "/api/v1/doubts/attachments/" + att.get("id").asText(), s, null).body();
    assertEquals("image/png", data.get("contentType").asText()); assertArrayEquals(PNG, Base64.getDecoder().decode(data.get("dataBase64").asText()));
    assertEquals(404, call("GET", "/api/v1/doubts/attachments/" + att.get("id").asText(), other, null).status());
  }

  @Test void threadFlowSlaEscalationFeedbackAndAdminStats() throws Exception {
    teach("PHYSICS");
    String s = PlanningIT.newStudent("flow");
    String did = call("POST", "/api/v1/doubts", s, doubt("PHYSICS", "Why is horizontal velocity constant?")).body().get("id").asText();
    assertEquals(409, call("POST", "/api/v1/doubts/" + did + "/feedback", s, o().put("helpful", true)).status(), "nothing to rate yet");
    assertEquals(409, call("POST", "/api/v1/doubts/" + did + "/escalate", s, o()).status(), "not overdue yet");
    assertEquals(201, call("POST", "/api/v1/doubts/" + did + "/messages", TEACHER, o().put("body", "Because gravity acts only vertically.")).status());
    var t = call("GET", "/api/v1/doubts/" + did, s, null).body();
    assertEquals("ANSWERED", t.get("status").asText()); assertEquals("STAFF", t.get("messages").get(1).get("authorRole").asText());
    assertEquals(201, call("POST", "/api/v1/doubts/" + did + "/messages", s, o().put("body", "But why does gravity not act sideways?")).status());
    assertEquals("OPEN", call("GET", "/api/v1/doubts/" + did, s, null).body().get("status").asText(), "a follow-up reopens it and restarts the clock");
    PlanningIT.sql("UPDATE doubts SET due_at = now() - interval '2 hours' WHERE id = '" + did + "'");
    assertTrue(call("GET", "/api/v1/doubts", s, null).body().get("doubts").get(0).get("overdue").asBoolean());
    assertEquals(200, call("POST", "/api/v1/doubts/" + did + "/escalate", s, o()).status());
    assertEquals("ESCALATED", call("GET", "/api/v1/doubts/" + did, ADMIN, null).body().get("status").asText());
    assertEquals(409, call("POST", "/api/v1/doubts/" + did + "/escalate", s, o()).status());
    assertEquals(201, call("POST", "/api/v1/doubts/" + did + "/messages", TEACHER, o().put("body", "Gravity points straight down, so it cannot change sideways motion.")).status());
    assertEquals(403, call("POST", "/api/v1/doubts/" + did + "/resolve", TEACHER, o()).status(), "only the student resolves");
    assertEquals(200, call("POST", "/api/v1/doubts/" + did + "/resolve", s, o().put("helpful", true)).status());
    assertEquals(409, call("POST", "/api/v1/doubts/" + did + "/messages", s, o().put("body", "One more thing please")).status(), "resolved doubts are closed");
    assertEquals(403, call("GET", "/api/v1/doubts/stats", TEACHER, null).status());
    var st = call("GET", "/api/v1/doubts/stats", ADMIN, null).body();
    assertTrue(st.get("resolved").asInt() >= 1);
    for (String k : new String[]{"open", "overdue", "escalated", "unassigned", "reportedMessagesToReview", "slaHours"}) assertTrue(st.has(k), k);
    if (st.get("answeredSample").asInt() < 5) assertTrue(st.get("medianHoursToFirstResponse").isNull(), "no median from a handful of cases");
    if (st.get("ratedSample").asInt() < 5) assertTrue(st.get("helpfulPercent").isNull());
  }

  @Test void reportingAndModerationHideMessagesFromStudentsButNotFromAdmins() throws Exception {
    teach("PHYSICS");
    String s = PlanningIT.newStudent("mod");
    var d = call("POST", "/api/v1/doubts", s, doubt("PHYSICS", "A question about momentum").deepCopy().set("attachment", img("image/png", PNG))).body();
    String did = d.get("id").asText();
    long mid = call("GET", "/api/v1/doubts/" + did, s, null).body().get("messages").get(0).get("id").asLong();
    assertEquals(200, call("POST", "/api/v1/doubts/" + did + "/messages/" + mid + "/report", TEACHER, o()).status());
    assertEquals(403, call("POST", "/api/v1/doubts/" + did + "/messages/" + mid + "/hide", TEACHER, o().put("reason", "Inappropriate content")).status(), "only admins hide messages");
    assertEquals(400, call("POST", "/api/v1/doubts/" + did + "/messages/" + mid + "/hide", ADMIN, o().put("reason", "x")).status());
    assertEquals(404, call("POST", "/api/v1/doubts/" + did + "/messages/999999/hide", ADMIN, o().put("reason", "Does not exist")).status());
    assertEquals(200, call("POST", "/api/v1/doubts/" + did + "/messages/" + mid + "/hide", ADMIN, o().put("reason", "Contains personal contact details")).status());
    var asStudent = call("GET", "/api/v1/doubts/" + did, s, null).body().get("messages").get(0);
    assertEquals("[removed by a moderator]", asStudent.get("body").asText()); assertEquals(0, asStudent.get("attachments").size());
    var asAdmin = call("GET", "/api/v1/doubts/" + did, ADMIN, null).body().get("messages").get(0);
    assertTrue(asAdmin.get("body").asText().contains("horizontal velocity")); assertEquals("Contains personal contact details", asAdmin.get("hiddenReason").asText());
    String aid = asAdmin.get("attachments").get(0).get("id").asText();
    assertEquals(404, call("GET", "/api/v1/doubts/attachments/" + aid, s, null).status(), "hidden attachments are not served to students");
    assertEquals(200, call("GET", "/api/v1/doubts/attachments/" + aid, ADMIN, null).status());
  }

  @Test void studentsCanAskOnlyTenDoubtsADay() throws Exception {
    String s = PlanningIT.newStudent("flood");
    for (int i = 0; i < 10; i++) assertEquals(201, call("POST", "/api/v1/doubts", s, doubt("MATHEMATICS", "Quadratic question number " + i)).status());
    var r = call("POST", "/api/v1/doubts", s, doubt("MATHEMATICS", "One too many questions"));
    assertEquals(429, r.status()); assertEquals("TOO_MANY_DOUBTS", r.body().get("error").asText());
  }
}
