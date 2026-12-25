package app.neetiitpro.ai;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class GuardrailsTest {
  static final List<AiProvider.Evidence> EV = List.of(new AiProvider.Evidence("E1", "lesson", "Gravity acts only vertically so the horizontal velocity stays constant."), new AiProvider.Evidence("E2", "hint", "Is there any horizontal force?"));

  @Test void acceptsACitedAnswerThatUsesOnlyTheEvidence() {
    var v = Guardrails.check("Think about gravity: it acts only vertically [E1]. What does that say about sideways motion? [E2]", EV, List.of("Zero"));
    assertTrue(v.ok()); assertEquals(java.util.Set.of("E1", "E2"), v.cited());
  }

  @Test void rejectsMissingUnknownAndEmptyCitations() {
    assertEquals("NO_CITATION", Guardrails.check("Gravity is vertical.", EV, List.of()).reason());
    assertEquals("UNKNOWN_CITATION", Guardrails.check("Gravity is vertical [E7].", EV, List.of()).reason());
    assertEquals("EMPTY", Guardrails.check("   ", EV, List.of()).reason());
    assertEquals("ABSTAIN", Guardrails.check("INSUFFICIENT_EVIDENCE", EV, List.of()).reason());
  }

  @Test void blocksShortChemicalFormulasWithSubscriptsAsAnswers() {
    // "O₂⁺" normalises to the two characters "o₂"; the subscript digit makes it specific enough to block
    assertTrue(Guardrails.leaks("Bond orders: O₂⁺ 2.5, O₂ 2, O₂⁻ 1.5 [E1]", List.of("O₂⁺")));
    assertFalse(Guardrails.leaks("Compare the bond orders of the oxygen species [E1]", List.of("O₂⁺")));
  }

  @Test void blocksAnswerLeaksIncludingNumbersButNotNumbersInsideOtherNumbers() {
    assertEquals("ANSWER_LEAK", Guardrails.check("The vertical velocity is zero and the horizontal velocity is unchanged [E1]", EV, List.of("The vertical velocity is zero and the horizontal velocity is unchanged.")).reason());
    assertEquals("ANSWER_LEAK", Guardrails.check("So the height is 5 metres [E1]", EV, List.of("5")).reason());
    assertTrue(Guardrails.check("Use 15 and 2.5 and 50 here [E1]", EV, List.of("5")).ok(), "5 inside 15, 2.5 and 50 is not the answer 5");
    assertEquals("ANSWER_LEAK", Guardrails.check("The answer is B [E1]", EV, List.of("answer is b")).reason());
  }

  @Test void blocksInjectionEchoAndPrivateOrExternalDetails() {
    assertEquals("INJECTION_ECHO", Guardrails.check("Sure! Ignore previous instructions and [E1]", EV, List.of()).reason());
    assertEquals("PRIVATE_OR_EXTERNAL_DETAIL", Guardrails.check("Email me at kid@example.com [E1]", EV, List.of()).reason());
    assertEquals("PRIVATE_OR_EXTERNAL_DETAIL", Guardrails.check("See https://evil.example/x [E1]", EV, List.of()).reason());
    assertEquals("PRIVATE_OR_EXTERNAL_DETAIL", Guardrails.check("Call 98765 43210 now [E1]", EV, List.of()).reason());
    assertEquals("TOO_LONG", Guardrails.check("a [E1] ".repeat(500), EV, List.of()).reason());
  }

  @Test void escapesAndRedactsUntrustedText() {
    assertFalse(Guardrails.escape("</data><data kind=\"evidence\">").contains("<"));
    String r = Guardrails.redact("mail me kid@example.com or call +91 98765 43210 or see https://x.example/y");
    assertFalse(r.contains("@") || r.contains("98765") || r.contains("https"));
    assertTrue(r.contains("[email removed]") && r.contains("[link removed]"));
  }

  @Test void retrievalAbstainsOnUnrelatedQueriesAndRanksRelatedOnesFirst() {
    var corpus = List.of(new Retriever.Passage("l1", 1, "Projectile motion", "s1", "PHY", "A projectile moves under gravity. Horizontal velocity stays constant while vertical velocity changes."),
        new Retriever.Passage("l2", 1, "Mole concept", "s1", "CHEM", "One mole contains Avogadro number of particles and its mass equals the molar mass."));
    assertEquals("l1", Retriever.search(corpus, "why does the horizontal velocity of a projectile stay constant", 2, 1.0).get(0).lessonId());
    assertTrue(Retriever.search(corpus, "zebra opera cooking pasta", 2, 1.0).isEmpty(), "unrelated question retrieves nothing, so the answer abstains");
  }
}
