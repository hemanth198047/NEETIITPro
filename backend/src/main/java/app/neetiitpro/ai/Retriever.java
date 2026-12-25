package app.neetiitpro.ai;

import app.neetiitpro.content.ContentModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.platform.Db;
import com.fasterxml.jackson.databind.JsonNode;
import java.sql.Connection;
import java.util.*;

/**
 * Retrieval over APPROVED, published lessons that the person is allowed to see. Plain keyword scoring (inverse document frequency); no vector database.
 * Question solutions and answer keys are never part of this corpus.
 */
public final class Retriever {
  private Retriever() {}

  public record Passage(String lessonId, int version, String title, String sectionId, String conceptCode, String text) {}

  static final Set<String> STOP = Set.of("the", "and", "for", "are", "but", "not", "you", "all", "can", "has", "was", "one", "how", "why", "what", "when", "which", "with", "that", "this", "from", "have", "does", "into", "about", "your", "their", "there", "than", "then", "will", "would", "could", "should");

  static void flatten(JsonNode n, StringBuilder sb) {
    if (n == null) return;
    if (n.isTextual()) { sb.append(n.asText()).append(' '); return; }
    if (n.isArray()) { n.forEach((x) -> flatten(x, sb)); return; }
    if (n.isObject()) n.fields().forEachRemaining((e) -> { String k = e.getKey(); if (!k.equals("figureId") && !k.equals("type") && !k.equals("latex") && !k.equals("symbols") && !k.equals("correct")) flatten(e.getValue(), sb); });
  }

  public static List<Passage> corpus(Connection c, Principal p) throws Exception { return corpus(c, p, false); }

  /** {@code includeDemo}: also published demo lessons (for authors' drafts, which are reviewed before anyone sees them). */
  public static List<Passage> corpus(Connection c, Principal p, boolean includeDemo) throws Exception {
    List<Passage> out = new ArrayList<>();
    for (var r : Db.query(c, "SELECT ci.item_id, ci.published_version, ci.concept_code, lv.title, lv.body FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version WHERE ci.item_type = 'LESSON' AND" + ContentModule.VISIBLE,
        p.tenantId(), includeDemo || p.demoContentEnabled())) {
      JsonNode body = r.json("body");
      for (JsonNode s : body.path("sections")) {
        StringBuilder sb = new StringBuilder(); sb.append(s.path("title").asText("")).append(". "); flatten(s.path("blocks"), sb);
        String text = sb.toString().replaceAll("\\s+", " ").trim();
        if (text.length() > 40) out.add(new Passage(r.str("item_id"), r.integer("published_version"), r.str("title"), s.path("id").asText(), r.str("concept_code"), text.length() > 700 ? text.substring(0, 700) : text));
      }
    }
    return out;
  }

  static List<String> tokens(String s) {
    List<String> t = new ArrayList<>();
    for (String w : s.toLowerCase().split("[^\\p{L}\\p{N}]+")) if (w.length() > 2 && !STOP.contains(w)) t.add(w);
    return t;
  }

  /** Passages ranked for the query; those below the relevance floor are dropped so an unrelated question retrieves nothing and the answer abstains. */
  public static List<Passage> search(List<Passage> corpus, String query, int k, double minScore) { return search(corpus, query, k, minScore, 0); }

  /** minCoverage: share of the query's distinct words a passage must contain (free-text doubts use 0.3, so two everyday words such as
   *  "next" and "runs" in an eight-word cricket question do not make it look like physics). The tutor passes the question stem as well,
   *  so it keeps 0. */
  public static List<Passage> search(List<Passage> corpus, String query, int k, double minScore, double minCoverage) {
    List<String> q = tokens(query); if (q.isEmpty() || corpus.isEmpty()) return List.of();
    Map<String, Integer> df = new HashMap<>(); List<Set<String>> sets = new ArrayList<>();
    for (Passage p : corpus) { Set<String> s = new HashSet<>(tokens(p.text() + " " + p.title())); sets.add(s); for (String w : s) df.merge(w, 1, Integer::sum); }
    List<Map.Entry<Passage, Double>> scored = new ArrayList<>();
    for (int i = 0; i < corpus.size(); i++) {
      List<String> pt = tokens(corpus.get(i).text() + " " + corpus.get(i).title()); double score = 0; int matched = 0;
      for (String w : new HashSet<>(q)) { if (!sets.get(i).contains(w)) continue; matched++; long tf = pt.stream().filter(w::equals).count(); score += Math.log(1 + (double) corpus.size() / (1 + df.getOrDefault(w, 0))) * Math.min(tf, 3); }
      int distinct = new HashSet<>(q).size();
      if (score >= minScore && (matched >= 2 || distinct < 2) && matched >= minCoverage * distinct) scored.add(Map.entry(corpus.get(i), score));
    }
    scored.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
    List<Passage> out = new ArrayList<>(); for (var e : scored) { if (out.size() >= k) break; out.add(e.getKey()); }
    return out;
  }
}
