package app.neetiitpro.practice;

import static org.junit.jupiter.api.Assertions.*;
import static app.neetiitpro.practice.OutcomeClassifier.Outcome.*;

import org.junit.jupiter.api.Test;

class OutcomeClassifierTest {
  @Test void separatesOutcomes() {
    assertEquals(SKIPPED, OutcomeClassifier.classify(false, null, false, null, 1000, 60).outcome());
    assertEquals(CORRECT, OutcomeClassifier.classify(true, true, false, "HIGH", 1000, 60).outcome());
    assertEquals(GUESSED_CORRECT, OutcomeClassifier.classify(true, true, false, "LOW", 1000, 60).outcome());
    assertEquals(WRONG, OutcomeClassifier.classify(true, false, false, "MEDIUM", 1000, 60).outcome());
    assertEquals(CONFIDENTLY_WRONG, OutcomeClassifier.classify(true, false, false, "HIGH", 1000, 60).outcome());
    assertEquals(PARTIAL, OutcomeClassifier.classify(true, false, true, "HIGH", 1000, 60).outcome());
  }
  @Test void slowIsSeparateFlag() {
    assertTrue(OutcomeClassifier.classify(true, true, false, "HIGH", 91_000, 60).slow());
    assertFalse(OutcomeClassifier.classify(true, true, false, "HIGH", 90_000, 60).slow());
    assertFalse(OutcomeClassifier.classify(true, true, false, "HIGH", null, 60).slow());
  }
}
