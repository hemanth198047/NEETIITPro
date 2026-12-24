package app.neetiitpro.assessment;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.util.*;

/**
 * Pure, deterministic scoring. Schemes are data (snapshotted into each attempt), never hard-coded per exam.
 * Exact decimal arithmetic avoids floating-point mark drift.
 */
public final class ScoringEngine {
  private ScoringEngine() {}

  public enum Outcome { CORRECT, PARTIAL, WRONG, UNANSWERED }

  public enum PartialPolicy { NONE, PER_CORRECT_OPTION_IF_NO_WRONG }

  public record Rule(BigDecimal correct, BigDecimal wrong, BigDecimal unanswered, PartialPolicy partialPolicy, BigDecimal partialPerOption) {}

  public record Scheme(String id, String label, Map<String, Rule> byType) {
    public Rule rule(String qtype) {
      Rule r = byType.get(qtype);
      if (r == null) throw new IllegalStateException("Scheme " + id + " has no rule for question type " + qtype);
      return r;
    }
    public static Scheme fromJson(JsonNode n) {
      Map<String, Rule> m = new LinkedHashMap<>();
      n.get("rules").fields().forEachRemaining(e -> {
        JsonNode r = e.getValue();
        m.put(e.getKey(), new Rule(dec(r, "correct"), dec(r, "wrong"), dec(r, "unanswered"),
            PartialPolicy.valueOf(r.path("partialPolicy").asText("NONE")),
            r.has("partialPerOption") ? new BigDecimal(r.get("partialPerOption").asText()) : BigDecimal.ZERO));
      });
      return new Scheme(n.get("id").asText(), n.path("label").asText(""), m);
    }
    private static BigDecimal dec(JsonNode r, String k) {
      if (!r.has(k)) throw new IllegalArgumentException("Rule missing " + k);
      return new BigDecimal(r.get(k).asText());
    }
  }

  /** Answer key, decoded from question_versions.answer_key. */
  public record Key(String qtype, Set<String> correctOptions, BigDecimal value, BigDecimal absTol, BigDecimal relTol) {
    public static Key fromJson(String qtype, JsonNode k) {
      if (qtype.equals("NUMERIC")) {
        return new Key(qtype, Set.of(), new BigDecimal(k.get("value").asText()),
            new BigDecimal(k.path("absTol").asText("0")), new BigDecimal(k.path("relTol").asText("0")));
      }
      Set<String> s = new TreeSet<>();
      k.get("correct").forEach(x -> s.add(x.asText()));
      if (s.isEmpty()) throw new IllegalArgumentException("Choice key must list at least one option");
      if (qtype.equals("SINGLE") && s.size() != 1) throw new IllegalArgumentException("SINGLE key must have exactly one option");
      return new Key(qtype, s, null, null, null);
    }
  }

  public record ItemScore(BigDecimal marks, BigDecimal max, Outcome outcome) {
    public ObjectNode toJson() {
      ObjectNode n = Json.obj(); n.put("marks", marks.toPlainString()); n.put("max", max.toPlainString()); n.put("outcome", outcome.name()); return n;
    }
  }

  /** answer: {"selected":[...]} for choice types, {"value":"..."} for NUMERIC; null/empty = unanswered. */
  public static ItemScore score(Key key, JsonNode answer, Scheme scheme) {
    Rule r = scheme.rule(key.qtype());
    if (isUnanswered(key.qtype(), answer)) return new ItemScore(r.unanswered(), r.correct(), Outcome.UNANSWERED);
    return switch (key.qtype()) {
      case "NUMERIC" -> {
        BigDecimal v;
        try { v = new BigDecimal(answer.get("value").asText().trim()); }
        catch (NumberFormatException e) { yield new ItemScore(r.unanswered(), r.correct(), Outcome.UNANSWERED); }
        BigDecimal tol = key.absTol().max(key.relTol().multiply(key.value().abs()));
        boolean ok = v.subtract(key.value()).abs().compareTo(tol) <= 0;
        yield ok ? new ItemScore(r.correct(), r.correct(), Outcome.CORRECT) : new ItemScore(r.wrong(), r.correct(), Outcome.WRONG);
      }
      case "SINGLE", "MULTI" -> {
        Set<String> sel = new TreeSet<>();
        answer.get("selected").forEach(x -> sel.add(x.asText()));
        if (sel.equals(key.correctOptions())) yield new ItemScore(r.correct(), r.correct(), Outcome.CORRECT);
        boolean anyWrong = sel.stream().anyMatch(o -> !key.correctOptions().contains(o));
        if (!anyWrong && key.qtype().equals("MULTI") && r.partialPolicy() == PartialPolicy.PER_CORRECT_OPTION_IF_NO_WRONG) {
          BigDecimal m = r.partialPerOption().multiply(BigDecimal.valueOf(sel.size()));
          yield new ItemScore(m.min(r.correct()), r.correct(), Outcome.PARTIAL);
        }
        yield new ItemScore(r.wrong(), r.correct(), Outcome.WRONG);
      }
      default -> throw new IllegalStateException("Unknown qtype " + key.qtype());
    };
  }

  public static boolean isUnanswered(String qtype, JsonNode answer) {
    if (answer == null || answer.isNull() || answer.isMissingNode()) return true;
    if (qtype.equals("NUMERIC")) return !answer.hasNonNull("value") || answer.get("value").asText().isBlank();
    return !answer.has("selected") || !answer.get("selected").isArray() || answer.get("selected").isEmpty();
  }

  /** Server-side validation used when saving a response (rejects malformed answers early). */
  public static void validateShape(String qtype, Set<String> optionIds, JsonNode answer) {
    if (isUnanswered(qtype, answer)) return;
    if (qtype.equals("NUMERIC")) {
      String s = answer.get("value").asText().trim();
      if (s.length() > 24) throw new IllegalArgumentException("Numeric answer too long");
      try { new BigDecimal(s); } catch (NumberFormatException e) { throw new IllegalArgumentException("Enter a number, e.g. 9.8 or -2"); }
      return;
    }
    Set<String> sel = new HashSet<>();
    for (JsonNode x : answer.get("selected")) {
      if (!optionIds.contains(x.asText())) throw new IllegalArgumentException("Unknown option " + x.asText());
      if (!sel.add(x.asText())) throw new IllegalArgumentException("Duplicate option");
    }
    if (qtype.equals("SINGLE") && sel.size() > 1) throw new IllegalArgumentException("Choose only one option");
  }
}
