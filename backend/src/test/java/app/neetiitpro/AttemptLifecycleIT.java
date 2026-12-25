package app.neetiitpro;

import static app.neetiitpro.ApiSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

/** Attempt lifecycle: pinning, scoring, idempotent/concurrent submission, expiry, ordering, remediation. */
class AttemptLifecycleIT {
  static final String S1 = "student@demo.neetiitpro.local", S2 = "student2@demo.neetiitpro.local", N1 = "student@north.neetiitpro.local";
  static final String[] DEMO_QS = {"q-phy-02", "q-phy-07", "q-chem-04", "q-chem-06", "q-bio-02", "q-bio-08", "q-math-03", "q-math-05"};

  static JsonNode sel(String... ids) { var n = Json.obj(); var a = n.putArray("selected"); for (String i : ids) a.add(i); return n; }
  static JsonNode val(String v) { return Json.obj().put("value", v); }
  static Resp save(String t, String aid, String qid, JsonNode answer, long seq) throws Exception {
    var b = Json.obj(); b.set("answer", answer); b.put("clientSeq", seq); b.put("clientEventId", UUID.randomUUID().toString());
    return put("/api/v1/attempts/" + aid + "/responses/" + qid, t, b);
  }

  @Test void handComputedScoreUnderPracticeScheme() throws Exception {
    createTest("it-score", 600, DEMO_QS);
    String t = token(S1);
    String aid = post("/api/v1/tests/it-score/attempts", t, null).body().get("attemptId").asText();
    save(t, aid, "q-phy-02", val("2.0"), 1);            // correct +4
    save(t, aid, "q-phy-07", sel("A"), 2);              // partial +1 (key A,C)
    save(t, aid, "q-chem-04", sel("B"), 3);             // wrong -1
    save(t, aid, "q-chem-06", val("0.2005"), 4);        // within tolerance +4
    /* q-bio-02 unanswered: 0 */
    save(t, aid, "q-bio-08", sel("A", "D"), 5);         // wrong option chosen: -2
    save(t, aid, "q-math-03", sel("C"), 6);             // correct +4
    save(t, aid, "q-math-05", val("13"), 7);            // wrong numeric 0
    var r = post("/api/v1/attempts/" + aid + "/submit", t, null).body().get("result").get("total");
    assertEquals(0, new BigDecimal("10").compareTo(new BigDecimal(r.get("score").asText())), r.toString());
    assertEquals(0, new BigDecimal("32").compareTo(new BigDecimal(r.get("max").asText())));
    assertEquals(0, new BigDecimal("3").compareTo(new BigDecimal(r.get("negativeMarksLost").asText())));
    assertEquals(3, r.get("correct").asInt()); assertEquals(1, r.get("partial").asInt());
    assertEquals(3, r.get("wrong").asInt()); assertEquals(1, r.get("unanswered").asInt());
    // remediation: ordered by marks lost, fresh questions exclude those in the attempt
    var rem = get("/api/v1/attempts/" + aid + "/remediation", t).body();
    assertEquals("remediation-rules-v1", rem.get("algorithmVersion").asText());
    Set<String> inAttempt = Set.of(DEMO_QS);
    BigDecimal prev = null;
    for (JsonNode step : rem.get("steps")) {
      BigDecimal lost = new BigDecimal(step.get("marksLost").asText());
      if (prev != null) assertTrue(prev.compareTo(lost) >= 0, "ordered by marks lost");
      prev = lost;
      for (JsonNode q : step.get("freshPracticeQuestionIds")) assertFalse(inAttempt.contains(q.asText()), "fresh questions only");
      assertTrue(step.has("lesson"));
    }
    assertEquals("BIOLOGY", rem.get("steps").get(0).get("subject").asText(), "biology lost most marks (4 + 6)");
  }

  @Test void startIsResumableAndConcurrentStartsCreateOneAttempt() throws Exception {
    createTest("it-start", 600, "q-phy-01", "q-phy-04");
    String t = token(S2);
    ExecutorService ex = Executors.newFixedThreadPool(8);
    List<Future<Resp>> fs = new ArrayList<>();
    for (int i = 0; i < 8; i++) fs.add(ex.submit(() -> post("/api/v1/tests/it-start/attempts", t, null)));
    Set<String> ids = new HashSet<>();
    for (var f : fs) { Resp r = f.get(); assertTrue(r.status() == 200 || r.status() == 201, r.toString()); ids.add(r.body().get("attemptId").asText()); }
    ex.shutdown();
    assertEquals(1, ids.size(), "exactly one attempt");
    post("/api/v1/attempts/" + ids.iterator().next() + "/submit", t, null);
  }

  @Test void submitIsIdempotentUnderConcurrency() throws Exception {
    createTest("it-submit", 600, "q-math-01", "q-math-09");
    String t = token(N1);
    String aid = post("/api/v1/tests/it-submit/attempts", t, null).body().get("attemptId").asText();
    save(t, aid, "q-math-01", val("3.5"), 1);
    ExecutorService ex = Executors.newFixedThreadPool(10);
    List<Future<Resp>> fs = new ArrayList<>();
    for (int i = 0; i < 10; i++) fs.add(ex.submit(() -> post("/api/v1/attempts/" + aid + "/submit", t, null)));
    Set<String> scores = new HashSet<>();
    for (var f : fs) { Resp r = f.get(); assertEquals(200, r.status()); scores.add(r.body().get("result").get("total").get("score").asText()); }
    ex.shutdown();
    assertEquals(Set.of("4"), scores);
    int finals = db().tx(c -> Db.query(c, "SELECT 1 FROM attempt_events WHERE attempt_id = ?::uuid AND event_type IN ('SUBMITTED','AUTO_SUBMITTED')", aid).size());
    assertEquals(1, finals, "finalised exactly once");
    assertEquals(409, save(t, aid, "q-math-09", val("4"), 2).status(), "no saves after submission");
  }

  @Test void pinnedVersionsSurviveMidTestContentChanges() throws Exception {
    createTest("it-pin", 600, "q-bio-05");
    String t = token(S1);
    String aid = post("/api/v1/tests/it-pin/attempts", t, null).body().get("attemptId").asText();
    // mid-test: an editor publishes v2 of the question with a different key
    db().tx(c -> {
      Db.update(c, """
          INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256)
          SELECT question_id, 2, qtype, stem || ' (v2)', options, '{"correct":["A"]}'::jsonb, hints, solution, difficulty, expected_time_sec, cognitive_level, 'it-v2'
          FROM question_versions WHERE question_id = 'q-bio-05' AND version = 1""");
      return Db.update(c, "UPDATE content_items SET latest_version = 2, published_version = 2 WHERE item_type = 'QUESTION' AND item_id = 'q-bio-05'");
    });
    try {
      assertEquals(200, save(t, aid, "q-bio-05", sel("C"), 1).status());
      var res = post("/api/v1/attempts/" + aid + "/submit", t, null).body();
      assertEquals("CORRECT", res.get("result").get("items").get(0).get("outcome").asText(), "scored against pinned v1 key");
      assertEquals(1, res.get("result").get("items").get(0).get("questionVersion").asInt());
      assertFalse(res.get("items").get(0).get("question").get("stem").asText().contains("(v2)"));
    } finally {
      db().tx(c -> Db.update(c, "UPDATE content_items SET latest_version = 1, published_version = 1 WHERE item_type = 'QUESTION' AND item_id = 'q-bio-05'"));
    }
  }

  @Test void serverDeadlineIsAuthoritativeAndExpiredAttemptsAutoSubmit() throws Exception {
    createTest("it-expire", 1, "q-phy-10");
    String t = token(S2);
    String aid = post("/api/v1/tests/it-expire/attempts", t, null).body().get("attemptId").asText();
    assertEquals(200, save(t, aid, "q-phy-10", sel("C"), 1).status());
    Thread.sleep(3500);
    var late = save(t, aid, "q-phy-10", sel("A"), 2);
    assertEquals(409, late.status());
    assertEquals("ATTEMPT_CLOSED", late.body().get("error").asText());
    var view = get("/api/v1/attempts/" + aid, t).body();
    assertEquals("AUTO_SUBMITTED", view.get("status").asText());
    assertEquals("4", view.get("result").get("total").get("score").asText(), "the answer saved before the deadline counts; the late one does not");
    // sweeper finalises abandoned attempts without any client request
    // (the scheduled background sweep is paused here so that it cannot finalise the attempt first and make this call find nothing)
    app().assessment.stopSweeper();
    try {
      createTest("it-sweep", 1, "q-phy-01");
      String aid2 = post("/api/v1/tests/it-sweep/attempts", t, null).body().get("attemptId").asText();
      Thread.sleep(3500);
      assertTrue(app().assessment.sweepExpired() >= 1);
      assertEquals("AUTO_SUBMITTED", db().tx(c -> Db.one(c, "SELECT status FROM test_attempts WHERE id = ?::uuid", aid2).orElseThrow().str("status")));
    } finally { app().assessment.startSweeper(); }
  }

  @Test void outOfOrderAutosavesKeepTheLatestClientSequence() throws Exception {
    createTest("it-order", 600, "q-chem-02");
    String t = token(N1);
    String aid = post("/api/v1/tests/it-order/attempts", t, null).body().get("attemptId").asText();
    save(t, aid, "q-chem-02", sel("B"), 5);
    var stale = save(t, aid, "q-chem-02", sel("A"), 3); // delayed retry of an older edit
    assertFalse(stale.body().get("applied").asBoolean());
    var res = post("/api/v1/attempts/" + aid + "/submit", t, null).body();
    assertEquals("CORRECT", res.get("result").get("items").get(0).get("outcome").asText());
    // validation rejects malformed answers
    createTest("it-order-2", 600, "q-chem-02");
    String aid2 = post("/api/v1/tests/it-order-2/attempts", t, null).body().get("attemptId").asText();
    assertEquals(400, save(t, aid2, "q-chem-02", sel("A", "B"), 1).status());
    assertEquals(400, save(t, aid2, "q-chem-02", sel("Z"), 2).status());
    assertEquals(404, save(t, aid2, "q-phy-01", sel("A"), 3).status(), "question not in attempt");
    post("/api/v1/attempts/" + aid2 + "/submit", t, null);
  }

  @Test void practiceIsIdempotentAndRepeatsDoNotInflateMastery() throws Exception {
    String t = token(S2);
    String ev = UUID.randomUUID().toString();
    var body = Json.obj().put("questionId", "q-math-07").put("clientEventId", ev).put("confidence", "HIGH");
    body.set("answer", val("8"));
    var r1 = post("/api/v1/practice/answer", t, body);
    var r2 = post("/api/v1/practice/answer", t, body);
    assertEquals("CORRECT", r1.body().get("outcome").asText());
    assertTrue(r2.body().get("idempotentReplay").asBoolean());
    int rows = db().tx(c -> Db.query(c, "SELECT 1 FROM practice_responses WHERE client_event_id = ?::uuid", ev).size());
    assertEquals(1, rows);
    for (int i = 0; i < 5; i++) {
      var again = Json.obj().put("questionId", "q-math-07").put("clientEventId", UUID.randomUUID().toString()).put("confidence", "HIGH");
      again.set("answer", val("8"));
      post("/api/v1/practice/answer", t, again);
    }
    for (JsonNode m : get("/api/v1/progress/mastery", t).body().get("concepts"))
      if (m.get("conceptCode").asText().equals("MATH.ALG.QUADRATIC")) assertNotEquals("SECURE", m.get("state").asText(), m.toString());
    var wrongConfident = Json.obj().put("questionId", "q-math-09").put("clientEventId", UUID.randomUUID().toString()).put("confidence", "HIGH");
    wrongConfident.set("answer", val("3"));
    var w = post("/api/v1/practice/answer", t, wrongConfident).body();
    assertEquals("CONFIDENTLY_WRONG", w.get("outcome").asText());
    assertTrue(w.has("solution") && w.has("relatedLesson"));
  }
}
