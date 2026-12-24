package app.neetiitpro.ai;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import app.neetiitpro.platform.Settings;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Update 11: reading model lists, recognising free models, choosing a default, and the start-up checks of saved settings. */
class AiCatalogTest {
  @Test void openRouterFreeModelsAreRecognisedAndTheFreeRouterIsTheDefault() {
    var j = Json.parse("""
        {"data":[
          {"id":"openrouter/free","name":"Free Models Router","pricing":{"prompt":"0","completion":"0"},"architecture":{"input_modalities":["text","image"]}},
          {"id":"meta-llama/llama-3.3-70b-instruct:free","name":"Llama 3.3 70B (free)","pricing":{"prompt":"0","completion":"0"},"context_length":131072,"architecture":{"input_modalities":["text"]}},
          {"id":"openai/gpt-5","name":"GPT-5","pricing":{"prompt":"0.00000125","completion":"0.00001"}},
          {"id":"openrouter/auto","name":"Auto Router","pricing":{"prompt":"-1","completion":"-1"}},
          {"id":"openai/text-embedding-3-small","name":"Embedding","pricing":{"prompt":"0.00000002","completion":"0"}}]}""");
    List<AiCatalog.Model> m = AiCatalog.parse("openrouter", j);
    assertEquals(List.of("meta-llama/llama-3.3-70b-instruct:free", "openrouter/free", "openai/gpt-5"), m.stream().map(AiCatalog.Model::id).toList(), "free first; routers that bill and embeddings left out");
    assertTrue(m.get(0).free() && m.get(1).free() && !m.get(2).free());
    assertTrue(m.get(1).vision()); assertEquals(131072, m.get(0).context());
    assertEquals("openrouter/free", AiCatalog.pickDefault("openrouter", m).orElseThrow());
    assertEquals("meta-llama/llama-3.3-70b-instruct:free", AiCatalog.pickDefault("openrouter", m.subList(0, 1)).orElseThrow());
  }

  @Test void geminiGroqAndPaidDefaultsComeOnlyFromTheListedModels() {
    var g = AiCatalog.parse("gemini", Json.parse("{\"data\":[{\"id\":\"models/gemini-2.5-flash\"},{\"id\":\"models/gemini-3.8-flash\"},{\"id\":\"models/gemini-3.8-flash-lite\"},{\"id\":\"models/text-embedding-004\"},{\"id\":\"models/gemini-3.1-pro\"}]}"));
    assertFalse(g.stream().anyMatch((x) -> x.id().contains("embedding")));
    assertEquals("gemini-3.8-flash", AiCatalog.pickDefault("gemini", g).orElseThrow(), "the newest flash model, not lite");
    var q = AiCatalog.parse("groq", Json.parse("{\"data\":[{\"id\":\"whisper-large-v3\"},{\"id\":\"openai/gpt-oss-20b\",\"context_window\":131072},{\"id\":\"llama-3.3-70b-versatile\"}]}"));
    assertEquals(2, q.size()); assertEquals("llama-3.3-70b-versatile", AiCatalog.pickDefault("groq", q).orElseThrow());
    assertTrue(AiCatalog.pickDefault("groq", List.of()).isEmpty(), "never a guessed name");
    var a = AiCatalog.parse("anthropic", Json.parse("{\"data\":[{\"id\":\"claude-opus-5-5\",\"display_name\":\"Claude Opus 5.5\"},{\"id\":\"claude-sonnet-5-5\",\"display_name\":\"Claude Sonnet 5.5\"}]}"));
    assertEquals("claude-sonnet-5-5", AiCatalog.pickDefault("anthropic", a).orElseThrow());
    assertFalse(a.get(0).free());
  }

  @Test void chatAddressesFollowEachServicesDocumentation() {
    assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", AiCatalog.chatUrl("gemini", null));
    assertEquals("https://api.groq.com/openai/v1/chat/completions", AiCatalog.chatUrl("groq", null));
    assertEquals("https://openrouter.ai/api/v1/chat/completions", AiCatalog.chatUrl("openrouter", null));
    assertEquals("https://llm.example.in/v1/chat/completions", AiCatalog.chatUrl("custom", "https://llm.example.in/v1/"));
    assertEquals("", AiCatalog.chatUrl("custom", ""));
  }

  @Test void aiConfigUsesTheChosenServicesOwnKey() {
    Map<String, String> e = new HashMap<>(Map.of("AI_ENABLED", "true", "AI_PROVIDER", "groq", "AI_MODEL", "llama-3.3-70b-versatile", "AI_KEY_GROQ", "gsk_own", "AI_API_KEY", "shared"));
    var c = AiModule.Config.fromEnv(e);
    assertEquals("gsk_own", c.apiKey()); assertEquals("https://api.groq.com/openai/v1/chat/completions", c.chatUrl());
    e.remove("AI_KEY_GROQ"); assertEquals("shared", AiModule.Config.fromEnv(e).apiKey(), "the older shared key still works");
  }

  @Test void savedSettingsThatWouldStopTheServerAreCaught() {
    assertNull(Settings.validate(Map.of()));
    assertNotNull(Settings.validate(Map.of("EMAIL_PROVIDER", "smtp")));
    assertNull(Settings.validate(Map.of("EMAIL_PROVIDER", "smtp", "SMTP_HOST", "smtp.example.in", "EMAIL_FROM", "a@example.in")));
    assertNotNull(Settings.validate(Map.of("APP_ENV", "production", "EMAIL_PROVIDER", "smtp", "SMTP_HOST", "h", "EMAIL_FROM", "a@b.in", "SMTP_TLS", "none")));
    assertNotNull(Settings.validate(Map.of("PAYMENT_PROVIDER", "razorpay", "RAZORPAY_KEY_ID", "k", "RAZORPAY_KEY_SECRET", "s", "PAYMENT_WEBHOOK_SECRET", "short")));
    assertNotNull(Settings.validate(Map.of("LIVE_PROVIDER", "jitsi")));
    assertNotNull(Settings.validate(Map.of("SOURCE_MONITOR_HOURS", "0")));
    assertNotNull(Settings.validate(Map.of("SMTP_PORT", "five")));
  }
}
