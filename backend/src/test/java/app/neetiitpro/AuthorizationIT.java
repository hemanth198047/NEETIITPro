package app.neetiitpro;

import static app.neetiitpro.ApiSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import org.junit.jupiter.api.Test;

/** Authorization, tenancy, parent-link approval, answer-key leakage and content-workflow separation of duties. */
class AuthorizationIT {
  static final String STUDENT = "student@demo.neetiitpro.local", STUDENT2 = "student2@demo.neetiitpro.local", PARENT = "parent@demo.neetiitpro.local",
      NORTH_STUDENT = "student@north.neetiitpro.local", NORTH_PARENT = "parent@north.neetiitpro.local", AUTHOR = "author@neetiitpro.local",
      REVIEWER = "reviewer@neetiitpro.local", APPROVER = "approver@neetiitpro.local", TEACHER = "teacher@demo.neetiitpro.local";

  @Test void unauthenticatedAndBadCredentials() throws Exception {
    assertEquals(401, get("/api/v1/lessons", null).status());
    assertEquals(401, get("/api/v1/lessons", "not-a-token").status());
    var bad = post("/api/v1/auth/login", null, Json.obj().put("email", STUDENT).put("password", "wrong-password"));
    assertEquals(401, bad.status());
    assertEquals("Email or password is incorrect", bad.body().get("message").asText());
    var unknown = post("/api/v1/auth/login", null, Json.obj().put("email", "nobody@x.y").put("password", "wrong-password"));
    assertEquals(bad.body().get("message"), unknown.body().get("message"), "no account enumeration");
  }

  @Test void logoutAndRevokeAllEndSessions() throws Exception {
    String t = ApiSupport.call("POST", "/api/v1/auth/login", null, Json.obj().put("email", TEACHER).put("password", PW), java.util.Map.of("X-NeetIITPro-Client", "mobile")).body().get("token").asText();
    assertEquals(200, get("/api/v1/me", t).status());
    assertEquals(200, post("/api/v1/auth/logout", t, null).status());
    assertEquals(401, get("/api/v1/me", t).status());
    String t1 = ApiSupport.call("POST", "/api/v1/auth/login", null, Json.obj().put("email", TEACHER).put("password", PW), java.util.Map.of("X-NeetIITPro-Client", "mobile")).body().get("token").asText();
    String t2 = ApiSupport.call("POST", "/api/v1/auth/login", null, Json.obj().put("email", TEACHER).put("password", PW), java.util.Map.of("X-NeetIITPro-Client", "mobile")).body().get("token").asText();
    assertEquals(200, post("/api/v1/auth/sessions/revoke-all", t1, null).status());
    assertEquals(401, get("/api/v1/me", t2).status());
  }

  @Test void mutationsRequireJsonContentType() throws Exception {
    var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + app().http.port() + "/api/v1/auth/logout"))
        .header("Content-Type", "text/plain").POST(java.net.http.HttpRequest.BodyPublishers.ofString("x")).build();
    assertEquals(415, java.net.http.HttpClient.newHttpClient().send(req, java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
  }

  @Test void roleChecks() throws Exception {
    assertEquals(403, get("/api/v1/tests", token(PARENT)).status());
    assertEquals(403, get("/api/v1/studio/items", token(STUDENT)).status());
    assertEquals(403, post("/api/v1/parent/links", token(STUDENT), Json.obj().put("studentEmail", STUDENT2)).status());
    assertEquals(403, get("/api/v1/admin/coverage?profile=JEE_ADVANCED-2026", token(STUDENT)).status());
  }

  @Test void attemptsAreOwnerOnlyAcrossAndWithinTenants() throws Exception {
    createTest("it-authz-owner", 600, "q-phy-02");
    var start = post("/api/v1/tests/it-authz-owner/attempts", token(STUDENT), null);
    assertEquals(201, start.status());
    String aid = start.body().get("attemptId").asText();
    for (String other : new String[]{STUDENT2, NORTH_STUDENT}) {
      assertEquals(404, get("/api/v1/attempts/" + aid, token(other)).status(), other);
      assertEquals(404, post("/api/v1/attempts/" + aid + "/submit", token(other), null).status(), other);
      assertEquals(404, put("/api/v1/attempts/" + aid + "/responses/q-phy-02", token(other), Json.obj().set("answer", Json.obj().put("value", "2"))).status());
    }
    post("/api/v1/attempts/" + aid + "/submit", token(STUDENT), null);
  }

  @Test void noAnswerKeyLeakageDuringRunningTest() throws Exception {
    createTest("it-leak", 600, "q-chem-01", "q-chem-02");
    String t = token(STUDENT2);
    var start = post("/api/v1/tests/it-leak/attempts", t, null);
    String aid = start.body().get("attemptId").asText();
    String body = Json.write(get("/api/v1/attempts/" + aid, t).body());
    assertFalse(body.contains("answerKey") || body.contains("\"solution\"") || body.contains("whyWrong") || body.contains("optionFeedback"), body);
    // practice and hints must not reveal keys for questions in the running test
    var practice = post("/api/v1/practice/answer", t, Json.obj().put("questionId", "q-chem-02").put("clientEventId", java.util.UUID.randomUUID().toString())
        .set("answer", Json.parse("{\"selected\":[\"B\"]}")));
    assertEquals(403, practice.status());
    assertEquals(403, get("/api/v1/practice/questions/q-chem-02/hints/0", t).status());
    var next = get("/api/v1/practice/next?concept=CHEM.MOLE.STOICH", t).body();
    assertFalse(Json.write(next).contains("q-chem-01\"") && next.path("question").path("id").asText().equals("q-chem-01"));
    // after submission solutions are released
    var done = post("/api/v1/attempts/" + aid + "/submit", t, null).body();
    assertTrue(Json.write(done).contains("answerKey"));
  }

  @Test void parentLinkRequiresStudentApprovalAndStaysInTenant() throws Exception {
    String parent = token(PARENT), student = token(STUDENT);
    String studentId = get("/api/v1/me", student).body().get("id").asText();
    assertEquals(404, get("/api/v1/parent/children/" + studentId + "/summary", parent).status(), "no access before link");
    assertEquals(202, post("/api/v1/parent/links", parent, Json.obj().put("studentEmail", STUDENT)).status());
    assertEquals(404, get("/api/v1/parent/children/" + studentId + "/summary", parent).status(), "pending link grants nothing");
    var links = get("/api/v1/me/parent-links", student).body().get("links");
    String linkId = null;
    for (var l : links) if (l.get("status").asText().equals("PENDING")) linkId = l.get("id").asText();
    assertNotNull(linkId);
    // another student cannot decide this link
    assertEquals(404, post("/api/v1/me/parent-links/" + linkId + "/decision", token(STUDENT2), Json.obj().put("decision", "APPROVE")).status());
    assertEquals(200, post("/api/v1/me/parent-links/" + linkId + "/decision", student, Json.obj().put("decision", "APPROVE")).status());
    var summary = get("/api/v1/parent/children/" + studentId + "/summary", parent);
    assertEquals(200, summary.status());
    String s = Json.write(summary.body());
    assertFalse(s.contains("\"answer\"") || s.contains("selected"), "parents never see individual answers");
    // cross-tenant parent cannot link or view
    assertEquals(202, post("/api/v1/parent/links", token(NORTH_PARENT), Json.obj().put("studentEmail", STUDENT)).status(), "identical response, no enumeration");
    assertEquals(0, get("/api/v1/parent/links", token(NORTH_PARENT)).body().get("links").size());
    assertEquals(404, get("/api/v1/parent/children/" + studentId + "/summary", token(NORTH_PARENT)).status());
    // revocation removes access
    assertEquals(200, post("/api/v1/me/parent-links/" + linkId + "/decision", student, Json.obj().put("decision", "REVOKE")).status());
    assertEquals(404, get("/api/v1/parent/children/" + studentId + "/summary", parent).status());
  }

  @Test void contentWorkflowSeparationOfDutiesAndOptimisticConcurrency() throws Exception {
    String author = token(AUTHOR), reviewer = token(REVIEWER), approver = token(APPROVER);
    var created = post("/api/v1/studio/lessons", author, Json.obj().put("title", "IT lesson").put("subject", "PHYSICS").put("conceptCode", "PHY.KIN.PROJECTILE")
        .set("body", Json.parse("{\"sections\":[{\"id\":\"a\",\"title\":\"A\",\"modes\":[\"standard\"],\"blocks\":[{\"type\":\"p\",\"text\":\"Hello\"}]}]}")));
    assertEquals(201, created.status());
    String id = created.body().get("id").asText();
    String path = "/api/v1/studio/items/LESSON/" + id + "/transition";
    assertEquals(409, post(path, author, Json.obj().put("to", "IN_REVIEW").put("expectedRowVersion", 99)).status(), "stale version rejected");
    assertEquals(200, post(path, author, Json.obj().put("to", "IN_REVIEW").put("expectedRowVersion", 0)).status());
    assertEquals(403, post(path, author, Json.obj().put("to", "APPROVED").put("expectedRowVersion", 1)).status(), "author lacks reviewer role");
    assertEquals(409, post(path, approver, Json.obj().put("to", "PUBLISHED").put("expectedRowVersion", 1)).status(), "cannot skip review");
    assertEquals(400, post(path, reviewer, Json.obj().put("to", "CHANGES_REQUESTED").put("expectedRowVersion", 1)).status(), "comment required");
    assertEquals(200, post(path, reviewer, Json.obj().put("to", "APPROVED").put("expectedRowVersion", 1).put("comment", "Accurate")).status());
    // not yet visible to learners
    assertEquals(404, get("/api/v1/lessons/" + id, token(STUDENT)).status());
    var pub = post(path, approver, Json.obj().put("to", "PUBLISHED").put("expectedRowVersion", 2));
    assertEquals(200, pub.status());
    assertEquals("HUMAN_REVIEWED", pub.body().get("academicStatus").asText());
    var lesson = get("/api/v1/lessons/" + id, token(NORTH_STUDENT));
    assertEquals(200, lesson.status(), "global reviewed content is visible to every tenant");
    var history = get("/api/v1/studio/items/LESSON/" + id, reviewer).body().get("history");
    assertEquals(4, history.size());
    // institute staff without content roles cannot touch global items
    assertEquals(403, post(path, token("admin@demo.neetiitpro.local"), Json.obj().put("to", "RETIRED").put("expectedRowVersion", 3)).status());
  }

  @Test void demoContentHiddenFromTenantsWithoutDemoFlag() throws Exception {
    db().tx(c -> app.neetiitpro.platform.Db.update(c, "UPDATE tenants SET demo_content_enabled = false WHERE slug = 'north-campus'"));
    try {
      String t = ApiSupport.call("POST", "/api/v1/auth/login", null, Json.obj().put("email", NORTH_STUDENT).put("password", PW), java.util.Map.of("X-NeetIITPro-Client", "mobile")).body().get("token").asText();
      assertEquals(404, get("/api/v1/lessons/lesson-phy-projectile", t).status());
      for (var l : get("/api/v1/lessons", t).body().get("lessons")) assertNotEquals("DEMO_REVIEW_PENDING", l.get("academicStatus").asText());
    } finally {
      db().tx(c -> app.neetiitpro.platform.Db.update(c, "UPDATE tenants SET demo_content_enabled = true WHERE slug = 'north-campus'"));
    }
  }
}
