package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 8: consent records, the person's own export, erasure with an approval step, and the retention job. */
class PrivacyIT {
  static final String ADMIN = "admin@demo.neetiitpro.local", PARENT = "parent@demo.neetiitpro.local", NORTH = "student@north.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { var r = ApiSupport.call(m, path, ApiSupport.token(who), body); if (r.status() == 401) { ApiSupport.forget(who); r = ApiSupport.call(m, path, ApiSupport.token(who), body); } return r; }
  static ObjectNode o() { return Json.obj(); }
  static UUID uid(String email) throws Exception { return ApiSupport.db().tx(c -> Db.one(c, "SELECT id FROM users WHERE email = ?", email).get().uuid("id")); }
  static long count(String sql, Object... args) throws Exception { return ApiSupport.db().tx(c -> ((Number) Db.one(c, sql, args).get().get("n")).longValue()); }
  static void link(String parent, String student) throws Exception {
    UUID p = uid(parent), s = uid(student);
    ApiSupport.db().tx(c -> Db.update(c, "INSERT INTO parent_links(id, tenant_id, parent_id, student_id, status) SELECT ?, tenant_id, ?, ?, 'APPROVED' FROM users WHERE id = ?", UUID.randomUUID(), p, s, s));
  }
  static String requestDeletion(String who) throws Exception { var r = call("POST", "/api/v1/me/deletion-request", who, o().put("reason", "Leaving the course")); assertEquals(201, r.status(), r.body().toString()); return r.body().get("requestId").asText(); }

  @Test void consentIsVersionedAndGuardianConsentNeedsAnApprovedLink() throws Exception {
    String s = PlanningIT.newStudent("consent"), unlinked = PlanningIT.newStudent("consent-unlinked");
    var before = call("GET", "/api/v1/me/consents", s, null); assertEquals(200, before.status()); assertFalse(before.body().at("/consents/PRIVACY/granted").asBoolean());
    var set = call("POST", "/api/v1/me/consents", s, o().put("kind", "PRIVACY").put("version", "privacy-draft-1").put("granted", true)); assertEquals(200, set.status(), set.body().toString());
    assertTrue(set.body().at("/consents/PRIVACY/granted").asBoolean()); assertEquals("privacy-draft-1", set.body().at("/consents/PRIVACY/version").asText());
    assertEquals(200, call("POST", "/api/v1/me/consents", s, o().put("kind", "PRIVACY").put("version", "privacy-draft-1").put("granted", false)).status());
    assertFalse(call("GET", "/api/v1/me/consents", s, null).body().at("/consents/PRIVACY/granted").asBoolean(), "withdrawal is the latest record");
    assertEquals(400, call("POST", "/api/v1/me/consents", s, o().put("kind", "GUARDIAN").put("version", "g-1").put("granted", true)).status(), "a student cannot give guardian consent");
    assertEquals(400, call("POST", "/api/v1/me/consents", s, o().put("kind", "TERMS").put("granted", true)).status(), "the notice version is required");

    link(PARENT, s);
    var g = call("POST", "/api/v1/parent/children/" + uid(s) + "/consent", PARENT, o().put("version", "guardian-draft-1").put("granted", true)); assertEquals(200, g.status(), g.body().toString());
    assertTrue(g.body().at("/consents/GUARDIAN/granted").asBoolean()); assertTrue(g.body().at("/consents/GUARDIAN/recordedByGuardian").asBoolean());
    assertTrue(call("GET", "/api/v1/me/consents", s, null).body().at("/consents/GUARDIAN/granted").asBoolean(), "the student sees the guardian's consent");
    assertEquals(404, call("POST", "/api/v1/parent/children/" + uid(unlinked) + "/consent", PARENT, o().put("version", "guardian-draft-1").put("granted", true)).status(), "no approved link, no consent");
    assertEquals(403, call("POST", "/api/v1/parent/children/" + uid(s) + "/consent", unlinked, o().put("version", "g").put("granted", true)).status());
  }

  @Test void exportContainsOnlyThePersonsOwnData() throws Exception {
    String a = PlanningIT.newStudent("export-a"), b = PlanningIT.newStudent("export-b");
    PlanningIT.answer(a, call("GET", "/api/v1/practice/next", a, null).body().get("question"), "HIGH");
    PlanningIT.answer(b, call("GET", "/api/v1/practice/next", b, null).body().get("question"), "LOW");
    PlanningIT.answer(b, call("GET", "/api/v1/practice/next", b, null).body().get("question"), "LOW");
    var r = call("GET", "/api/v1/me/export", a, null); assertEquals(200, r.status(), r.body().toString());
    assertEquals(a, r.body().at("/account/email").asText()); assertEquals(1, r.body().get("practiceAnswers").size());
    String all = r.body().toString();
    assertFalse(all.contains(b), "another person's email must not appear"); assertFalse(all.contains(uid(b).toString()), "another person's id must not appear");
    assertFalse(all.contains("password"), "no password material"); assertFalse(all.contains("secret_enc"), "no MFA secret");
    assertEquals(401, ApiSupport.get("/api/v1/me/export", null).status());
    assertTrue(count("SELECT count(*) AS n FROM audit_log WHERE action = 'privacy.export' AND actor_id = ?", uid(a)) >= 1, "exports are audited");
  }

  @Test void deletionNeedsInstituteApprovalAndErasureAnonymisesButKeepsRecords() throws Exception {
    String s = PlanningIT.newStudent("erase"); UUID id = uid(s);
    PlanningIT.answer(s, call("GET", "/api/v1/practice/next", s, null).body().get("question"), "HIGH");
    assertEquals(200, call("POST", "/api/v1/me/consents", s, o().put("kind", "TERMS").put("version", "terms-draft-1").put("granted", true)).status());
    ApiSupport.db().tx(c -> Db.update(c, "INSERT INTO email_outbox(to_email, subject, body, status) VALUES (?, 'Reset', 'link', 'LOGGED_DEV')", s));
    String rid = requestDeletion(s);
    assertEquals(409, call("POST", "/api/v1/me/deletion-request", s, o()).status(), "one open request at a time");
    assertEquals(403, call("GET", "/api/v1/admin/privacy/requests", s, null).status());
    assertEquals(403, call("POST", "/api/v1/admin/privacy/requests/" + rid + "/decide", s, o().put("approve", true)).status(), "nobody approves their own erasure");
    assertTrue(call("GET", "/api/v1/admin/privacy/requests", ADMIN, null).body().toString().contains(rid));
    assertEquals(1, count("SELECT count(*) AS n FROM practice_responses WHERE user_id = ?", id), "nothing is erased before approval");

    var ok = call("POST", "/api/v1/admin/privacy/requests/" + rid + "/decide", ADMIN, o().put("approve", true)); assertEquals(200, ok.status(), ok.body().toString());
    assertEquals("COMPLETED", ok.body().get("status").asText()); assertTrue(ok.body().at("/erased/accountClosed").asBoolean());
    assertEquals(409, call("POST", "/api/v1/admin/privacy/requests/" + rid + "/decide", ADMIN, o().put("approve", true)).status(), "decided once");

    var u = ApiSupport.db().tx(c -> Db.one(c, "SELECT email, display_name, status, password_hash FROM users WHERE id = ?", id).get());
    assertEquals("Erased user", u.str("display_name")); assertEquals("DISABLED", u.str("status")); assertTrue(u.str("email").endsWith("@erased.invalid")); assertEquals("ERASED", u.str("password_hash"));
    for (String t : new String[] {"practice_responses", "consents", "sessions", "student_profiles"}) assertEquals(0, count("SELECT count(*) AS n FROM " + t + " WHERE user_id = ?", id), t + " must be erased");
    assertEquals(0, count("SELECT count(*) AS n FROM email_outbox WHERE lower(to_email) = lower(?)", s), "copies of mail sent to the person are erased");
    assertEquals(0, count("SELECT count(*) AS n FROM audit_log WHERE details::text ILIKE ?", "%" + s + "%"), "the audit trail does not carry the old email");
    ApiSupport.forget(s);
    assertEquals(401, ApiSupport.call("POST", "/api/v1/auth/login", null, o().put("email", s).put("password", ApiSupport.PW), Map.of()).status(), "the account can no longer sign in");
  }

  @Test void requestsStayInsideTheInstituteAndAdministratorsCannotBeErased() throws Exception {
    String north = requestDeletion(NORTH);
    assertEquals(404, call("POST", "/api/v1/admin/privacy/requests/" + north + "/decide", ADMIN, o().put("approve", true)).status(), "another institute's request is invisible");
    assertFalse(call("GET", "/api/v1/admin/privacy/requests", ADMIN, null).body().toString().contains(north));

    String email = "admin2-" + UUID.randomUUID().toString().substring(0, 6) + "@demo.neetiitpro.local";
    PlanningIT.sql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, '" + email + "', 'Second Admin', password_hash, 'ACTIVE' FROM users WHERE email = '" + ADMIN + "'");
    PlanningIT.sql("INSERT INTO user_roles(user_id, role) SELECT id, 'INSTITUTE_ADMIN' FROM users WHERE email = '" + email + "'");
    String rid = requestDeletion(email);
    assertEquals(403, call("POST", "/api/v1/admin/privacy/requests/" + rid + "/decide", ADMIN, o().put("approve", true)).status());
    assertEquals("Second Admin", ApiSupport.db().tx(c -> Db.one(c, "SELECT display_name FROM users WHERE email = ?", email).get().str("display_name")), "nothing was erased");
    var rej = call("POST", "/api/v1/admin/privacy/requests/" + rid + "/decide", ADMIN, o().put("approve", false)); assertEquals(200, rej.status()); assertEquals("REJECTED", rej.body().get("status").asText());
  }

  @Test void retentionJobRemovesOnlyExpiredOperationalData() throws Exception {
    String old = "old-" + UUID.randomUUID() + "@x.invalid", fresh = "fresh-" + UUID.randomUUID() + "@x.invalid";
    ApiSupport.db().tx(c -> { Db.update(c, "INSERT INTO email_outbox(to_email, subject, body, status, created_at) VALUES (?, 's', 'b', 'LOGGED_DEV', now() - interval '40 days')", old); return Db.update(c, "INSERT INTO email_outbox(to_email, subject, body, status) VALUES (?, 's', 'b', 'LOGGED_DEV')", fresh); });
    assertEquals(403, call("POST", "/api/v1/admin/retention/run", PlanningIT.newStudent("retention"), o()).status());
    assertEquals(403, call("POST", "/api/v1/admin/retention/run", ADMIN, o()).status(), "the job spans every institute, so only the platform administrator runs it");
    var r = call("POST", "/api/v1/admin/retention/run", "platform.admin@neetiitpro.local", o()); assertEquals(200, r.status(), r.body().toString());
    assertTrue(r.body().at("/deleted/emailOutbox").asInt() >= 1); assertTrue(r.body().get("note").asText().contains("placeholders"));
    assertEquals(0, count("SELECT count(*) AS n FROM email_outbox WHERE to_email = ?", old)); assertEquals(1, count("SELECT count(*) AS n FROM email_outbox WHERE to_email = ?", fresh));
  }

  @Test void exportAndErasureCoverStudyToolsCommunityAndSupport() throws Exception {
    String s = PlanningIT.newStudent("erase-tools");
    assertEquals(200, call("PUT", "/api/v1/me/bookmarks", s, o().put("itemType", "LESSON").put("itemId", "lesson-phy-projectile")).status());
    assertEquals(201, call("POST", "/api/v1/me/notes", s, o().put("itemType", "GENERAL").put("body", "My private revision note")).status());
    assertEquals(201, call("POST", "/api/v1/me/formulas", s, o().put("subject", "PHYSICS").put("title", "Range").put("latex", "R = u^2 sin 2θ / g")).status());
    assertEquals(201, call("POST", "/api/v1/community/posts", s, o().put("subject", "PHYSICS").put("title", "A question about range").put("body", "Why is 45 degrees the best angle?")).status());
    assertEquals(201, call("POST", "/api/v1/support/tickets", s, o().put("category", "OTHER").put("subject", "Erasure test request").put("message", "Please help")).status());
    assertEquals(200, call("PUT", "/api/v1/me/phone", s, o().put("phone", "+919876500000")).status());
    var ex = call("GET", "/api/v1/me/export", s, null).body();
    assertEquals(1, ex.get("bookmarks").size()); assertEquals(1, ex.get("privateNotes").size()); assertEquals(1, ex.get("formulaNotebook").size());
    assertEquals(1, ex.get("communityPosts").size()); assertEquals(1, ex.get("supportRequests").size()); assertEquals("+919876500000", ex.at("/phone/phone").asText());
    String rid = requestDeletion(s); UUID u = uid(s);
    var ok = call("POST", "/api/v1/admin/privacy/requests/" + rid + "/decide", ADMIN, o().put("approve", true)); assertEquals(200, ok.status(), ok.body().toString());
    for (String t : new String[] {"bookmarks", "private_notes", "formula_notebook", "support_tickets"})
      assertEquals(0, count("SELECT count(*) AS n FROM " + t + " WHERE user_id = ?", u), t + " erased");
    assertEquals(0, count("SELECT count(*) AS n FROM community_posts WHERE author_id = ?", u), "community posts erased");
    assertEquals(0, count("SELECT count(*) AS n FROM users WHERE id = ? AND phone IS NOT NULL", u), "phone erased");
  }
}
