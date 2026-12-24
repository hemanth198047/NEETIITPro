package app.neetiitpro.assessment;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.assessment.ScorecardModule.Event;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** [ASM-05] scorecard rules. */
class ScorecardRulesTest {
  static final Instant T = Instant.parse("2026-12-01T10:00:00Z");

  @Test void timeIsCreditedToTheQuestionSaved() {
    var evs = List.of(new Event("STARTED", null, T), new Event("RESPONSE_SAVED", "q1", T.plusSeconds(40)), new Event("RESPONSE_SAVED", "q2", T.plusSeconds(100)),
        new Event("RESPONSE_SAVED", "q1", T.plusSeconds(130)), new Event("SUBMITTED", null, T.plusSeconds(150)), new Event("RESPONSE_SAVED", "q3", T.plusSeconds(400)));
    Map<String, Long> s = ScorecardModule.timePerQuestion(evs, T.plusSeconds(150));
    assertEquals(70L, s.get("q1"), "40 s first visit + 30 s on return");
    assertEquals(60L, s.get("q2"));
    assertNull(s.get("q3"), "events after the end are ignored");
    assertTrue(ScorecardModule.timePerQuestion(List.of(new Event("RESPONSE_SAVED", "q1", T)), null).isEmpty(), "no start event, nothing credited");
  }

  @Test void calibrationNeedsEnoughAnswers() {
    assertEquals("TOO_FEW", ScorecardModule.calibrationVerdict("HIGH", 4, 0));
    assertEquals("OVERCONFIDENT", ScorecardModule.calibrationVerdict("HIGH", 10, 5));
    assertEquals("OK", ScorecardModule.calibrationVerdict("HIGH", 10, 6));
    assertEquals("UNDERCONFIDENT", ScorecardModule.calibrationVerdict("LOW", 10, 8));
    assertEquals("OK", ScorecardModule.calibrationVerdict("LOW", 10, 7));
    assertEquals("OK", ScorecardModule.calibrationVerdict("MEDIUM", 10, 0), "medium confidence has no verdict either way");
  }

  @Test void suggestionsAreConservative() {
    assertNull(ScorecardModule.suggestCause("CORRECT", 10L, 60, "HIGH", false));
    assertEquals("TIME_PRESSURE", ScorecardModule.suggestCause("UNANSWERED", null, 60, null, true));
    assertNull(ScorecardModule.suggestCause("UNANSWERED", null, 60, null, false));
    assertEquals("CARELESS", ScorecardModule.suggestCause("WRONG", 10L, 60, "HIGH", false), "far faster than expected");
    assertEquals("GUESSED", ScorecardModule.suggestCause("WRONG", 60L, 60, "LOW", false));
    assertEquals("CONCEPT_GAP", ScorecardModule.suggestCause("WRONG", 60L, 60, "HIGH", false));
    assertNull(ScorecardModule.suggestCause("WRONG", 60L, 60, null, false), "no basis, no suggestion");
  }
}
