package app.neetiitpro.assessment;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.assessment.ScoringEngine.*;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ScoringEngineTest {
  static final Scheme S = Scheme.fromJson(Json.parse("""
      {"id":"t","label":"t","rules":{
        "SINGLE":{"correct":"4","wrong":"-1","unanswered":"0"},
        "MULTI":{"correct":"4","wrong":"-2","unanswered":"0","partialPolicy":"PER_CORRECT_OPTION_IF_NO_WRONG","partialPerOption":"1"},
        "NUMERIC":{"correct":"4","wrong":"-1","unanswered":"0"}}}"""));
  static final Scheme ALL_OR_NOTHING = Scheme.fromJson(Json.parse("""
      {"id":"aon","rules":{"MULTI":{"correct":"4","wrong":"-1","unanswered":"0"}}}"""));

  static JsonNode sel(String... ids) { var n = Json.obj(); var a = n.putArray("selected"); for (String i : ids) a.add(i); return n; }
  static JsonNode val(String v) { return Json.obj().put("value", v); }
  static Key single(String c) { return Key.fromJson("SINGLE", Json.parse("{\"correct\":[\"" + c + "\"]}")); }
  static Key multi(String json) { return Key.fromJson("MULTI", Json.parse("{\"correct\":" + json + "}")); }
  static Key num(String v, String abs, String rel) { return Key.fromJson("NUMERIC", Json.parse("{\"value\":\"" + v + "\",\"absTol\":\"" + abs + "\",\"relTol\":\"" + rel + "\"}")); }
  static void eq(String expected, ItemScore s) { assertEquals(0, new BigDecimal(expected).compareTo(s.marks()), "marks " + s.marks()); }

  @Test void singleCorrectWrongUnanswered() {
    eq("4", ScoringEngine.score(single("B"), sel("B"), S));
    var w = ScoringEngine.score(single("B"), sel("A"), S); eq("-1", w); assertEquals(Outcome.WRONG, w.outcome());
    for (JsonNode u : new JsonNode[]{null, Json.obj(), sel(), Json.parse("null")}) {
      var r = ScoringEngine.score(single("B"), u, S); eq("0", r); assertEquals(Outcome.UNANSWERED, r.outcome());
    }
  }

  @Test void singleWithTwoSelectionsIsWrongAndRejectedOnSave() {
    eq("-1", ScoringEngine.score(single("B"), sel("A", "B"), S));
    assertThrows(IllegalArgumentException.class, () -> ScoringEngine.validateShape("SINGLE", java.util.Set.of("A", "B"), sel("A", "B")));
  }

  @Test void multiPartialPolicy() {
    Key k = multi("[\"A\",\"C\",\"D\"]");
    eq("4", ScoringEngine.score(k, sel("D", "A", "C"), S));        // order-insensitive exact match
    var p = ScoringEngine.score(k, sel("A", "C"), S); eq("2", p); assertEquals(Outcome.PARTIAL, p.outcome());
    eq("1", ScoringEngine.score(k, sel("A"), S));
    var w = ScoringEngine.score(k, sel("A", "B"), S); eq("-2", w); assertEquals(Outcome.WRONG, w.outcome()); // any wrong option => negative
  }

  @Test void multiAllOrNothingWhenNoPartialPolicy() {
    Key k = multi("[\"A\",\"C\"]");
    eq("-1", ScoringEngine.score(k, sel("A"), ALL_OR_NOTHING));
    eq("4", ScoringEngine.score(k, sel("A", "C"), ALL_OR_NOTHING));
  }

  @Test void partialNeverExceedsFullMarks() {
    Scheme generous = Scheme.fromJson(Json.parse("{\"id\":\"g\",\"rules\":{\"MULTI\":{\"correct\":\"4\",\"wrong\":\"-2\",\"unanswered\":\"0\",\"partialPolicy\":\"PER_CORRECT_OPTION_IF_NO_WRONG\",\"partialPerOption\":\"3\"}}}"));
    eq("4", ScoringEngine.score(multi("[\"A\",\"B\",\"C\"]"), sel("A", "B"), generous));
  }

  @Test void numericToleranceBoundariesUseExactDecimals() {
    Key k = num("0.3", "0.01", "0");
    eq("4", ScoringEngine.score(k, val("0.31"), S));    // exactly at tolerance: correct
    eq("-1", ScoringEngine.score(k, val("0.3100001"), S));
    eq("4", ScoringEngine.score(k, val(" 0.30 "), S));
    eq("4", ScoringEngine.score(num("0.3", "0", "0"), val("0.30"), S)); // 0.1+0.2 issues avoided: BigDecimal compare
  }

  @Test void numericRelativeTolerance() {
    Key k = num("1000", "0", "0.01");
    eq("4", ScoringEngine.score(k, val("1010"), S));
    eq("-1", ScoringEngine.score(k, val("1010.5"), S));
  }

  @Test void numericInvalidOrBlankIsUnanswered() {
    Key k = num("2", "0", "0");
    assertEquals(Outcome.UNANSWERED, ScoringEngine.score(k, val(""), S).outcome());
    assertEquals(Outcome.UNANSWERED, ScoringEngine.score(k, val("abc"), S).outcome());
    assertThrows(IllegalArgumentException.class, () -> ScoringEngine.validateShape("NUMERIC", java.util.Set.of(), val("abc")));
  }

  @Test void negativeNumericAnswers() {
    eq("4", ScoringEngine.score(num("-2.5", "0.001", "0"), val("-2.5"), S));
  }

  @Test void invalidKeysAndSchemesAreRejected() {
    assertThrows(IllegalArgumentException.class, () -> Key.fromJson("SINGLE", Json.parse("{\"correct\":[\"A\",\"B\"]}")));
    assertThrows(IllegalArgumentException.class, () -> Key.fromJson("MULTI", Json.parse("{\"correct\":[]}")));
    assertThrows(IllegalStateException.class, () -> ScoringEngine.score(single("A"), sel("A"), ALL_OR_NOTHING)); // no SINGLE rule
    assertThrows(IllegalArgumentException.class, () -> ScoringEngine.validateShape("MULTI", java.util.Set.of("A", "B"), sel("A", "Z")));
    assertThrows(IllegalArgumentException.class, () -> ScoringEngine.validateShape("MULTI", java.util.Set.of("A", "B"), sel("A", "A")));
  }

  @Test void neetStyleTotalExample() {
    // 3 correct, 2 wrong, 1 unanswered under +4/-1 => 12 - 2 = 10 (raw marks only)
    BigDecimal total = BigDecimal.ZERO;
    String[] answers = {"A", "A", "A", "B", "B", null};
    for (String a : answers) total = total.add(ScoringEngine.score(single("A"), a == null ? null : sel(a), S).marks());
    assertEquals(0, new BigDecimal("10").compareTo(total));
  }
}
