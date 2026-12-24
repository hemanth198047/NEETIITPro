package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** [NOT-01] phone and channel preferences; [DBT-01] the optional Jitsi live-class adapter. */
class ChannelsIT {
  static final String TEACHER = "teacher@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }

  @Test void smsNeedsAPhoneAndClearingThePhoneSwitchesItOff() throws Exception {
    String s = PlanningIT.newStudent("chan");
    var def = call("GET", "/api/v1/me/notification-prefs", s, null).body();
    assertTrue(def.get("emailEnabled").asBoolean()); assertFalse(def.get("smsEnabled").asBoolean(), "SMS is off by default");
    assertEquals(400, call("PUT", "/api/v1/me/notification-prefs", s, o().put("smsEnabled", true)).status(), "no phone yet");
    assertEquals(400, call("PUT", "/api/v1/me/phone", s, o().put("phone", "9876543210")).status(), "international form only");
    assertEquals(400, call("PUT", "/api/v1/me/phone", s, o().put("phone", "+0123456789")).status());
    assertTrue(call("PUT", "/api/v1/me/phone", s, o().put("phone", "+91 98765-43210")).body().get("phoneSet").asBoolean());
    assertTrue(call("PUT", "/api/v1/me/notification-prefs", s, o().put("smsEnabled", true).put("weeklySummary", false)).body().get("smsEnabled").asBoolean());
    assertFalse(call("GET", "/api/v1/me/notification-prefs", s, null).body().get("weeklySummary").asBoolean());
    assertFalse(call("PUT", "/api/v1/me/phone", s, o().put("phone", "")).body().get("phoneSet").asBoolean());
    assertFalse(call("GET", "/api/v1/me/notification-prefs", s, null).body().get("smsEnabled").asBoolean(), "removing the phone switches SMS off");
  }

  @Test void jitsiGivesEachSessionAPrivateRoomUnlessALinkIsGiven() throws Exception {
    var classroom = ApiSupport.app().classroom;
    assertThrows(IllegalStateException.class, () -> classroom.jitsi("http://meet.example.org"));
    String cid = ClassroomIT.newClass(TEACHER, "Live " + UUID.randomUUID().toString().substring(0, 6));
    ObjectNode b = o().put("title", "Doubt class").put("startsAt", Instant.now().plusSeconds(3600).toString()).put("endsAt", Instant.now().plusSeconds(7200).toString());
    try {
      classroom.jitsi("https://meet.example.org/");
      assertEquals("JITSI", call("GET", "/api/v1/live/provider", TEACHER, null).body().get("provider").asText());
      String s1 = call("POST", "/api/v1/classes/" + cid + "/sessions", TEACHER, b).body().get("id").asText(), s2 = call("POST", "/api/v1/classes/" + cid + "/sessions", TEACHER, b).body().get("id").asText();
      String u1 = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT join_url, provider FROM class_sessions WHERE id = ?::uuid", s1).get()).str("join_url");
      String u2 = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT join_url FROM class_sessions WHERE id = ?::uuid", s2).get()).str("join_url");
      assertTrue(u1.matches("https://meet\\.example\\.org/NEETIITPro-[0-9a-f]{30}"), u1);
      assertNotEquals(u1, u2, "every session gets its own room");
      String s3 = call("POST", "/api/v1/classes/" + cid + "/sessions", TEACHER, b.deepCopy().put("joinUrl", "https://zoom.example.org/j/1")).body().get("id").asText();
      assertEquals("MANUAL_LINK", ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT provider FROM class_sessions WHERE id = ?::uuid", s3).get()).str("provider"), "a teacher's own link wins");
    } finally { classroom.jitsi(null); }
    assertEquals("MANUAL_LINK", call("GET", "/api/v1/live/provider", TEACHER, null).body().get("provider").asText());
  }
}
