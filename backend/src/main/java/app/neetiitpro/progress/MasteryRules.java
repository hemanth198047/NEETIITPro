package app.neetiitpro.progress;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Transparent, versioned mastery rules (spec §6). Not a predictive model. Key properties:
 * - only the FIRST response to each distinct question counts (repeats of familiar questions cannot inflate mastery);
 * - hinted or low-confidence correct answers count half;
 * - minimum evidence before any mastery claim; Wilson interval reported as uncertainty;
 * - reading a lesson or self-rating is never evidence here.
 */
public final class MasteryRules {
  public static final String VERSION = "mastery-rules-v1";
  public static final int MIN_DISTINCT = 3;
  public static final int WINDOW = 6;
  public static final Duration REVIEW_AFTER = Duration.ofDays(21);
  private MasteryRules() {}

  public record Evidence(String questionId, boolean correct, int hintsUsed, String confidence, Instant at, String source) {}
  public enum State { NOT_STARTED, INSUFFICIENT_EVIDENCE, NEEDS_REPAIR, DEVELOPING, SECURE, REVIEW_DUE }
  public record Assessment(State state, int distinctQuestions, int repeatsIgnored, double weightedScore,
                           double rawAccuracy, double ciLow, double ciHigh, String explanation, String version) {}

  public static Assessment assess(List<Evidence> all, Instant now) {
    List<Evidence> sorted = new ArrayList<>(all);
    sorted.sort(Comparator.comparing(Evidence::at));
    Map<String, Evidence> firstByQuestion = new LinkedHashMap<>();
    for (Evidence e : sorted) firstByQuestion.putIfAbsent(e.questionId(), e);
    int repeats = sorted.size() - firstByQuestion.size();
    List<Evidence> fresh = new ArrayList<>(firstByQuestion.values());
    if (fresh.isEmpty()) return new Assessment(State.NOT_STARTED, 0, repeats, 0, 0, 0, 0, "No answered questions yet.", VERSION);
    List<Evidence> window = fresh.subList(Math.max(0, fresh.size() - WINDOW), fresh.size());
    double weighted = 0; int raw = 0;
    for (Evidence e : window) {
      if (e.correct()) { raw++; weighted += (e.hintsUsed() > 0 || "LOW".equals(e.confidence())) ? 0.5 : 1.0; }
    }
    int n = window.size();
    double w = weighted / n, acc = (double) raw / n;
    double[] ci = wilson(raw, n);
    State s;
    String why;
    if (fresh.size() < MIN_DISTINCT) {
      s = State.INSUFFICIENT_EVIDENCE;
      why = "Only " + fresh.size() + " distinct question(s) answered; at least " + MIN_DISTINCT + " needed before judging.";
    } else if (w >= 0.8 && fresh.size() >= 4) {
      Instant last = fresh.get(fresh.size() - 1).at();
      if (Duration.between(last, now).compareTo(REVIEW_AFTER) > 0) { s = State.REVIEW_DUE; why = "Was secure, but last evidence is older than 21 days."; }
      else { s = State.SECURE; why = String.format("Weighted score %.0f%% on the latest %d fresh questions.", w * 100, n); }
    } else if (w >= 0.5) {
      s = State.DEVELOPING; why = String.format("Weighted score %.0f%% on the latest %d fresh questions; aim for 80%%.", w * 100, n);
    } else {
      s = State.NEEDS_REPAIR; why = String.format("Weighted score %.0f%% on the latest %d fresh questions; revisit the lesson.", w * 100, n);
    }
    if (repeats > 0) why += " " + repeats + " repeat answer(s) of already-seen questions were not counted.";
    return new Assessment(s, fresh.size(), repeats, w, acc, ci[0], ci[1], why, VERSION);
  }

  /** 95% Wilson score interval for a binomial proportion. */
  static double[] wilson(int k, int n) {
    if (n == 0) return new double[]{0, 0};
    double z = 1.96, p = (double) k / n, d = 1 + z * z / n;
    double c = (p + z * z / (2 * n)) / d, h = z * Math.sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / d;
    return new double[]{Math.max(0, c - h), Math.min(1, c + h)};
  }
}
