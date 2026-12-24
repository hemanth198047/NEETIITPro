package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.notices.NoticesModule;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** BIZ-03: admission notices always carry a source, are checked by a second person, never promise outcomes, and expire. */
class NoticesIT {
  static final String AUTHOR = "author@neetiitpro.local", APPROVER = "approver@neetiitpro.local", STUDENT = "student@demo.neetiitpro.local";
  static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Kolkata"));
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode notice(String title, String body, String url, LocalDate... dates) {
    ObjectNode n = Json.obj().put("exam", "NEET_UG").put("title", title).put("body", body).put("sourceUrl", url).put("sourceName", "National Testing Agency");
    var arr = n.putArray("keyDates"); int i = 0; for (LocalDate d : dates) arr.add(Json.obj().put("label", "Important date " + (++i)).put("date", d.toString()));
    return n;
  }
  static boolean liveHas(String who, String id) throws Exception { return call("GET", "/api/v1/notices", who, null).body().toString().contains(id); }

  @Test void aSecondPersonChecksTheSourceBeforeLearnersSeeIt() throws Exception {
    String title = "NEET-UG application window " + UUID.randomUUID().toString().substring(0, 6);
    var made = call("POST", "/api/v1/studio/notices", AUTHOR, notice(title, "Applications open on the official website.", "https://neet.nta.nic.in/notice", TODAY.plusDays(10), TODAY.minusDays(2)));
    assertEquals(201, made.status(), made.body().toString()); String id = made.body().get("id").asText();
    assertEquals("DRAFT", made.body().get("status").asText()); assertTrue(made.body().get("officialSource").asBoolean(), "nic.in sub-domain is official");
    assertFalse(liveHas(STUDENT, id), "drafts are invisible to learners");
    assertEquals(403, call("POST", "/api/v1/studio/notices/" + id + "/publish", AUTHOR, Json.obj().put("sourceChecked", true)).status(), "authors cannot publish");
    var unchecked = call("POST", "/api/v1/studio/notices/" + id + "/publish", APPROVER, Json.obj()); assertEquals("SOURCE_NOT_CHECKED", unchecked.body().get("error").asText());
    var pub = call("POST", "/api/v1/studio/notices/" + id + "/publish", APPROVER, Json.obj().put("sourceChecked", true)); assertEquals(200, pub.status(), pub.body().toString());
    assertEquals(TODAY.toString(), pub.body().get("sourceCheckedOn").asText());

    var live = call("GET", "/api/v1/notices", STUDENT, null).body();
    assertTrue(live.get("disclaimer").asText().contains("official website is always the final word"));
    JsonNode n = null; for (JsonNode x : live.get("notices")) if (x.get("id").asText().equals(id)) n = x;
    assertNotNull(n); assertNull(n.get("status"), "learners do not see workflow fields"); assertNull(n.get("createdBy"));
    assertEquals(TODAY.plusDays(10).toString(), n.get("nextDate").asText());
    assertTrue(n.get("keyDates").get(1).get("passed").asBoolean()); assertEquals(10, n.get("keyDates").get(0).get("daysLeft").asInt());
    assertTrue(liveHas("teacher@demo.neetiitpro.local", id) && liveHas("parent@demo.neetiitpro.local", id) && liveHas("student@north.neetiitpro.local", id), "every institute sees platform notices");

    assertEquals(409, call("PUT", "/api/v1/studio/notices/" + id, AUTHOR, notice(title, "Changed after publishing.", "https://neet.nta.nic.in/x", TODAY.plusDays(3))).status(), "no silent edits");
    assertEquals(400, call("POST", "/api/v1/studio/notices/" + id + "/close", APPROVER, Json.obj().put("reason", "")).status());
    var closed = call("POST", "/api/v1/studio/notices/" + id + "/close", APPROVER, Json.obj().put("reason", "Dates revised by NTA")); assertEquals("WITHDRAWN", closed.body().get("status").asText());
    assertFalse(liveHas(STUDENT, id), "withdrawn notices disappear");
  }

  @Test void sourcesAreRequiredAndPromisesOrUnofficialCutoffsAreRefused() throws Exception {
    LocalDate d = TODAY.plusDays(5);
    assertEquals("SOURCE_REQUIRED", call("POST", "/api/v1/studio/notices", AUTHOR, notice("JEE Main session dates", "Session dates announced.", "http://jeemain.nta.ac.in", d)).body().get("error").asText(), "https only");
    assertEquals("SOURCE_REQUIRED", call("POST", "/api/v1/studio/notices", AUTHOR, notice("JEE Main session dates", "Session dates announced.", "", d)).body().get("error").asText());
    assertEquals("PROMISE_NOT_ALLOWED", call("POST", "/api/v1/studio/notices", AUTHOR, notice("Guaranteed admission course", "Join our batch now.", "https://example.org", d)).body().get("error").asText());
    assertEquals("PROMISE_NOT_ALLOWED", call("POST", "/api/v1/studio/notices", AUTHOR, notice("Crash course", "100% selection in NEET.", "https://example.org", d)).body().get("error").asText());
    assertEquals("UNVERIFIED_CUTOFF", call("POST", "/api/v1/studio/notices", AUTHOR, notice("Expected cutoff 2027", "Our cut-off prediction for NEET.", "https://coaching-blog.example.com", d)).body().get("error").asText());
    var official = call("POST", "/api/v1/studio/notices", AUTHOR, notice("JoSAA closing ranks published", "Round 1 opening and closing ranks are on the official site.", "https://josaa.nic.in/results", d));
    assertEquals(201, official.status(), "cut-off wording is fine when the source is the official counselling site");
    assertEquals("DATES_REQUIRED", call("POST", "/api/v1/studio/notices", AUTHOR, notice("No dates here", "Something happened.", "https://nta.ac.in")).body().get("error").asText());
    assertFalse(NoticesModule.official("https://nta.ac.in.evil.example.com/x"), "look-alike domains are not official");
    assertFalse(NoticesModule.official("https://fakenta.ac.in/"), "a domain that merely ends with the same letters is not official");
    assertTrue(NoticesModule.official("https://jeeadv.ac.in/"));
    var past = call("POST", "/api/v1/studio/notices", AUTHOR, notice("Old NEET dates for the record", "These have passed.", "https://neet.nta.nic.in", TODAY.minusDays(30)));
    assertEquals("ALREADY_PAST", call("POST", "/api/v1/studio/notices/" + past.body().get("id").asText() + "/publish", APPROVER, Json.obj().put("sourceChecked", true)).body().get("error").asText());
  }

  @Test void rolesAndExpiry() throws Exception {
    assertEquals(403, call("POST", "/api/v1/studio/notices", STUDENT, notice("Student notice try", "Not allowed.", "https://nta.ac.in", TODAY.plusDays(2))).status());
    assertEquals(403, call("GET", "/api/v1/studio/notices", STUDENT, null).status());
    assertEquals(403, call("POST", "/api/v1/studio/notices", "admin@demo.neetiitpro.local", notice("Institute admin try", "Not allowed.", "https://nta.ac.in", TODAY.plusDays(2))).status(), "institute admins do not publish platform notices");
    assertEquals(401, ApiSupport.get("/api/v1/notices", null).status());
    String id = call("POST", "/api/v1/studio/notices", AUTHOR, notice("Counselling round two", "Round 2 choice filling.", "https://mcc.nic.in/ug", TODAY.plusDays(1))).body().get("id").asText();
    assertEquals(200, call("POST", "/api/v1/studio/notices/" + id + "/publish", APPROVER, Json.obj().put("sourceChecked", true)).status());
    assertTrue(liveHas(STUDENT, id));
    PlanningIT.sql("UPDATE admission_notices SET expires_at = now() - interval '1 minute' WHERE id = '" + id + "'");
    assertFalse(liveHas(STUDENT, id), "expired notices are hidden automatically");
    assertTrue(call("GET", "/api/v1/studio/notices", APPROVER, null).body().toString().contains(id), "staff still see it");
  }
}
