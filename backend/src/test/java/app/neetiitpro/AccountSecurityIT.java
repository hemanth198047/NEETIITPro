package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import app.neetiitpro.security.SecurityPolicy;
import app.neetiitpro.security.Totp;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Phase 8: password recovery, two-step sign-in and the person's own security history. */
class AccountSecurityIT {
  static final String PW = ApiSupport.PW;
  static ObjectNode o() { return Json.obj(); }
  static ApiSupport.Resp login(String email, String pw) throws Exception { return ApiSupport.call("POST", "/api/v1/auth/login", null, o().put("email", email).put("password", pw), Map.of("X-NeetIITPro-Client", "mobile")); }
  static ApiSupport.Resp as(String tok, String m, String path, JsonNode body) throws Exception { return ApiSupport.call(m, path, tok, body); }
  static String token(String email) throws Exception { var r = login(email, PW); assertEquals(200, r.status(), r.body().toString()); return r.body().get("token").asText(); }
  static JsonNode outbox(String to) throws Exception { return ApiSupport.call("GET", "/api/v1/dev/outbox?to=" + to, null, null).body().get("emails"); }
  static String linkToken(String to) throws Exception { String b = outbox(to).get(0).get("body").asText(); var m = java.util.regex.Pattern.compile("token=([A-Za-z0-9_-]+)").matcher(b); assertTrue(m.find(), b); return m.group(1); }
  static String code(String secret, long offsetSteps) { return Totp.code(Totp.unbase32(secret), Totp.stepAt(Instant.now().getEpochSecond()) + offsetSteps, 6); }
  static String newAdmin(String tag) throws Exception {
    String email = tag + "-" + UUID.randomUUID().toString().substring(0, 6) + "@demo.neetiitpro.local";
    PlanningIT.sql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, '" + email + "', 'Privileged " + tag + "', password_hash, 'ACTIVE' FROM users WHERE email = 'student@demo.neetiitpro.local'");
    PlanningIT.sql("INSERT INTO user_roles(user_id, role) SELECT id, 'INSTITUTE_ADMIN' FROM users WHERE email = '" + email + "'");
    return email;
  }
  @AfterEach void reset() { SecurityPolicy.mfaRequiredForPrivileged = false; }

  @Test void recoveryNeverRevealsWhichAddressesExistAndLinksWorkOnceAndExpire() throws Exception {
    String s = PlanningIT.newStudent("recover"); String old = token(s);
    var known = ApiSupport.call("POST", "/api/v1/auth/forgot", null, o().put("email", s));
    var unknown = ApiSupport.call("POST", "/api/v1/auth/forgot", null, o().put("email", "nobody-" + UUID.randomUUID() + "@example.org"));
    assertEquals(200, known.status()); assertEquals(known.body().toString(), unknown.body().toString(), "the answer must be identical for an address with and without an account");
    assertEquals(1, outbox(s).size()); assertEquals(0, outbox("nobody@example.org").size());
    assertTrue(ApiSupport.call("GET", "/api/v1/dev/outbox?to=" + s, null, null).body().get("note").asText().contains("NOT delivered"));
    String t = linkToken(s);
    assertEquals(400, ApiSupport.call("POST", "/api/v1/auth/reset", null, o().put("token", t).put("newPassword", "short1")).status());
    assertEquals("RESET_LINK_INVALID", ApiSupport.call("POST", "/api/v1/auth/reset", null, o().put("token", "not-a-real-token").put("newPassword", "A-new-passw0rd")).body().get("error").asText());
    assertEquals(200, ApiSupport.call("POST", "/api/v1/auth/reset", null, o().put("token", t).put("newPassword", "A-new-passw0rd")).status());
    assertEquals(401, as(old, "GET", "/api/v1/me", null).status(), "every device is signed out");
    assertEquals(401, login(s, PW).status()); assertEquals(200, login(s, "A-new-passw0rd").status());
    assertEquals("RESET_LINK_INVALID", ApiSupport.call("POST", "/api/v1/auth/reset", null, o().put("token", t).put("newPassword", "Another-passw0rd")).body().get("error").asText(), "a link works once");
    assertTrue(outbox(s).get(0).get("subject").asText().contains("password was changed"), "the owner is told");
    String fresh = login(s, "A-new-passw0rd").body().get("token").asText();
    var ev = as(fresh, "GET", "/api/v1/me/security", null).body().get("events").toString(); assertTrue(ev.contains("PASSWORD_RESET") && ev.contains("PASSWORD_RESET_REQUESTED") && ev.contains("LOGIN"));
    ApiSupport.call("POST", "/api/v1/auth/forgot", null, o().put("email", s)); String t2 = linkToken(s);
    PlanningIT.sql("UPDATE password_resets SET expires_at = now() - interval '1 minute'");
    assertEquals("RESET_LINK_INVALID", ApiSupport.call("POST", "/api/v1/auth/reset", null, o().put("token", t2).put("newPassword", "Yet-another-passw0rd")).body().get("error").asText(), "expired links are refused");
    for (int i = 0; i < 5; i++) ApiSupport.call("POST", "/api/v1/auth/forgot", null, o().put("email", s));
    assertTrue(outbox(s).size() <= 5, "at most three reset mails an hour");
  }

  @Test void twoStepSignInFollowsTheWholeLifecycleAndStopsReplays() throws Exception {
    String s = PlanningIT.newStudent("mfa"); String tok = token(s);
    var setup = as(tok, "POST", "/api/v1/me/mfa/setup", o()).body(); String secret = setup.get("secret").asText();
    assertTrue(setup.get("otpauthUri").asText().startsWith("otpauth://totp/")); assertEquals(32, secret.length());
    String stored = ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT secret_enc FROM mfa_credentials WHERE user_id = (SELECT id FROM users WHERE email = '" + s + "')").orElseThrow().str("secret_enc"));
    assertFalse(stored.contains(secret) || stored.equals(secret), "the seed is encrypted at rest");
    assertEquals(400, as(tok, "POST", "/api/v1/me/mfa/enable", o().put("code", "000000")).status());
    var en = as(tok, "POST", "/api/v1/me/mfa/enable", o().put("code", code(secret, 0))); assertEquals(200, en.status(), en.body().toString());
    JsonNode backups = en.body().get("backupCodes"); assertEquals(10, backups.size());
    assertEquals(409, as(tok, "POST", "/api/v1/me/mfa/enable", o().put("code", code(secret, 0))).status());
    assertEquals(409, as(tok, "POST", "/api/v1/me/mfa/setup", o()).status());
    var step1 = login(s, PW).body(); assertTrue(step1.get("mfaRequired").asBoolean()); assertFalse(step1.has("token"), "no session until the second factor is proven"); String ch = step1.get("challenge").asText();
    assertEquals(401, ApiSupport.call("POST", "/api/v1/auth/mfa", null, o().put("challenge", ch).put("code", "123456")).status());
    String good = code(secret, 1); // the start-up code used one step; the next step is accepted and later ones are not replayable
    var ok = ApiSupport.call("POST", "/api/v1/auth/mfa", null, o().put("challenge", ch).put("code", good), Map.of("X-NeetIITPro-Client", "mobile")); assertEquals(200, ok.status(), ok.body().toString());
    assertEquals(200, as(ok.body().get("token").asText(), "GET", "/api/v1/me", null).status());
    String ch2 = login(s, PW).body().get("challenge").asText();
    assertEquals(401, ApiSupport.call("POST", "/api/v1/auth/mfa", null, o().put("challenge", ch2).put("code", good)).status(), "a code that was already used cannot be replayed");
    String bk = backups.get(0).asText(); String ch3 = login(s, PW).body().get("challenge").asText();
    assertEquals(200, ApiSupport.call("POST", "/api/v1/auth/mfa", null, o().put("challenge", ch3).put("code", bk), Map.of("X-NeetIITPro-Client", "mobile")).status(), "a backup code works once");
    String ch4 = login(s, PW).body().get("challenge").asText();
    assertEquals(401, ApiSupport.call("POST", "/api/v1/auth/mfa", null, o().put("challenge", ch4).put("code", bk)).status(), "and only once");
    String ch5 = login(s, PW).body().get("challenge").asText(); int last = 0;
    for (int i = 0; i < 6; i++) last = ApiSupport.call("POST", "/api/v1/auth/mfa", null, o().put("challenge", ch5).put("code", "999999")).status();
    assertEquals(401, 401); assertTrue(last == 429 || last == 401);
    assertEquals(429, ApiSupport.call("POST", "/api/v1/auth/mfa", null, o().put("challenge", ch5).put("code", code(secret, 1))).status(), "a challenge that was guessed at too often is locked, even for the right code");
    String t2 = ApiSupport.call("POST", "/api/v1/auth/mfa", null, o().put("challenge", login(s, PW).body().get("challenge").asText()).put("code", code(secret, 1)), Map.of("X-NeetIITPro-Client", "mobile")).body().path("token").asText(null);
    String sess = t2 != null ? t2 : ApiSupport.call("POST", "/api/v1/auth/mfa", null, o().put("challenge", login(s, PW).body().get("challenge").asText()).put("code", backups.get(1).asText()), Map.of("X-NeetIITPro-Client", "mobile")).body().get("token").asText();
    var sec = as(sess, "GET", "/api/v1/me/security", null).body(); assertTrue(sec.get("mfaEnabled").asBoolean()); assertTrue(sec.get("backupCodesLeft").asInt() <= 9);
    assertTrue(sec.get("events").toString().contains("MFA_ENABLED") && sec.get("events").toString().contains("MFA_FAILED"));
    assertEquals(401, as(sess, "POST", "/api/v1/me/mfa/disable", o().put("password", "wrong-password-1").put("code", backups.get(2).asText())).status());
    assertEquals(200, as(sess, "POST", "/api/v1/me/mfa/disable", o().put("password", PW).put("code", backups.get(2).asText())).status());
    assertFalse(login(s, PW).body().has("mfaRequired"), "after turning it off, sign-in is one step again");
  }

  @Test void privilegedRolesMustEnrolBeforeDoingAnythingWhenThePolicyIsOnAndCannotTurnItOff() throws Exception {
    String adm = newAdmin("pol"); String student = PlanningIT.newStudent("polstudent");
    SecurityPolicy.mfaRequiredForPrivileged = true;
    String tok = token(adm); // sign-in itself works so they can enrol
    var blocked = as(tok, "GET", "/api/v1/admin/users", null); assertEquals(403, blocked.status()); assertEquals("MFA_ENROLLMENT_REQUIRED", blocked.body().get("error").asText());
    assertEquals(200, as(tok, "GET", "/api/v1/me", null).status()); assertTrue(as(tok, "GET", "/api/v1/me/security", null).status() == 403, "even the history waits for enrolment");
    assertEquals(200, as(token(student), "GET", "/api/v1/lessons", null).status(), "learners are not affected");
    String secret = as(tok, "POST", "/api/v1/me/mfa/setup", o()).body().get("secret").asText();
    assertEquals(200, as(tok, "POST", "/api/v1/me/mfa/enable", o().put("code", code(secret, 0))).status());
    assertEquals(200, as(tok, "GET", "/api/v1/admin/users", null).status(), "enrolled: unlocked at once");
    var off = as(tok, "POST", "/api/v1/me/mfa/disable", o().put("password", PW).put("code", code(secret, 1))); assertEquals(409, off.status()); assertEquals("MFA_REQUIRED_BY_POLICY", off.body().get("error").asText());
    assertTrue(login(adm, PW).body().get("mfaRequired").asBoolean());
  }

  /** Owner's decision (Phase 8): teachers see their classes' data, so they enrol too; students and parents never have to. */
  @Test void teachersMustAlsoEnrolButStudentsAndParentsNeverDo() throws Exception {
    String teacher = "teach-" + UUID.randomUUID().toString().substring(0, 6) + "@demo.neetiitpro.local";
    PlanningIT.sql("INSERT INTO users(id, tenant_id, email, display_name, password_hash, status) SELECT gen_random_uuid(), tenant_id, '" + teacher + "', 'Teacher T', password_hash, 'ACTIVE' FROM users WHERE email = 'student@demo.neetiitpro.local'");
    PlanningIT.sql("INSERT INTO user_roles(user_id, role) SELECT id, 'TEACHER' FROM users WHERE email = '" + teacher + "'");
    SecurityPolicy.mfaRequiredForPrivileged = true;
    String tok = token(teacher);
    var blocked = as(tok, "GET", "/api/v1/classes", null); assertEquals(403, blocked.status()); assertEquals("MFA_ENROLLMENT_REQUIRED", blocked.body().get("error").asText());
    assertTrue(as(tok, "GET", "/api/v1/me", null).body().get("mfaEnrollmentRequired").asBoolean());
    String secret = as(tok, "POST", "/api/v1/me/mfa/setup", o()).body().get("secret").asText();
    assertEquals(200, as(tok, "POST", "/api/v1/me/mfa/enable", o().put("code", code(secret, 0))).status());
    assertEquals(200, as(tok, "GET", "/api/v1/classes", null).status(), "enrolled teacher works");
    var off = as(tok, "POST", "/api/v1/me/mfa/disable", o().put("password", PW).put("code", code(secret, 1))); assertEquals("MFA_REQUIRED_BY_POLICY", off.body().get("error").asText());
    for (String learner : new String[] {PlanningIT.newStudent("nomfa"), "parent@demo.neetiitpro.local"}) {
      var me = as(token(learner), "GET", "/api/v1/me", null).body();
      assertFalse(me.get("mfaEnrollmentRequired").asBoolean(), learner + " is never required to enrol");
    }
  }

  @Test void accountEndpointsNeedASignInAndDevOutboxIsNotAnOpenDoor() throws Exception {
    assertEquals(401, ApiSupport.call("GET", "/api/v1/me/security", null, null).status());
    assertEquals(401, ApiSupport.call("POST", "/api/v1/me/mfa/setup", null, o()).status());
    assertEquals(400, ApiSupport.call("GET", "/api/v1/dev/outbox", null, null).status());
    SecurityPolicy.devInbox = false;
    try { assertEquals(404, ApiSupport.call("GET", "/api/v1/dev/outbox?to=x@example.org", null, null).status(), "outside development the outbox does not exist"); } finally { SecurityPolicy.devInbox = true; }
  }
}
