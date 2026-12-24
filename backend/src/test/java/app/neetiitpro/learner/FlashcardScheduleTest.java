package app.neetiitpro.learner;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** [LRN-06] flashcards-sm2-v1 schedule. */
class FlashcardScheduleTest {
  @Test void goodAnswersSpreadOutAndLapsesRestart() {
    double[] a = StudyToolsModule.sm2(2.5, 0, 0, 5); assertEquals(1, (int) a[1]); assertEquals(1, (int) a[2]);
    double[] b = StudyToolsModule.sm2(a[0], (int) a[1], (int) a[2], 5); assertEquals(6, (int) b[1]);
    double[] c = StudyToolsModule.sm2(b[0], (int) b[1], (int) b[2], 4); assertTrue(c[1] > 6);
    double[] lapse = StudyToolsModule.sm2(c[0], (int) c[1], (int) c[2], 2); assertEquals(1, (int) lapse[1]); assertEquals(0, (int) lapse[2]); assertTrue(lapse[0] < c[0]);
  }
  @Test void easeHasAFloorAndIntervalsACap() {
    double[] e = {2.5, 0, 0}; for (int i = 0; i < 20; i++) e = StudyToolsModule.sm2(e[0], (int) e[1], (int) e[2], 0);
    assertEquals(1.3, e[0], 1e-9);
    double[] g = {2.5, 0, 0}; for (int i = 0; i < 30; i++) g = StudyToolsModule.sm2(g[0], (int) g[1], (int) g[2], 5);
    assertEquals(365, (int) g[1]);
  }
}
