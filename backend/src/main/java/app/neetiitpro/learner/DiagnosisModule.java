package app.neetiitpro.learner;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.ApiException;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Http;
import app.neetiitpro.platform.Json;
import app.neetiitpro.practice.PracticeModule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.util.*;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Learning engine (26 Dec 2026): turns a student's answers into a diagnosis (the mistake journal is the error notebook, PlanningModule).
 * Each question names the skills it tests and each wrong option can name the misconception it reveals (content/authoring).
 * The diagnosis looks at the latest answer to every question, so a fixed misconception stops being reported once she answers
 * those questions correctly. Parents see it only when the student shares progress, as with the other progress views.
 */
@Controller
public final class DiagnosisModule {
  private final Db db; private final IdentityModule id;
  public DiagnosisModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  /** Chapters that have a "Find my gaps" check, in syllabus-friendly order: physics first (its Maths for Physics foundation leads), then chemistry, mathematics and biology, each in catalogue order. */
  @GetMapping("/api/v1/gaps/chapters")
  public Object chapters(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT, Role.PARENT, Role.TEACHER);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT ci.concept_code, k.title, k.subject, count(*) AS n, min(s.ordinal) AS first_skill " + PracticeModule.VISIBLE_QUESTIONS.replace("WHERE ci.item_type", "JOIN concepts k ON k.code = ci.concept_code LEFT JOIN skills s ON s.concept_code = ci.concept_code WHERE ci.item_type")
          + " AND qv.diagnostic GROUP BY ci.concept_code, k.title, k.subject ORDER BY array_position(ARRAY['PHYSICS','CHEMISTRY','MATHEMATICS','BIOLOGY']::text[], k.subject::text) NULLS LAST, min(s.ordinal) NULLS LAST, k.title", p.tenantId(), p.demoContentEnabled()))
        arr.addObject().put("concept", r.str("concept_code")).put("title", r.str("title")).put("subject", r.str("subject")).put("questions", ((Number) r.get("n")).intValue());
      ObjectNode out = Json.obj(); out.set("chapters", arr); return out;
    });
  }

  /** The diagnostic questions of one chapter, ordered so every skill is touched early. The client asks them one by one through practice. */
  @GetMapping("/api/v1/gaps/check/{concept}")
  public Object diagnostic(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    String concept = ctx.param("concept");
    return db.tx(c -> {
      var title = Db.one(c, "SELECT title FROM concepts WHERE code = ?", concept).orElseThrow(() -> ApiException.notFound("Chapter"));
      List<Object> params = new ArrayList<>(List.of(p.tenantId(), p.demoContentEnabled(), concept));
      var rows = Db.query(c, "SELECT qv.question_id, qv.skills, qv.difficulty " + PracticeModule.VISIBLE_QUESTIONS
          + " AND ci.concept_code = ? AND qv.diagnostic ORDER BY qv.difficulty, qv.question_id", params.toArray());
      // round-robin over the first skill of each question, so the first few questions already cover different skills
      Map<String, Deque<String>> bySkill = new LinkedHashMap<>();
      for (var r : rows) bySkill.computeIfAbsent(first(r.get("skills")), k -> new ArrayDeque<>()).add(r.str("question_id"));
      ArrayNode qs = Json.arr();
      while (bySkill.values().stream().anyMatch(d -> !d.isEmpty()))
        for (var d : bySkill.values()) if (!d.isEmpty()) qs.add(d.poll());
      ObjectNode out = Json.obj().put("concept", concept).put("title", title.str("title")).put("count", qs.size());
      out.set("questionIds", qs);
      out.put("note", "Answer honestly and do not use hints: the point is to find what to fix, not to score.");
      return out;
    });
  }

  @GetMapping("/api/v1/me/diagnosis")
  public Object myDiagnosis(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> diagnosis(c, p.userId(), ctx.query("concept")));
  }

  @GetMapping("/api/v1/parent/children/{studentId}/diagnosis")
  public Object childDiagnosis(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.PARENT);
    UUID sid = IdentityModule.parseUuid(ctx.param("studentId"));
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM parent_links WHERE parent_id = ? AND student_id = ? AND status = 'APPROVED' AND tenant_id = ?", p.userId(), sid, p.tenantId()).isEmpty())
        throw ApiException.notFound("Child");
      if (!app.neetiitpro.classroom.TeachingExtrasModule.shares(c, sid, "progress"))
        return Json.obj().put("notShared", true).put("note", "Your child has chosen not to share learning progress.");
      return diagnosis(c, sid, ctx.query("concept"));
    });
  }

  /** Latest answer per question (practice, including diagnostic runs) for questions that carry skills. */
  static ObjectNode diagnosis(Connection c, UUID user, String concept) throws Exception {
    List<Object> params = new ArrayList<>(List.of(user));
    String sql = """
        SELECT DISTINCT ON (pr.question_id) pr.question_id, pr.answer, pr.is_correct, pr.created_at, qv.skills, qv.options, qv.qtype, ci.concept_code
        FROM practice_responses pr
        JOIN question_versions qv ON qv.question_id = pr.question_id AND qv.version = pr.question_version
        JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = pr.question_id
        WHERE pr.user_id = ? AND cardinality(qv.skills) > 0""";  // "I don't know" (no answer) counts as not yet correct
    if (concept != null && !concept.isBlank()) {
      // a chapter's diagnosis also counts the foundation skills its questions use (e.g. vectors inside kinematics)
      sql += " AND (ci.concept_code = ? OR qv.skills && (SELECT array_agg(DISTINCT s) FROM question_versions q2 JOIN content_items c2 ON c2.item_type = 'QUESTION' AND c2.item_id = q2.question_id AND c2.published_version = q2.version, unnest(q2.skills) s WHERE c2.concept_code = ?))";
      params.add(concept); params.add(concept);
    }
    sql += " ORDER BY pr.question_id, pr.created_at DESC";
    Map<String, int[]> skill = new LinkedHashMap<>();       // code -> {answered, correct}
    Map<String, Integer> misc = new LinkedHashMap<>();      // misconception -> times shown by the latest answers
    Map<String, List<String>> miscQuestions = new HashMap<>();
    int answered = 0, correct = 0;
    for (var r : Db.query(c, sql, params.toArray())) {
      boolean ok = Boolean.TRUE.equals(r.get("is_correct"));
      answered++; if (ok) correct++;
      for (String s : strings(r.get("skills"))) { int[] a = skill.computeIfAbsent(s, k -> new int[2]); a[0]++; if (ok) a[1]++; }
      if (!ok && r.json("options") != null && r.json("answer") != null && r.json("answer").has("selected")) {
        Set<String> sel = new HashSet<>(); r.json("answer").get("selected").forEach(x -> sel.add(x.asText()));
        for (JsonNode o : r.json("options"))
          if (sel.contains(o.get("id").asText()) && o.hasNonNull("misconception")) {
            misc.merge(o.get("misconception").asText(), 1, Integer::sum);
            miscQuestions.computeIfAbsent(o.get("misconception").asText(), k -> new ArrayList<>()).add(r.str("question_id"));
          }
      }
    }
    ObjectNode out = Json.obj();
    out.put("answered", answered).put("correct", correct);
    if (concept != null) out.put("concept", concept);
    ArrayNode skills = out.putArray("skills");
    List<ObjectNode> weakSkills = new ArrayList<>();
    if (!skill.isEmpty()) {
      var meta = new HashMap<String, Db.Row>();
      for (var r : Db.query(c, "SELECT * FROM skills WHERE code = ANY(?)", (Object) c.createArrayOf("text", skill.keySet().toArray()))) meta.put(r.str("code"), r);
      List<String> order = new ArrayList<>(skill.keySet());
      order.sort(Comparator.comparing((String k) -> meta.containsKey(k) ? meta.get(k).str("concept_code") : "").thenComparing(k -> meta.containsKey(k) ? meta.get(k).integer("ordinal") : 0));
      for (String k : order) {
        int[] a = skill.get(k); var m = meta.get(k);
        ObjectNode s = skills.addObject().put("code", k).put("title", m == null ? k : m.str("title")).put("answered", a[0]).put("correct", a[1])
            .put("percent", Math.round(100.0 * a[1] / a[0]));
        String status = a[0] < 2 ? "TOO_FEW" : a[1] * 100 >= 80 * a[0] ? "STRONG" : a[1] * 100 >= 50 * a[0] ? "SHAKY" : "WEAK";
        s.put("status", status);
        if (m != null) { s.put("lessonId", m.str("learn_lesson_id")); s.put("section", m.str("learn_section")); s.put("concept", m.str("concept_code")); }
        if (status.equals("WEAK") || status.equals("SHAKY")) weakSkills.add(s);
      }
    }
    // fix first: misconceptions shown more than once come first, then weak skills, then misconceptions shown once
    ArrayNode fix = out.putArray("fixFirst");
    List<ObjectNode> items = new ArrayList<>();
    if (!misc.isEmpty()) {
      for (var r : Db.query(c, "SELECT * FROM misconceptions WHERE code = ANY(?)", (Object) c.createArrayOf("text", misc.keySet().toArray()))) {
        int n = misc.get(r.str("code"));
        ObjectNode i = Json.obj().put("kind", "MISCONCEPTION").put("code", r.str("code")).put("title", r.str("title")).put("fix", r.str("fix"))
            .put("times", n).put("lessonId", r.str("learn_lesson_id")).put("section", r.str("learn_section")).put("skill", r.str("skill_code"))
            .put("priority", n >= 2 ? 0 : 2);
        ArrayNode qids = i.putArray("questionIds"); miscQuestions.get(r.str("code")).forEach(qids::add);
        items.add(i);
      }
    }
    for (ObjectNode s : weakSkills)
      items.add(Json.obj().put("kind", "SKILL").put("code", s.get("code").asText()).put("title", s.get("title").asText())
          .put("fix", "You answered " + s.get("correct").asInt() + " of " + s.get("answered").asInt() + " correctly. Re-read this part, then practise it until you get 4 in a row.")
          .put("lessonId", s.path("lessonId").asText(null)).put("section", s.path("section").asText(null)).put("skill", s.get("code").asText())
          .put("priority", s.get("status").asText().equals("WEAK") ? 1 : 3));
    items.sort(Comparator.comparingInt((ObjectNode i) -> i.get("priority").asInt()).thenComparing(i -> -i.path("times").asInt(0)));
    items.forEach(i -> { i.remove("priority"); fix.add(i); });
    out.put("summary", answered == 0 ? "No answers yet. Take the Find my gaps check for a chapter to get a diagnosis."
        : items.isEmpty() ? "No gaps found in what you have answered so far. Keep practising harder questions."
        : items.size() + (items.size() == 1 ? " thing" : " things") + " to fix, most important first.");
    return out;
  }

  /** Called when a practice answer is correct: the matching open error-notebook entries are marked fixed. */
  public static void resolve(Connection c, UUID user, String questionId) throws Exception {
    Db.update(c, "UPDATE error_notebook SET resolved_at = now() WHERE user_id = ? AND question_id = ? AND resolved_at IS NULL", user, questionId);
  }

  static String first(Object arr) throws Exception { String[] s = strings(arr); return s.length == 0 ? "" : s[0]; }
  static String[] strings(Object arr) throws Exception {
    if (arr == null) return new String[0];
    if (arr instanceof java.sql.Array a) return (String[]) a.getArray();
    if (arr instanceof String[] s) return s;
    return new String[0];
  }
}
