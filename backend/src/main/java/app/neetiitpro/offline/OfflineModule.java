package app.neetiitpro.offline;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

import app.neetiitpro.content.ContentModule;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import app.neetiitpro.practice.OutcomeClassifier;
import app.neetiitpro.practice.PracticeModule;
import app.neetiitpro.assessment.ScoringEngine;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.sql.Savepoint;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Offline reading and practice. Policy (see docs/OFFLINE.md): a signed-in student may keep lessons and practice questions on a device
 * for a bounded period; exams never work offline; the server scores every offline answer itself and never trusts client-reported correctness.
 */
@Controller
public final class OfflineModule {
  public static final int VALID_DAYS = 14;
  static final int MAX_EVENTS = 200;
  static final Duration MAX_AGE = Duration.ofDays(30);
  static final Map<String, Integer> RANK = Map.of("OPENED", 1, "READ", 2, "RECALL_CHECKED", 3);

  private final Db db;
  private final IdentityModule id;

  public OfflineModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  // ------------------------------------------------------------------ manifest and items (resumable: fetch only what is missing or changed)
  private ObjectNode questionSet(Connection c, Principal p, String concept) throws Exception {
    ArrayNode qs = Json.arr();
    for (var q : Db.query(c, "SELECT qv.*, ci.concept_code, ci.subject " + PracticeModule.VISIBLE_QUESTIONS + " AND ci.concept_code = ? ORDER BY qv.question_id", p.tenantId(), p.demoContentEnabled(), concept)) {
      ObjectNode n = qs.addObject(); n.put("id", q.str("question_id")); n.put("version", q.integer("version")); n.put("qtype", q.str("qtype")); n.put("stem", q.str("stem"));
      if (q.json("options") != null) n.set("options", q.json("options"));
      n.set("answerKey", q.json("answer_key")); n.set("hints", q.json("hints")); n.put("solution", q.str("solution")); n.put("difficulty", q.integer("difficulty")); n.put("expectedTimeSec", q.integer("expected_time_sec"));
      n.put("conceptCode", concept); n.put("subject", q.str("subject"));
    }
    return Json.obj().put("conceptCode", concept).put("practiceOnly", true).set("questions", qs);
  }

  @GetMapping("/api/v1/offline/manifest")
  public Object manifest(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    ctx.revalidate();
    boolean lite = "1".equals(ctx.query("lite"));
    return db.tx(c -> {
      app.neetiitpro.billing.Entitlements.require(c, p, "OFFLINE");
      ArrayNode items = Json.arr();
      for (var l : Db.query(c, "SELECT ci.item_id FROM content_items ci WHERE ci.item_type = 'LESSON' AND" + ContentModule.VISIBLE + " ORDER BY ci.item_id", p.tenantId(), p.demoContentEnabled())) {
        ObjectNode it = ContentModule.offlineLesson(c, p, l.str("item_id"), lite); String j = Json.write(it);
        items.addObject().put("type", "LESSON").put("id", l.str("item_id")).put("version", it.get("version").asInt()).put("bytes", j.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).put("sha256", Migrator.sha256(j));
      }
      for (var k : Db.query(c, "SELECT DISTINCT ci.concept_code " + PracticeModule.VISIBLE_QUESTIONS + " ORDER BY 1", p.tenantId(), p.demoContentEnabled())) {
        ObjectNode qs = questionSet(c, p, k.str("concept_code")); String j = Json.write(qs);
        items.addObject().put("type", "QUESTIONS").put("id", k.str("concept_code")).put("count", qs.get("questions").size()).put("bytes", j.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).put("sha256", Migrator.sha256(j));
      }
      ObjectNode out = Json.obj(); Instant now = Instant.now();
      out.put("generatedAt", now.toString()); out.put("validUntil", now.plus(Duration.ofDays(VALID_DAYS)).toString()); out.put("lite", lite); out.set("items", items);
      out.put("policy", "Keep these on your device for up to " + VALID_DAYS + " days, then refresh. Offline practice answers are checked by the server when you reconnect. Tests cannot be taken offline. Questions you download include their answers so practice works without a connection.");
      return out;
    });
  }

  @GetMapping("/api/v1/offline/items/{type}/{id}")
  public Object item(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    ctx.revalidate();
    String type = ctx.param("type").toUpperCase(); boolean lite = "1".equals(ctx.query("lite"));
    return db.tx(c -> {
      app.neetiitpro.billing.Entitlements.require(c, p, "OFFLINE");
      if (type.equals("LESSON")) return ContentModule.offlineLesson(c, p, ctx.param("id"), lite);
      if (type.equals("QUESTIONS")) {
        ObjectNode qs = questionSet(c, p, ctx.param("id"));
        if (qs.get("questions").isEmpty()) throw ApiException.notFound("Question set");
        return qs;
      }
      throw ApiException.notFound("Item type");
    });
  }

  // ------------------------------------------------------------------ sync (conflict rules in docs/OFFLINE.md)
  @PostMapping("/api/v1/offline/sync")
  public Object sync(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    JsonNode events = ctx.body().path("events");
    if (!events.isArray()) throw ApiException.badRequest("events must be an array");
    if (events.size() > MAX_EVENTS) throw ApiException.badRequest("At most " + MAX_EVENTS + " events per request; send the rest in another request");
    return db.tx(c -> {
      ArrayNode results = Json.arr(); int applied = 0, dup = 0, rejected = 0; Instant now = Instant.now();
      for (JsonNode e : events) {
        ObjectNode r = results.addObject();
        r.put("clientEventId", e.path("clientEventId").asText(null)); r.put("type", e.path("type").asText(""));
        Savepoint sp = c.setSavepoint(); // one bad event must not discard the good ones
        try {
          String st = switch (e.path("type").asText("")) {
            case "PRACTICE_ANSWER" -> practiceAnswer(c, p, e, r, now);
            case "LESSON_PROGRESS" -> lessonProgress(c, p, e, r, now);
            default -> throw ApiException.badRequest("Unknown event type");
          };
          c.releaseSavepoint(sp); r.put("status", st);
          if (st.equals("APPLIED")) applied++; else dup++;
        } catch (ApiException | IllegalArgumentException ex) {
          c.rollback(sp); r.put("status", "REJECTED"); r.put("reason", ex.getMessage()); rejected++;
        }
      }
      Db.audit(c, p.tenantId(), p.userId(), "offline.sync", "USER", p.userId().toString(), Json.obj().put("events", events.size()).put("applied", applied).put("duplicates", dup).put("rejected", rejected));
      return Json.obj().put("applied", applied).put("duplicates", dup).put("rejected", rejected).set("results", results);
    });
  }

  private static Instant clamp(JsonNode e, String field, Instant now) {
    Instant t;
    try { t = e.hasNonNull(field) ? Instant.parse(e.get(field).asText()) : now; } catch (Exception ex) { throw ApiException.badRequest(field + " must be an ISO-8601 instant"); }
    if (Duration.between(t, now).compareTo(MAX_AGE) > 0) throw ApiException.badRequest("This event is more than 30 days old; refresh your downloads and answer again");
    return t.isAfter(now.plus(Duration.ofMinutes(5))) ? now : t; // a wrong device clock cannot place evidence in the future
  }

  private String practiceAnswer(Connection c, Principal p, JsonNode e, ObjectNode r, Instant now) throws Exception {
    UUID eventId; try { eventId = UUID.fromString(e.path("clientEventId").asText("")); } catch (IllegalArgumentException ex) { throw ApiException.badRequest("clientEventId must be a UUID"); }
    if (Db.one(c, "SELECT 1 FROM practice_responses WHERE user_id = ? AND client_event_id = ?", p.userId(), eventId).isPresent()) return "DUPLICATE";
    String qid = e.path("questionId").asText(""); int ver = e.path("questionVersion").asInt(-1);
    Instant at = clamp(e, "answeredAt", now);
    String confidence = e.hasNonNull("confidence") ? e.get("confidence").asText() : null;
    if (confidence != null && !Set.of("LOW", "MEDIUM", "HIGH").contains(confidence)) throw ApiException.badRequest("confidence must be LOW, MEDIUM or HIGH");
    Integer timeMs = e.hasNonNull("timeMs") ? Math.max(0, e.get("timeMs").asInt()) : null; int hints = Math.max(0, e.path("hintsUsed").asInt(0));
    // score against the version the student actually saw, but only if that version was really published (no oracle for unpublished keys)
    var q = Db.one(c, "SELECT qv.*, ci.concept_code, ci.published_version FROM content_items ci JOIN question_versions qv ON qv.question_id = ci.item_id AND qv.version = ? WHERE ci.item_type = 'QUESTION' AND ci.item_id = ? AND" + ContentModule.VISIBLE,
        ver, qid, p.tenantId(), p.demoContentEnabled()).orElseThrow(() -> ApiException.badRequest("That question is no longer available. Refresh your downloads."));
    boolean wasPublished = ver == q.integer("published_version") || Db.one(c, "SELECT 1 FROM workflow_events WHERE item_type = 'QUESTION' AND item_id = ? AND version = ? AND to_state = 'PUBLISHED'", qid, ver).isPresent();
    if (!wasPublished) throw ApiException.badRequest("That version of the question was never published");
    if (PracticeModule.inActiveAttempt(c, p.userId(), qid)) throw ApiException.forbidden("This question is part of a running test, so the answer was not recorded");
    JsonNode answer = e.get("answer");
    Set<String> optionIds = new HashSet<>(); if (q.json("options") != null) q.json("options").forEach(o -> optionIds.add(o.get("id").asText()));
    ScoringEngine.validateShape(q.str("qtype"), optionIds, answer);
    var s = ScoringEngine.score(ScoringEngine.Key.fromJson(q.str("qtype"), q.json("answer_key")), answer, PracticeModule.PRACTICE);
    boolean answered = s.outcome() != ScoringEngine.Outcome.UNANSWERED;
    var cls = OutcomeClassifier.classify(answered, answered ? s.outcome() == ScoringEngine.Outcome.CORRECT : null, s.outcome() == ScoringEngine.Outcome.PARTIAL, confidence, timeMs, q.integer("expected_time_sec"));
    Db.update(c, "INSERT INTO practice_responses(id, tenant_id, user_id, question_id, question_version, answer, is_correct, outcome, slow, confidence, hints_used, time_ms, client_event_id, created_at, source) VALUES (?,?,?,?,?,?::jsonb,?,?,?,?,?,?,?,?,'OFFLINE')",
        UUID.randomUUID(), p.tenantId(), p.userId(), qid, ver, answer == null ? Json.obj() : answer, answered ? s.outcome() == ScoringEngine.Outcome.CORRECT : null, cls.outcome().name(), cls.slow(), confidence, hints, timeMs, eventId, java.sql.Timestamp.from(at));
    r.put("outcome", cls.outcome().name()); r.put("versionDrift", ver != q.integer("published_version"));
    if (ver != q.integer("published_version")) r.put("note", "This question was updated after you downloaded it. Your answer was checked against the version you saw.");
    return "APPLIED";
  }

  /** Monotonic merge: a status never goes backwards, so two devices can never undo each other's progress. Recall checks only count when done online. */
  private String lessonProgress(Connection c, Principal p, JsonNode e, ObjectNode r, Instant now) throws Exception {
    String lessonId = e.path("lessonId").asText(""), status = e.path("status").asText("");
    if (!status.equals("OPENED") && !status.equals("READ")) throw ApiException.badRequest("Only OPENED and READ can be synced; recall checks count only when done online");
    Instant at = clamp(e, "at", now);
    var lesson = ContentModule.visibleLesson(c, p, lessonId); // 404 -> rejected if the lesson is not visible to this student
    Integer rating = e.hasNonNull("selfRating") ? e.get("selfRating").asInt() : null;
    if (rating != null && (rating < 1 || rating > 5)) throw ApiException.badRequest("selfRating must be 1-5");
    var cur = Db.one(c, "SELECT status, updated_at FROM lesson_progress WHERE user_id = ? AND lesson_id = ?", p.userId(), lessonId);
    if (cur.isEmpty()) {
      Db.update(c, "INSERT INTO lesson_progress(user_id, lesson_id, lesson_version, status, self_rating, updated_at) VALUES (?,?,?,?,?,?)", p.userId(), lessonId, lesson.integer("published_version"), status, rating, java.sql.Timestamp.from(at));
      return "APPLIED";
    }
    boolean higher = RANK.get(status) > RANK.get(cur.get().str("status"));
    boolean newerRating = rating != null && at.isAfter(cur.get().instant("updated_at"));
    if (!higher && !newerRating) { r.put("note", "Already at least this far on another device."); return "DUPLICATE"; }
    Db.update(c, "UPDATE lesson_progress SET status = ?, self_rating = COALESCE(?, self_rating), updated_at = greatest(updated_at, ?) WHERE user_id = ? AND lesson_id = ?",
        higher ? status : cur.get().str("status"), newerRating ? rating : null, java.sql.Timestamp.from(at), p.userId(), lessonId);
    return "APPLIED";
  }
}
