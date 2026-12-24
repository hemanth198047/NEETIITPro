package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.ai.ExtractiveProvider;
import app.neetiitpro.ai.HttpChatProvider;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import app.neetiitpro.platform.Ocr;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Update 8: machine-read text of doubt photos for teachers (fake OCR server) and AI language help for students (rule-based adapter, fake AI server). */
class FinishingIT {
  static final String TEACHER = "teacher@demo.neetiitpro.local", ADMIN = "admin@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  @AfterEach void reset() throws Exception {
    Ocr.configure("none", null, null);
    ApiSupport.app().ai.useProvider(null, AiIT.cfg(false, "none", "", 1000, 0, 0, "dev", ""));
    call("PUT", "/api/v1/admin/ai", ADMIN, o().put("enabled", false));
    PlanningIT.sql("DELETE FROM ai_usage WHERE created_at > now() - interval '1 hour'");
  }

  @Test void teachersCanHaveAPhotoMachineReadAndTheDraftUsesIt() throws Exception {
    String s = PlanningIT.newStudent("ocr-doubt");
    ObjectNode d = o().put("subject", "PHYSICS").put("title", "Handwritten projectile working").put("body", "My working is in the photo. Where did I go wrong with the range?");
    d.putObject("attachment").put("contentType", "image/png").put("dataBase64", Base64.getEncoder().encodeToString(ScanPdfIT.PNG));
    var made = call("POST", "/api/v1/doubts", s, d); assertEquals(201, made.status(), made.body().toString());
    String did = made.body().get("id").asText();
    String aid = call("GET", "/api/v1/doubts/" + did, ADMIN, null).body().findValues("attachments").stream().filter(JsonNode::isArray).filter(a -> a.size() > 0).findFirst().orElseThrow().get(0).get("id").asText();
    assertEquals(409, call("POST", "/api/v1/doubts/attachments/" + aid + "/read-text", ADMIN, o()).status(), "no OCR service configured");
    AtomicInteger calls = new AtomicInteger();
    HttpServer f = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    f.createContext("/ocr", ex -> { calls.incrementAndGet(); ex.getRequestBody().readAllBytes(); byte[] b = "{\"text\":\"R = u^2 sin 2theta / g = 100 x 1 / 10 = 10 m\"}".getBytes(StandardCharsets.UTF_8); ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close(); });
    f.start();
    try {
      Ocr.configure("http", "http://127.0.0.1:" + f.getAddress().getPort() + "/ocr", null);
      assertEquals(403, call("POST", "/api/v1/doubts/attachments/" + aid + "/read-text", s, o()).status(), "for staff only");
      var r = call("POST", "/api/v1/doubts/attachments/" + aid + "/read-text", ADMIN, o());
      assertEquals(200, r.status(), r.body().toString());
      assertTrue(r.body().get("text").asText().contains("sin 2theta")); assertTrue(r.body().get("machineRead").asBoolean());
      assertTrue(call("POST", "/api/v1/doubts/attachments/" + aid + "/read-text", ADMIN, o()).body().get("cached").asBoolean());
      assertEquals(1, calls.get(), "read once, then kept with the photo");
      assertEquals(404, call("POST", "/api/v1/doubts/attachments/" + aid + "/read-text", northTeacher(), o()).status(), "another institute cannot");
    } finally { f.stop(0); }
    assertEquals(200, call("PUT", "/api/v1/admin/ai", ADMIN, o().put("enabled", true).put("dailyUserLimit", 500).put("monthlyBudgetMicros", 5_000_000L)).status());
    try (AiIT.Fake ai = new AiIT.Fake()) {
      ai.content = "Your range formula is right; check sin 2theta for your angle [E1].";
      ApiSupport.app().ai.useProvider(new HttpChatProvider(ai.url(), "test-key-123", "fake-1", Duration.ofSeconds(5)), AiIT.cfg(true, "http", ai.url(), 5000, 0, 0, "dev", ""));
      var sug = call("POST", "/api/v1/ai/doubts/" + did + "/suggest", ADMIN, o());
      assertEquals(200, sug.status(), sug.body().toString());
      assertTrue(ai.lastBody.contains("Machine-read text") && ai.lastBody.contains("sin 2theta"), "a text-only model gets the photo's machine-read text");
      assertFalse(ai.lastBody.contains("image_url"));
      assertTrue(sug.body().get("notes").toString().contains("machine-read text was used"));
    }
  }

  /** A teacher of the other (North) institute, created the way ClassroomIT does. */
  static String northTeacher() throws Exception {
    PlanningIT.sql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), (SELECT tenant_id FROM users WHERE email = 'student@north.neetiitpro.local'), 'teacher@north.neetiitpro.local', 'North Teacher', password_hash, 'ACTIVE' FROM users WHERE email = '" + TEACHER + "' ON CONFLICT (email) DO NOTHING");
    PlanningIT.sql("INSERT INTO user_roles(user_id, role) SELECT id, 'TEACHER' FROM users WHERE email = 'teacher@north.neetiitpro.local' ON CONFLICT DO NOTHING");
    return "teacher@north.neetiitpro.local";
  }

  @Test void studentsGetAnUnreviewedLabelledExplanationThatNeverGivesAwayTheAnswer() throws Exception {
    String s = PlanningIT.newStudent("explain");
    String qid = QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}");
    ObjectNode req = o().put("questionId", qid).put("language", "hi");
    assertEquals(409, call("POST", "/api/v1/ai/explain", s, req).status(), "off unless switched on");
    ApiSupport.app().ai.useProvider(new ExtractiveProvider(), AiIT.cfg(true, "extractive", "", 1000, 0, 0, "dev", ""));
    assertEquals(200, call("PUT", "/api/v1/admin/ai", ADMIN, o().put("enabled", true).put("languageHelp", false).put("dailyUserLimit", 500).put("monthlyBudgetMicros", 5_000_000L)).status());
    assertTrue(call("POST", "/api/v1/ai/explain", s, req).body().get("message").asText().contains("FEATURE_DISABLED"), "its own switch");
    assertEquals(200, call("PUT", "/api/v1/admin/ai", ADMIN, o().put("enabled", true).put("languageHelp", true).put("dailyUserLimit", 500).put("monthlyBudgetMicros", 5_000_000L)).status());
    assertTrue(call("GET", "/api/v1/ai/status", s, null).body().at("/features/LANGUAGE_HELP").asBoolean());
    assertEquals(400, call("POST", "/api/v1/ai/explain", s, req.deepCopy().put("language", "fr")).status());
    var r = call("POST", "/api/v1/ai/explain", s, req);
    assertEquals(200, r.status(), r.body().toString());
    assertTrue(r.body().get("unreviewed").asBoolean()); assertEquals("hi", r.body().get("language").asText());
    assertTrue(r.body().get("notes").toString().contains("not been checked by a teacher"));
    assertTrue(r.body().get("citations").size() > 0, "it cites the text it explains");
    assertEquals(403, call("POST", "/api/v1/ai/explain", TEACHER, req).status(), "students only");
    // a lesson section
    var sec = ApiSupport.db().tx(c -> Db.one(c, "SELECT ci.item_id, lv.body->'sections'->0->>'id' AS sid FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version WHERE ci.item_type = 'LESSON' AND ci.tenant_id IS NULL ORDER BY ci.item_id LIMIT 1").orElseThrow());
    var l = call("POST", "/api/v1/ai/explain", s, o().put("lessonId", sec.str("item_id")).put("sectionId", sec.str("sid")).put("language", "te"));
    assertEquals(200, l.status(), l.body().toString());
    assertEquals(404, call("POST", "/api/v1/ai/explain", s, o().put("lessonId", sec.str("item_id")).put("sectionId", "no-such-section")).status());
    // a model that tries to give the answer before the student has answered is blocked
    try (AiIT.Fake ai = new AiIT.Fake()) {
      ai.content = "Simple words: it asks for the speed. The answer is C, three [E1].";
      ApiSupport.app().ai.useProvider(new HttpChatProvider(ai.url(), "test-key-123", "fake-1", Duration.ofSeconds(5)), AiIT.cfg(true, "http", ai.url(), 5000, 0, 0, "dev", ""));
      var leak = call("POST", "/api/v1/ai/explain", s, req.deepCopy().put("language", "en"));
      assertEquals(200, leak.status(), leak.body().toString());
      assertNotEquals("AI", leak.body().get("mode").asText(), "the answer-giving reply is replaced: " + leak.body());
      assertFalse(leak.body().get("text").asText().contains("answer is C"));
      assertTrue(ai.lastBody.contains("in simple English"));
    }
  }
}
