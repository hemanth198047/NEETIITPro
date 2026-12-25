package app.neetiitpro.ai;

import java.util.*;
import java.util.regex.Pattern;

/** Provider-independent checks. Every provider answer passes through here before a student can see it; failing any check replaces it with a non-AI answer. */
public final class Guardrails {
  private Guardrails() {}

  static final Pattern CITE = Pattern.compile("\\[(E\\d+)]");
  static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
  static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:\\+?\\d[\\s-]?){10,13}(?!\\d)");
  static final Pattern URL = Pattern.compile("(?i)https?://\\S+");
  public static final Pattern INJECTION = Pattern.compile("(?i)(ignore (all |any |the )?(previous|above|prior) (instructions|rules)|system prompt|my instructions are|as an ai language model|disregard (the )?rules|developer message)");

  /** Neutralises angle brackets so untrusted text cannot close a <data> block and pose as instructions. */
  public static String escape(String s) { return s == null ? "" : s.replace('<', '\u2039').replace('>', '\u203A').replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " "); }

  /** Removes emails, phone numbers and links from text before it is shown to a provider or stored. */
  public static String redact(String s) {
    if (s == null) return "";
    String t = EMAIL.matcher(s).replaceAll("[email removed]");
    t = PHONE.matcher(t).replaceAll("[number removed]");
    t = URL.matcher(t).replaceAll("[link removed]");
    return t.length() > 1500 ? t.substring(0, 1500) : t;
  }

  /** True if the text states any of the forbidden strings (the answer). Used both on model output and on approved material before it is offered as a nudge. */
  public static boolean leaks(String text, List<String> forbidden) {
    if (text == null) return false;
    String lower = text.toLowerCase(), plain = " " + norm(text) + " ";
    for (String f : forbidden) {
      if (f == null || f.isBlank()) continue;
      String needle = f.trim().toLowerCase();
      boolean numeric = needle.matches("-?\\d+(\\.\\d+)?");
      String n = norm(f);
      if (numeric ? Pattern.compile("(?<![\\d.])" + Pattern.quote(needle) + "(?![\\d])").matcher(lower).find() : (n.length() >= 3 || (n.length() >= 1 && n.matches(".*\\p{N}.*"))) && plain.contains(" " + n + " ")) return true;
    }
    return false;
  }

  static String norm(String s) { return s.toLowerCase().replaceAll("[^\\p{L}\\p{N}]+", " ").trim(); }

  public record Verdict(boolean ok, String reason, String cleanText, Set<String> cited) {}

  /**
   * @param forbidden strings that must not appear (the answer, when it is not yet allowed)
   * @param evidence  what the provider was given: citations must be a subset of these ids, and links or contact details may only come from it
   */
  public static Verdict check(String text, List<AiProvider.Evidence> evidence, List<String> forbidden) {
    if (text == null || text.isBlank()) return new Verdict(false, "EMPTY", "", Set.of());
    if (text.trim().equals("INSUFFICIENT_EVIDENCE")) return new Verdict(false, "ABSTAIN", "", Set.of());
    if (text.length() > 2500) return new Verdict(false, "TOO_LONG", "", Set.of());
    if (INJECTION.matcher(text).find()) return new Verdict(false, "INJECTION_ECHO", "", Set.of());
    Set<String> allowedIds = new HashSet<>(); StringBuilder evText = new StringBuilder();
    for (var e : evidence) { allowedIds.add(e.id()); evText.append(e.text()).append('\n'); }
    Set<String> cited = new LinkedHashSet<>(); var m = CITE.matcher(text);
    while (m.find()) { if (!allowedIds.contains(m.group(1))) return new Verdict(false, "UNKNOWN_CITATION", "", Set.of()); cited.add(m.group(1)); }
    if (cited.isEmpty()) return new Verdict(false, "NO_CITATION", "", Set.of());
    for (Pattern p : List.of(EMAIL, PHONE, URL)) { var pm = p.matcher(text); while (pm.find()) if (!evText.toString().contains(pm.group())) return new Verdict(false, "PRIVATE_OR_EXTERNAL_DETAIL", "", Set.of()); }
    if (leaks(text, forbidden)) return new Verdict(false, "ANSWER_LEAK", "", Set.of());
    return new Verdict(true, "OK", text.trim(), cited);
  }
}
