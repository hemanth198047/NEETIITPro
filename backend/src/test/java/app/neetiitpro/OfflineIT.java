package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;

/** Phase 5: offline downloads, sync conflict rules, and bandwidth savings. */
class OfflineIT {
  static final String STUDENT = "student@demo.neetiitpro.local", TEACHER = "teacher@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }

  static ObjectNode answerEvent(String qid, int version, String optionId, Instant at) {
    ObjectNode e = o().put("type", "PRACTICE_ANSWER").put("clientEventId", UUID.randomUUID().toString()).put("questionId", qid).put("questionVersion", version)
        .put("answeredAt", at.toString()).put("confidence", "HIGH").put("hintsUsed", 0).put("timeMs", 12000);
    e.putObject("answer").putArray("selected").add(optionId);
    return e;
  }

  static ObjectNode sync(ObjectNode... events) { ObjectNode b = o(); ArrayNode a = b.putArray("events"); for (ObjectNode e : events) a.add(e); return b; }
  static void sql(String stmt) throws Exception { PlanningIT.sql(stmt); }

  /** Option ids of a seeded SINGLE question: [correct, a wrong one]. */
  static String[] keys(String qid) throws Exception {
    var r = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT answer_key->'correct'->>0 AS k, (SELECT o->>'id' FROM jsonb_array_elements(q.options) o WHERE o->>'id' <> q.answer_key->'correct'->>0 LIMIT 1) AS w FROM question_versions q WHERE question_id = '" + qid + "' AND version = 1").orElseThrow());
    return new String[]{r.str("k"), r.str("w")};
  }

  @Test void manifestListsEverythingWithHashesAndAValidityWindowAndItemsMatchTheirHash() throws Exception {
    var m = call("GET", "/api/v1/offline/manifest", STUDENT, null);
    assertEquals(200, m.status(), m.body().toString());
    JsonNode items = m.body().get("items"); assertTrue(items.size() >= 5);
    boolean lessons = false, sets = false;
    for (JsonNode it : items) {
      assertTrue(it.get("sha256").asText().matches("[0-9a-f]{64}")); assertTrue(it.get("bytes").asInt() > 0);
      lessons |= it.get("type").asText().equals("LESSON"); sets |= it.get("type").asText().equals("QUESTIONS");
      var got = call("GET", "/api/v1/offline/items/" + it.get("type").asText().toLowerCase() + "/" + it.get("id").asText(), STUDENT, null);
      assertEquals(200, got.status());
      assertEquals(it.get("sha256").asText(), app.neetiitpro.platform.Migrator.sha256(Json.write(got.body())), "a downloaded item must match its manifest hash");
    }
    assertTrue(lessons && sets);
    long days = Duration.between(Instant.parse(m.body().get("generatedAt").asText()), Instant.parse(m.body().get("validUntil").asText())).toDays();
    assertEquals(14, days);
    assertTrue(m.body().get("policy").asText().contains("Tests cannot be taken offline"));
    assertEquals(403, call("GET", "/api/v1/offline/manifest", TEACHER, null).status());
    assertEquals(401, ApiSupport.call("GET", "/api/v1/offline/manifest", null, null).status());
    assertEquals(404, call("GET", "/api/v1/offline/items/question/q-phy-04", STUDENT, null).status());
  }

  @Test void offlinePracticeSetsCarryAnswersButOnlineLessonsNeverLeakTheRecallKey() throws Exception {
    var qs = call("GET", "/api/v1/offline/items/questions/" + ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT concept_code FROM content_items WHERE item_id = 'q-phy-04'").orElseThrow().str("concept_code")), STUDENT, null).body();
    assertTrue(qs.get("practiceOnly").asBoolean()); assertTrue(qs.get("questions").get(0).has("answerKey"));
    String lessonId = call("GET", "/api/v1/lessons", STUDENT, null).body().get("lessons").get(0).get("id").asText();
    var offline = call("GET", "/api/v1/offline/items/lesson/" + lessonId, STUDENT, null).body();
    var online = call("GET", "/api/v1/lessons/" + lessonId, STUDENT, null).body();
    assertTrue(offline.get("body").get("recallCheck").has("correct"));
    assertFalse(online.get("body").get("recallCheck").has("correct"), "the online lesson never sends the key");
  }

  @Test void textFirstModeDropsFigureBytesAndSavesSpace() throws Exception {
    // Update 11: most lessons are now text-only chapter notes, so compare lesson by lesson: lessons with figures must shrink by
    // more than half in text-first mode, and text-only lessons must keep every byte (text-first never drops text).
    java.util.Map<String, Long> fullBytes = new java.util.HashMap<>(), liteBytes = new java.util.HashMap<>();
    for (JsonNode it : call("GET", "/api/v1/offline/manifest", STUDENT, null).body().get("items")) if (it.get("type").asText().equals("LESSON")) fullBytes.put(it.get("id").asText(), it.get("bytes").asLong());
    var liteM = call("GET", "/api/v1/offline/manifest?lite=1", STUDENT, null).body();
    for (JsonNode it : liteM.get("items")) if (it.get("type").asText().equals("LESSON")) liteBytes.put(it.get("id").asText(), it.get("bytes").asLong());
    assertTrue(liteM.get("lite").asBoolean()); assertEquals(fullBytes.keySet(), liteBytes.keySet(), "the same lessons in both modes");
    long full = 0, lite = 0; int withFigures = 0;
    for (String id : fullBytes.keySet()) {
      boolean figures = call("GET", "/api/v1/lessons/" + id, STUDENT, null).body().get("figures").size() > 0;
      if (figures) { withFigures++; full += fullBytes.get(id); lite += liteBytes.get(id); }
      else assertEquals(fullBytes.get(id), liteBytes.get(id), id + " has no figures, so text-first keeps it whole");
    }
    assertTrue(withFigures > 0, "some lessons have figures");
    assertTrue(lite < full / 2, "lessons with figures: lite " + lite + " vs full " + full);
    String lessonId = "lesson-phy-projectile"; // a lesson with figures
    for (JsonNode f : call("GET", "/api/v1/lessons/" + lessonId + "?lite=1", STUDENT, null).body().get("figures")) { assertTrue(f.get("omitted").asBoolean()); assertFalse(f.has("svg")); }
    assertTrue(call("GET", "/api/v1/lessons/" + lessonId, STUDENT, null).body().get("figures").get(0).has("svg"));
  }

  @Test void lessonsAreCompressedAndRevalidatedButPersonalDataStaysNoStore() throws Exception {
    String tok = ApiSupport.token(STUDENT), lessonId = call("GET", "/api/v1/lessons", STUDENT, null).body().get("lessons").get(0).get("id").asText();
    HttpClient http = HttpClient.newHttpClient(); String url = ApiSupport.baseUrl() + "/api/v1/lessons/" + lessonId;
    var gz = http.send(HttpRequest.newBuilder(URI.create(url)).header("Authorization", "Bearer " + tok).header("Accept-Encoding", "gzip").build(), HttpResponse.BodyHandlers.ofByteArray());
    assertEquals(200, gz.statusCode()); assertEquals("gzip", gz.headers().firstValue("Content-Encoding").orElse(""));
    byte[] plain = new GZIPInputStream(new ByteArrayInputStream(gz.body())).readAllBytes();
    assertTrue(gz.body().length < plain.length / 2, "compressed " + gz.body().length + " vs " + plain.length);
    assertEquals(lessonId, Json.parse(new String(plain, StandardCharsets.UTF_8)).get("id").asText());
    String etag = gz.headers().firstValue("ETag").orElseThrow(); assertEquals("private, no-cache", gz.headers().firstValue("Cache-Control").orElse(""));
    var again = http.send(HttpRequest.newBuilder(URI.create(url)).header("Authorization", "Bearer " + tok).header("If-None-Match", etag).build(), HttpResponse.BodyHandlers.ofByteArray());
    assertEquals(304, again.statusCode()); assertEquals(0, again.body().length);
    var me = http.send(HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + "/api/v1/me")).header("Authorization", "Bearer " + tok).build(), HttpResponse.BodyHandlers.ofString());
    assertEquals("no-store", me.headers().firstValue("Cache-Control").orElse(""));
    assertTrue(me.headers().firstValue("ETag").isEmpty());
  }

  @Test void syncScoresOfflineAnswersOnTheServerIsIdempotentAndPlacesThemAtTheTimeTheyWereAnswered() throws Exception {
    String s = PlanningIT.newStudent("offline"); String[] k = keys("q-phy-04");
    Instant two = Instant.now().minus(Duration.ofHours(2));
    ObjectNode wrong = answerEvent("q-phy-04", 1, k[1], two);
    var r = call("POST", "/api/v1/offline/sync", s, sync(wrong));
    assertEquals(200, r.status(), r.body().toString());
    assertEquals(1, r.body().get("applied").asInt());
    assertEquals("CONFIDENTLY_WRONG", r.body().get("results").get(0).get("outcome").asText(), "the server scored it; the client never says whether it was right");
    var replay = call("POST", "/api/v1/offline/sync", s, sync(wrong));
    assertEquals(1, replay.body().get("duplicates").asInt()); assertEquals(0, replay.body().get("applied").asInt());
    var row = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT source, created_at FROM practice_responses WHERE client_event_id = '" + wrong.get("clientEventId").asText() + "'").orElseThrow());
    assertEquals("OFFLINE", row.str("source"));
    assertTrue(Math.abs(Duration.between(two, row.instant("created_at")).toSeconds()) < 5);
    assertEquals(1, call("GET", "/api/v1/revision", s, null).body().get("items").size(), "offline answers count as evidence");
    ObjectNode future = answerEvent("q-phy-04", 1, k[0], Instant.now().plus(Duration.ofDays(1)));
    assertEquals(1, call("POST", "/api/v1/offline/sync", s, sync(future)).body().get("applied").asInt(), "a wrong device clock is clamped, not trusted");
    var after = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT created_at FROM practice_responses WHERE client_event_id = '" + future.get("clientEventId").asText() + "'").orElseThrow());
    assertFalse(after.instant("created_at").isAfter(Instant.now().plusSeconds(10)));
  }

  @Test void syncRejectsBadEventsOneByOneWithoutLosingTheGoodOnes() throws Exception {
    String s = PlanningIT.newStudent("offline2"); String[] k = keys("q-phy-04");
    sql("INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256) SELECT question_id, 2, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, 'draft-' || gen_random_uuid() FROM question_versions WHERE question_id = 'q-chem-01' AND version = 1 ON CONFLICT DO NOTHING");
    ObjectNode good = answerEvent("q-phy-04", 1, k[0], Instant.now().minusSeconds(600));
    ObjectNode old = answerEvent("q-phy-04", 1, k[0], Instant.now().minus(Duration.ofDays(40)));
    ObjectNode unknown = answerEvent("nope", 1, "A", Instant.now());
    ObjectNode badVersion = answerEvent("q-phy-04", 99, k[0], Instant.now());
    ObjectNode draft = answerEvent("q-chem-01", 2, "A", Instant.now());
    ObjectNode badShape = answerEvent("q-phy-04", 1, "ZZ", Instant.now());
    ObjectNode notUuid = answerEvent("q-phy-04", 1, k[0], Instant.now()).put("clientEventId", "not-a-uuid");
    var r = call("POST", "/api/v1/offline/sync", s, sync(old, unknown, badVersion, draft, badShape, notUuid, good)).body();
    assertEquals(1, r.get("applied").asInt()); assertEquals(6, r.get("rejected").asInt());
    assertEquals("APPLIED", r.get("results").get(6).get("status").asText());
    assertTrue(r.get("results").get(0).get("reason").asText().contains("30 days"));
    assertTrue(r.get("results").get(3).get("reason").asText().contains("never published"), "an unpublished version cannot be used as an answer-key oracle");
    assertEquals(400, call("POST", "/api/v1/offline/sync", s, o().put("events", "x")).status());
    ObjectNode many = o(); ArrayNode a = many.putArray("events"); for (int i = 0; i < 201; i++) a.add(o().put("type", "LESSON_PROGRESS"));
    assertEquals(400, call("POST", "/api/v1/offline/sync", s, many).status());
    assertEquals(403, call("POST", "/api/v1/offline/sync", TEACHER, sync(good)).status());
    assertEquals(401, ApiSupport.call("POST", "/api/v1/offline/sync", null, sync(good)).status());
  }

  @Test void aQuestionUpdatedAfterDownloadIsStillScoredAgainstTheVersionTheStudentSaw() throws Exception {
    String s = PlanningIT.newStudent("drift"); String[] k = keys("q-bio-10");
    sql("INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256) SELECT question_id, 2, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, 'drift-' || gen_random_uuid() FROM question_versions WHERE question_id = 'q-bio-10' AND version = 1 ON CONFLICT DO NOTHING");
    sql("INSERT INTO workflow_events(item_type, item_id, version, from_state, to_state, comment) SELECT 'QUESTION', 'q-bio-10', 1, 'IN_REVIEW', 'PUBLISHED', 'test' WHERE NOT EXISTS (SELECT 1 FROM workflow_events WHERE item_id = 'q-bio-10' AND to_state = 'PUBLISHED')");
    sql("UPDATE content_items SET published_version = 2 WHERE item_type = 'QUESTION' AND item_id = 'q-bio-10'");
    var r = call("POST", "/api/v1/offline/sync", s, sync(answerEvent("q-bio-10", 1, k[0], Instant.now().minusSeconds(60)))).body();
    assertEquals(1, r.get("applied").asInt(), r.toString());
    assertTrue(r.get("results").get(0).get("versionDrift").asBoolean());
    assertTrue(r.get("results").get(0).get("note").asText().contains("updated after you downloaded"));
    int stored = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT question_version FROM practice_responses WHERE user_id = (SELECT id FROM users WHERE email = '" + s + "') AND question_id = 'q-bio-10'").orElseThrow().integer("question_version"));
    assertEquals(1, stored, "recorded against the version the student saw");
  }

  @Test void offlineAnswersToQuestionsInARunningTestAreRefused() throws Exception {
    String s = PlanningIT.newStudent("offline3");
    var st = call("POST", "/api/v1/tests/demo-mixed-short-01/attempts", s, null);
    assertEquals(201, st.status(), st.body().toString());
    JsonNode q0 = st.body().get("items").get(0).get("question"); String qid = q0.get("id").asText();
    ObjectNode ev = answerEvent(qid, 1, "A", Instant.now().minusSeconds(30));
    if (q0.get("qtype").asText().equals("NUMERIC")) ev.putObject("answer").put("value", "1"); else ev.putObject("answer").putArray("selected").add(q0.get("options").get(0).get("id").asText());
    var r = call("POST", "/api/v1/offline/sync", s, sync(ev)).body();
    assertEquals("REJECTED", r.get("results").get(0).get("status").asText());
    assertTrue(r.get("results").get(0).get("reason").asText().contains("running test"));
  }

  @Test void lessonProgressMergesMonotonicallyAndRecallChecksStayOnline() throws Exception {
    String s = PlanningIT.newStudent("offline4");
    String lessonId = call("GET", "/api/v1/lessons", s, null).body().get("lessons").get(0).get("id").asText();
    ObjectNode read = o().put("type", "LESSON_PROGRESS").put("lessonId", lessonId).put("status", "READ").put("at", Instant.now().minusSeconds(120).toString()).put("selfRating", 4);
    ObjectNode opened = o().put("type", "LESSON_PROGRESS").put("lessonId", lessonId).put("status", "OPENED").put("at", Instant.now().minusSeconds(60).toString());
    ObjectNode recall = o().put("type", "LESSON_PROGRESS").put("lessonId", lessonId).put("status", "RECALL_CHECKED");
    ObjectNode ghost = o().put("type", "LESSON_PROGRESS").put("lessonId", "no-such-lesson").put("status", "READ");
    var r = call("POST", "/api/v1/offline/sync", s, sync(read, opened, recall, ghost)).body();
    assertEquals("APPLIED", r.get("results").get(0).get("status").asText());
    assertEquals("DUPLICATE", r.get("results").get(1).get("status").asText(), "an older OPENED can never undo READ");
    assertEquals("REJECTED", r.get("results").get(2).get("status").asText()); assertTrue(r.get("results").get(2).get("reason").asText().contains("online"));
    assertEquals("REJECTED", r.get("results").get(3).get("status").asText());
    var row = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT status, self_rating FROM lesson_progress WHERE user_id = (SELECT id FROM users WHERE email = '" + s + "') AND lesson_id = '" + lessonId + "'").orElseThrow());
    assertEquals("READ", row.str("status")); assertEquals(4, row.integer("self_rating"));
    var audit = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.query(c, "SELECT details FROM audit_log WHERE action = 'offline.sync' AND actor_id = (SELECT id FROM users WHERE email = '" + s + "')"));
    assertEquals(1, audit.size());
  }
}
