package app.neetiitpro.ai;

import java.util.List;

/** Provider-neutral seam. Nothing outside this package knows which vendor (or none) answers. */
public interface AiProvider {
  /** One piece of approved content the answer may use. `id` is what the answer must cite, for example "E1". */
  record Evidence(String id, String source, String text) {}

  /** {@code images}: data URLs (PNG/JPEG) for a provider that can read pictures; empty for everyone else. */
  record Request(String feature, String instruction, List<Evidence> evidence, String studentMessage, boolean answerAllowed, int level, int maxOutputTokens, List<String> images) {
    public Request(String feature, String instruction, List<Evidence> evidence, String studentMessage, boolean answerAllowed, int level, int maxOutputTokens) {
      this(feature, instruction, evidence, studentMessage, answerAllowed, level, maxOutputTokens, List.of());
    }
  }

  record Result(String text, int inputTokens, int outputTokens, String model) {}

  /** Short stable name shown to users and stored in the usage log, for example "none", "dev-extractive", "http:gpt-x". */
  String name();

  /** True only for a provider that sends content to an external language model. */
  boolean real();

  String model();

  Result complete(Request r) throws Exception;

  /** True only when the configured model can read images (AI_VISION=true with an http provider). */
  default boolean vision() { return false; }
}
