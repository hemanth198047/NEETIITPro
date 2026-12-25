package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Learner study tools [LRN-05/06/09/10]: bookmarks, highlights, notes, formulas, search, flashcards, daily set, alternate methods, previous-year labels, timer, milestones, effort board. */
class StudyToolsIT {
  static final String LESSON = "lesson-phy-projectile", ADMIN = "admin@demo.neetiitpro.local", AUTHOR = "author@neetiitpro.local", REVIEWER = "reviewer@neetiitpro.local", APPROVER = "approver@neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }

  @Test void bookmarksHighlightsNotesFormulasAndSearchArePrivate() throws Exception {
    String s = PlanningIT.newStudent("tools"), other = PlanningIT.newStudent("tools-other");
    assertEquals(200, call("PUT", "/api/v1/me/bookmarks", s, o().put("itemType", "LESSON").put("itemId", LESSON).put("collection", "Revise")).status());
    assertEquals(400, call("PUT", "/api/v1/me/bookmarks", s, o().put("itemType", "VIDEO").put("itemId", LESSON)).status());
    assertEquals(404, call("PUT", "/api/v1/me/bookmarks", s, o().put("itemType", "LESSON").put("itemId", "lesson-does-not-exist")).status());
    var bm = call("GET", "/api/v1/me/bookmarks", s, null).body();
    assertEquals(1, bm.get("bookmarks").size()); assertEquals("Revise", bm.at("/collections/0/name").asText()); assertTrue(bm.at("/bookmarks/0/available").asBoolean());
    assertEquals(0, call("GET", "/api/v1/me/bookmarks", other, null).body().get("bookmarks").size(), "bookmarks are per learner");

    assertEquals(400, call("POST", "/api/v1/me/highlights", s, o().put("lessonId", LESSON).put("sectionId", "no-such-section").put("excerpt", "x")).status());
    assertEquals(400, call("POST", "/api/v1/me/highlights", s, o().put("lessonId", LESSON).put("sectionId", "idea").put("excerpt", "x").put("colour", "RED")).status());
    var hl = call("POST", "/api/v1/me/highlights", s, o().put("lessonId", LESSON).put("sectionId", "idea").put("excerpt", "the key idea").put("colour", "GREEN"));
    assertEquals(201, hl.status(), hl.body().toString());
    assertEquals(1, call("GET", "/api/v1/me/highlights?lessonId=" + LESSON, s, null).body().get("highlights").size());
    assertFalse(call("DELETE", "/api/v1/me/highlights/" + hl.body().get("id").asLong(), other, null).body().get("deleted").asBoolean(), "someone else's highlight cannot be deleted");

    var note = call("POST", "/api/v1/me/notes", s, o().put("itemType", "GENERAL").put("body", "Remember: range is maximum at 45 degrees"));
    assertEquals(201, note.status()); long nid = note.body().get("id").asLong();
    assertEquals(400, call("POST", "/api/v1/me/notes", s, o().put("itemType", "LESSON").put("body", "missing id")).status());
    assertEquals(404, call("PUT", "/api/v1/me/notes/" + nid, other, o().put("body", "hijack")).status(), "notes are private");
    assertEquals(200, call("PUT", "/api/v1/me/notes/" + nid, s, o().put("body", "Range is maximum at 45 degrees on level ground")).status());

    var f1 = call("POST", "/api/v1/me/formulas/from-lesson", s, o().put("lessonId", LESSON)).body();
    assertTrue(f1.get("equationsInLesson").asInt() > 0); assertEquals(f1.get("equationsInLesson").asInt(), f1.get("added").asInt());
    assertEquals(0, call("POST", "/api/v1/me/formulas/from-lesson", s, o().put("lessonId", LESSON)).body().get("added").asInt(), "copying twice adds nothing");
    assertEquals(400, call("POST", "/api/v1/me/formulas", s, o().put("subject", "HISTORY").put("title", "t").put("latex", "x")).status());

    var found = call("GET", "/api/v1/me/search?q=45%20degrees", s, null).body();
    assertEquals(1, found.get("notes").size(), found.toString());
    assertEquals(0, call("GET", "/api/v1/me/search?q=45%20degrees", other, null).body().get("notes").size(), "search never shows another learner's notes");
    assertTrue(call("GET", "/api/v1/me/search?q=projectile", s, null).body().get("lessons").size() >= 1);
    assertEquals(400, call("GET", "/api/v1/me/search?q=a", s, null).status());
    assertEquals(200, call("GET", "/api/v1/me/search?q=100%25_", s, null).status(), "wildcards are escaped");
    assertEquals(403, call("GET", "/api/v1/me/bookmarks", "teacher@demo.neetiitpro.local", null).status());
  }

  @Test void flashcardsComeFromReadLessonsAndFollowTheSchedule() throws Exception {
    String s = PlanningIT.newStudent("cards");
    assertEquals(0, call("GET", "/api/v1/me/flashcards/due", s, null).body().get("cards").size(), "no cards before reading a lesson");
    assertEquals(200, call("POST", "/api/v1/lessons/" + LESSON + "/progress", s, o().put("status", "READ")).status());
    var due = call("GET", "/api/v1/me/flashcards/due", s, null).body().get("cards");
    assertTrue(due.size() > 0); assertTrue(due.get(0).get("isNew").asBoolean());
    int idx = due.get(0).get("cardIndex").asInt();
    assertEquals(400, call("POST", "/api/v1/me/flashcards/review", s, o().put("lessonId", LESSON).put("cardIndex", idx).put("grade", 9)).status());
    assertEquals(404, call("POST", "/api/v1/me/flashcards/review", s, o().put("lessonId", LESSON).put("cardIndex", 999).put("grade", 4)).status());
    var r = call("POST", "/api/v1/me/flashcards/review", s, o().put("lessonId", LESSON).put("cardIndex", idx).put("grade", 5)).body();
    assertEquals(1, r.get("intervalDays").asInt());
    for (JsonNode c : call("GET", "/api/v1/me/flashcards/due", s, null).body().get("cards")) assertNotEquals(idx, c.get("cardIndex").asInt(), "a reviewed card is not due again today");
  }

  @Test void flashcardsCanBeRevisedOneSubjectAtATime() throws Exception {
    String s = PlanningIT.newStudent("biorev");
    for (String l : List.of("learn-bio-cell", "learn-phy-kinematics"))
      assertEquals(200, call("POST", "/api/v1/lessons/" + l + "/progress", s, o().put("status", "READ")).status());
    var bio = call("GET", "/api/v1/me/flashcards/due?subject=BIOLOGY", s, null).body().get("cards");
    assertTrue(bio.size() > 0);
    for (JsonNode c : bio) assertEquals("learn-bio-cell", c.get("lessonId").asText(), "only biology cards: " + c);
    boolean phy = false; for (JsonNode c : call("GET", "/api/v1/me/flashcards/due", s, null).body().get("cards")) phy |= c.get("lessonId").asText().equals("learn-phy-kinematics");
    assertTrue(phy, "without a filter every read lesson counts");
    // a reviewed biology card later shows up in the per-subject count of reviews due
    PlanningIT.sql("INSERT INTO flashcard_reviews(user_id, lesson_id, card_index, ease, interval_days, repetitions, due_on, last_grade, reviews) "
        + "SELECT id, 'learn-bio-cell', 0, 2.5, 1, 1, current_date - 1, 4, 1 FROM users WHERE email = '" + s + "'");
    assertEquals(1, call("GET", "/api/v1/me/flashcards/due?subject=PHYSICS", s, null).body().at("/dueBySubject/BIOLOGY").asInt());
    assertEquals(400, call("GET", "/api/v1/me/flashcards/due?subject=HISTORY", s, null).status());
  }

  @Test void dailySetIsFixedForTheDay() throws Exception {
    String s = PlanningIT.newStudent("daily");
    JsonNode a = call("GET", "/api/v1/me/daily-practice", s, null).body(), b = call("GET", "/api/v1/me/daily-practice", s, null).body();
    assertTrue(a.get("total").asInt() > 0, a.toString());
    List<String> ia = new ArrayList<>(), ib = new ArrayList<>();
    a.get("items").forEach(i -> ia.add(i.at("/question/id").asText())); b.get("items").forEach(i -> ib.add(i.at("/question/id").asText()));
    assertEquals(ia, ib); assertEquals(0, a.get("done").asInt());
    for (JsonNode i : a.get("items")) { assertFalse(i.get("reason").asText().isBlank()); assertNull(i.get("question").get("answerKey"), "no keys in the set"); }
    PlanningIT.answer(s, a.get("items").get(0).get("question"), "MEDIUM");
    assertEquals(1, call("GET", "/api/v1/me/daily-practice", s, null).body().get("done").asInt());
  }

  @Test void alternateMethodsNeedADifferentReviewerAndAnAnswerFirst() throws Exception {
    String s = PlanningIT.newStudent("alt"), qid = QualityIT.question("PHYSICS", "PHY.KIN.PROJECTILE", "SINGLE", "{\"correct\":[\"B\"]}");
    assertEquals(403, call("POST", "/api/v1/studio/questions/" + qid + "/alt-solutions", REVIEWER, o().put("methodTitle", "By energy").put("body", "Use conservation of energy instead.")).status());
    var add = call("POST", "/api/v1/studio/questions/" + qid + "/alt-solutions", AUTHOR, o().put("methodTitle", "By energy").put("body", "Use conservation of energy instead."));
    assertEquals(201, add.status(), add.body().toString()); long aid = add.body().get("id").asLong();
    assertEquals(403, call("POST", "/api/v1/studio/alt-solutions/" + aid + "/approve", AUTHOR, null).status());
    assertEquals(403, call("GET", "/api/v1/practice/questions/" + qid + "/alt-solutions", s, null).status(), "methods would give the answer away before answering");
    assertEquals(200, call("POST", "/api/v1/studio/alt-solutions/" + aid + "/approve", REVIEWER, null).status());
    var ans = call("POST", "/api/v1/practice/answer", s, o().put("questionId", qid).put("clientEventId", UUID.randomUUID().toString()).put("hintsUsed", 0).put("timeMs", 30000).set("answer", o().set("selected", Json.arr().add("A"))));
    assertEquals(200, ans.status(), ans.body().toString());
    var m = call("GET", "/api/v1/practice/questions/" + qid + "/alt-solutions", s, null);
    assertEquals(200, m.status(), m.body().toString()); assertEquals(1, m.body().get("methods").size()); assertEquals("By energy", m.body().at("/methods/0/methodTitle").asText());
  }

  @Test void previousYearLabelsNeedALicence() throws Exception {
    String qid = QualityIT.question("PHYSICS", "PHY.KIN.PROJECTILE", "SINGLE", "{\"correct\":[\"A\"]}");
    ObjectNode b = o().put("examCode", "NEET_UG").put("year", 2024).put("rightsReference", "Licence 2025-17 with publisher");
    assertEquals(403, call("PUT", "/api/v1/studio/questions/" + qid + "/pyq", AUTHOR, b).status());
    var no = call("PUT", "/api/v1/studio/questions/" + qid + "/pyq", APPROVER, b);
    assertEquals(409, no.status()); assertEquals("RIGHTS_FIRST", no.body().get("error").asText());
    PlanningIT.sql("UPDATE content_items SET rights_status = 'LICENSED' WHERE item_id = '" + qid + "'");
    assertEquals(400, call("PUT", "/api/v1/studio/questions/" + qid + "/pyq", APPROVER, o().put("examCode", "NEET_UG").put("year", 1800).put("rightsReference", "Licence 2025-17")).status());
    var ok = call("PUT", "/api/v1/studio/questions/" + qid + "/pyq", APPROVER, b);
    assertEquals(200, ok.status(), ok.body().toString()); assertEquals("NEET-UG 2024", ok.body().get("label").asText());
    assertTrue(call("GET", "/api/v1/me/pyq?exam=NEET_UG", PlanningIT.newStudent("pyq"), null).body().toString().contains(qid));
  }

  @Test void studyTimerCapsReportedFocusAtElapsedTime() throws Exception {
    String s = PlanningIT.newStudent("timer");
    assertEquals(400, call("POST", "/api/v1/me/study-sessions", s, o().put("mode", "FOCUS").put("plannedMinutes", 1)).status());
    var st = call("POST", "/api/v1/me/study-sessions", s, o().put("mode", "POMODORO").put("plannedMinutes", 25).put("topic", "Projectiles"));
    assertEquals(201, st.status(), st.body().toString()); String sid = st.body().get("id").asText();
    var end = call("POST", "/api/v1/me/study-sessions/" + sid + "/end", s, o().put("focusMinutes", 500).put("interruptions", 1)).body();
    assertTrue(end.get("capped").asBoolean()); assertTrue(end.get("focusMinutes").asInt() <= 2, "cannot report more focus than the time that passed");
    assertEquals(409, call("POST", "/api/v1/me/study-sessions/" + sid + "/end", s, o().put("focusMinutes", 1).put("interruptions", 0)).status());
    assertEquals(404, call("POST", "/api/v1/me/study-sessions/" + sid + "/end", PlanningIT.newStudent("timer2"), o().put("focusMinutes", 1).put("interruptions", 0)).status());
    var ms = call("GET", "/api/v1/me/milestones", s, null).body();
    assertTrue(ms.get("milestones").size() > 5); assertTrue(ms.get("note").asText().contains("not a score"));
  }

  @Test void effortBoardIsOptInAliasOnlyAndHiddenWhenSmall() throws Exception {
    PlanningIT.sql("DELETE FROM feature_flag_overrides WHERE key = 'leaderboard.enabled'");
    String s = PlanningIT.newStudent("board");
    var off = call("GET", "/api/v1/leaderboard", s, null);
    assertEquals(404, off.status(), "the board is off by default"); assertEquals("FEATURE_OFF", off.body().get("error").asText());
    try {
      assertEquals(200, call("PUT", "/api/v1/admin/flags/leaderboard.enabled", ADMIN, o().put("instituteOverride", true)).status());
      assertEquals(400, call("PUT", "/api/v1/me/leaderboard", s, o().put("optIn", true).put("alias", "Planner X")).status(), "aliases may not contain the learner's name");
      PlanningIT.sql("DELETE FROM leaderboard_optin WHERE tenant_id = (SELECT tenant_id FROM users WHERE email = '" + s + "')");
      assertEquals(200, call("PUT", "/api/v1/me/leaderboard", s, o().put("optIn", true).put("alias", "Comet 1")).status());
      var small = call("GET", "/api/v1/leaderboard", s, null).body();
      assertEquals(0, small.get("rows").size()); assertTrue(small.get("hidden").asText().contains("at least"));
      for (int i = 2; i <= 5; i++) assertEquals(200, call("PUT", "/api/v1/me/leaderboard", PlanningIT.newStudent("board" + i), o().put("optIn", true).put("alias", "Comet " + i)).status());
      String s6 = PlanningIT.newStudent("board6");
      assertEquals(409, call("PUT", "/api/v1/me/leaderboard", s6, o().put("optIn", true).put("alias", "comet 1")).status(), "aliases are unique, ignoring case");
      var full = call("GET", "/api/v1/leaderboard", s, null).body();
      assertEquals(5, full.get("rows").size(), full.toString());
      for (JsonNode r : full.get("rows")) { assertEquals(3, r.size(), "alias and effort only"); assertFalse(r.toString().contains("@")); }
      assertFalse(call("GET", "/api/v1/leaderboard", s6, null).body().get("optedIn").asBoolean());
      assertEquals(0, call("GET", "/api/v1/leaderboard", s6, null).body().get("rows").size(), "only members see the board");
    } finally {
      call("PUT", "/api/v1/admin/flags/leaderboard.enabled", ADMIN, o().putNull("instituteOverride"));
    }
  }

  @Test void oneQuestionOpensInPracticeButNotDuringATest() throws Exception {
    String s = PlanningIT.newStudent("one");
    var q = call("GET", "/api/v1/practice/questions/q-phy-04", s, null);
    assertEquals(200, q.status(), q.body().toString());
    assertNull(q.body().at("/question/answerKey").textValue(), "no key before answering"); assertTrue(q.body().get("question").has("previousYear"));
    assertEquals(404, call("GET", "/api/v1/practice/questions/q-does-not-exist", s, null).status());
    assertEquals(403, call("GET", "/api/v1/practice/questions/q-phy-04", "teacher@demo.neetiitpro.local", null).status());
    String tid = "it-one-" + UUID.randomUUID().toString().substring(0, 6);
    ApiSupport.createTest(tid, 600, "q-phy-04", "q-chem-04");
    assertEquals(201, call("POST", "/api/v1/tests/" + tid + "/attempts", s, null).status());
    var during = call("GET", "/api/v1/practice/questions/q-phy-04", s, null);
    assertEquals(409, during.status(), "the solution would give the test away"); assertEquals("IN_ACTIVE_TEST", during.body().get("error").asText());
  }
}
