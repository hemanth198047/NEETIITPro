package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.ai.ExtractiveProvider;
import app.neetiitpro.ai.HttpChatProvider;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** AI-02 (optional): machine translation drafts and draft questions for authors, and photo doubts. Only the rule-based adapter and a fake AI server were used. */
class AiDraftIT {
  static final String AUTHOR = QualityIT.AUTHOR, PLATFORM = "platform.admin@neetiitpro.local", TEACHER = "teacher@demo.neetiitpro.local", ADMIN = "admin@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static void authoring(boolean on) throws Exception { assertEquals(200, call("PUT", "/api/v1/admin/ai", PLATFORM, o().put("enabled", true).put("authoring", on).put("dailyUserLimit", 500).put("monthlyBudgetMicros", 5_000_000L)).status()); }
  @AfterEach void reset() throws Exception {
    ApiSupport.app().ai.useProvider(null, AiIT.cfg(false, "none", "", 1000, 0, 0, "dev", ""));
    call("PUT", "/api/v1/admin/ai", PLATFORM, o().put("enabled", false).put("authoring", false));
    call("PUT", "/api/v1/admin/ai", ADMIN, o().put("enabled", false));
    PlanningIT.sql("DELETE FROM ai_usage WHERE created_at > now() - interval '1 hour'"); // keep per-minute limits from leaking into other classes
  }
  static String lessonId() throws Exception { return ApiSupport.db().tx(c -> Db.one(c, "SELECT item_id FROM content_items WHERE item_type = 'LESSON' AND published_version IS NOT NULL AND tenant_id IS NULL ORDER BY item_id LIMIT 1").orElseThrow().str("item_id")); }

  @Test void translationDraftsKeepTheStructureAndAreNeverSaved() throws Exception {
    String lid = lessonId();
    ObjectNode req = o().put("kind", "LESSON").put("id", lid).put("language", "hi");
    var off = call("POST", "/api/v1/ai/translate-draft", AUTHOR, req);
    assertEquals(409, off.status(), "AI is off unless switched on"); assertEquals("AI_UNAVAILABLE", off.body().get("error").asText());
    ApiSupport.app().ai.useProvider(new ExtractiveProvider(), AiIT.cfg(true, "extractive", "", 1000, 0, 0, "dev", ""));
    authoring(false);
    assertTrue(call("POST", "/api/v1/ai/translate-draft", AUTHOR, req).body().get("message").asText().contains("FEATURE_DISABLED"), "authoring is its own switch");
    authoring(true);
    assertEquals(403, call("POST", "/api/v1/ai/translate-draft", "student@demo.neetiitpro.local", req).status());
    long before = PrivacyIT.count("SELECT count(*) AS n FROM lesson_translations WHERE lesson_id = ?", lid);
    var r = call("POST", "/api/v1/ai/translate-draft", AUTHOR, req);
    assertEquals(200, r.status(), r.body().toString());
    assertTrue(r.body().get("produced").asBoolean()); assertEquals("RULE_BASED", r.body().get("mode").asText()); assertEquals("MACHINE_ASSISTED", r.body().get("origin").asText());
    assertTrue(r.body().get("warnings").toString().contains("does not translate"), "the dev adapter says it did not translate");
    JsonNode english = ApiSupport.db().tx(c -> Db.one(c, "SELECT lv.body FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version WHERE ci.item_id = ?", lid).orElseThrow().json("body"));
    assertEquals(english, r.body().at("/draft/body"), "same structure (and, for the dev adapter, the same text)");
    assertEquals(before, PrivacyIT.count("SELECT count(*) AS n FROM lesson_translations WHERE lesson_id = ?", lid), "nothing is saved");
    assertEquals(400, call("POST", "/api/v1/ai/translate-draft", AUTHOR, req.deepCopy().put("language", "fr")).status());

    try (AiIT.Fake f = new AiIT.Fake()) { // a fake AI service: a reply that keeps the structure is used, one that does not is refused
      ApiSupport.app().ai.useProvider(new HttpChatProvider(f.url(), "test-key-123", "fake-1", Duration.ofSeconds(5)), AiIT.cfg(true, "http", f.url(), 5000, 0, 0, "dev", ""));
      String qid = QualityIT.question("PHYSICS", QualityIT.CONCEPT, "SINGLE", "{\"correct\":[\"C\"]}");
      f.content = "[\"हिंदी प्रश्न 12 m\", \"एक\", \"दो\", \"तीन\", \"क्योंकि\", \"सोचिए\"]";
      PlanningIT.sql("UPDATE question_versions SET stem = 'A ball rises 12 m. Find the time.' WHERE question_id = '" + qid + "'");
      var q = call("POST", "/api/v1/ai/translate-draft", AUTHOR, o().put("kind", "QUESTION").put("id", qid).put("language", "hi"));
      assertEquals(200, q.status(), q.body().toString());
      assertTrue(q.body().get("produced").asBoolean(), q.body().toString()); assertEquals("AI", q.body().get("mode").asText());
      assertTrue(f.lastBody.contains("TRANSLATE") || f.lastBody.contains("translations"), "the translator rules were sent");
      assertEquals("हिंदी प्रश्न 12 m", q.body().at("/draft/stem").asText());
      assertEquals("C", q.body().at("/draft/options/2/id").asText(), "option ids never change");
      f.content = "[\"only one string\"]";
      var bad = call("POST", "/api/v1/ai/translate-draft", AUTHOR, o().put("kind", "QUESTION").put("id", qid).put("language", "te"));
      assertFalse(bad.body().get("produced").asBoolean()); assertEquals("STRUCTURE", bad.body().get("reason").asText());
      f.content = "[\"Call 9876543210 now\", \"एक\", \"दो\", \"तीन\", \"क्योंकि\", \"सोचिए\"]";
      assertEquals("PRIVATE_OR_EXTERNAL_DETAIL", call("POST", "/api/v1/ai/translate-draft", AUTHOR, o().put("kind", "QUESTION").put("id", qid).put("language", "te")).body().get("reason").asText(), "a phone number the source never had is blocked");
    }
  }

  @Test void draftQuestionsAreCheckedByTheNormalRulesAndMarkedWhenSaved() throws Exception {
    ApiSupport.app().ai.useProvider(new ExtractiveProvider(), AiIT.cfg(true, "extractive", "", 1000, 0, 0, "dev", ""));
    authoring(true);
    String concept = ApiSupport.db().tx(c -> Db.one(c, "SELECT concept_code FROM content_items WHERE item_type = 'LESSON' AND published_version IS NOT NULL AND tenant_id IS NULL ORDER BY item_id LIMIT 1").orElseThrow().str("concept_code"));
    var r = call("POST", "/api/v1/ai/question-draft", AUTHOR, o().put("conceptCode", concept).put("qtype", "SINGLE").put("difficulty", 2));
    assertEquals(200, r.status(), r.body().toString());
    assertTrue(r.body().get("produced").asBoolean(), r.body().toString());
    assertEquals("RULE_BASED", r.body().get("mode").asText()); assertTrue(r.body().get("note").asText().contains("not an AI model"));
    assertEquals(concept, r.body().at("/draft/conceptCode").asText()); assertTrue(r.body().get("basedOn").size() > 0);
    assertTrue(r.body().has("problems"));
    assertEquals(404, call("POST", "/api/v1/ai/question-draft", AUTHOR, o().put("conceptCode", "NOT.A.CONCEPT")).status());
    // saved by the author, the question is marked as an AI draft
    ObjectNode q = (ObjectNode) r.body().get("draft").deepCopy(); q.put("aiDraft", true); q.put("solution", "The lesson states this directly, in the first section.");
    var made = call("POST", "/api/v1/studio/questions", AUTHOR, q);
    assertEquals(201, made.status(), made.body().toString());
    assertEquals(1, PrivacyIT.count("SELECT count(*) AS n FROM content_items WHERE item_id = ? AND provenance = 'AI_DRAFT' AND workflow_state = 'DRAFT'", made.body().get("id").asText()), "a draft, marked as AI-assisted, and not published");
  }

  @Test void photoDoubtsReachOnlyAModelThatCanReadImages() throws Exception {
    String s = PlanningIT.newStudent("photo-ai");
    ObjectNode d = o().put("subject", "PHYSICS").put("title", "Projectile in my notebook").put("body", "Why does the horizontal velocity of a projectile stay constant?");
    d.putObject("attachment").put("contentType", "image/png").put("dataBase64", Base64.getEncoder().encodeToString(ScanPdfIT.PNG));
    var doubt = call("POST", "/api/v1/doubts", s, d); assertEquals(201, doubt.status(), doubt.body().toString());
    String did = doubt.body().get("id").asText();
    assertEquals(200, call("PUT", "/api/v1/admin/ai", ADMIN, o().put("enabled", true).put("dailyUserLimit", 500).put("monthlyBudgetMicros", 5_000_000L)).status());
    try (AiIT.Fake f = new AiIT.Fake()) {
      f.content = "The photo shows a parabola. Horizontal velocity stays constant because no horizontal force acts [E1].";
      ApiSupport.app().ai.useProvider(new HttpChatProvider(f.url(), "test-key-123", "fake-1", Duration.ofSeconds(5)), AiIT.cfg(true, "http", f.url(), 5000, 0, 0, "dev", ""));
      var plain = call("POST", "/api/v1/ai/doubts/" + did + "/suggest", ADMIN, o());
      assertEquals(200, plain.status(), plain.body().toString());
      assertFalse(f.lastBody.contains("image_url"), "a text-only model never receives the photo");
      assertTrue(plain.body().get("notes").toString().contains("cannot read images"));
      ApiSupport.app().ai.useProvider(new HttpChatProvider(f.url(), "test-key-123", "fake-1", Duration.ofSeconds(5), true), AiIT.cfg(true, "http", f.url(), 5000, 0, 0, "dev", ""));
      var seen = call("POST", "/api/v1/ai/doubts/" + did + "/suggest", ADMIN, o());
      assertEquals(200, seen.status(), seen.body().toString());
      assertTrue(f.lastBody.contains("\"image_url\"") && f.lastBody.contains("data:image/png;base64,"), "the photo goes with the question to a vision model");
      assertTrue(seen.body().get("draftOnly").asBoolean());
      assertTrue(seen.body().get("notes").toString().contains("photo was sent"));
      assertFalse(f.lastBody.contains(s), "no email address in the prompt");
    }
  }
}
