package app.neetiitpro.ai;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The AI services the settings page offers (December 2026). Every one speaks the "chat completions" format at the address its
 * own documentation gives. Free tiers: OpenRouter's ":free" models (one free key), Google Gemini's free tier and Groq's free tier.
 * Paid: OpenAI, Anthropic, or any other service with the same format. Model lists are read live from the service, because free
 * models come and go; nothing here guesses a model name that the service did not list.
 */
public final class AiCatalog {
  private AiCatalog() {}

  public record Provider(String id, String label, boolean free, String chatUrl, String modelsUrl, String keyUrl, String note, boolean keyNeededForList) {}
  public record Model(String id, String name, boolean free, Integer context, boolean vision) {}

  public static final List<Provider> ALL = List.of(
      new Provider("openrouter", "OpenRouter (free models)", true, "https://openrouter.ai/api/v1/chat/completions", "https://openrouter.ai/api/v1/models",
          "https://openrouter.ai/keys", "One free key gives many free models (names ending in :free) with daily limits. \"openrouter/free\" picks an available free model for each request.", false),
      new Provider("gemini", "Google Gemini (free tier)", true, "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "https://generativelanguage.googleapis.com/v1beta/openai/models",
          "https://aistudio.google.com/apikey", "Free key from Google AI Studio, with rate limits. Gemini models can also read photos of doubts.", true),
      new Provider("groq", "Groq (free tier)", true, "https://api.groq.com/openai/v1/chat/completions", "https://api.groq.com/openai/v1/models",
          "https://console.groq.com/keys", "Free plan key, very fast open models (Llama, GPT-OSS), with rate limits.", true),
      new Provider("openai", "OpenAI (paid)", false, "https://api.openai.com/v1/chat/completions", "https://api.openai.com/v1/models",
          "https://platform.openai.com/api-keys", "Paid per use. Set a monthly budget below.", true),
      new Provider("anthropic", "Anthropic Claude (paid)", false, "https://api.anthropic.com/v1/chat/completions", "https://api.anthropic.com/v1/models",
          "https://platform.claude.com/settings/keys", "Paid per use, through Anthropic's OpenAI-compatible endpoint. Set a monthly budget below.", true),
      new Provider("custom", "Other compatible service", false, "", "", "", "Any service that accepts the chat-completions format: give its base address ending in /v1.", true));

  public static Optional<Provider> get(String id) { return ALL.stream().filter((p) -> p.id().equals(id)).findFirst(); }

  /** The chat address for a provider; "custom" uses the given base address (…/v1) plus /chat/completions. */
  public static String chatUrl(String provider, String customBase) {
    if (provider.equals("custom")) return customBase == null || customBase.isBlank() ? "" : customBase.trim().replaceAll("/+$", "") + "/chat/completions";
    return get(provider).map(Provider::chatUrl).orElse("");
  }

  /** Reads the model list from the service. Keys go only to that service, over HTTPS (or to a custom address the admin chose). */
  public static List<Model> listModels(String provider, String apiKey, String customBase) throws Exception {
    Provider p = get(provider).orElseThrow(() -> new IllegalArgumentException("Unknown provider"));
    String url = provider.equals("custom") ? (customBase == null || customBase.isBlank() ? "" : customBase.trim().replaceAll("/+$", "") + "/models") : p.modelsUrl();
    if (url.isBlank()) throw new IllegalArgumentException("Give the service's base address first");
    if (p.keyNeededForList() && (apiKey == null || apiKey.isBlank())) throw new IllegalArgumentException("Enter the key first; this service lists its models only for a key");
    HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).GET();
    if (provider.equals("anthropic")) rb.header("x-api-key", apiKey).header("anthropic-version", "2023-06-01");
    else if (apiKey != null && !apiKey.isBlank()) rb.header("Authorization", "Bearer " + apiKey);
    HttpResponse<String> res = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build()
        .send(rb.build(), HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() == 401 || res.statusCode() == 403) throw new IllegalStateException("The service refused the key (HTTP " + res.statusCode() + ")");
    if (res.statusCode() / 100 != 2) throw new IllegalStateException("The service answered HTTP " + res.statusCode());
    return parse(provider, Json.parse(res.body()));
  }

  public static List<Model> parse(String provider, JsonNode j) {
    List<Model> out = new ArrayList<>();
    for (JsonNode m : j.path("data")) {
      String id = m.path("id").asText("").replaceFirst("^models/", "");
      if (id.isBlank() || !chatCapable(provider, id)) continue;
      switch (provider) {
        case "openrouter" -> {
          String pin = m.path("pricing").path("prompt").asText(""), pout = m.path("pricing").path("completion").asText("");
          boolean free = id.endsWith(":free") || (isZero(pin) && isZero(pout));
          boolean vision = false; for (JsonNode x : m.path("architecture").path("input_modalities")) vision |= x.asText().equals("image");
          out.add(new Model(id, m.path("name").asText(id), free, m.has("context_length") ? m.path("context_length").asInt() : null, vision));
        }
        case "gemini" -> out.add(new Model(id, m.path("display_name").asText(id), true, null, true));
        case "groq" -> out.add(new Model(id, id, true, m.has("context_window") ? m.path("context_window").asInt() : null, id.contains("vision") || id.contains("llama-4")));
        case "anthropic" -> out.add(new Model(id, m.path("display_name").asText(id), false, null, true));
        default -> out.add(new Model(id, id, false, null, false));
      }
    }
    // free first, then by name; ids are unique
    out.sort(Comparator.comparing((Model m) -> !m.free()).thenComparing(Model::id));
    return out;
  }

  private static boolean isZero(String s) { try { return !s.isBlank() && Double.parseDouble(s) == 0.0; } catch (NumberFormatException e) { return false; } }

  /** Leaves out models that cannot answer chat questions (speech, embeddings, image making, moderation). */
  static boolean chatCapable(String provider, String id) {
    String s = id.toLowerCase();
    for (String bad : List.of("embed", "whisper", "tts", "transcribe", "moderation", "guard", "dall-e", "image-generation", "imagen", "veo", "aqa", "-audio", "realtime", "search-preview", "/auto"))
      if (s.contains(bad) && !s.equals("openrouter/free")) return false;
    if (provider.equals("openai")) return s.startsWith("gpt-") || s.matches("o\\d.*");
    if (provider.equals("gemini")) return s.startsWith("gemini") && !s.contains("-live") && !s.contains("image");
    return true;
  }

  /** The model chosen when the admin has not picked one: a capable free model where there is one. Always one the service listed. */
  public static Optional<String> pickDefault(String provider, List<Model> models) {
    if (models.isEmpty()) return Optional.empty();
    List<String> ids = models.stream().map(Model::id).toList();
    switch (provider) {
      case "openrouter" -> { // the Free Models Router, else a large free Llama, else any free model
        if (ids.contains("openrouter/free")) return Optional.of("openrouter/free");
        return models.stream().filter(Model::free).map(Model::id).filter((i) -> i.contains("llama") && i.contains("70b")).findFirst()
            .or(() -> models.stream().filter(Model::free).map(Model::id).findFirst());
      }
      case "gemini" -> { // the newest "flash" model (fast, on the free tier); not lite, preview-only image or thinking variants
        return ids.stream().filter((i) -> i.contains("flash") && !i.contains("lite") && !i.contains("thinking") && !i.contains("exp"))
            .max(Comparator.comparing(AiCatalog::version)).or(() -> ids.stream().findFirst());
      }
      case "groq" -> {
        for (String pref : List.of("llama-3.3-70b-versatile", "openai/gpt-oss-120b", "openai/gpt-oss-20b")) if (ids.contains(pref)) return Optional.of(pref);
        return ids.stream().findFirst();
      }
      case "anthropic" -> { return ids.stream().filter((i) -> i.contains("sonnet")).findFirst().or(() -> ids.stream().findFirst()); } // the API lists newest first
      case "openai" -> { return ids.stream().filter((i) -> i.contains("mini") && !i.contains("audio")).max(Comparator.comparing(AiCatalog::version)).or(() -> ids.stream().findFirst()); }
      default -> { return ids.stream().findFirst(); }
    }
  }

  /** Orders "gemini-2.5-flash" before "gemini-3.8-flash": the first number group in the id, compared numerically. */
  static double version(String id) {
    Matcher m = Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(id);
    return m.find() ? Double.parseDouble(m.group(1)) : 0;
  }
}
