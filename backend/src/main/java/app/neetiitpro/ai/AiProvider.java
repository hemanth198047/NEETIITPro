package app.neetiitpro.ai;

import java.util.List;

/** Provider-neutral seam. Nothing outside this package knows which vendor (or none) answers. */
public interface AiProvider {
  /** One piece of approved content the answer may use. `id` is what the answer must cite, for example "E1". */
  record Evidence(String id, String source, String text) {}

  record Request(String feature, String instruction, List<Evidence> evidence, String studentMessage, boolean answerAllowed, int level, int maxOutputTokens) {}

  record Result(String text, int inputTokens, int outputTokens, String model) {}

  /** Short stable name shown to users and stored in the usage log, for example "none", "dev-extractive", "http:gpt-x". */
  String name();

  /** True only for a provider that sends content to an external language model. */
  boolean real();

  String model();

  Result complete(Request r) throws Exception;
}
