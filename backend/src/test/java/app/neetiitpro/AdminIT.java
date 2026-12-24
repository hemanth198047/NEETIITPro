package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 6: institute administration. */
class AdminIT {
  static final String ADMIN = "admin@demo.neetiitpro.local", TEACHER = "teacher@demo.neetiitpro.local", S1 = "student@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static String email(String tag) { return tag + "-" + UUID.randomUUID().toString().substring(0, 6) + "@demo.neetiitpro.local"; }
  static ApiSupport.Resp login(String email, String pw) throws Exception { return ApiSupport.call("POST", "/api/v1/auth/login", null, o().put("email", email).put("password", pw), java.util.Map.of("X-NeetIITPro-Client", "mobile")); }

  @Test void newAccountsMustChangeTheirTemporaryPasswordBeforeDoingAnythingElse() throws Exception {
    String e = email("newbie");
    assertEquals(400, call("POST", "/api/v1/admin/users", ADMIN, o().put("email", "not-an-email").put("displayName", "X Y").put("role", "STUDENT")).status());
    assertEquals(400, call("POST", "/api/v1/admin/users", ADMIN, o().put("email", e).put("displayName", "New Person").put("role", "INSTITUTE_ADMIN")).status(), "admins cannot create admins");
    assertEquals(403, call("POST", "/api/v1/admin/users", TEACHER, o().put("email", e).put("displayName", "New Person").put("role", "STUDENT")).status());
    var c = call("POST", "/api/v1/admin/users", ADMIN, o().put("email", e).put("displayName", "New Person").put("role", "STUDENT"));
    assertEquals(201, c.status(), c.body().toString());
    String temp = c.body().get("temporaryPassword").asText(); assertTrue(temp.length() >= 12 && temp.matches(".*[A-Za-z].*") && temp.matches(".*\\d.*"));
    assertEquals(409, call("POST", "/api/v1/admin/users", ADMIN, o().put("email", e).put("displayName", "Again").put("role", "STUDENT")).status());
    assertFalse(call("GET", "/api/v1/admin/users", ADMIN, null).body().toString().contains(temp), "the temporary password is never listed");
    var lg = login(e, temp); assertEquals(200, lg.status()); String tok = lg.body().get("token").asText();
    assertTrue(lg.body().get("user").get("mustChangePassword").asBoolean());
    assertEquals(200, ApiSupport.call("GET", "/api/v1/me", tok, null).status());
    var blocked = ApiSupport.call("GET", "/api/v1/lessons", tok, null);
    assertEquals(403, blocked.status()); assertEquals("PASSWORD_CHANGE_REQUIRED", blocked.body().get("error").asText());
    assertEquals(400, ApiSupport.call("POST", "/api/v1/me/password", tok, o().put("currentPassword", temp).put("newPassword", "short1")).status());
    assertEquals(400, ApiSupport.call("POST", "/api/v1/me/password", tok, o().put("currentPassword", temp).put("newPassword", "onlylettersnodigits")).status());
    assertEquals(401, ApiSupport.call("POST", "/api/v1/me/password", tok, o().put("currentPassword", "wrong-password-1").put("newPassword", "A-better-passw0rd")).status());
    String second = login(e, temp).body().get("token").asText();
    assertEquals(200, ApiSupport.call("POST", "/api/v1/me/password", tok, o().put("currentPassword", temp).put("newPassword", "A-better-passw0rd")).status());
    assertEquals(200, ApiSupport.call("GET", "/api/v1/lessons", tok, null).status(), "unlocked after the change");
    assertEquals(401, ApiSupport.call("GET", "/api/v1/me", second, null).status(), "other sessions were signed out");
    assertEquals(401, login(e, temp).status(), "the temporary password no longer works");
    assertEquals(200, login(e, "A-better-passw0rd").status());
  }

  @Test void seatLimitsStatusAndRolesStayInsideTheInstituteAndNeverTouchPrivilegedAccounts() throws Exception {
    var before = call("GET", "/api/v1/admin/users", ADMIN, null).body();
    int active = before.get("activeStudents").asInt();
    try {
      PlanningIT.sql("UPDATE tenants SET seat_limit = " + active + " WHERE slug = (SELECT t.slug FROM users u JOIN tenants t ON t.id = u.tenant_id WHERE u.email = '" + ADMIN + "')");
      var full = call("POST", "/api/v1/admin/users", ADMIN, o().put("email", email("seat")).put("displayName", "Seat Test").put("role", "STUDENT"));
      assertEquals(409, full.status()); assertEquals("SEATS_EXHAUSTED", full.body().get("error").asText());
      var teacher = call("POST", "/api/v1/admin/users", ADMIN, o().put("email", email("tchr")).put("displayName", "Teacher Test").put("role", "TEACHER"));
      assertEquals(201, teacher.status(), "seats count students only");
      assertEquals(403, call("PUT", "/api/v1/admin/institute", ADMIN, o().put("seatLimit", 5000)).status(), "the licence is not the institute admin's to change");
    } finally { PlanningIT.sql("UPDATE tenants SET seat_limit = NULL"); }
    String e = email("role"); String uid = call("POST", "/api/v1/admin/users", ADMIN, o().put("email", e).put("displayName", "Role Test").put("role", "STUDENT")).body().get("id").asText();
    assertEquals(400, call("POST", "/api/v1/admin/users/" + uid + "/roles", ADMIN, o().set("add", Json.arr().add("INSTITUTE_ADMIN"))).status(), "no privilege escalation");
    assertEquals(200, call("POST", "/api/v1/admin/users/" + uid + "/roles", ADMIN, o().set("add", Json.arr().add("TEACHER"))).status());
    assertEquals(400, call("POST", "/api/v1/admin/users/" + uid + "/roles", ADMIN, o().set("remove", Json.arr().add("STUDENT").add("TEACHER"))).status(), "a user keeps at least one role");
    String adminId = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT id FROM users WHERE email = '" + ADMIN + "'").orElseThrow().str("id"));
    assertEquals(400, call("POST", "/api/v1/admin/users/" + adminId + "/status", ADMIN, o().put("status", "DISABLED")).status(), "not your own account");
    String authorId = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT id FROM users WHERE email = 'author@neetiitpro.local'").orElseThrow().str("id"));
    assertEquals(404, call("POST", "/api/v1/admin/users/" + authorId + "/status", ADMIN, o().put("status", "DISABLED")).status(), "another institute's user is invisible");
    assertEquals(404, call("POST", "/api/v1/admin/users/" + authorId + "/roles", ADMIN, o().set("add", Json.arr().add("TEACHER"))).status());
    // disabling signs the person out everywhere at once
    String victim = email("gone"); var made = call("POST", "/api/v1/admin/users", ADMIN, o().put("email", victim).put("displayName", "Soon Gone").put("role", "PARENT"));
    String tok = login(victim, made.body().get("temporaryPassword").asText()).body().get("token").asText();
    assertEquals(200, ApiSupport.call("GET", "/api/v1/me", tok, null).status());
    var off = call("POST", "/api/v1/admin/users/" + made.body().get("id").asText() + "/status", ADMIN, o().put("status", "DISABLED"));
    assertEquals(200, off.status()); assertTrue(off.body().get("sessionsRevoked").asInt() >= 1);
    assertEquals(401, ApiSupport.call("GET", "/api/v1/me", tok, null).status());
    assertEquals(401, login(victim, made.body().get("temporaryPassword").asText()).status());
  }

  @Test void settingsReportAndExportAreScopedSafeAndFreeOfTrends() throws Exception {
    assertEquals(400, call("PUT", "/api/v1/admin/institute", ADMIN, o().put("brandColor", "red")).status());
    assertEquals(400, call("PUT", "/api/v1/admin/institute", ADMIN, o().put("displayTitle", "X")).status());
    assertEquals(200, call("PUT", "/api/v1/admin/institute", ADMIN, o().put("brandColor", "#0e5c61").put("displayTitle", "Demo Institute")).status());
    var r = call("GET", "/api/v1/admin/report", ADMIN, null).body();
    for (String k : new String[]{"students", "teachers", "parents", "classes", "studentsPractisingLast7Days", "testsSubmittedLast7Days", "attendancePercent", "note"}) assertTrue(r.has(k), k);
    assertTrue(r.get("students").asInt() >= 2);
    if (r.get("attendanceSample").asInt() < 20) assertTrue(r.get("attendancePercent").isNull());
    assertFalse(r.toString().toLowerCase().contains("rank"));
    assertEquals(403, call("GET", "/api/v1/admin/report", TEACHER, null).status());
    call("POST", "/api/v1/admin/users", ADMIN, o().put("email", email("csv")).put("displayName", "=HYPERLINK(\"http://evil\")").put("role", "PARENT"));
    var ex = call("GET", "/api/v1/admin/export/roster", ADMIN, null).body();
    String csv = ex.get("csv").asText();
    assertTrue(csv.startsWith("name,email,roles,status,classes\n"));
    assertTrue(csv.contains("\"'=HYPERLINK("), "a leading = is neutralised so spreadsheets do not run it");
    assertFalse(csv.contains("author@neetiitpro.local"), "only this institute's people");
    assertEquals(403, call("GET", "/api/v1/admin/export/roster", S1, null).status());
  }
}
