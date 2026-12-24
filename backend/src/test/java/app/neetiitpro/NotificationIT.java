package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 5: devices, preferences, quiet hours and the outbox. The only adapter is a development logger, so nothing is ever delivered. */
class NotificationIT {
  static final String ADMIN = "admin@demo.neetiitpro.local", TEACHER = "teacher@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  /** Open assignments from other tests also produce "test closes soon" reminders, so assertions look at one category. */
  static java.util.List<JsonNode> cat(JsonNode list, String category) { var out = new java.util.ArrayList<JsonNode>(); for (JsonNode n : list) if (n.get("category").asText().equals(category)) out.add(n); return out; }
  static String token() { return "tok-" + UUID.randomUUID() + "-" + UUID.randomUUID(); }

  /** A student with a profile, one due revision topic and (optionally) a device. */
  static String studentWithDueRevision(boolean device, String quietStart, String quietEnd) throws Exception {
    String s = PlanningIT.newStudent("notify");
    ObjectNode p = PlanningIT.profile(10, 6); if (quietStart != null) p.put("quietStart", quietStart).put("quietEnd", quietEnd);
    assertEquals(200, call("PUT", "/api/v1/me/study-profile", s, p).status());
    PlanningIT.answer(s, call("GET", "/api/v1/practice/next", s, null).body().get("question"), "LOW"); // unsure answer: due again after 1 day -> due tomorrow, so back-date it
    PlanningIT.sql("UPDATE practice_responses SET created_at = now() - interval '3 days' WHERE user_id = (SELECT id FROM users WHERE email = '" + s + "')");
    if (device) assertEquals(201, call("POST", "/api/v1/me/devices", s, o().put("platform", "ANDROID").put("pushToken", token())).status());
    return s;
  }

  @Test void deviceRegistrationIsValidatedIdempotentAndOwnerOnly() throws Exception {
    String s = PlanningIT.newStudent("dev"), other = PlanningIT.newStudent("dev2"); String tok = token();
    assertEquals(400, call("POST", "/api/v1/me/devices", s, o().put("platform", "WINDOWS").put("pushToken", tok)).status());
    assertEquals(400, call("POST", "/api/v1/me/devices", s, o().put("platform", "IOS").put("pushToken", "short")).status());
    var a = call("POST", "/api/v1/me/devices", s, o().put("platform", "IOS").put("pushToken", tok));
    var b = call("POST", "/api/v1/me/devices", s, o().put("platform", "IOS").put("pushToken", tok));
    assertEquals(201, a.status()); assertEquals(a.body().get("id").asText(), b.body().get("id").asText(), "registering the same token again is a no-op");
    assertFalse(a.body().get("pushConnected").asBoolean(), "tests run with the development push adapter");
    assertTrue(a.body().get("note").asText().contains("development push adapter"), a.body().toString());
    assertEquals(404, call("DELETE", "/api/v1/me/devices/" + a.body().get("id").asText(), other, null).status());
    assertEquals(200, call("DELETE", "/api/v1/me/devices/" + a.body().get("id").asText(), s, null).status());
    assertEquals(401, ApiSupport.call("POST", "/api/v1/me/devices", null, o()).status());
  }

  @Test void preferencesDefaultOnAndCanBeChanged() throws Exception {
    String s = PlanningIT.newStudent("prefs");
    var d = call("GET", "/api/v1/me/notification-prefs", s, null).body();
    assertTrue(d.get("revisionDue").asBoolean() && d.get("testWindow").asBoolean());
    var u = call("PUT", "/api/v1/me/notification-prefs", s, o().put("revisionDue", false).put("testWindow", true).put("contentReports", false)).body();
    assertFalse(u.get("revisionDue").asBoolean()); assertFalse(u.get("contentReports").asBoolean());
    assertFalse(call("GET", "/api/v1/me/notification-prefs", s, null).body().get("revisionDue").asBoolean());
  }

  @Test void outboxIsDedupedHonestAboutNotDeliveringAndFreeOfPrivateDetail() throws Exception {
    String s = studentWithDueRevision(true, null, null);
    assertEquals(403, call("POST", "/api/v1/admin/notifications/run", TEACHER, o()).status(), "only admins run the job");
    var run = call("POST", "/api/v1/admin/notifications/run", ADMIN, o()).body();
    assertFalse(run.get("realDelivery").asBoolean()); assertEquals("dev-log", run.get("adapter").asText());
    assertTrue(run.get("note").asText().contains("No notification was delivered"));
    var inbox = cat(call("GET", "/api/v1/me/notifications", s, null).body().get("notifications"), "REVISION_DUE");
    assertEquals(1, inbox.size());
    assertEquals("LOGGED_DEV", inbox.get(0).get("status").asText(), "logged by the dev adapter, never 'sent'");
    String text = (inbox.get(0).get("title").asText() + " " + inbox.get(0).get("body").asText()).toLowerCase();
    assertFalse(text.contains("answer") || text.contains("wrong") || text.contains("score"), "a lock-screen message must not reveal performance");
    call("POST", "/api/v1/admin/notifications/run", ADMIN, o());
    assertEquals(1, cat(call("GET", "/api/v1/me/notifications", s, null).body().get("notifications"), "REVISION_DUE").size(), "one revision reminder per day");
  }

  @Test void noDeviceAndSwitchedOffPreferencesAreRecordedAndRespected() throws Exception {
    String noDevice = studentWithDueRevision(false, null, null);
    String off = studentWithDueRevision(true, null, null);
    call("PUT", "/api/v1/me/notification-prefs", off, o().put("revisionDue", false));
    call("POST", "/api/v1/admin/notifications/run", ADMIN, o());
    var a = cat(call("GET", "/api/v1/me/notifications", noDevice, null).body().get("notifications"), "REVISION_DUE");
    assertEquals("SKIPPED_NO_DEVICE", a.get(0).get("status").asText());
    assertEquals(0, cat(call("GET", "/api/v1/me/notifications", off, null).body().get("notifications"), "REVISION_DUE").size(), "a switched-off category is never even queued");
  }

  @Test void quietHoursDelayDeliveryUntilTheyEnd() throws Exception {
    ZoneId ist = ZoneId.of("Asia/Kolkata"); LocalTime now = LocalTime.now(ist);
    String s = studentWithDueRevision(true, now.minusHours(1).withSecond(0).withNano(0).toString(), now.plusHours(1).withSecond(0).withNano(0).toString());
    var run = call("POST", "/api/v1/admin/notifications/run", ADMIN, o()).body();
    var n = cat(call("GET", "/api/v1/me/notifications", s, null).body().get("notifications"), "REVISION_DUE").get(0);
    assertEquals("PENDING", n.get("status").asText(), "held back during quiet hours");
    assertTrue(java.time.Instant.parse(n.get("deliverAfter").asText()).isAfter(java.time.Instant.now().plusSeconds(30 * 60)));
    assertNotNull(run);
  }
}
