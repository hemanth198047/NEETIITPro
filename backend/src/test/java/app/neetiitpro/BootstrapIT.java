package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import app.neetiitpro.tools.CreateAdmin;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Phase 8: a fresh production database has no accounts, so the first institute and administrator are created by a one-time tool. */
class BootstrapIT {
  static String login(String email, String pw) throws Exception {
    var r = ApiSupport.call("POST", "/api/v1/auth/login", null, Json.obj().put("email", email).put("password", pw), Map.of("X-NeetIITPro-Client", "mobile"));
    assertEquals(200, r.status(), r.body().toString()); return r.body().get("token").asText();
  }

  @Test void firstInstituteAndAdminFollowTheTemporaryPasswordPath() throws Exception {
    String tag = UUID.randomUUID().toString().substring(0, 6), email = "first-admin-" + tag + "@example.in";
    var r = CreateAdmin.institute(ApiSupport.db(), "inst-" + tag, "Sunrise Coaching " + tag, email, "First Admin");
    assertTrue(r.temporaryPassword().length() >= 12);
    String tok = login(email, r.temporaryPassword());
    var blocked = ApiSupport.get("/api/v1/admin/users", tok); assertEquals(403, blocked.status()); assertEquals("PASSWORD_CHANGE_REQUIRED", blocked.body().get("error").asText());
    assertEquals(200, ApiSupport.post("/api/v1/me/password", tok, Json.obj().put("currentPassword", r.temporaryPassword()).put("newPassword", "Brand-new-pass-2026")).status());
    String tok2 = login(email, "Brand-new-pass-2026");
    var me = ApiSupport.get("/api/v1/me", tok2).body(); assertEquals("Sunrise Coaching " + tag, me.at("/tenant/name").asText()); assertFalse(me.at("/tenant/demoContentEnabled").asBoolean(), "real institutes start without demo content");
    var users = ApiSupport.get("/api/v1/admin/users", tok2); assertEquals(200, users.status());
    assertFalse(users.body().toString().contains("demo.neetiitpro.local"), "the new institute sees none of the demo institute's people");
  }

  /** Production has the MFA policy on: a brand-new admin must be able to change the temporary password first, then enrol. Found by the production-mode rehearsal. */
  @Test void withTheMfaPolicyOnANewAdminChangesThePasswordThenEnrols() throws Exception {
    String tag = UUID.randomUUID().toString().substring(0, 6), email = "mfa-first-" + tag + "@example.in";
    var r = CreateAdmin.institute(ApiSupport.db(), "mfa-" + tag, "MFA Institute " + tag, email, "MFA Admin");
    boolean before = app.neetiitpro.security.SecurityPolicy.mfaRequiredForPrivileged;
    try {
      app.neetiitpro.security.SecurityPolicy.mfaRequiredForPrivileged = true;
      String tok = login(email, r.temporaryPassword());
      assertEquals("PASSWORD_CHANGE_REQUIRED", ApiSupport.get("/api/v1/admin/users", tok).body().get("error").asText(), "the password comes first");
      var ch = ApiSupport.post("/api/v1/me/password", tok, Json.obj().put("currentPassword", r.temporaryPassword()).put("newPassword", "Mfa-first-pass-2026"));
      assertEquals(200, ch.status(), "the MFA gate must not block the password change: " + ch.body());
      String tok2 = login(email, "Mfa-first-pass-2026");
      assertTrue(ApiSupport.get("/api/v1/me", tok2).body().get("mfaEnrollmentRequired").asBoolean());
      assertEquals("MFA_ENROLLMENT_REQUIRED", ApiSupport.get("/api/v1/admin/users", tok2).body().get("error").asText());
      assertEquals(200, ApiSupport.post("/api/v1/me/mfa/setup", tok2, Json.obj()).status(), "then set-up is reachable");
    } finally { app.neetiitpro.security.SecurityPolicy.mfaRequiredForPrivileged = before; }
  }

  @Test void refusesDuplicatesAndBadInput() throws Exception {
    String tag = UUID.randomUUID().toString().substring(0, 6);
    CreateAdmin.institute(ApiSupport.db(), "dup-" + tag, "Dup Institute", "dup-" + tag + "@example.in", "Dup Admin");
    assertThrows(IllegalArgumentException.class, () -> CreateAdmin.institute(ApiSupport.db(), "dup-" + tag, "Other", "other-" + tag + "@example.in", "Other Admin"), "same slug");
    assertThrows(IllegalArgumentException.class, () -> CreateAdmin.institute(ApiSupport.db(), "dup2-" + tag, "Other", "DUP-" + tag + "@example.in", "Other Admin"), "same email, any case");
    assertThrows(IllegalArgumentException.class, () -> CreateAdmin.institute(ApiSupport.db(), "Bad Slug!", "X Inst", "x-" + tag + "@example.in", "X Admin"));
    assertThrows(IllegalArgumentException.class, () -> CreateAdmin.platform(ApiSupport.db(), "not-an-email", "Someone"));
    var p = CreateAdmin.platform(ApiSupport.db(), "ops-" + tag + "@example.in", "Ops Person");
    String tok = login("ops-" + tag + "@example.in", p.temporaryPassword());
    assertEquals("PASSWORD_CHANGE_REQUIRED", ApiSupport.post("/api/v1/admin/retention/run", tok, Json.obj()).body().get("error").asText());
  }
}
