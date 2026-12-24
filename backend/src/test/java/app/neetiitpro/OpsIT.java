package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Operations [BIZ-01, TEN-02, DBT-01]: audit viewer, announcements, flags, support, providers, usage, campuses, API keys, moderated community. */
class OpsIT {
  static final String ADMIN = "admin@demo.neetiitpro.local", PLATFORM = "platform.admin@neetiitpro.local",
      TEACHER = "teacher@demo.neetiitpro.local", PARENT = "parent@demo.neetiitpro.local", NORTH = "student@north.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static final String NORTH_ADMIN, NORTH_TEACHER;
  static {
    try { NORTH_ADMIN = northStaff("INSTITUTE_ADMIN"); NORTH_TEACHER = northStaff("TEACHER"); } catch (Exception e) { throw new ExceptionInInitializerError(e); }
  }
  /** A staff account in the second demo institute (the seed has only a student there). */
  static String northStaff(String role) throws Exception {
    String email = role.toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 6) + "@north.neetiitpro.local";
    PlanningIT.sql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, '" + email + "', 'North " + role + "', password_hash, 'ACTIVE' FROM users WHERE email = 'student@north.neetiitpro.local'");
    PlanningIT.sql("INSERT INTO user_roles(user_id, role) SELECT id, '" + role + "' FROM users WHERE email = '" + email + "'");
    return email;
  }
  static String tag() { return UUID.randomUUID().toString().substring(0, 6); }
  static int withKey(String path, String key) throws Exception {
    var b = HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + path)).GET(); if (key != null) b.header("Authorization", "ApiKey " + key);
    return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString()).statusCode();
  }
  static String bodyWithKey(String path, String key) throws Exception {
    return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + path)).header("Authorization", "ApiKey " + key).GET().build(), HttpResponse.BodyHandlers.ofString()).body();
  }

  @Test void auditViewerIsScopedAndValidatesInput() throws Exception {
    assertEquals(400, call("GET", "/api/v1/admin/audit?limit=abc", ADMIN, null).status());
    assertEquals(400, call("GET", "/api/v1/admin/audit?from=yesterday", ADMIN, null).status());
    assertEquals(403, call("GET", "/api/v1/admin/audit", TEACHER, null).status());
    call("POST", "/api/v1/admin/campuses", NORTH_ADMIN, o().put("name", "North audit " + tag()));
    var mine = call("GET", "/api/v1/admin/audit?limit=500", ADMIN, null).body();
    assertEquals("your institute", mine.get("scope").asText());
    assertFalse(mine.toString().contains(NORTH_ADMIN), "an institute sees only its own audit trail");
    assertEquals("all institutes", call("GET", "/api/v1/admin/audit?limit=5", PLATFORM, null).body().get("scope").asText());
  }

  @Test void announcementsReachTheirAudienceUntilWithdrawn() throws Exception {
    String title = "Mock test on Sunday " + tag();
    ObjectNode a = o().put("title", title).put("body", "The full mock starts at 9 am.").put("startsAt", Instant.now().minusSeconds(60).toString()).put("endsAt", Instant.now().plus(Duration.ofDays(3)).toString());
    a.set("audience", Json.arr().add("STUDENT"));
    assertEquals(400, call("POST", "/api/v1/admin/announcements", ADMIN, a.deepCopy().put("endsAt", Instant.now().plus(Duration.ofDays(120)).toString())).status(), "90 days at most");
    assertEquals(400, call("POST", "/api/v1/admin/announcements", ADMIN, a.deepCopy().set("audience", Json.arr().add("EVERYONE"))).status());
    assertEquals(403, call("POST", "/api/v1/admin/announcements", TEACHER, a).status());
    var made = call("POST", "/api/v1/admin/announcements", ADMIN, a); assertEquals(201, made.status(), made.body().toString());
    assertTrue(call("GET", "/api/v1/announcements", "student@demo.neetiitpro.local", null).body().toString().contains(title));
    assertFalse(call("GET", "/api/v1/announcements", PARENT, null).body().toString().contains(title), "not for parents");
    assertFalse(call("GET", "/api/v1/announcements", NORTH, null).body().toString().contains(title), "not for another institute");
    assertEquals(200, call("POST", "/api/v1/admin/announcements/" + made.body().get("id").asText() + "/withdraw", ADMIN, null).status());
    assertFalse(call("GET", "/api/v1/announcements", "student@demo.neetiitpro.local", null).body().toString().contains(title));
    assertEquals(404, call("POST", "/api/v1/admin/announcements/" + made.body().get("id").asText() + "/withdraw", NORTH_ADMIN, null).status());
  }

  @Test void flagsHavePlatformDefaultsAndInstituteOverrides() throws Exception {
    var list = call("GET", "/api/v1/admin/flags", ADMIN, null).body();
    assertTrue(list.toString().contains("community.enabled"));
    assertEquals(404, call("PUT", "/api/v1/admin/flags/no.such.flag", ADMIN, o().put("instituteOverride", true)).status());
    try {
      assertEquals(200, call("PUT", "/api/v1/admin/flags/community.enabled", ADMIN, o().put("instituteOverride", false)).status());
      var off = call("GET", "/api/v1/community/posts", "student@demo.neetiitpro.local", null);
      assertEquals(404, off.status(), off.body().toString());
      assertEquals(200, call("GET", "/api/v1/community/posts", NORTH, null).status(), "another institute keeps the platform default");
      assertEquals(false, call("GET", "/api/v1/me/flags", "student@demo.neetiitpro.local", null).body().at("/flags/community.enabled").asBoolean(true));
      call("PUT", "/api/v1/admin/flags/community.enabled", ADMIN, o().put("platformDefault", false));
      assertTrue(call("GET", "/api/v1/admin/flags", PLATFORM, null).body().toString().contains("\"platformDefault\":true"), "an institute admin cannot change the platform default");
    } finally { call("PUT", "/api/v1/admin/flags/community.enabled", ADMIN, o().putNull("instituteOverride")); }
  }

  @Test void supportTicketsAreSeenByTheOwnerAndTheirInstituteStaff() throws Exception {
    String s = PlanningIT.newStudent("help");
    assertEquals(400, call("POST", "/api/v1/support/tickets", s, o().put("category", "COMPLAINT").put("subject", "Cannot sign in").put("message", "Help")).status());
    var t = call("POST", "/api/v1/support/tickets", s, o().put("category", "ACCOUNT").put("subject", "Cannot change my email").put("message", "The page says invalid."));
    assertEquals(201, t.status(), t.body().toString()); String tid = t.body().get("id").asText();
    assertEquals(404, call("GET", "/api/v1/support/tickets/" + tid, PlanningIT.newStudent("help2"), null).status());
    assertEquals(404, call("GET", "/api/v1/support/tickets/" + tid, NORTH_ADMIN, null).status(), "another institute's staff cannot read it");
    assertTrue(call("GET", "/api/v1/admin/support/tickets?status=OPEN", ADMIN, null).body().toString().contains(tid));
    assertEquals(200, call("POST", "/api/v1/support/tickets/" + tid + "/messages", ADMIN, o().put("message", "Fixed: please try again.")).status());
    var view = call("GET", "/api/v1/support/tickets/" + tid, s, null).body();
    assertEquals(2, view.get("messages").size()); assertTrue(view.at("/messages/1/staff").asBoolean());
    assertEquals("CLOSED", call("POST", "/api/v1/support/tickets/" + tid + "/close", s, null).body().get("status").asText());
  }

  @Test void providersAndUsageAreCountsOnly() throws Exception {
    var pr = call("GET", "/api/v1/admin/providers", PLATFORM, null);
    assertEquals(200, pr.status(), pr.body().toString());
    for (JsonNode p : pr.body().get("providers")) assertFalse(p.get("realDelivery").asBoolean(), "tests run with development adapters: " + p);
    assertTrue(pr.body().toString().contains("\"kind\":\"email\""));
    assertEquals(403, call("GET", "/api/v1/admin/providers", TEACHER, null).status());
    var u = call("GET", "/api/v1/admin/usage", ADMIN, null).body();
    assertEquals(1, u.get("institutes").size(), "an institute admin sees only their institute");
    assertFalse(u.toString().contains("@"), "no individual accounts");
  }

  @Test void campusesAndApiKeysAreScopedAndKeysAreShownOnce() throws Exception {
    var camp = call("POST", "/api/v1/admin/campuses", ADMIN, o().put("name", "Kukatpally " + tag()).put("city", "Hyderabad"));
    assertEquals(201, camp.status(), camp.body().toString());
    String cid = ClassroomIT.newClass(ADMIN, "Campus class " + tag()), northClass = ClassroomIT.newClass(NORTH_ADMIN, "North class " + tag());
    assertEquals(200, call("PUT", "/api/v1/admin/classes/" + cid + "/campus", ADMIN, o().put("campusId", camp.body().get("id").asText())).status());
    assertEquals(404, call("PUT", "/api/v1/admin/classes/" + northClass + "/campus", ADMIN, o().put("campusId", camp.body().get("id").asText())).status());
    ClassroomIT.roster(ADMIN, cid, PlanningIT.newStudent("roster"));

    assertEquals(400, call("POST", "/api/v1/admin/api-keys", ADMIN, o().put("name", "SIS sync").set("scopes", Json.arr().add("roster:write"))).status());
    var k = call("POST", "/api/v1/admin/api-keys", ADMIN, o().put("name", "SIS sync " + tag()).set("scopes", Json.arr().add("roster:read")));
    assertEquals(201, k.status(), k.body().toString());
    String key = k.body().get("key").asText(), kid = k.body().get("id").asText();
    assertTrue(key.startsWith("np_"));
    assertFalse(call("GET", "/api/v1/admin/api-keys", ADMIN, null).body().toString().contains(key), "the full key is never shown again");

    assertEquals(401, withKey("/api/v1/integration/roster", null));
    assertEquals(401, withKey("/api/v1/integration/roster", key + "x"));
    assertEquals(200, withKey("/api/v1/integration/roster", key));
    String roster = bodyWithKey("/api/v1/integration/roster", key);
    assertTrue(roster.contains(cid)); assertFalse(roster.contains(northClass), "a key reads only its own institute");
    assertFalse(roster.contains("@"), "no emails");
    assertEquals(403, withKey("/api/v1/integration/gradebook", key), "scope missing");
    assertEquals(200, call("POST", "/api/v1/admin/api-keys/" + kid + "/revoke", ADMIN, null).status());
    assertEquals(401, withKey("/api/v1/integration/roster", key), "revoked");
    assertEquals(404, call("POST", "/api/v1/admin/api-keys/" + kid + "/revoke", NORTH_ADMIN, null).status());
  }

  @Test void communityPostsFromStudentsWaitForATeacher() throws Exception {
    String s = PlanningIT.newStudent("forum"), other = PlanningIT.newStudent("forum2");
    assertEquals(400, call("POST", "/api/v1/community/posts", s, o().put("subject", "PHYSICS").put("title", "Study group").put("body", "Call me on 98765 43210 to join")).status(), "no phone numbers");
    assertEquals(400, call("POST", "/api/v1/community/posts", s, o().put("subject", "PHYSICS").put("title", "Study group").put("body", "Message me on instagram please")).status());
    String title = "Why is range maximum at 45 degrees " + tag();
    var post = call("POST", "/api/v1/community/posts", s, o().put("subject", "PHYSICS").put("title", title).put("body", "I understand the formula but not the intuition."));
    assertEquals(201, post.status(), post.body().toString()); assertEquals("PENDING", post.body().get("status").asText());
    String pid = post.body().get("id").asText();
    assertFalse(call("GET", "/api/v1/community/posts", other, null).body().toString().contains(title), "hidden until approved");
    assertFalse(call("GET", "/api/v1/community/posts", NORTH, null).body().toString().contains(title));
    assertEquals(403, call("GET", "/api/v1/community/moderation", other, null).status());
    assertTrue(call("GET", "/api/v1/community/moderation", TEACHER, null).body().toString().contains(pid));
    assertEquals(404, call("POST", "/api/v1/community/moderation/post/" + pid + "/approve", NORTH_TEACHER, o()).status(), "another institute cannot moderate");
    assertEquals(200, call("POST", "/api/v1/community/moderation/post/" + pid + "/approve", TEACHER, o()).status());
    assertTrue(call("GET", "/api/v1/community/posts", other, null).body().toString().contains(title));

    var t = call("POST", "/api/v1/community/posts/" + pid + "/replies", TEACHER, o().put("body", "Think of sin(2θ): it peaks when 2θ is 90 degrees."));
    assertEquals("PUBLISHED", t.body().get("status").asText(), "teacher replies publish directly");
    var r = call("POST", "/api/v1/community/posts/" + pid + "/replies", other, o().put("body", "Thanks, that helped a lot!"));
    assertEquals("PENDING", r.body().get("status").asText());
    assertEquals(1, call("GET", "/api/v1/community/posts/" + pid, s, null).body().get("replies").size(), "the pending reply is not shown yet");
    assertEquals(200, call("POST", "/api/v1/community/report", s, o().put("targetType", "POST").put("targetId", pid).put("reason", "Testing the report button")).status());
    assertEquals(200, call("POST", "/api/v1/community/moderation/post/" + pid + "/hide", TEACHER, o().put("note", "Moved to class doubts")).status());
    assertFalse(call("GET", "/api/v1/community/posts", other, null).body().toString().contains(title));
  }
}
