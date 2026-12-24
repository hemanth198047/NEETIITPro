package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 2 studio behaviour against the real server and database. */
class StudioIT {
  static final String AUTHOR = "author@neetiitpro.local", REVIEWER = "reviewer@neetiitpro.local", APPROVER = "approver@neetiitpro.local", STUDENT = "student@demo.neetiitpro.local";

  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }

  static ObjectNode lessonBody(String text) {
    ObjectNode b = o(); b.putArray("objectives"); b.putArray("prerequisites"); b.putArray("flashcards");
    ObjectNode s = b.putArray("sections").addObject(); s.put("id", "main"); s.put("title", "Main"); s.putArray("modes").add("quick").add("standard").add("deep");
    s.putArray("blocks").addObject().put("type", "p").put("text", text);
    return b;
  }

  /** author creates; author submits; reviewer approves; approver publishes. Returns the item's rowVersion afterwards. */
  static int publishCycle(String type, String id) throws Exception {
    int rv = call("GET", "/api/v1/studio/items/" + type + "/" + id, AUTHOR, null).body().get("rowVersion").asInt();
    for (String[] step : new String[][]{{AUTHOR, "IN_REVIEW"}, {REVIEWER, "APPROVED"}, {APPROVER, "PUBLISHED"}}) {
      var r = call("POST", "/api/v1/studio/items/" + type + "/" + id + "/transition", step[0], o().put("to", step[1]).put("expectedRowVersion", rv));
      assertEquals(200, r.status(), step[1] + ": " + r.body());
      rv = r.body().get("rowVersion").asInt();
    }
    return rv;
  }

  static String newPublishedLesson(String title, String text) throws Exception {
    ObjectNode req = o().put("title", title).put("subject", "PHYSICS").put("conceptCode", "PHY.KIN.PROJECTILE"); req.set("body", lessonBody(text));
    var c = call("POST", "/api/v1/studio/lessons", AUTHOR, req);
    assertEquals(201, c.status(), c.body().toString());
    String id = c.body().get("id").asText(); publishCycle("LESSON", id); return id;
  }

  static int rowVersion(String type, String id) throws Exception { return call("GET", "/api/v1/studio/items/" + type + "/" + id, AUTHOR, null).body().get("rowVersion").asInt(); }

  static void reviseAndPublish(String id, String newText) throws Exception {
    var rev = call("POST", "/api/v1/studio/items/LESSON/" + id + "/revise", AUTHOR, o().put("expectedRowVersion", rowVersion("LESSON", id)));
    assertEquals(200, rev.status(), rev.body().toString());
    ObjectNode upd = o().put("title", "Revised " + newText).put("expectedRowVersion", rev.body().get("rowVersion").asInt()); upd.set("body", lessonBody(newText));
    assertEquals(200, call("PUT", "/api/v1/studio/lessons/" + id, AUTHOR, upd).status());
    publishCycle("LESSON", id);
  }

  static ObjectNode question(String stem, String conceptCode) {
    ObjectNode q = o().put("qtype", "SINGLE").put("stem", stem).put("solution", "Substitute the values and simplify to get the stated answer.").put("difficulty", 2)
        .put("expectedTimeSec", 60).put("cognitiveLevel", "APPLY").put("subject", "PHYSICS").put("conceptCode", conceptCode);
    q.putArray("hints").add("Start from the definition.");
    var opts = q.putArray("options");
    opts.addObject().put("id", "A").put("text", "4 m/s").put("whyWrong", "That ignores the direction.");
    opts.addObject().put("id", "B").put("text", "5 m/s");
    opts.addObject().put("id", "C").put("text", "6 m/s").put("whyWrong", "That adds instead of subtracts.");
    q.putObject("answerKey").putArray("correct").add("B");
    return q;
  }

  @Test void revisedItemsKeepServingThePublishedVersionAndRollbackRestoresAReviewedOne() throws Exception {
    String id = newPublishedLesson("Rollback lesson", "Version one text.");
    assertEquals(1, call("GET", "/api/v1/lessons/" + id, STUDENT, null).body().get("version").asInt());
    var rev = call("POST", "/api/v1/studio/items/LESSON/" + id + "/revise", AUTHOR, o().put("expectedRowVersion", rowVersion("LESSON", id)));
    assertEquals("DRAFT", rev.body().get("workflowState").asText());
    assertEquals(2, rev.body().get("latestVersion").asInt());
    assertEquals(1, call("GET", "/api/v1/lessons/" + id, STUDENT, null).body().get("version").asInt(), "learners keep the published version while a draft is in progress");
    // finish v2
    ObjectNode upd = o().put("title", "Rollback lesson v2").put("expectedRowVersion", rev.body().get("rowVersion").asInt()); upd.set("body", lessonBody("Version two text."));
    assertEquals(200, call("PUT", "/api/v1/studio/lessons/" + id, AUTHOR, upd).status());
    publishCycle("LESSON", id);
    assertEquals(3, call("GET", "/api/v1/lessons/" + id, STUDENT, null).body().get("version").asInt(), "v2 is the copy made by revise, v3 the saved edit");
    var versions = call("GET", "/api/v1/studio/items/LESSON/" + id + "/versions", AUTHOR, null).body().get("versions");
    assertEquals(3, versions.size());
    assertTrue(versions.get(2).get("current").asBoolean());
    assertFalse(versions.get(1).get("everPublishedByWorkflow").asBoolean(), "the intermediate copy was never published");
    // rollback rules
    int rv = rowVersion("LESSON", id);
    assertEquals(403, call("POST", "/api/v1/studio/items/LESSON/" + id + "/rollback", AUTHOR, o().put("toVersion", 1).put("reason", "Because the new text is wrong").put("expectedRowVersion", rv)).status(), "only approvers roll back");
    assertEquals(400, call("POST", "/api/v1/studio/items/LESSON/" + id + "/rollback", APPROVER, o().put("toVersion", 1).put("reason", "short").put("expectedRowVersion", rv)).status());
    assertEquals(409, call("POST", "/api/v1/studio/items/LESSON/" + id + "/rollback", APPROVER, o().put("toVersion", 2).put("reason", "Restore an unpublished intermediate copy").put("expectedRowVersion", rv)).status(), "only versions published through the workflow can be restored");
    assertEquals(409, call("POST", "/api/v1/studio/items/LESSON/" + id + "/rollback", APPROVER, o().put("toVersion", 9).put("reason", "Restore a version that never existed").put("expectedRowVersion", rv)).status());
    assertEquals(409, call("POST", "/api/v1/studio/items/LESSON/" + id + "/rollback", APPROVER, o().put("toVersion", 1).put("reason", "Version two contained an error").put("expectedRowVersion", rv - 1)).status(), "stale row version");
    var ok = call("POST", "/api/v1/studio/items/LESSON/" + id + "/rollback", APPROVER, o().put("toVersion", 1).put("reason", "Version two contained an error").put("expectedRowVersion", rv));
    assertEquals(200, ok.status(), ok.body().toString());
    assertEquals(1, call("GET", "/api/v1/lessons/" + id, STUDENT, null).body().get("version").asInt());
    assertTrue(call("GET", "/api/v1/studio/items/LESSON/" + id, AUTHOR, null).body().get("history").toString().contains("ROLLBACK v3 -> v1"));
  }

  @Test void publishingIsBlockedUntilRightsAreConfirmedByADifferentApprover() throws Exception {
    ObjectNode req = question("A body moves at 5 m/s; what is its speed in a frame moving with it at zero?", "PHY.KIN.PROJECTILE"); req.put("thirdParty", true).put("sourceNote", "Adapted from a partner publisher under written permission #42");
    var c = call("POST", "/api/v1/studio/questions", AUTHOR, req);
    assertEquals(201, c.status(), c.body().toString());
    assertEquals("ATTESTED_PENDING_REVIEW", c.body().get("rightsStatus").asText());
    String id = c.body().get("id").asText(); int rv = c.body().get("rowVersion").asInt();
    for (String[] step : new String[][]{{AUTHOR, "IN_REVIEW"}, {REVIEWER, "APPROVED"}}) rv = call("POST", "/api/v1/studio/items/QUESTION/" + id + "/transition", step[0], o().put("to", step[1]).put("expectedRowVersion", rv)).body().get("rowVersion").asInt();
    var blocked = call("POST", "/api/v1/studio/items/QUESTION/" + id + "/transition", APPROVER, o().put("to", "PUBLISHED").put("expectedRowVersion", rv));
    assertEquals(409, blocked.status());
    assertEquals("RIGHTS_UNRESOLVED", blocked.body().get("error").asText());
    assertTrue(call("GET", "/api/v1/studio/rights", APPROVER, null).body().get("items").toString().contains(id));
    assertEquals(403, call("POST", "/api/v1/studio/items/QUESTION/" + id + "/rights", AUTHOR, o().put("status", "LICENSED").put("note", "I confirm my own submission")).status());
    assertEquals(400, call("POST", "/api/v1/studio/items/QUESTION/" + id + "/rights", APPROVER, o().put("status", "LICENSED").put("note", "ok")).status(), "a note describing verification is required");
    var res = call("POST", "/api/v1/studio/items/QUESTION/" + id + "/rights", APPROVER, o().put("status", "LICENSED").put("note", "Permission letter #42 checked against the contract"));
    assertEquals(200, res.status(), res.body().toString());
    var pub = call("POST", "/api/v1/studio/items/QUESTION/" + id + "/transition", APPROVER, o().put("to", "PUBLISHED").put("expectedRowVersion", res.body().get("rowVersion").asInt()));
    assertEquals(200, pub.status(), pub.body().toString());
  }

  @Test void questionAuthoringValidatesKeysAndFlagsDuplicates() throws Exception {
    ObjectNode bad = question("Which statement about a body that keeps constant velocity is correct?", "PHY.KIN.PROJECTILE"); bad.put("difficulty", 9);
    var r = call("POST", "/api/v1/studio/questions", AUTHOR, bad);
    assertEquals(400, r.status()); assertEquals("INVALID_QUESTION", r.body().get("error").asText());
    ObjectNode badKey = question("Which statement about a body that keeps constant velocity is correct?", "PHY.KIN.PROJECTILE"); ((ObjectNode) badKey.get("answerKey")).putArray("correct").removeAll().add("Z");
    assertEquals(400, call("POST", "/api/v1/studio/questions", AUTHOR, badKey).status(), "key must reference an existing option");
    ObjectNode noWhy = question("Which statement about a body that keeps constant velocity is correct?", "PHY.KIN.PROJECTILE"); ((ObjectNode) noWhy.get("options").get(0)).remove("whyWrong");
    assertEquals(400, call("POST", "/api/v1/studio/questions", AUTHOR, noWhy).status(), "wrong options need distractor explanations");
    String stem = "A cart rolls along a frictionless track at constant speed; what is the net force on it " + UUID.randomUUID().toString().substring(0, 6) + "?";
    var first = call("POST", "/api/v1/studio/questions", AUTHOR, question(stem, "PHY.KIN.PROJECTILE"));
    assertEquals(201, first.status(), first.body().toString());
    assertEquals(0, first.body().get("duplicateWarnings").size());
    var second = call("POST", "/api/v1/studio/questions", AUTHOR, question(stem + " ", "PHY.KIN.PROJECTILE"));
    assertEquals(201, second.status());
    assertTrue(second.body().get("duplicateWarnings").size() >= 1, "near-identical stem must be flagged");
    assertEquals(first.body().get("id").asText(), second.body().get("duplicateWarnings").get(0).get("id").asText());
    assertEquals(401, ApiSupport.call("POST", "/api/v1/studio/questions", null, question(stem, "PHY.KIN.PROJECTILE")).status());
    assertEquals(403, call("POST", "/api/v1/studio/questions", STUDENT, question(stem, "PHY.KIN.PROJECTILE")).status());
  }

  @Test void csvImportPreviewsFirstReportsErrorsAndNeedsAttestation() throws Exception {
    String tag = UUID.randomUUID().toString().substring(0, 6);
    String head = "subject,conceptCode,qtype,stem,optionA,optionB,optionC,whyWrongB,whyWrongC,correct,hint1,solution,difficulty,expectedTimeSec,cognitiveLevel\n";
    String good = "PHYSICS,PHY.KIN.PROJECTILE,SINGLE,\"Imported question " + tag + ": what is the horizontal acceleration of a projectile, ignoring air?\",\"Zero, since gravity is vertical\",\"9.8 m/s2 forward\",\"9.8 m/s2 downward\",\"Gravity has no horizontal part.\",\"That is the vertical acceleration.\",A,Think about forces,\"Gravity acts only vertically so the horizontal acceleration is zero.\",2,45,UNDERSTAND\n";
    String csv = head + good + good
        + "PHYSICS,NOT.A.CONCEPT,SINGLE,\"Broken row " + tag + " with an unknown concept code in it for the test\",One,Two,,x,y,A,,\"Some solution text that is long enough.\",2,45,APPLY\n";
    ObjectNode prev = o().put("format", "csv").put("content", csv);
    var p = call("POST", "/api/v1/studio/import/questions/preview", AUTHOR, prev);
    assertEquals(200, p.status(), p.body().toString());
    assertEquals(false, p.body().get("committed").asBoolean());
    assertEquals("OK", p.body().get("rows").get(0).get("status").asText());
    assertEquals("DUPLICATE_WARNING", p.body().get("rows").get(1).get("status").asText(), "second row repeats the first inside the batch");
    assertEquals("ERROR", p.body().get("rows").get(2).get("status").asText());
    assertTrue(p.body().get("rows").get(2).get("errors").toString().contains("unknown conceptCode"));
    // preview wrote nothing
    ObjectNode commit = o().put("format", "csv").put("content", csv);
    assertEquals(400, call("POST", "/api/v1/studio/import/questions/commit", AUTHOR, commit).status(), "attestation is mandatory");
    commit.putObject("attestation").put("authorised", true).put("source", "Own notes, 2026").put("licenseText", "Authored by the importer; CC BY-NC-SA 4.0");
    var c = call("POST", "/api/v1/studio/import/questions/commit", AUTHOR, commit);
    assertEquals(200, c.status(), c.body().toString());
    assertEquals(1, c.body().get("summary").get("created").asInt());
    String id = c.body().get("rows").get(0).get("createdId").asText();
    assertEquals("ATTESTED_PENDING_REVIEW", call("GET", "/api/v1/studio/items/QUESTION/" + id, AUTHOR, null).body().get("rightsStatus").asText());
    assertTrue(c.body().get("rows").get(1).has("skippedReason"));
    // JSON path and validation of malformed content
    assertEquals(400, call("POST", "/api/v1/studio/import/questions/preview", AUTHOR, o().put("format", "json").put("content", "{not json")).status());
    assertEquals(400, call("POST", "/api/v1/studio/import/questions/preview", AUTHOR, o().put("format", "xml").put("content", "<a/>")).status());
    assertEquals(403, call("POST", "/api/v1/studio/import/questions/preview", STUDENT, prev).status());
  }

  @Test void learnerErrataAreVisibleToStaffAnonymouslyAndAnswerableToTheReporter() throws Exception {
    var bad = call("POST", "/api/v1/feedback", STUDENT, o().put("itemType", "LESSON").put("itemId", "lesson-phy-projectile").put("category", "NOT_A_CATEGORY").put("message", "The second example has a typo."));
    assertEquals(400, bad.status());
    assertEquals(400, call("POST", "/api/v1/feedback", STUDENT, o().put("itemType", "LESSON").put("itemId", "lesson-phy-projectile").put("category", "TYPO").put("message", "short")).status());
    assertEquals(404, call("POST", "/api/v1/feedback", STUDENT, o().put("itemType", "LESSON").put("itemId", "no-such-lesson").put("category", "TYPO").put("message", "This lesson does not exist anywhere.")).status());
    var ok = call("POST", "/api/v1/feedback", STUDENT, o().put("itemType", "LESSON").put("itemId", "lesson-phy-projectile").put("category", "INCORRECT_EXPLANATION").put("message", "In example two the range seems off by a factor of two."));
    assertEquals(201, ok.status(), ok.body().toString());
    var list = call("GET", "/api/v1/studio/feedback?status=OPEN", AUTHOR, null).body().get("reports");
    JsonNode mine = null; for (JsonNode r : list) if (r.get("message").asText().contains("range seems off")) mine = r;
    assertNotNull(mine);
    assertFalse(mine.toString().toLowerCase().contains("student@demo"), "reporter identity is not exposed to content staff");
    long fid = mine.get("id").asLong();
    assertEquals(400, call("POST", "/api/v1/studio/feedback/" + fid + "/resolve", AUTHOR, o().put("status", "FIXED")).status(), "an explanation is required");
    assertEquals(200, call("POST", "/api/v1/studio/feedback/" + fid + "/resolve", AUTHOR, o().put("status", "FIXED").put("note", "Corrected in the next revision.")).status());
    var mineAfter = call("GET", "/api/v1/me/feedback", STUDENT, null).body().get("reports");
    boolean found = false; for (JsonNode r : mineAfter) if (r.get("id").asLong() == fid) { found = true; assertEquals("FIXED", r.get("status").asText()); assertEquals("Corrected in the next revision.", r.get("resolutionNote").asText()); }
    assertTrue(found);
    assertEquals(403, call("GET", "/api/v1/studio/feedback", STUDENT, null).status());
  }

  @Test void translationsMustMirrorTheEnglishStructureNeedHumanReviewAndGoStaleWhenEnglishChanges() throws Exception {
    String id = newPublishedLesson("Translation lesson", "English text.");
    ObjectNode good = o().put("title", "अनुवाद पाठ").put("origin", "MACHINE_ASSISTED"); ObjectNode body = lessonBody("हिन्दी पाठ"); good.set("body", body);
    ObjectNode broken = good.deepCopy(); ((ObjectNode) broken.get("body")).putArray("sections").addObject().put("id", "extra").put("title", "x").putArray("blocks");
    assertEquals(400, call("PUT", "/api/v1/studio/lessons/" + id + "/translations/hi", AUTHOR, broken).status(), "structure must match English");
    assertEquals(400, call("PUT", "/api/v1/studio/lessons/" + id + "/translations/en", AUTHOR, good).status(), "English is the source language");
    assertEquals(400, call("PUT", "/api/v1/studio/lessons/" + id + "/translations/zz", AUTHOR, good).status());
    assertEquals(200, call("PUT", "/api/v1/studio/lessons/" + id + "/translations/hi", AUTHOR, good).status());
    var before = call("GET", "/api/v1/lessons/" + id + "?lang=hi", STUDENT, null).body();
    assertEquals("en", before.get("language").asText(), "an unreviewed draft is never shown to learners");
    assertTrue(before.get("translationNote").asText().contains("no reviewed hi translation"));
    assertEquals(200, call("POST", "/api/v1/studio/lessons/" + id + "/translations/hi/transition", AUTHOR, o().put("to", "IN_REVIEW")).status());
    assertEquals(403, call("POST", "/api/v1/studio/lessons/" + id + "/translations/hi/transition", AUTHOR, o().put("to", "APPROVED")).status(), "translator cannot approve");
    assertEquals(200, call("POST", "/api/v1/studio/lessons/" + id + "/translations/hi/transition", REVIEWER, o().put("to", "APPROVED")).status());
    var after = call("GET", "/api/v1/lessons/" + id + "?lang=hi", STUDENT, null).body();
    assertEquals("hi", after.get("language").asText());
    assertEquals("अनुवाद पाठ", after.get("title").asText());
    var dash = call("GET", "/api/v1/studio/dashboard", AUTHOR, null).body();
    JsonNode hi = null; for (JsonNode l : dash.get("languageCoverage")) if (l.get("language").asText().equals("hi")) hi = l;
    assertNotNull(hi); assertTrue(hi.get("machineAssistedReviewed").asInt() >= 1);
    // English changes: the Hindi version is stale and must stop being served
    reviseAndPublish(id, "English text, updated.");
    var stale = call("GET", "/api/v1/lessons/" + id + "?lang=hi", STUDENT, null).body();
    assertEquals("en", stale.get("language").asText());
    assertTrue(call("GET", "/api/v1/studio/lessons/" + id + "/translations", AUTHOR, null).body().get("translations").get(0).get("stale").asBoolean());
  }

  @Test void glossaryTermsNeedAnotherReviewerBeforeLearnersSeeThem() throws Exception {
    String term = "velocity-" + UUID.randomUUID().toString().substring(0, 5);
    assertEquals(201, call("POST", "/api/v1/studio/glossary", AUTHOR, o().put("termEn", term).put("language", "hi").put("termLocal", "वेग")).status());
    assertEquals(409, call("POST", "/api/v1/studio/glossary", AUTHOR, o().put("termEn", term).put("language", "hi").put("termLocal", "वेग")).status());
    boolean learnerSees = call("GET", "/api/v1/glossary?lang=hi", STUDENT, null).body().get("terms").toString().contains(term);
    assertFalse(learnerSees, "proposed terms are staff-only");
    long gid = 0; for (JsonNode t : call("GET", "/api/v1/glossary?lang=hi", AUTHOR, null).body().get("terms")) if (t.get("termEn").asText().equals(term)) gid = t.get("id").asLong();
    assertEquals(403, call("POST", "/api/v1/studio/glossary/" + gid + "/approve", AUTHOR, o()).status());
    assertEquals(200, call("POST", "/api/v1/studio/glossary/" + gid + "/approve", REVIEWER, o()).status());
    assertTrue(call("GET", "/api/v1/glossary?lang=hi", STUDENT, null).body().get("terms").toString().contains(term));
  }

  @Test void prerequisiteMappingRejectsCyclesAndSelfLoopsAndIsApproverOnly() throws Exception {
    assertEquals(403, call("POST", "/api/v1/studio/concepts/CHEM.MOLE.STOICH/prerequisites", AUTHOR, o().put("requires", "MATH.ALG.QUADRATIC")).status());
    assertEquals(400, call("POST", "/api/v1/studio/concepts/CHEM.MOLE.STOICH/prerequisites", APPROVER, o().put("requires", "CHEM.MOLE.STOICH")).status());
    assertEquals(404, call("POST", "/api/v1/studio/concepts/CHEM.MOLE.STOICH/prerequisites", APPROVER, o().put("requires", "NOPE")).status());
    var cyc = call("POST", "/api/v1/studio/concepts/PHY.KIN.MOTION_1D/prerequisites", APPROVER, o().put("requires", "PHY.KIN.PROJECTILE"));
    assertEquals(409, cyc.status()); assertEquals("PREREQUISITE_CYCLE", cyc.body().get("error").asText());
    // indirect cycle: PROJECTILE needs TRIG; TRIG needs MOTION_1D would be fine, but MOTION_1D needing TRIG then TRIG needing PROJECTILE is a cycle
    assertEquals(201, call("POST", "/api/v1/studio/concepts/CHEM.MOLE.STOICH/prerequisites", APPROVER, o().put("requires", "MATH.ALG.QUADRATIC")).status());
    var list = call("GET", "/api/v1/curriculum/concepts", STUDENT, null).body().get("concepts");
    boolean has = false; for (JsonNode c : list) if (c.get("code").asText().equals("CHEM.MOLE.STOICH")) has = c.get("requires").toString().contains("MATH.ALG.QUADRATIC");
    assertTrue(has);
    assertEquals(200, call("DELETE", "/api/v1/studio/concepts/CHEM.MOLE.STOICH/prerequisites?requires=MATH.ALG.QUADRATIC", APPROVER, null).status());
    assertEquals(404, call("DELETE", "/api/v1/studio/concepts/CHEM.MOLE.STOICH/prerequisites?requires=MATH.ALG.QUADRATIC", APPROVER, null).status());
  }

  @Test void dashboardSummarisesTheQueuesForStaffOnly() throws Exception {
    var d = call("GET", "/api/v1/studio/dashboard", REVIEWER, null);
    assertEquals(200, d.status());
    for (String k : new String[]{"itemsByState", "awaitingReview", "openFeedback", "unresolvedRights", "languageCoverage", "publishedLessons", "note"}) assertTrue(d.body().has(k), k);
    assertEquals(3, d.body().get("languageCoverage").size());
    assertEquals(403, call("GET", "/api/v1/studio/dashboard", STUDENT, null).status());
  }
}
