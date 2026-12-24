package app.neetiitpro.assessment;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Deeper scorecards [ASM-05]: estimated time per question, confidence calibration and error causes.
 *
 * Time per question is an ESTIMATE: the gap between one saved answer and the previous event (start or previous save)
 * is credited to the question just saved. Time spent looking at a question that was never saved is credited to the next
 * saved one. The scorecard says so in "timing.note". Confidence is the student's own report; error causes are the
 * student's own tags. The server only offers suggestions for causes, labelled as suggestions.
 * Who may see it: the student who took the test, and teachers of the class the test was assigned to.
 * Parents never see it (they never see individual answers).
 */
@Controller
public final class ScorecardModule {
  public static final String RULES = "scorecard-v1";
  public static final int CALIBRATION_MIN_N = 5;
  public static final Set<String> CAUSES = Set.of("CONCEPT_GAP", "CALCULATION", "MISREAD", "TIME_PRESSURE", "GUESSED", "CARELESS", "OTHER");
  private final Db db; private final IdentityModule id;
  public ScorecardModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  // ---------- pure rules (unit-tested) ----------

  public record Event(String type, String questionId, Instant at) {}

  /** Seconds credited to each question from the ordered attempt events. Events after the end instant are ignored. */
  public static Map<String, Long> timePerQuestion(List<Event> events, Instant end) {
    Map<String, Long> out = new LinkedHashMap<>();
    Instant prev = null;
    for (Event e : events) {
      if (end != null && e.at().isAfter(end)) break;
      if (e.type().equals("STARTED")) { prev = e.at(); continue; }
      if (!e.type().equals("RESPONSE_SAVED") || e.questionId() == null || prev == null) continue;
      long s = Math.max(0, Duration.between(prev, e.at()).toSeconds());
      out.merge(e.questionId(), s, Long::sum);
      prev = e.at();
    }
    return out;
  }

  /** Verdict for one confidence level, or TOO_FEW below the minimum number of answers. */
  public static String calibrationVerdict(String level, int n, int correct) {
    if (n < CALIBRATION_MIN_N) return "TOO_FEW";
    double acc = (double) correct / n;
    if (level.equals("HIGH") && acc < 0.6) return "OVERCONFIDENT";
    if (level.equals("LOW") && acc > 0.7) return "UNDERCONFIDENT";
    return "OK";
  }

  /** A suggested cause for a lost question, or null. Only ever shown as a suggestion; the student decides. */
  public static String suggestCause(String outcome, Long seconds, Integer expectedSec, String confidence, boolean lateInTest) {
    if (outcome.equals("UNANSWERED")) return lateInTest ? "TIME_PRESSURE" : null;
    if (!outcome.equals("WRONG") && !outcome.equals("PARTIAL")) return null;
    if (seconds != null && expectedSec != null && expectedSec > 0 && seconds < expectedSec * 0.25) return "CARELESS";
    if ("LOW".equals(confidence)) return "GUESSED";
    if ("HIGH".equals(confidence)) return "CONCEPT_GAP";
    return null;
  }

  // ---------- endpoints ----------

  private record Access(Db.Row attempt, boolean owner) {}

  private Access access(Connection c, Principal p, String attemptId) throws Exception {
    UUID aid = IdentityModule.parseUuid(attemptId);
    var a = Db.one(c, "SELECT a.*, t.duration_sec FROM test_attempts a JOIN tests t ON t.id = a.test_id WHERE a.id = ? AND a.tenant_id = ?", aid, p.tenantId())
        .orElseThrow(() -> ApiException.notFound("Attempt"));
    if (a.uuid("user_id").equals(p.userId())) return new Access(a, true);
    if (p.has(Role.TEACHER) && a.get("assignment_id") != null && Db.one(c, """
        SELECT 1 FROM test_assignments ta JOIN class_teachers t ON t.class_id = ta.class_id WHERE ta.id = ? AND t.teacher_id = ?""",
        a.uuid("assignment_id"), p.userId()).isPresent()) return new Access(a, false);
    throw ApiException.notFound("Attempt");
  }

  @GetMapping("/api/v1/attempts/{id}/scorecard")
  public Object scorecard(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT, Role.TEACHER);
    return db.tx(c -> build(c, access(c, p, ctx.param("id")).attempt()));
  }

  public static ObjectNode build(Connection c, Db.Row a) throws Exception {
    UUID aid = a.uuid("id");
    ObjectNode n = Json.obj().put("attemptId", aid.toString()).put("rules", RULES).put("status", a.str("status"));
    if (a.str("status").equals("IN_PROGRESS")) { n.put("available", false).put("reason", "The scorecard is ready after the test is submitted."); return n; }
    var rel = AssessmentModule.releaseInfo(c, a);
    n.put("available", true).put("perQuestionReleased", rel.released());
    if (!rel.released() && rel.at() != null) n.put("perQuestionReleaseAt", rel.at().toString());

    List<Event> evs = new ArrayList<>();
    for (var r : Db.query(c, "SELECT event_type, payload, server_at FROM attempt_events WHERE attempt_id = ? ORDER BY server_at, id", aid)) {
      JsonNode pl = r.json("payload");
      evs.add(new Event(r.str("event_type"), pl == null ? null : pl.path("questionId").asText(null), r.instant("server_at")));
    }
    Instant end = a.instant("submitted_at") != null ? a.instant("submitted_at") : a.instant("deadline_at");
    Map<String, Long> secs = timePerQuestion(evs, end);

    Map<String, JsonNode> scored = new HashMap<>();
    JsonNode res = a.json("result");
    if (res != null && res.has("items")) res.get("items").forEach(i -> scored.put(i.get("questionId").asText(), i));
    Map<String, Db.Row> resp = new HashMap<>();
    for (var r : Db.query(c, "SELECT question_id, confidence FROM attempt_responses WHERE attempt_id = ?", aid)) resp.put(r.str("question_id"), r);
    Map<String, Db.Row> causes = new HashMap<>();
    for (var r : Db.query(c, "SELECT * FROM attempt_error_causes WHERE attempt_id = ?", aid)) causes.put(r.str("question_id"), r);

    var items = Db.query(c, """
        SELECT ai.position, ai.question_id, qv.expected_time_sec, ci.subject, ci.concept_code FROM attempt_items ai
        JOIN question_versions qv ON qv.question_id = ai.question_id AND qv.version = ai.question_version
        JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = ai.question_id
        WHERE ai.attempt_id = ? ORDER BY ai.position""", aid);

    // timing
    ObjectNode timing = n.putObject("timing");
    timing.put("method", "save-gap-estimate-v1");
    timing.put("note", "Estimated from when answers were saved. Time spent reading a question you did not answer is counted towards the next answer you saved.");
    long tracked = secs.values().stream().mapToLong(Long::longValue).sum();
    timing.put("trackedSeconds", tracked).put("durationSeconds", a.integer("duration_sec"));
    Map<String, long[]> bySub = new TreeMap<>(); // seconds, correctSeconds, lostSeconds
    ArrayNode tItems = timing.putArray("items");
    int untracked = 0;
    long lateCut = (long) (a.integer("duration_sec") * 0.85);
    Instant started = a.instant("started_at");
    Map<String, Instant> lastSave = new HashMap<>();
    for (Event e : evs) if (e.type().equals("RESPONSE_SAVED") && e.questionId() != null) lastSave.put(e.questionId(), e.at());
    Instant lastAny = lastSave.values().stream().max(Comparator.naturalOrder()).orElse(started);
    boolean endedLate = Duration.between(started, lastAny).toSeconds() >= lateCut;
    ObjectNode calib = Json.obj();
    int[][] cal = new int[3][2]; String[] levels = {"LOW", "MEDIUM", "HIGH"};
    ArrayNode lost = Json.arr();
    Map<String, Integer> causeCounts = new TreeMap<>();
    for (var q : items) {
      String qid = q.str("question_id");
      Long s = secs.get(qid);
      if (s == null) untracked++;
      String outcome = scored.containsKey(qid) ? scored.get(qid).path("outcome").asText() : null;
      long[] agg = bySub.computeIfAbsent(q.str("subject"), k -> new long[3]);
      if (s != null) { agg[0] += s; if (outcome != null) { if (outcome.equals("CORRECT")) agg[1] += s; else agg[2] += s; } }
      Integer exp = q.integer("expected_time_sec");
      if (rel.released()) {
        ObjectNode ti = tItems.addObject().put("position", q.integer("position")).put("questionId", qid);
        if (s == null) ti.putNull("seconds"); else ti.put("seconds", s);
        if (exp == null) ti.putNull("expectedSeconds"); else ti.put("expectedSeconds", exp);
        ti.put("outcome", outcome);
        ti.put("slow", s != null && exp != null && exp > 0 && s > 2L * exp);
        ti.put("rushed", s != null && exp != null && exp > 0 && s < exp * 0.25 && !"CORRECT".equals(outcome));
      }
      String conf = resp.containsKey(qid) ? resp.get(qid).str("confidence") : null;
      if (conf != null && outcome != null && !outcome.equals("UNANSWERED")) {
        int li = Arrays.asList(levels).indexOf(conf);
        cal[li][0]++; if (outcome.equals("CORRECT")) cal[li][1]++;
      }
      boolean dropped = scored.containsKey(qid) && scored.get(qid).path("keyPolicyApplied").asText("").startsWith("DROPPED");
      if (rel.released() && outcome != null && !outcome.equals("CORRECT") && !dropped) {
        ObjectNode li = lost.addObject().put("position", q.integer("position")).put("questionId", qid).put("outcome", outcome)
            .put("subject", q.str("subject")).put("conceptCode", q.str("concept_code")).put("confidence", conf);
        var tag = causes.get(qid);
        li.put("cause", tag == null ? null : tag.str("cause")).put("note", tag == null ? null : tag.str("note"));
        li.put("suggestedCause", tag != null ? null : suggestCause(outcome, s, exp, conf, endedLate));
        if (tag != null) causeCounts.merge(tag.str("cause"), 1, Integer::sum);
      }
    }
    timing.put("untrackedQuestions", untracked);
    ObjectNode bs = timing.putObject("bySubject");
    bySub.forEach((k, v) -> bs.putObject(k).put("seconds", v[0]).put("secondsOnCorrect", v[1]).put("secondsOnLost", v[2]));

    ArrayNode lv = calib.putArray("levels");
    for (int i = 0; i < 3; i++) {
      ObjectNode l = lv.addObject().put("level", levels[i]).put("answered", cal[i][0]).put("correct", cal[i][1]);
      if (cal[i][0] == 0) l.putNull("accuracy"); else l.put("accuracy", Math.round(1000.0 * cal[i][1] / cal[i][0]) / 1000.0);
      l.put("verdict", calibrationVerdict(levels[i], cal[i][0], cal[i][1]));
    }
    calib.put("minAnswersPerLevel", CALIBRATION_MIN_N);
    calib.put("note", "Confidence is what you reported while answering. Below " + CALIBRATION_MIN_N + " answers at a level there is too little to judge.");
    n.set("calibration", calib);

    ObjectNode ec = n.putObject("errorCauses");
    if (rel.released()) {
      ec.set("items", lost);
      ObjectNode cc = ec.putObject("summary"); causeCounts.forEach(cc::put);
      ec.put("note", "Causes are your own tags. A suggested cause is only a suggestion from your timing and confidence.");
    } else ec.put("withheld", true);
    return n;
  }

  @PutMapping("/api/v1/attempts/{id}/error-causes/{questionId}")
  public Object tagCause(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    JsonNode b = ctx.body();
    String cause = b.path("cause").asText("");
    if (!CAUSES.contains(cause)) throw ApiException.badRequest("cause must be one of " + new TreeSet<>(CAUSES));
    String note = b.hasNonNull("note") ? b.get("note").asText().trim() : null;
    if (note != null && note.isEmpty()) note = null;
    if (note != null && note.length() > 500) throw ApiException.badRequest("note must be at most 500 characters");
    String qid = ctx.param("questionId"); String fnote = note;
    return db.tx(c -> {
      var acc = access(c, p, ctx.param("id"));
      if (!acc.owner()) throw ApiException.forbidden("Only the student who took the test can tag causes.");
      var a = acc.attempt();
      if (a.str("status").equals("IN_PROGRESS")) throw ApiException.conflict("ATTEMPT_OPEN", "Submit the test first.");
      if (!AssessmentModule.releaseInfo(c, a).released()) throw ApiException.conflict("SOLUTIONS_WITHHELD", "Results per question are not released yet.");
      String outcome = null;
      for (JsonNode i : a.json("result").path("items")) if (i.path("questionId").asText().equals(qid)) outcome = i.path("outcome").asText();
      if (outcome == null) throw ApiException.notFound("Question in this attempt");
      if (outcome.equals("CORRECT")) throw ApiException.badRequest("This answer was correct; there is no error to tag.");
      for (JsonNode i : a.json("result").path("items")) if (i.path("questionId").asText().equals(qid) && i.path("keyPolicyApplied").asText("").startsWith("DROPPED"))
        throw ApiException.badRequest("This question was dropped from the test; there is no error to tag.");
      Db.update(c, """
          INSERT INTO attempt_error_causes(attempt_id, question_id, cause, note) VALUES (?,?,?,?)
          ON CONFLICT (attempt_id, question_id) DO UPDATE SET cause = EXCLUDED.cause, note = EXCLUDED.note, updated_at = now()""",
          a.uuid("id"), qid, cause, fnote);
      return Json.obj().put("questionId", qid).put("cause", cause).put("note", fnote);
    });
  }

  @DeleteMapping("/api/v1/attempts/{id}/error-causes/{questionId}")
  public Object untagCause(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var acc = access(c, p, ctx.param("id"));
      if (!acc.owner()) throw ApiException.forbidden("Only the student who took the test can change causes.");
      int n = Db.update(c, "DELETE FROM attempt_error_causes WHERE attempt_id = ? AND question_id = ?", acc.attempt().uuid("id"), ctx.param("questionId"));
      return Json.obj().put("removed", n > 0);
    });
  }

  /** Calibration across practice answers of the last 90 days and submitted tests, with the same verdict rules. */
  @GetMapping("/api/v1/me/calibration")
  public Object myCalibration(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      ObjectNode n = Json.obj().put("rules", RULES).put("windowDays", 90).put("minAnswersPerLevel", CALIBRATION_MIN_N);
      ArrayNode lv = n.putArray("levels");
      for (String level : List.of("LOW", "MEDIUM", "HIGH")) {
        var pr = Db.one(c, """
            SELECT count(*) AS n, count(*) FILTER (WHERE is_correct) AS ok FROM practice_responses
            WHERE user_id = ? AND confidence = ? AND outcome <> 'SKIPPED' AND created_at > now() - interval '90 days'""", p.userId(), level).orElseThrow();
        int n1 = ((Number) pr.get("n")).intValue(), ok1 = ((Number) pr.get("ok")).intValue();
        int n2 = 0, ok2 = 0;
        for (var a : Db.query(c, """
            SELECT a.result, r.question_id FROM test_attempts a JOIN attempt_responses r ON r.attempt_id = a.id
            WHERE a.user_id = ? AND r.confidence = ? AND a.status <> 'IN_PROGRESS' AND a.started_at > now() - interval '90 days'""", p.userId(), level)) {
          for (JsonNode i : a.json("result").path("items")) if (i.path("questionId").asText().equals(a.str("question_id"))) {
            String o = i.path("outcome").asText();
            if (!o.equals("UNANSWERED")) { n2++; if (o.equals("CORRECT")) ok2++; }
          }
        }
        int tn = n1 + n2, tok = ok1 + ok2;
        ObjectNode l = lv.addObject().put("level", level).put("answered", tn).put("correct", tok).put("fromPractice", n1).put("fromTests", n2);
        if (tn == 0) l.putNull("accuracy"); else l.put("accuracy", Math.round(1000.0 * tok / tn) / 1000.0);
        l.put("verdict", calibrationVerdict(level, tn, tok));
      }
      return n;
    });
  }
}
