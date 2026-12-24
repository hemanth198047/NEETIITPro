package app.neetiitpro;

import static app.neetiitpro.ApiSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Update 11: the platform admin's Settings page, and AI services chosen there (a fake compatible service stands in for a real one). */
class SettingsIT {
  static final String PLATFORM = "platform.admin@neetiitpro.local", STUDENT = "student@demo.neetiitpro.local";

  @AfterEach void cleanUp() throws Exception { // the app is shared by all tests: put everything back
    app().db.tx(c -> Db.update(c, "DELETE FROM platform_settings"));
    app().ai.reconfigure(System.getenv());
  }

  static JsonNode setting(JsonNode list, String key) { for (JsonNode s : list.path("settings")) if (s.path("key").asText().equals(key)) return s; return null; }

  @Test void onlyThePlatformAdminSeesAndChangesSettings() throws Exception {
    assertEquals(403, call("GET", "/api/v1/admin/settings", token(STUDENT), null).status());
    assertEquals(403, call("PUT", "/api/v1/admin/settings", token("admin@demo.neetiitpro.local"), Json.obj().set("values", Json.obj().put("AI_ENABLED", "true"))).status());
    var r = call("GET", "/api/v1/admin/settings", token(PLATFORM), null);
    assertEquals(200, r.status(), r.body().toString());
    assertTrue(r.body().path("groups").toString().contains("payments"));
    assertEquals("SECRET", setting(r.body(), "SMTP_PASSWORD").path("type").asText());
    assertFalse(setting(r.body(), "SMTP_PASSWORD").has("value"), "secrets are never sent back");
    assertEquals(6, r.body().path("ai").path("providers").size());
    assertTrue(r.body().path("ai").path("providers").get(0).path("free").asBoolean(), "free services come first");
  }

  @Test void badValuesAndStartUpBreakingCombinationsAreRefusedAndNothingIsSaved() throws Exception {
    String t = token(PLATFORM);
    var a = call("PUT", "/api/v1/admin/settings", t, Json.obj().set("values", Json.obj().put("DB_URL", "jdbc:postgresql://elsewhere/x")));
    assertEquals(400, a.status()); assertTrue(a.body().path("message").asText().contains("settings file"));
    var b = call("PUT", "/api/v1/admin/settings", t, Json.obj().set("values", Json.obj().put("SESSION_TTL_HOURS", "100000")));
    assertEquals(400, b.status());
    var c = call("PUT", "/api/v1/admin/settings", t, Json.obj().set("values", Json.obj().put("EMAIL_PROVIDER", "smtp")));
    assertEquals(400, c.status()); assertEquals("SETTINGS_INVALID", c.body().path("error").asText());
    assertTrue(c.body().path("message").asText().contains("SMTP server"), c.body().toString());
    var d = call("PUT", "/api/v1/admin/settings", t, Json.obj().set("values", Json.obj().put("PUBLIC_URL", "javascript:alert(1)")));
    assertEquals(400, d.status());
    assertEquals(0L, (long) app().db.tx(c2 -> Db.one(c2, "SELECT count(*) AS n FROM platform_settings").orElseThrow().<Long>get("n")));
  }

  @Test void aSecretIsSealedAtRestAndTheChangeIsAuditedWithoutItsValue() throws Exception {
    String t = token(PLATFORM);
    var r = call("PUT", "/api/v1/admin/settings", t, Json.obj().set("values", Json.obj().put("SMTP_PASSWORD", "s3cret-pass-1234").put("SESSION_TTL_HOURS", "24")));
    assertEquals(200, r.status(), r.body().toString());
    assertTrue(r.body().path("restartNeeded").toString().contains("SESSION_TTL_HOURS"));
    String stored = app().db.tx(c -> Db.one(c, "SELECT value FROM platform_settings WHERE key = 'SMTP_PASSWORD' AND secret").orElseThrow().str("value"));
    assertFalse(stored.contains("s3cret"), "stored sealed, not in plain text");
    var g = call("GET", "/api/v1/admin/settings", t, null);
    assertTrue(setting(g.body(), "SMTP_PASSWORD").path("isSet").asBoolean());
    assertEquals("page", setting(g.body(), "SMTP_PASSWORD").path("source").asText());
    assertEquals("24", setting(g.body(), "SESSION_TTL_HOURS").path("value").asText());
    String audit = app().db.tx(c -> Db.one(c, "SELECT details::text AS d FROM audit_log WHERE action = 'platform.settings' ORDER BY at DESC LIMIT 1").orElseThrow().str("d"));
    assertTrue(audit.contains("(secret changed)") && !audit.contains("s3cret"), audit);
    // null sends a setting back to the settings file
    assertEquals(200, call("PUT", "/api/v1/admin/settings", t, Json.obj().set("values", Json.obj().putNull("SESSION_TTL_HOURS"))).status());
    assertNotEquals("page", setting(call("GET", "/api/v1/admin/settings", t, null).body(), "SESSION_TTL_HOURS").path("source").asText());
  }

  @Test void anAiServiceChosenOnThePageListsItsModelsAnswersATestAndAppliesAtOnce() throws Exception {
    AtomicReference<String> auth = new AtomicReference<>(), asked = new AtomicReference<>();
    HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    s.createContext("/v1/models", (ex) -> { auth.set(ex.getRequestHeaders().getFirst("Authorization"));
      byte[] b = "{\"data\":[{\"id\":\"tutor-small\"},{\"id\":\"text-embedding-3\"},{\"id\":\"tutor-large\"}]}".getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close(); });
    s.createContext("/v1/chat/completions", (ex) -> { asked.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      ObjectNode r = Json.obj(); r.putArray("choices").addObject().putObject("message").put("content", "ready"); r.putObject("usage").put("prompt_tokens", 5).put("completion_tokens", 1);
      byte[] b = Json.write(r).getBytes(StandardCharsets.UTF_8); ex.getResponseHeaders().add("Content-Type", "application/json"); ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close(); });
    s.start();
    try {
      String t = token(PLATFORM), base = "http://127.0.0.1:" + s.getAddress().getPort() + "/v1";
      var m = call("POST", "/api/v1/admin/settings/ai/models", t, Json.obj().put("provider", "custom").put("baseUrl", base).put("apiKey", "key-typed-not-saved"));
      assertEquals(200, m.status(), m.body().toString());
      assertEquals("Bearer key-typed-not-saved", auth.get());
      assertEquals(2, m.body().path("models").size(), "the embedding model is left out: it cannot answer questions");
      assertEquals("tutor-large", m.body().path("models").get(0).path("id").asText());
      var test = call("POST", "/api/v1/admin/settings/ai/test", t, Json.obj().put("provider", "custom").put("baseUrl", base).put("apiKey", "key-typed-not-saved").put("model", "tutor-small"));
      assertTrue(test.body().path("ok").asBoolean(), test.body().toString()); assertEquals("ready", test.body().path("reply").asText());
      assertTrue(asked.get().contains("\"model\":\"tutor-small\""));
      var save = call("PUT", "/api/v1/admin/settings", t, Json.obj().set("values", Json.obj().put("AI_ENABLED", "true").put("AI_PROVIDER", "custom").put("AI_BASE_URL", base)
          .put("AI_KEY_CUSTOM", "the-saved-key-9876").put("AI_MODEL", "tutor-small")));
      assertEquals(200, save.status(), save.body().toString());
      assertEquals("custom:tutor-small", save.body().path("ai").path("running").asText(), "applies at once, without a restart");
      assertFalse(save.body().path("restartNeeded").toString().contains("AI_"));
      // the saved key is used when none is typed
      call("POST", "/api/v1/admin/settings/ai/models", t, Json.obj().put("provider", "custom"));
      assertEquals("Bearer the-saved-key-9876", auth.get());
      assertEquals(400, call("POST", "/api/v1/admin/settings/ai/models", t, Json.obj().put("provider", "made-up")).status());
    } finally { s.stop(0); }
  }
}
