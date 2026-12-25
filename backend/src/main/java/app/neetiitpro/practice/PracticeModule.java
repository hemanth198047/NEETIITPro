package app.neetiitpro.practice;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

import app.neetiitpro.assessment.ScoringEngine;
import app.neetiitpro.content.ContentModule;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.util.*;

/** Topic practice with progressive hints, immediate feedback, distractor explanations and outcome tracking. */
@Controller
public final class PracticeModule {
  /** Practice feedback uses correctness only; exam marking schemes are never applied to practice. */
  public static final ScoringEngine.Scheme PRACTICE = ScoringEngine.Scheme.fromJson(Json.parse("""
      {"id":"practice-correctness-v1","rules":{
        "SINGLE":{"correct":"1","wrong":"0","unanswered":"0"},
        "NUMERIC":{"correct":"1","wrong":"0","unanswered":"0"},
        "MULTI":{"correct":"1","wrong":"0","unanswered":"0","partialPolicy":"PER_CORRECT_OPTION_IF_NO_WRONG","partialPerOption":"0.25"}}}"""));

  /** Joins visible questions: params (tenantId, demoEnabled). Alias qv = question_versions at the published version. */
  public static final String VISIBLE_QUESTIONS = """
      FROM content_items ci JOIN question_versions qv ON qv.question_id = ci.item_id AND qv.version = ci.published_version
      WHERE ci.item_type = 'QUESTION' AND""" + ContentModule.VISIBLE;

  private final Db db;
  private final IdentityModule id;
  public PracticeModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  /** Client-safe view of a question version: no answer key, hints, solution or distractor notes. */
  public static ObjectNode clientQuestion(Db.Row q) {
    ObjectNode n = Json.obj();
    n.put("id", q.str("question_id")); n.put("version", q.integer("version")); n.put("qtype", q.str("qtype"));
    n.put("stem", q.str("stem")); n.put("difficulty", q.integer("difficulty")); n.put("expectedTimeSec", q.integer("expected_time_sec"));
    if (q.containsKey("concept_code")) n.put("conceptCode", q.str("concept_code"));
    if (q.containsKey("subject")) n.put("subject", q.str("subject"));
    if (q.containsKey("academic_status")) n.put("academicStatus", q.str("academic_status"));
    ArrayNode opts = n.putArray("options");
    JsonNode o = q.json("options");
    if (o != null) o.forEach(x -> opts.addObject().put("id", x.get("id").asText()).put("text", x.get("text").asText()));
    JsonNode h = q.json("hints");
    n.put("hintCount", h == null ? 0 : h.size());
    if (q.containsKey("passage_id") && q.get("passage_id") != null) n.put("passageId", q.str("passage_id"));
    return n;
  }

  /**
   * Phase 9: shows a question in Hindi or Telugu only when a second person approved a translation of exactly this version;
   * otherwise it stays in English with a note. Option ids, the answer key and scoring never change.
   */
  public static ObjectNode localize(Connection c, ObjectNode q, String lang) throws Exception { return localize(c, q, lang, false); }

  /**
   * As above, and attaches the question's passage (ASM-07). With {@code bilingual} (CNT-09) a translated question also carries
   * its English text as {@code english: {stem, options}} so both can be shown side by side; an untranslated one is just English.
   */
  public static ObjectNode localize(Connection c, ObjectNode q, String lang, boolean bilingual) throws Exception {
    app.neetiitpro.content.PassageModule.attach(c, q, q.hasNonNull("passageId") ? q.get("passageId").asText() : null, lang, bilingual);
    if (lang == null || !(lang.equals("hi") || lang.equals("te"))) return q.put("language", "en");
    var t = Db.one(c, "SELECT stem, options FROM question_translations WHERE question_id = ? AND language = ? AND status = 'APPROVED' AND source_version = ?", q.get("id").asText(), lang, q.get("version").asInt());
    if (t.isEmpty()) return q.put("language", "en").put("translationNote", "There is no reviewed " + (lang.equals("hi") ? "Hindi" : "Telugu") + " translation of this question yet, so it is shown in English.");
    if (bilingual) { ObjectNode en = q.putObject("english"); en.put("stem", q.get("stem").asText()); en.set("options", q.get("options").deepCopy()); }
    q.put("stem", t.get().str("stem")); q.put("language", lang);
    JsonNode to = t.get().json("options");
    if (to != null) { Map<String, String> text = new HashMap<>(); to.forEach((x) -> text.put(x.get("id").asText(), x.get("text").asText()));
      for (JsonNode o : q.withArray("options")) if (text.containsKey(o.get("id").asText())) ((ObjectNode) o).put("text", text.get(o.get("id").asText())); }
    return q;
  }

  public static boolean inActiveAttempt(Connection c, UUID user, String questionId) throws Exception {
    return Db.one(c, """
        SELECT 1 FROM attempt_items ai JOIN test_attempts a ON a.id = ai.attempt_id
        WHERE a.user_id = ? AND a.status = 'IN_PROGRESS' AND ai.question_id = ?""", user, questionId).isPresent();
  }

  @GetMapping("/api/v1/practice/next")
  public Object next(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    String concept = ctx.query("concept"), subject = ctx.query("subject"), exclude = ctx.query("exclude"), skill = ctx.query("skill");
    boolean mistakes = "mistakes".equals(ctx.query("mode"));
    Set<String> excluded = new HashSet<>();
    if (exclude != null && !exclude.isBlank()) excluded.addAll(Arrays.asList(exclude.split(",")));
    return db.tx(c -> {
      List<Object> params = new ArrayList<>(List.of(p.userId(), p.userId(), p.tenantId(), p.demoContentEnabled()));
      String sql = """
          SELECT qv.*, ci.concept_code, ci.subject, ci.academic_status,
            (SELECT count(*) FROM practice_responses pr WHERE pr.user_id = ? AND pr.question_id = qv.question_id) AS seen,
            (SELECT bool_or(pr.is_correct) FROM practice_responses pr WHERE pr.user_id = ? AND pr.question_id = qv.question_id) AS ever_correct
          """ + VISIBLE_QUESTIONS;
      if (concept != null) { sql += " AND ci.concept_code = ?"; params.add(concept); }
      if (subject != null) { sql += " AND ci.subject = ?"; params.add(subject.toUpperCase()); }
      if (skill != null) { sql += " AND ? = ANY(qv.skills)"; params.add(skill); }
      if (mistakes) app.neetiitpro.planning.PlanningModule.syncNotebook(c, p);
      if (mistakes) { // redo my mistakes: questions with an open journal entry, oldest first, even if once answered correctly long ago
        sql += " AND EXISTS (SELECT 1 FROM error_notebook m WHERE m.user_id = ? AND m.question_id = qv.question_id AND m.resolved_at IS NULL)";
        params.add(p.userId());
        sql += " ORDER BY (SELECT min(m.created_at) FROM error_notebook m WHERE m.user_id = ? AND m.question_id = qv.question_id AND m.resolved_at IS NULL)";
        params.add(p.userId());
      } else sql += " ORDER BY qv.difficulty, qv.question_id";
      Db.Row pick = null; int remaining = 0;
      List<Db.Row> rows = Db.query(c, sql, params.toArray());
      // Priority: unseen (easy -> hard ladder), then previously wrong. Correctly answered questions are not repeated.
      for (int pass = 0; pass < 2 && pick == null; pass++) {
        for (var r : rows) {
          if (excluded.contains(r.str("question_id")) || (!mistakes && Boolean.TRUE.equals(r.get("ever_correct")))) continue;
          if (inActiveAttempt(c, p.userId(), r.str("question_id"))) continue;
          long seen = ((Number) r.get("seen")).longValue();
          if (mistakes || (pass == 0 && seen == 0) || pass == 1) { pick = r; break; }
        }
      }
      for (var r : rows) if (mistakes || !Boolean.TRUE.equals(r.get("ever_correct"))) remaining++;
      ObjectNode out = Json.obj();
      out.put("remainingNotYetCorrect", remaining);
      if (pick == null) {
        out.putNull("question");
        out.put("message", mistakes ? "No open mistakes left to redo. Well done."
            : "You have answered every available question here correctly. More reviewed questions will appear as the bank grows.");
      } else { ObjectNode cq = localize(c, clientQuestion(pick), ctx.query("lang"), "1".equals(ctx.query("bilingual"))); cq.put("previousYear", app.neetiitpro.learner.StudyToolsModule.pyqLabel(c, pick.str("question_id"))); out.set("question", cq); }
      return out;
    });
  }

  /** One named question (from a bookmark, the daily set, search or the previous-year list). Not while it is part of a test the learner is sitting. */
  @GetMapping("/api/v1/practice/questions/{id}")
  public Object one(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var q = visibleQuestion(c, p, ctx.param("id"));
      if (inActiveAttempt(c, p.userId(), q.str("question_id"))) throw ApiException.conflict("IN_ACTIVE_TEST", "This question is part of a test you are sitting. Finish the test first.");
      ObjectNode cq = localize(c, clientQuestion(q), ctx.query("lang"), "1".equals(ctx.query("bilingual"))); cq.put("previousYear", app.neetiitpro.learner.StudyToolsModule.pyqLabel(c, q.str("question_id")));
      ObjectNode out = Json.obj(); out.set("question", cq); return out;
    });
  }

  public static Db.Row visibleQuestion(Connection c, Principal p, String qid) throws Exception {
    return Db.one(c, "SELECT qv.*, ci.concept_code, ci.subject, ci.academic_status " + VISIBLE_QUESTIONS + " AND qv.question_id = ?",
        p.tenantId(), p.demoContentEnabled(), qid).orElseThrow(() -> ApiException.notFound("Question"));
  }

  @GetMapping("/api/v1/practice/questions/{id}/hints/{index}")
  public Object hint(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    int idx;
    try { idx = Integer.parseInt(ctx.param("index")); } catch (NumberFormatException e) { throw ApiException.badRequest("index must be a number"); }
    return db.tx(c -> {
      var q = visibleQuestion(c, p, ctx.param("id"));
      if (inActiveAttempt(c, p.userId(), q.str("question_id"))) throw ApiException.forbidden("Hints are unavailable while this question is part of your running test");
      JsonNode hints = q.json("hints");
      if (idx < 0 || idx >= hints.size()) throw ApiException.notFound("Hint");
      String lang = ctx.query("lang"), text = hints.get(idx).asText(), served = "en";
      if ("hi".equals(lang) || "te".equals(lang)) { // a reviewed translation of the published version only
        var t = Db.one(c, "SELECT hints FROM question_translations WHERE question_id = ? AND language = ? AND status = 'APPROVED' AND source_version = ?", q.str("question_id"), lang, q.integer("version"));
        if (t.isPresent() && t.get().json("hints").size() > idx) { text = t.get().json("hints").get(idx).asText(); served = lang; }
      }
      return Json.obj().put("index", idx).put("hint", text).put("total", hints.size()).put("language", served);
    });
  }

  @PostMapping("/api/v1/practice/answer")
  public Object answer(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    JsonNode b = ctx.body();
    String qid = b.path("questionId").asText("");
    UUID eventId = IdentityModule.parseUuid(b.path("clientEventId").asText(""));
    JsonNode answer = b.get("answer");
    String confidence = b.hasNonNull("confidence") ? b.get("confidence").asText() : null;
    if (confidence != null && !Set.of("LOW", "MEDIUM", "HIGH").contains(confidence)) throw ApiException.badRequest("confidence must be LOW, MEDIUM or HIGH");
    int hintsUsed = Math.max(0, b.path("hintsUsed").asInt(0));
    Integer timeMs = b.hasNonNull("timeMs") ? Math.max(0, b.get("timeMs").asInt()) : null;
    return db.tx(c -> {
      var prior = Db.one(c, "SELECT question_id FROM practice_responses WHERE user_id = ? AND client_event_id = ?", p.userId(), eventId);
      var q = visibleQuestion(c, p, prior.isPresent() ? prior.get().str("question_id") : qid);
      if (inActiveAttempt(c, p.userId(), q.str("question_id"))) throw ApiException.forbidden("This question is part of your running test. Finish the test first.");
      Set<String> optionIds = new HashSet<>();
      if (q.json("options") != null) q.json("options").forEach(o -> optionIds.add(o.get("id").asText()));
      ScoringEngine.validateShape(q.str("qtype"), optionIds, answer);
      ScoringEngine.Key key = ScoringEngine.Key.fromJson(q.str("qtype"), q.json("answer_key"));
      var s = ScoringEngine.score(key, answer, PRACTICE);
      boolean answered = s.outcome() != ScoringEngine.Outcome.UNANSWERED;
      var cls = OutcomeClassifier.classify(answered, answered ? s.outcome() == ScoringEngine.Outcome.CORRECT : null,
          s.outcome() == ScoringEngine.Outcome.PARTIAL, confidence, timeMs, q.integer("expected_time_sec"));
      if (prior.isEmpty()) { // idempotent: a retried request with the same clientEventId records nothing new
        Db.update(c, """
            INSERT INTO practice_responses(id, tenant_id, user_id, question_id, question_version, answer, is_correct, outcome, slow,
              confidence, hints_used, time_ms, client_event_id) VALUES (?,?,?,?,?,?::jsonb,?,?,?,?,?,?,?)""",
            UUID.randomUUID(), p.tenantId(), p.userId(), q.str("question_id"), q.integer("version"),
            answer == null ? Json.obj() : answer, answered ? s.outcome() == ScoringEngine.Outcome.CORRECT : null,
            cls.outcome().name(), cls.slow(), confidence, hintsUsed, timeMs, eventId);
        if (answered && s.outcome() == ScoringEngine.Outcome.CORRECT) app.neetiitpro.learner.DiagnosisModule.resolve(c, p.userId(), q.str("question_id"));
      }
      ObjectNode out = Json.obj();
      out.put("outcome", cls.outcome().name()); out.put("slow", cls.slow()); out.put("idempotentReplay", prior.isPresent());
      out.set("answerKey", q.json("answer_key"));
      out.put("solution", q.str("solution"));
      ArrayNode fb = out.putArray("optionFeedback");
      if (q.json("options") != null) q.json("options").forEach(o -> {
        ObjectNode f = fb.addObject(); f.put("id", o.get("id").asText()); f.put("text", o.get("text").asText());
        f.put("isCorrect", key.correctOptions().contains(o.get("id").asText()));
        if (o.hasNonNull("whyWrong")) f.put("explanation", o.get("whyWrong").asText());
      });
      // the concept builder (learn-*) explains from scratch, so it is offered before the chapter notes
      Db.one(c, "SELECT ci.item_id, lv.title FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version WHERE ci.item_type = 'LESSON' AND ci.concept_code = ? AND" + ContentModule.VISIBLE + " ORDER BY (ci.item_id LIKE 'learn-%') DESC, ci.item_id LIMIT 1",
          q.str("concept_code"), p.tenantId(), p.demoContentEnabled()).ifPresent(l -> out.putObject("relatedLesson").put("id", l.str("item_id")).put("title", l.str("title")));
      // a wrong choice that matches a known misconception gets the belief named, the correct idea, and the exact section to re-learn
      if (answered && s.outcome() != ScoringEngine.Outcome.CORRECT && answer != null && q.json("options") != null) {
        Set<String> chosen = new HashSet<>(); answer.path("selected").forEach(x -> chosen.add(x.asText()));
        ArrayNode mis = out.putArray("misconceptions"); Set<String> seen = new HashSet<>();
        for (JsonNode o : q.json("options")) {
          String code = o.path("misconception").asText("");
          if (!chosen.contains(o.path("id").asText()) || code.isEmpty() || !seen.add(code)) continue;
          Db.one(c, "SELECT code, title, fix, learn_lesson_id, learn_section FROM misconceptions WHERE code = ?", code).ifPresent(m -> {
            ObjectNode n = mis.addObject().put("code", m.str("code")).put("title", m.str("title")).put("fix", m.str("fix"));
            if (m.str("learn_lesson_id") != null) n.put("lessonId", m.str("learn_lesson_id")).put("section", m.str("learn_section"));
          });
        }
      }
      // the skill this question tests, with its section, so "re-learn this idea" opens the right place
      String firstSkill = null;
      if (q.get("skills") instanceof java.sql.Array arr) { Object[] v = (Object[]) arr.getArray(); if (v.length > 0) firstSkill = String.valueOf(v[0]); }
      if (firstSkill != null) Db.one(c, "SELECT code, title, learn_lesson_id, learn_section FROM skills WHERE code = ?", firstSkill).ifPresent(k -> {
        ObjectNode n = out.putObject("skill").put("code", k.str("code")).put("title", k.str("title"));
        if (k.str("learn_lesson_id") != null) n.put("lessonId", k.str("learn_lesson_id")).put("section", k.str("learn_section"));
      });
      return out;
    });
  }
}
