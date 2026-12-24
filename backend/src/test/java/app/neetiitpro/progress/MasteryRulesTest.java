package app.neetiitpro.progress;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.progress.MasteryRules.*;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MasteryRulesTest {
  static final Instant NOW = Instant.parse("2026-10-02T10:00:00Z");
  static Evidence e(String q, boolean ok, int minsAgo) { return new Evidence(q, ok, 0, "MEDIUM", NOW.minus(Duration.ofMinutes(minsAgo)), "PRACTICE"); }

  @Test void noEvidence() { assertEquals(State.NOT_STARTED, MasteryRules.assess(List.of(), NOW).state()); }

  @Test void minimumEvidenceRequired() {
    var a = MasteryRules.assess(List.of(e("q1", true, 5), e("q2", true, 4)), NOW);
    assertEquals(State.INSUFFICIENT_EVIDENCE, a.state());
  }

  @Test void repeatedAnswersToSameQuestionDoNotInflateMastery() {
    List<Evidence> ev = new ArrayList<>();
    ev.add(e("q1", false, 60));
    for (int i = 0; i < 20; i++) ev.add(e("q1", true, 50 - i)); // memorised repeats
    ev.add(e("q2", false, 10)); ev.add(e("q3", true, 5));
    var a = MasteryRules.assess(ev, NOW);
    assertEquals(3, a.distinctQuestions());
    assertEquals(20, a.repeatsIgnored());
    assertNotEquals(State.SECURE, a.state());
  }

  @Test void secureRequiresFourFreshAndHighWeightedScore() {
    var a = MasteryRules.assess(List.of(e("q1", true, 4), e("q2", true, 3), e("q3", true, 2), e("q4", true, 1)), NOW);
    assertEquals(State.SECURE, a.state());
    assertTrue(a.ciLow() < 1.0 && a.ciLow() > 0.4, "uncertainty interval reported");
  }

  @Test void hintsAndLowConfidenceCountHalf() {
    List<Evidence> ev = List.of(new Evidence("q1", true, 2, "HIGH", NOW, "PRACTICE"), new Evidence("q2", true, 0, "LOW", NOW, "PRACTICE"),
        new Evidence("q3", true, 1, "MEDIUM", NOW, "PRACTICE"), new Evidence("q4", true, 0, "LOW", NOW, "PRACTICE"));
    var a = MasteryRules.assess(ev, NOW);
    assertEquals(0.5, a.weightedScore(), 1e-9);
    assertEquals(State.DEVELOPING, a.state());
  }

  @Test void forgettingRuleMarksReviewDue() {
    Instant old = NOW.minus(Duration.ofDays(30));
    List<Evidence> ev = new ArrayList<>();
    for (int i = 1; i <= 4; i++) ev.add(new Evidence("q" + i, true, 0, "MEDIUM", old.plusSeconds(i), "PRACTICE"));
    assertEquals(State.REVIEW_DUE, MasteryRules.assess(ev, NOW).state());
  }

  @Test void lowScoreNeedsRepair() {
    var a = MasteryRules.assess(List.of(e("q1", false, 4), e("q2", false, 3), e("q3", true, 2)), NOW);
    assertEquals(State.NEEDS_REPAIR, a.state());
    assertEquals(MasteryRules.VERSION, a.version());
  }
}
