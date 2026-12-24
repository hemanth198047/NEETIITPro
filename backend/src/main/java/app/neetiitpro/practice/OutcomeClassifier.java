package app.neetiitpro.practice;

/** Separates wrong, guessed-correct, skipped, slow and confidently-incorrect answers (spec §4). */
public final class OutcomeClassifier {
  private OutcomeClassifier() {}
  public enum Outcome { CORRECT, GUESSED_CORRECT, PARTIAL, WRONG, CONFIDENTLY_WRONG, SKIPPED }
  public record Result(Outcome outcome, boolean slow) {}

  public static Result classify(boolean answered, Boolean correct, boolean partial, String confidence, Integer timeMs, int expectedSec) {
    boolean slow = timeMs != null && timeMs > expectedSec * 1500L; // > 1.5x expected time
    if (!answered) return new Result(Outcome.SKIPPED, slow);
    if (partial) return new Result(Outcome.PARTIAL, slow);
    if (Boolean.TRUE.equals(correct)) return new Result("LOW".equals(confidence) ? Outcome.GUESSED_CORRECT : Outcome.CORRECT, slow);
    return new Result("HIGH".equals(confidence) ? Outcome.CONFIDENTLY_WRONG : Outcome.WRONG, slow);
  }
}
