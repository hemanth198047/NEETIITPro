package app.neetiitpro.progress;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import app.neetiitpro.content.ContentModule;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import app.neetiitpro.practice.PracticeModule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;

/** Mastery (rules v1), remediation plans, dashboard and the parent-facing summary. */
@Controller
public final class ProgressModule {
  public static final String REMEDIATION_VERSION = "remediation-rules-v1";
  private final Db db;
  private final IdentityModule id;
  public ProgressModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  @GetMapping("/api/v1/progress/mastery")
  public Object mastery(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> Json.obj().set("concepts", masteryJson(c, p.userId())));
  }


  // ---------------------------------------------------------------- mastery
  public static Map<String, List<MasteryRules.Evidence>> evidence(Connection c, UUID user) throws Exception {
    Map<String, List<MasteryRules.Evidence>> m = new TreeMap<>();
    for (var r : Db.query(c, """
        SELECT pr.question_id, pr.is_correct, pr.hints_used, pr.confidence, pr.created_at, ci.concept_code
        FROM practice_responses pr JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = pr.question_id
        WHERE pr.user_id = ? AND pr.is_correct IS NOT NULL""", user))
      m.computeIfAbsent(r.str("concept_code"), k -> new ArrayList<>()).add(new MasteryRules.Evidence(r.str("question_id"), r.bool("is_correct"),
          r.integer("hints_used"), r.str("confidence"), r.instant("created_at"), "PRACTICE"));
    for (var a : Db.query(c, "SELECT * FROM test_attempts WHERE user_id = ? AND status <> 'IN_PROGRESS'", user)) {
      // while solutions are withheld, per-question correctness must not leak into concept-level mastery either
      if (!app.neetiitpro.assessment.AssessmentModule.releaseInfo(c, a).released()) continue;
      for (JsonNode it : a.json("result").get("items")) {
        String o = it.get("outcome").asText();
        if (o.equals("UNANSWERED")) continue;
        m.computeIfAbsent(it.get("conceptCode").asText(), k -> new ArrayList<>()).add(new MasteryRules.Evidence(it.get("questionId").asText(),
            o.equals("CORRECT"), 0, null, a.instant("submitted_at"), "TEST"));
      }
    }
    return m;
  }

  static ArrayNode masteryJson(Connection c, UUID user) throws Exception {
    ArrayNode arr = Json.arr();
    Instant now = Instant.now();
    for (var e : evidence(c, user).entrySet()) {
      var a = MasteryRules.assess(e.getValue(), now);
      ObjectNode n = arr.addObject();
      n.put("conceptCode", e.getKey());
      Db.one(c, "SELECT title, subject FROM concepts WHERE code = ?", e.getKey()).ifPresent(r -> { n.put("title", r.str("title")); n.put("subject", r.str("subject")); });
      n.put("state", a.state().name()); n.put("distinctQuestions", a.distinctQuestions()); n.put("repeatsIgnored", a.repeatsIgnored());
      n.put("weightedScore", round(a.weightedScore())); n.put("rawAccuracy", round(a.rawAccuracy()));
      n.put("ci95Low", round(a.ciLow())); n.put("ci95High", round(a.ciHigh()));
      n.put("explanation", a.explanation()); n.put("algorithmVersion", a.version());
    }
    return arr;
  }

  private static double round(double d) { return Math.round(d * 1000) / 1000.0; }

  // ---------------------------------------------------------------- remediation
  @GetMapping("/api/v1/attempts/{id}/remediation")
  public Object remediation(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    UUID aid = IdentityModule.parseUuid(ctx.param("id"));
    return db.tx(c -> {
      var a = Db.one(c, "SELECT * FROM test_attempts WHERE id = ? AND user_id = ?", aid, p.userId()).orElseThrow(() -> ApiException.notFound("Attempt"));
      if (a.str("status").equals("IN_PROGRESS")) throw ApiException.conflict("ATTEMPT_OPEN", "Remediation is available after the test is submitted.");
      var rel = app.neetiitpro.assessment.AssessmentModule.releaseInfo(c, a);
      if (!rel.released()) throw ApiException.conflict("SOLUTIONS_WITHHELD", "Your repair plan unlocks when solutions are released" + (rel.at() == null ? "." : " at " + rel.at() + "."));
      Set<String> inAttempt = new HashSet<>();
      Map<String, BigDecimal> lost = new LinkedHashMap<>();
      Map<String, List<String>> outcomes = new HashMap<>();
      for (JsonNode it : a.json("result").get("items")) {
        inAttempt.add(it.get("questionId").asText());
        if (it.get("outcome").asText().equals("CORRECT")) continue;
        String concept = it.get("conceptCode").asText();
        BigDecimal l = new BigDecimal(it.get("max").asText()).subtract(new BigDecimal(it.get("marks").asText()));
        lost.merge(concept, l, BigDecimal::add);
        outcomes.computeIfAbsent(concept, k -> new ArrayList<>()).add(it.get("outcome").asText());
      }
      var masteryByConcept = new HashMap<String, MasteryRules.Assessment>();
      evidence(c, p.userId()).forEach((k, v) -> masteryByConcept.put(k, MasteryRules.assess(v, Instant.now())));
      List<Map.Entry<String, BigDecimal>> order = new ArrayList<>(lost.entrySet());
      order.sort((x, y) -> y.getValue().compareTo(x.getValue()));
      ArrayNode steps = Json.arr();
      int priority = 0;
      for (var e : order) {
        String concept = e.getKey();
        ObjectNode s = steps.addObject();
        s.put("priority", ++priority); s.put("conceptCode", concept); s.put("marksLost", e.getValue().toPlainString());
        Db.one(c, "SELECT title, subject FROM concepts WHERE code = ?", concept).ifPresent(r -> { s.put("conceptTitle", r.str("title")); s.put("subject", r.str("subject")); });
        var outs = outcomes.get(concept);
        s.set("outcomes", Json.M.valueToTree(outs));
        Db.one(c, "SELECT ci.item_id, lv.title FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version WHERE ci.item_type='LESSON' AND ci.concept_code = ? AND" + ContentModule.VISIBLE + " LIMIT 1",
            concept, p.tenantId(), p.demoContentEnabled()).ifPresent(l -> s.putObject("lesson").put("id", l.str("item_id")).put("title", l.str("title")));
        ArrayNode fresh = s.putArray("freshPracticeQuestionIds");
        for (var q : Db.query(c, "SELECT qv.question_id " + PracticeModule.VISIBLE_QUESTIONS + """
             AND ci.concept_code = ? AND NOT EXISTS (SELECT 1 FROM practice_responses pr WHERE pr.user_id = ? AND pr.question_id = qv.question_id AND pr.is_correct)
            ORDER BY qv.difficulty, qv.question_id""", p.tenantId(), p.demoContentEnabled(), concept, p.userId())) {
          if (inAttempt.contains(q.str("question_id"))) continue; // re-test with fresh, equivalent questions, not the same ones
          if (fresh.size() < 3) fresh.add(q.str("question_id"));
        }
        var m = masteryByConcept.get(concept);
        if (m != null) s.put("masteryState", m.state().name());
        String why = outs.contains("UNANSWERED") && outs.stream().allMatch("UNANSWERED"::equals)
            ? "You skipped these. Re-read the lesson, then try the fresh questions untimed."
            : "Marks were lost here. Re-read the lesson's worked examples and common mistakes, then answer fresh questions.";
        s.put("why", why);
        if (fresh.isEmpty()) s.put("note", "No unseen questions remain for this concept in the current bank.");
      }
      ObjectNode out = Json.obj();
      out.put("attemptId", aid.toString()); out.put("algorithmVersion", REMEDIATION_VERSION);
      out.put("method", "Concepts ordered by marks lost in this attempt; each step links the concept lesson and up to 3 questions you have not yet answered correctly and that were not in this test.");
      out.set("steps", steps);
      if (steps.isEmpty()) out.put("message", "Every question was correct. Try fresh questions or a harder set next.");
      return out;
    });
  }

  // ---------------------------------------------------------------- dashboard
  @GetMapping("/api/v1/dashboard")
  public Object dashboard(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      ObjectNode n = Json.obj();
      Db.one(c, """
          SELECT lp.lesson_id, lv.title FROM lesson_progress lp
          JOIN content_items ci ON ci.item_type = 'LESSON' AND ci.item_id = lp.lesson_id
          JOIN lesson_versions lv ON lv.lesson_id = lp.lesson_id AND lv.version = ci.published_version
          WHERE lp.user_id = ? AND lp.status = 'OPENED' AND""" + ContentModule.VISIBLE + " ORDER BY lp.updated_at DESC LIMIT 1",
          p.userId(), p.tenantId(), p.demoContentEnabled())
          .ifPresent(r -> n.putObject("continueLearning").put("lessonId", r.str("lesson_id")).put("title", r.str("title")));
      ArrayNode subjects = n.putArray("subjects");
      for (var r : Db.query(c, """
          SELECT ci.subject, count(*) AS lessons,
                 count(lp.lesson_id) FILTER (WHERE lp.status IN ('READ','RECALL_CHECKED')) AS read,
                 count(lp.lesson_id) FILTER (WHERE lp.status = 'RECALL_CHECKED' AND lp.recall_correct) AS recall_ok
          FROM content_items ci LEFT JOIN lesson_progress lp ON lp.lesson_id = ci.item_id AND lp.user_id = ?
          WHERE ci.item_type = 'LESSON' AND""" + ContentModule.VISIBLE + " GROUP BY ci.subject ORDER BY ci.subject",
          p.userId(), p.tenantId(), p.demoContentEnabled())) {
        subjects.addObject().put("subject", r.str("subject")).put("lessons", ((Number) r.get("lessons")).intValue())
            .put("lessonsRead", ((Number) r.get("read")).intValue()).put("recallChecksPassed", ((Number) r.get("recall_ok")).intValue());
      }
      n.set("mastery", masteryJson(c, p.userId()));
      ArrayNode recent = n.putArray("recentAttempts");
      for (var a : Db.query(c, "SELECT a.id, a.status, a.score, a.max_score, a.submitted_at, t.title FROM test_attempts a JOIN tests t ON t.id = a.test_id WHERE a.user_id = ? ORDER BY a.started_at DESC LIMIT 3", p.userId())) {
        recent.addObject().put("id", a.str("id")).put("title", a.str("title")).put("status", a.str("status"))
            .put("score", a.str("score")).put("maxScore", a.str("max_score"));
      }
      n.put("pendingParentRequests", ((Number) Db.one(c, "SELECT count(*) AS n FROM parent_links WHERE student_id = ? AND status = 'PENDING'", p.userId()).orElseThrow().get("n")).intValue());
      n.put("note", "Reading a lesson never counts as mastery. Mastery comes only from answering fresh questions.");
      return n;
    });
  }

  // ---------------------------------------------------------------- parent summary (no private notes, no individual answers)
  public ObjectNode childSummary(UUID studentId) {
    return db.tx(c -> {
      ObjectNode n = Json.obj();
      var u = Db.one(c, "SELECT display_name FROM users WHERE id = ?", studentId).orElseThrow();
      n.put("studentName", u.str("display_name"));
      ArrayNode lessons = n.putArray("lessonProgressBySubject");
      for (var r : Db.query(c, """
          SELECT ci.subject, count(*) FILTER (WHERE lp.status IN ('READ','RECALL_CHECKED')) AS read, count(*) AS touched
          FROM lesson_progress lp JOIN content_items ci ON ci.item_type='LESSON' AND ci.item_id = lp.lesson_id WHERE lp.user_id = ? GROUP BY ci.subject""", studentId))
        lessons.addObject().put("subject", r.str("subject")).put("lessonsRead", ((Number) r.get("read")).intValue()).put("lessonsOpened", ((Number) r.get("touched")).intValue());
      var pr = Db.one(c, "SELECT count(*) AS answered, count(*) FILTER (WHERE is_correct) AS correct FROM practice_responses WHERE user_id = ? AND is_correct IS NOT NULL", studentId).orElseThrow();
      n.putObject("practice").put("answered", ((Number) pr.get("answered")).intValue()).put("correct", ((Number) pr.get("correct")).intValue());
      ArrayNode tests = n.putArray("tests");
      for (var a : Db.query(c, "SELECT t.title, a.score, a.max_score, a.submitted_at FROM test_attempts a JOIN tests t ON t.id = a.test_id WHERE a.user_id = ? AND a.status <> 'IN_PROGRESS' ORDER BY a.submitted_at DESC LIMIT 10", studentId))
        tests.addObject().put("title", a.str("title")).put("score", a.str("score")).put("maxScore", a.str("max_score")).put("submittedAt", a.instant("submitted_at").toString());
      ArrayNode areas = n.putArray("focusAreas");
      for (JsonNode m : masteryJson(c, studentId)) {
        String st = m.get("state").asText();
        if (st.equals("NEEDS_REPAIR") || st.equals("DEVELOPING") || st.equals("REVIEW_DUE"))
          areas.addObject().put("concept", m.path("title").asText(m.get("conceptCode").asText())).put("state", st).put("explanation", m.get("explanation").asText());
      }
      n.put("guidance", "Supportive summary only. Encourage steady routines and rest; avoid comparisons with other students. Individual answers and private notes are not shared.");
      return n;
    });
  }
}
