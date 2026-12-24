package app.neetiitpro.assessment;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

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
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Timed tests: pinned question & scheme versions at start, server-authoritative deadline, autosave with
 * client sequence ordering, atomic idempotent finalisation, and an expiry sweeper.
 */
@Controller
public final class AssessmentModule {
  public static final String ENGINE_VERSION = "scoring-engine-v1";
  static final Duration GRACE = Duration.ofSeconds(2); // network grace for in-flight autosaves only

  private final Db db;
  private final IdentityModule id;
  private ScheduledExecutorService sweeper;

  public AssessmentModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  public void startSweeper() {
    sweeper = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "attempt-sweeper"); t.setDaemon(true); return t; });
    sweeper.scheduleWithFixedDelay(() -> {
      try { int n = sweepExpired(); if (n > 0) Log.info("attempts.auto_submitted", "count", n); }
      catch (Exception e) { Log.error("attempts.sweep_failed", "error", e.toString()); }
    }, 5, 15, TimeUnit.SECONDS);
  }
  public void stopSweeper() { if (sweeper != null) sweeper.shutdownNow(); }

  public int sweepExpired() {
    return db.tx(c -> {
      int n = 0;
      for (var r : Db.query(c, "SELECT * FROM test_attempts WHERE status = 'IN_PROGRESS' AND deadline_at < ? FOR UPDATE SKIP LOCKED", Instant.now().minus(GRACE))) {
        finalizeAttempt(c, r, "AUTO_SUBMITTED"); n++;
      }
      return n;
    });
  }

  // ------------------------------------------------------------------ endpoints
  @GetMapping("/api/v1/tests")
  public Object listTests(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var t : Db.query(c, "SELECT * FROM tests WHERE (tenant_id IS NULL OR tenant_id = ?) AND (NOT demo OR ?) AND (NOT assigned_only OR EXISTS (SELECT 1 FROM test_assignments ta WHERE ta.test_id = tests.id AND ta.tenant_id = ? AND " + AssignmentModule.visibleTo("ta") + ")) ORDER BY title", p.tenantId(), p.demoContentEnabled(), p.tenantId(), p.userId())) {
        ObjectNode n = arr.addObject();
        n.put("id", t.str("id")); n.put("title", t.str("title")); n.put("label", t.str("label"));
        n.put("durationSec", t.integer("duration_sec")); n.put("questionCount", t.json("question_ids").size());
        n.put("examProfileId", t.str("exam_profile_id")); n.put("demo", t.bool("demo"));
        n.put("schemeLabel", t.json("scheme").path("label").asText());
        var asg = Db.one(c, "SELECT * FROM test_assignments ta WHERE ta.tenant_id = ? AND ta.test_id = ? AND " + AssignmentModule.visibleTo("ta") + " ORDER BY ta.closes_at DESC LIMIT 1", p.tenantId(), t.str("id"), p.userId());
        asg.ifPresent(g -> {
          Instant now = Instant.now();
          n.putObject("assignment").put("opensAt", g.instant("opens_at").toString()).put("closesAt", g.instant("closes_at").toString())
              .put("state", now.isBefore(g.instant("opens_at")) ? "UPCOMING" : now.isBefore(g.instant("closes_at")) ? "OPEN" : "CLOSED").put("solutionRelease", g.str("solution_release"));
        });
        n.put("assignedOnly", t.bool("assigned_only"));
        ArrayNode atts = n.putArray("attempts");
        for (var a : Db.query(c, "SELECT id, status, score, max_score, started_at, deadline_at FROM test_attempts WHERE user_id = ? AND test_id = ? ORDER BY started_at DESC LIMIT 5", p.userId(), t.str("id"))) {
          ObjectNode an = atts.addObject();
          an.put("id", a.str("id")); an.put("status", a.str("status")); an.put("startedAt", a.instant("started_at").toString());
          an.put("score", a.str("score")); an.put("maxScore", a.str("max_score"));
        }
      }
      return Json.obj().set("tests", arr);
    });
  }

  @PostMapping("/api/v1/tests/{id}/attempts")
  public Object start(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    String testId = ctx.param("id");
    String lang = ctx.body().path("language").asText("en"); boolean bilingual = ctx.body().path("bilingual").asBoolean(false);
    if (!lang.matches("en|hi|te")) throw ApiException.badRequest("language must be en, hi or te");
    for (int attempt = 0; ; attempt++) {
      try {
        return db.tx(c -> {
          var t = Db.one(c, "SELECT * FROM tests WHERE id = ? AND (tenant_id IS NULL OR tenant_id = ?) AND (NOT demo OR ?)", testId, p.tenantId(), p.demoContentEnabled())
              .orElseThrow(() -> ApiException.notFound("Test"));
          var existing = Db.one(c, "SELECT * FROM test_attempts WHERE user_id = ? AND test_id = ? AND status = 'IN_PROGRESS' FOR UPDATE", p.userId(), testId);
          if (existing.isPresent()) {
            if (Instant.now().isAfter(existing.get().instant("deadline_at").plus(GRACE))) finalizeAttempt(c, existing.get(), "AUTO_SUBMITTED");
            else { ctx.status(200); return view(c, existing.get().uuid("id"), p, null, bilingual); } // resume
          }
          PairModule.checkOrder(c, p, testId); // JEE Advanced: paper 2 only after paper 1 has been submitted
          UUID aid = UUID.randomUUID();
          Instant now = Instant.now();
          UUID asgId = null; Instant hardStop = null;
          var open = Db.one(c, "SELECT * FROM test_assignments ta WHERE ta.tenant_id = ? AND ta.test_id = ? AND ta.opens_at <= ? AND ta.closes_at > ? AND " + AssignmentModule.visibleTo("ta") + " ORDER BY ta.closes_at LIMIT 1", p.tenantId(), testId, now, now, p.userId());
          if (open.isPresent()) {
            asgId = open.get().uuid("id"); hardStop = open.get().instant("closes_at");
            if (Db.one(c, "SELECT 1 FROM test_attempts WHERE assignment_id = ? AND user_id = ?", asgId, p.userId()).isPresent())
              throw ApiException.conflict("ALREADY_ATTEMPTED", "You have already taken this assigned test. Assigned tests allow one attempt.");
            if (hardStop.isBefore(now.plusSeconds(60))) throw ApiException.conflict("NOT_OPEN", "This test's window closes in less than a minute, so it can't be started.");
          } else if (t.bool("assigned_only")) {
            var next = Db.one(c, "SELECT ta.opens_at FROM test_assignments ta WHERE ta.tenant_id = ? AND ta.test_id = ? AND ta.opens_at > ? AND " + AssignmentModule.visibleTo("ta") + " ORDER BY ta.opens_at LIMIT 1", p.tenantId(), testId, now, p.userId());
            throw ApiException.conflict("NOT_OPEN", next.isPresent() ? "This test opens at " + next.get().instant("opens_at") + "." : "This test is not open. Its window has closed or it has not been scheduled.");
          }
          long extra = 0; // ASM-08: an accommodation granted by the teacher adds time and moves the hard stop by the same amount
          if (asgId != null) extra = Db.one(c, "SELECT extra_time_percent FROM assignment_accommodations WHERE assignment_id = ? AND student_id = ?", asgId, p.userId())
              .map((r) -> (long) t.integer("duration_sec") * r.integer("extra_time_percent") / 100).orElse(0L);
          Instant deadline = now.plusSeconds(t.integer("duration_sec") + extra);
          if (hardStop != null) hardStop = hardStop.plusSeconds(extra);
          if (hardStop != null && hardStop.isBefore(deadline)) deadline = hardStop; // the window close is a hard stop
          JsonNode scheme = t.json("scheme");
          ScoringEngine.Scheme.fromJson(scheme); // validate before pinning
          Db.update(c, """
              INSERT INTO test_attempts(id, tenant_id, user_id, test_id, status, started_at, deadline_at, scheme_snapshot, scheme_sha256, assignment_id, language)
              VALUES (?,?,?,?,'IN_PROGRESS',?,?,?::jsonb,?,?,?)""",
              aid, p.tenantId(), p.userId(), testId, now, deadline, scheme, Migrator.sha256(Json.write(scheme)), asgId, lang);
          int pos = 0;
          for (JsonNode qid : t.json("question_ids")) {
            var q = Db.one(c, "SELECT qv.question_id, qv.version " + PracticeModule.VISIBLE_QUESTIONS + " AND qv.question_id = ?",
                p.tenantId(), p.demoContentEnabled(), qid.asText()).orElseThrow(() -> new ApiException(409, "TEST_UNAVAILABLE", "This test references unavailable content."));
            Db.update(c, "INSERT INTO attempt_items(attempt_id, position, question_id, question_version) VALUES (?,?,?,?)", aid, ++pos, q.str("question_id"), q.integer("version"));
          }
          Db.update(c, "INSERT INTO attempt_events(attempt_id, event_type, payload) VALUES (?,'STARTED',?::jsonb)", aid, Json.obj().put("engine", ENGINE_VERSION).put("language", lang));
          ctx.status(201);
          return view(c, aid, p, null, bilingual);
        });
      } catch (RuntimeException e) {
        if (attempt == 0 && isUniqueViolation(e)) continue; // concurrent start: the other request won; resume it
        throw e;
      }
    }
  }

  private static boolean isUniqueViolation(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) if (t instanceof SQLException s && "23505".equals(s.getSQLState())) return true;
    return false;
  }

  private Db.Row ownAttempt(Connection c, Principal p, String attemptId, boolean lock) throws Exception {
    return Db.one(c, "SELECT * FROM test_attempts WHERE id = ? AND user_id = ?" + (lock ? " FOR UPDATE" : ""), IdentityModule.parseUuid(attemptId), p.userId())
        .orElseThrow(() -> ApiException.notFound("Attempt"));
  }

  @GetMapping("/api/v1/attempts/{id}")
  public Object get(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var a = ownAttempt(c, p, ctx.param("id"), true);
      if (a.str("status").equals("IN_PROGRESS") && Instant.now().isAfter(a.instant("deadline_at").plus(GRACE))) finalizeAttempt(c, a, "AUTO_SUBMITTED");
      String lang = ctx.query("lang"); // the CBT lets a candidate switch the paper language at any time; scoring never depends on it
      if (lang != null && !lang.matches("en|hi|te")) throw ApiException.badRequest("lang must be en, hi or te");
      if (lang != null && a.str("status").equals("IN_PROGRESS")) Db.update(c, "UPDATE test_attempts SET language = ? WHERE id = ?", lang, a.uuid("id"));
      return view(c, a.uuid("id"), p, lang, "1".equals(ctx.query("bilingual")));
    });
  }

  /** CBT palette: records the first time a question was opened, so "not visited" and "not answered" differ, on any device. */
  @PostMapping("/api/v1/attempts/{id}/visits/{questionId}")
  public Object visit(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var a = ownAttempt(c, p, ctx.param("id"), false);
      if (!a.str("status").equals("IN_PROGRESS")) throw ApiException.conflict("ATTEMPT_CLOSED", "This test has already been submitted.");
      if (Db.one(c, "SELECT 1 FROM attempt_items WHERE attempt_id = ? AND question_id = ?", a.uuid("id"), ctx.param("questionId")).isEmpty()) throw ApiException.notFound("Question in this attempt");
      boolean first = Db.update(c, "INSERT INTO attempt_visits(attempt_id, question_id) VALUES (?,?) ON CONFLICT DO NOTHING", a.uuid("id"), ctx.param("questionId")) == 1;
      return Json.obj().put("visited", true).put("first", first);
    });
  }

  @PutMapping("/api/v1/attempts/{id}/responses/{questionId}")
  public Object save(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    JsonNode b = ctx.body();
    String qid = ctx.param("questionId");
    JsonNode answer = b.get("answer");
    boolean marked = b.path("markedForReview").asBoolean(false);
    long seq = b.path("clientSeq").asLong(0);
    String confidence = b.hasNonNull("confidence") ? b.get("confidence").asText() : null;
    if (confidence != null && !Set.of("LOW", "MEDIUM", "HIGH").contains(confidence)) throw ApiException.badRequest("confidence must be LOW, MEDIUM or HIGH");
    UUID eventId;
    try { eventId = b.hasNonNull("clientEventId") ? UUID.fromString(b.get("clientEventId").asText()) : null; }
    catch (IllegalArgumentException e) { throw ApiException.badRequest("clientEventId must be a UUID"); }
    return db.tx(c -> {
      var a = ownAttempt(c, p, ctx.param("id"), true);
      if (!a.str("status").equals("IN_PROGRESS")) throw ApiException.conflict("ATTEMPT_CLOSED", "This test has already been submitted.");
      if (Instant.now().isAfter(a.instant("deadline_at").plus(GRACE))) {
        finalizeAttempt(c, a, "AUTO_SUBMITTED"); // commit the finalisation, then tell the client
        ctx.status(409);
        return Json.obj().put("error", "ATTEMPT_CLOSED").put("message", "Time is up. Your saved answers were submitted automatically.");
      }
      var item = Db.one(c, """
          SELECT qv.qtype, qv.options FROM attempt_items ai JOIN question_versions qv ON qv.question_id = ai.question_id AND qv.version = ai.question_version
          WHERE ai.attempt_id = ? AND ai.question_id = ?""", a.uuid("id"), qid).orElseThrow(() -> ApiException.notFound("Question in this attempt"));
      Set<String> optionIds = new HashSet<>();
      if (item.json("options") != null) item.json("options").forEach(o -> optionIds.add(o.get("id").asText()));
      ScoringEngine.validateShape(item.str("qtype"), optionIds, answer);
      if (eventId != null) {
        int ins = Db.update(c, "INSERT INTO attempt_events(attempt_id, event_type, payload, client_event_id) VALUES (?,'RESPONSE_SAVED',?::jsonb,?) ON CONFLICT (attempt_id, client_event_id) DO NOTHING",
            a.uuid("id"), Json.obj().put("questionId", qid).put("clientSeq", seq), eventId);
        if (ins == 0) return Json.obj().put("saved", true).put("duplicate", true).put("serverNow", Instant.now().toString());
      }
      int changed = Db.update(c, """
          INSERT INTO attempt_responses(attempt_id, question_id, answer, marked_for_review, client_seq, confidence) VALUES (?,?,?::jsonb,?,?,?)
          ON CONFLICT (attempt_id, question_id) DO UPDATE SET answer = EXCLUDED.answer, marked_for_review = EXCLUDED.marked_for_review,
            client_seq = EXCLUDED.client_seq, confidence = EXCLUDED.confidence, updated_at = now() WHERE attempt_responses.client_seq < EXCLUDED.client_seq""",
          a.uuid("id"), qid, answer == null || answer.isNull() ? null : answer, marked, seq, confidence);
      return Json.obj().put("saved", true).put("applied", changed > 0).put("serverNow", Instant.now().toString())
          .put("deadlineAt", a.instant("deadline_at").toString());
    });
  }

  @PostMapping("/api/v1/attempts/{id}/submit")
  public Object submit(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var a = ownAttempt(c, p, ctx.param("id"), true); // row lock serialises concurrent submits
      if (a.str("status").equals("IN_PROGRESS")) {
        boolean late = Instant.now().isAfter(a.instant("deadline_at").plus(GRACE));
        finalizeAttempt(c, a, late ? "AUTO_SUBMITTED" : "SUBMITTED");
      }
      return view(c, a.uuid("id"), p, null, false); // idempotent: repeated submits return the same stored result
    });
  }

  // ------------------------------------------------------------------ scoring & views
  public record Scored(BigDecimal total, BigDecimal max, ObjectNode result) {}

  /** Pure scoring of an attempt against its pinned question versions and scheme snapshot. Shared by finalisation and regrading. */
  public static Scored scoreAttempt(Connection c, Db.Row a) throws Exception {
    UUID aid = a.uuid("id");
    ScoringEngine.Scheme scheme = ScoringEngine.Scheme.fromJson(a.json("scheme_snapshot"));
    Map<String, JsonNode> responses = new HashMap<>();
    for (var r : Db.query(c, "SELECT question_id, answer FROM attempt_responses WHERE attempt_id = ?", aid)) responses.put(r.str("question_id"), r.json("answer"));
    BigDecimal total = BigDecimal.ZERO, max = BigDecimal.ZERO, negLoss = BigDecimal.ZERO;
    Map<String, ObjectNode> bySubject = new TreeMap<>();
    Map<String, Integer> counts = new HashMap<>();
    ArrayNode items = Json.arr();
    Map<String, Db.Row> policies = new HashMap<>(); // ASM-09: dropped questions and multiple-correct keys, recorded with a reason
    for (var pol : Db.query(c, "SELECT * FROM question_key_policies WHERE test_id = ?", a.str("test_id"))) policies.put(pol.str("question_id"), pol);
    for (var it : Db.query(c, """
        SELECT ai.position, ai.question_id, ai.question_version, qv.qtype, qv.answer_key, ci.subject, ci.concept_code
        FROM attempt_items ai JOIN question_versions qv ON qv.question_id = ai.question_id AND qv.version = ai.question_version
        JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = ai.question_id
        WHERE ai.attempt_id = ? ORDER BY ai.position""", aid)) {
      var key = ScoringEngine.Key.fromJson(it.str("qtype"), it.json("answer_key"));
      var s = ScoringEngine.score(key, responses.get(it.str("question_id")), scheme);
      Db.Row pol = policies.get(it.str("question_id")); String applied = null;
      if (pol != null) switch (pol.str("policy")) {
        case "DROP_EXCLUDE" -> { s = new ScoringEngine.ItemScore(java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, ScoringEngine.score(key, null, scheme).outcome()); applied = "DROPPED_EXCLUDED"; }
        case "DROP_AWARD_ALL" -> { s = ScoringEngine.score(key, keyAsAnswer(key), scheme); applied = "DROPPED_FULL_MARKS"; }
        case "ACCEPT_ANY_OF" -> { for (JsonNode alt : pol.json("extra_keys")) { var alternative = ScoringEngine.score(ScoringEngine.Key.fromJson(it.str("qtype"), alt), responses.get(it.str("question_id")), scheme);
            if (alternative.marks().compareTo(s.marks()) > 0) { s = alternative; applied = "ALTERNATIVE_KEY_ACCEPTED"; } } }
        default -> { }
      }
      total = total.add(s.marks()); max = max.add(s.max());
      if (s.marks().signum() < 0) negLoss = negLoss.add(s.marks().negate());
      counts.merge(s.outcome().name(), 1, Integer::sum);
      ObjectNode sub = bySubject.computeIfAbsent(it.str("subject"), k -> Json.obj().put("score", "0").put("max", "0").put("negativeMarksLost", "0"));
      sub.put("score", new BigDecimal(sub.get("score").asText()).add(s.marks()).toPlainString());
      sub.put("max", new BigDecimal(sub.get("max").asText()).add(s.max()).toPlainString());
      if (s.marks().signum() < 0) sub.put("negativeMarksLost", new BigDecimal(sub.get("negativeMarksLost").asText()).add(s.marks().negate()).toPlainString());
      sub.put(s.outcome().name().toLowerCase(), sub.path(s.outcome().name().toLowerCase()).asInt(0) + 1);
      ObjectNode in = s.toJson();
      in.put("position", it.integer("position")); in.put("questionId", it.str("question_id")); in.put("questionVersion", it.integer("question_version"));
      in.put("subject", it.str("subject")); in.put("conceptCode", it.str("concept_code"));
      if (pol != null) in.put("keyPolicy", pol.str("policy")).put("keyPolicyApplied", applied).put("keyPolicyReason", pol.str("reason"));
      items.add(in);
    }
    ObjectNode result = Json.obj();
    result.put("engineVersion", ENGINE_VERSION); result.put("schemeId", scheme.id()); result.put("schemeLabel", scheme.label());
    result.put("schemeSha256", a.str("scheme_sha256"));
    ObjectNode tot = result.putObject("total");
    tot.put("score", total.toPlainString()); tot.put("max", max.toPlainString()); tot.put("negativeMarksLost", negLoss.toPlainString());
    for (String o : new String[]{"CORRECT", "PARTIAL", "WRONG", "UNANSWERED"}) tot.put(o.toLowerCase(), counts.getOrDefault(o, 0));
    ObjectNode bs = result.putObject("bySubject"); bySubject.forEach(bs::set);
    result.set("items", items);
    result.put("interpretation", "Raw marks under the scheme shown. This is not an NTA score, percentile or rank, and no rank is estimated.");
    return new Scored(total, max, result);
  }

  /** The answer the key itself would give (used to award full marks for a dropped question). */
  static JsonNode keyAsAnswer(ScoringEngine.Key k) {
    if (k.qtype().equals("NUMERIC")) return Json.obj().put("value", k.value().toPlainString());
    ArrayNode sel = Json.arr(); k.correctOptions().forEach(sel::add); return Json.obj().set("selected", sel);
  }

  public static void finalizeAttempt(Connection c, Db.Row a, String status) throws Exception {
    UUID aid = a.uuid("id");
    Scored sc = scoreAttempt(c, a);
    BigDecimal total = sc.total(), max = sc.max(); ObjectNode result = sc.result();
    Instant submittedAt = status.equals("AUTO_SUBMITTED") ? a.instant("deadline_at") : Instant.now();
    int n = Db.update(c, """
        UPDATE test_attempts SET status = ?, submitted_at = ?, score = ?, max_score = ?, result = ?::jsonb, row_version = row_version + 1
        WHERE id = ? AND status = 'IN_PROGRESS'""", status, submittedAt, total, max, result, aid);
    if (n != 1) throw new IllegalStateException("Attempt " + aid + " was not in progress during finalisation");
    Db.update(c, "INSERT INTO attempt_events(attempt_id, event_type, payload) VALUES (?, ?, ?::jsonb)", aid, status, Json.obj().put("score", total.toPlainString()));
  }

  public record Release(boolean released, Instant at) {}

  /** Per-question results, keys and solutions are shown only once the attempt is final AND the release policy allows it. */
  public static Release releaseInfo(Connection c, Db.Row a) throws Exception {
    if (a.str("status").equals("IN_PROGRESS")) return new Release(false, null);
    String policy = Db.one(c, "SELECT solution_release FROM tests WHERE id = ?", a.str("test_id")).orElseThrow().str("solution_release");
    Instant closes = null;
    if (a.get("assignment_id") != null) {
      var asg = Db.one(c, "SELECT closes_at, solution_release FROM test_assignments WHERE id = ?", a.uuid("assignment_id")).orElseThrow();
      policy = asg.str("solution_release"); closes = asg.instant("closes_at");
    }
    if (policy.equals("AFTER_WINDOW") && closes != null) return new Release(!Instant.now().isBefore(closes), closes);
    return new Release(true, null);
  }

  static ObjectNode view(Connection c, UUID attemptId, Principal p) throws Exception { return view(c, attemptId, p, null, false); }

  /** {@code lang} null means the attempt's own language; {@code bilingual} adds the English text beside a translation. */
  static ObjectNode view(Connection c, UUID attemptId, Principal p, String lang, boolean bilingual) throws Exception {
    var a = Db.one(c, "SELECT a.*, t.title, t.label, t.duration_sec, t.solution_release FROM test_attempts a JOIN tests t ON t.id = a.test_id WHERE a.id = ?", attemptId).orElseThrow();
    String shown = lang == null ? a.str("language") : lang;
    boolean done = !a.str("status").equals("IN_PROGRESS");
    ObjectNode n = Json.obj();
    n.put("attemptId", attemptId.toString()); n.put("testId", a.str("test_id")); n.put("title", a.str("title")); n.put("label", a.str("label"));
    n.put("status", a.str("status")); n.put("startedAt", a.instant("started_at").toString()); n.put("deadlineAt", a.instant("deadline_at").toString());
    n.put("serverNow", Instant.now().toString()); n.put("durationSec", a.integer("duration_sec"));
    n.put("schemeLabel", a.json("scheme_snapshot").path("label").asText());
    n.set("scheme", a.json("scheme_snapshot"));
    n.put("language", shown); n.put("bilingual", bilingual);
    Set<String> visited = new HashSet<>();
    for (var v : Db.query(c, "SELECT question_id FROM attempt_visits WHERE attempt_id = ?", attemptId)) visited.add(v.str("question_id"));
    PairModule.describe(c, a.str("test_id"), p, n);
    Map<String, Db.Row> resp = new HashMap<>();
    for (var r : Db.query(c, "SELECT * FROM attempt_responses WHERE attempt_id = ?", attemptId)) resp.put(r.str("question_id"), r);
    Map<String, JsonNode> scored = new HashMap<>();
    if (done) a.json("result").get("items").forEach(i -> scored.put(i.get("questionId").asText(), i));
    Release rel = releaseInfo(c, a);
    boolean release = rel.released();
    ArrayNode items = n.putArray("items");
    for (var q : Db.query(c, """
        SELECT ai.position, qv.*, ci.subject, ci.concept_code FROM attempt_items ai
        JOIN question_versions qv ON qv.question_id = ai.question_id AND qv.version = ai.question_version
        JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = ai.question_id
        WHERE ai.attempt_id = ? ORDER BY ai.position""", attemptId)) {
      ObjectNode it = items.addObject();
      it.put("position", q.integer("position"));
      it.set("question", PracticeModule.localize(c, PracticeModule.clientQuestion(q), shown, bilingual));
      it.put("visited", visited.contains(q.str("question_id")) || resp.containsKey(q.str("question_id")));
      var r = resp.get(q.str("question_id"));
      it.set("answer", r == null ? null : r.json("answer"));
      it.put("markedForReview", r != null && r.bool("marked_for_review"));
      it.put("confidence", r == null ? null : r.str("confidence"));
      if (release) { // keys and solutions only after the attempt is final
        it.set("scored", scored.get(q.str("question_id")));
        it.set("answerKey", q.json("answer_key"));
        it.put("solution", q.str("solution"));
        ArrayNode fb = it.putArray("optionFeedback");
        if (q.json("options") != null) q.json("options").forEach(o -> {
          ObjectNode f = fb.addObject(); f.put("id", o.get("id").asText());
          if (o.hasNonNull("whyWrong")) f.put("explanation", o.get("whyWrong").asText());
        });
      }
    }
    if (done) {
      ObjectNode res = (ObjectNode) a.json("result");
      if (!release) { // totals stay visible; per-question outcomes would leak the key before the window closes
        res.remove("items"); n.put("solutionsWithheld", true); n.put("solutionsReleaseAt", rel.at() == null ? null : rel.at().toString());
      }
      n.set("result", res);
      ArrayNode rg = n.putArray("regrades");
      for (var r : Db.query(c, "SELECT * FROM attempt_regrades WHERE attempt_id = ? ORDER BY id", attemptId)) {
        ObjectNode g = rg.addObject(); g.put("questionId", r.str("question_id")); g.put("fromVersion", r.integer("from_version")); g.put("toVersion", r.integer("to_version"));
        g.put("oldScore", r.str("old_score")); g.put("newScore", r.str("new_score")); g.put("reason", r.str("reason")); g.put("at", r.instant("at").toString());
      }
    }
    return n;
  }
}
