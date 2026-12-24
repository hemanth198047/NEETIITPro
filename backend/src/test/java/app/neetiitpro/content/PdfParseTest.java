package app.neetiitpro.content;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** CNT-07: cutting PDF text into draft questions. */
class PdfParseTest {
  @Test void numberedOptionsMapToLettersAndNumbersMustRunOn() {
    String text = """
        Answer the following questions.
        Q1. The SI unit of force is
        (1) joule (2) newton
        (3) watt (4) pascal
        Ans. (2)
        Sol: 1 N = 1 kg m/s^2.
        2. This line is inside the solution and must not start a question.
        Q2. Pick the scalar
        a) velocity
        b) mass
        that has no direction
        c) force
        d) momentum
        Correct answer: b
        Solution: mass has magnitude only.
        """;
    var p = PdfImportModule.parseQuestions(text, null);
    assertEquals(2, p.questions().size(), p.questions().toString());
    var q1 = p.questions().get(0);
    assertEquals("The SI unit of force is", q1.get("stem").asText(), "the instruction line before Q1 is not part of it");
    assertEquals("B", q1.at("/answerKey/correct/0").asText(), "(2) is option B");
    assertEquals("newton", q1.at("/options/1/text").asText());
    assertTrue(q1.get("solution").asText().contains("must not start a question"), "out-of-sequence numbers stay in the text");
    var q2 = p.questions().get(1);
    assertEquals("mass that has no direction", q2.at("/options/1/text").asText(), "a wrapped option line joins its option");
    assertEquals("B", q2.at("/answerKey/correct/0").asText());
  }

  @Test void optionsOnTheStemLine() {
    var p = PdfImportModule.parseQuestions("1. The maximum height is (A) 10 m (B) 20 m (C) 30 m (D) 40 m\nAnswer: B\nSolution: h = u^2/2g = 20 m here.\n", null);
    var q = p.questions().get(0);
    assertEquals("The maximum height is", q.get("stem").asText());
    assertEquals(4, q.get("options").size()); assertEquals("20 m", q.at("/options/1/text").asText());
    assertEquals(0, q.get("needsReview").size(), q.toString());
    var prose = PdfImportModule.parseQuestions("1. Compare (A) and (C) in the figure, then choose one\n(A) both (B) neither (C) first (D) second\nAnswer: A\nSolution: Both are shown in the figure clearly.\n", null).questions().get(0);
    assertEquals("Compare (A) and (C) in the figure, then choose one", prose.get("stem").asText(), "letters in prose are not options unless (A) is followed by (B)");
  }

  @Test void reportsWhatIsMissing() {
    var p = PdfImportModule.parseQuestions("1. A question with no options and no answer at all here\n", null);
    assertEquals(1, p.questions().size());
    String issues = p.questions().get(0).get("needsReview").toString();
    assertTrue(issues.contains("No options and no numerical answer"), issues);
    assertTrue(issues.contains("No solution found"), issues);
    var none = PdfImportModule.parseQuestions("Just some prose without numbers.", null);
    assertEquals(0, none.questions().size()); assertFalse(none.warnings().isEmpty());
    var bad = PdfImportModule.parseQuestions("1. Choose one option from below please\n(A) x (B) y (C) z (D) w\nAnswer: E\n", null);
    assertTrue(bad.questions().get(0).get("needsReview").toString().contains("No answer line"), "E is not a recognised option letter");
  }
}
