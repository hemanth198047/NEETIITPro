package app.neetiitpro.planning;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.progress.MasteryRules.Evidence;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RevisionRulesTest {
  static final Instant T0 = Instant.parse("2026-10-01T04:00:00Z");
  static Evidence ev(String q, boolean ok, int hints, String conf, int day) { return new Evidence(q, ok, hints, conf, T0.plus(Duration.ofDays(day)), "PRACTICE"); }
  static PlanningModule.Due only(List<Evidence> e, Instant now) { var l = PlanningModule.dueList(Map.of("C", e), now); assertEquals(1, l.size()); return l.get(0); }

  @Test void aWrongLastAnswerComesBackAfterOneDay() {
    var d = only(List.of(ev("a", true, 0, "HIGH", 0), ev("b", false, 0, "HIGH", 1)), T0.plus(Duration.ofDays(1)));
    assertEquals(0, d.streak()); assertEquals(T0.plus(Duration.ofDays(2)), d.dueAt()); assertTrue(d.why().contains("wrong"));
  }

  @Test void intervalsGrowWithEachConsecutiveSolidFreshAnswer() {
    var now = T0.plus(Duration.ofDays(5));
    assertEquals(T0.plus(Duration.ofDays(3)), only(List.of(ev("a", true, 0, "HIGH", 0)), now).dueAt(), "one solid answer: 3 days");
    assertEquals(T0.plus(Duration.ofDays(1 + 7)), only(List.of(ev("a", true, 0, "HIGH", 0), ev("b", true, 0, "MEDIUM", 1)), now).dueAt(), "two solid: 7 days after the last");
    var four = only(List.of(ev("a", true, 0, "HIGH", 0), ev("b", true, 0, "HIGH", 1), ev("c", true, 0, "HIGH", 2), ev("d", true, 0, "HIGH", 3)), now);
    assertEquals(4, four.streak()); assertEquals(T0.plus(Duration.ofDays(3 + 30)), four.dueAt());
  }

  @Test void hintedOrUnsureAnswersAreCorrectButNotSolid() {
    assertEquals(T0.plus(Duration.ofDays(1)), only(List.of(ev("a", true, 1, "HIGH", 0)), T0.plus(Duration.ofDays(9))).dueAt());
    assertEquals(T0.plus(Duration.ofDays(1)), only(List.of(ev("a", true, 0, "LOW", 0)), T0.plus(Duration.ofDays(9))).dueAt());
  }

  @Test void repeatingTheSameQuestionNeverBuildsASolidStreak() {
    var d = only(List.of(ev("a", true, 0, "HIGH", 0), ev("a", true, 0, "HIGH", 1), ev("a", true, 0, "HIGH", 2)), T0.plus(Duration.ofDays(9)));
    assertEquals(1, d.streak(), "only the first answer to a question counts");
  }

  @Test void aTopicNeedingRepairIsDueImmediately() {
    var e = List.of(ev("a", false, 0, "HIGH", 0), ev("b", false, 0, "HIGH", 1), ev("c", false, 0, "HIGH", 2));
    var d = only(e, T0.plus(Duration.ofDays(2)));
    assertEquals("NEEDS_REPAIR", d.state()); assertEquals(d.lastAt(), d.dueAt());
  }

  @Test void soonestDueComesFirst() {
    var l = PlanningModule.dueList(Map.of("late", List.of(ev("a", true, 0, "HIGH", 0), ev("b", true, 0, "HIGH", 1), ev("c", true, 0, "HIGH", 2)), "soon", List.of(ev("d", false, 0, "HIGH", 2))), T0.plus(Duration.ofDays(3)));
    assertEquals("soon", l.get(0).concept());
  }
}
