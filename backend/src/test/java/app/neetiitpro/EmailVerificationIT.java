package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.notify.NotificationModule;
import app.neetiitpro.notify.Outbox;
import app.neetiitpro.notify.SmsProvider;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import app.neetiitpro.security.DevEmailProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** ID-06: email address verification, and notification email only to confirmed addresses. */
class EmailVerificationIT {
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static String link(String to) throws Exception {
    JsonNode mails = AccountSecurityIT.outbox(to); String body = mails.get(0).get("body").asText();
    var m = java.util.regex.Pattern.compile("verify-email\\?token=([A-Za-z0-9_-]+)").matcher(body); assertTrue(m.find(), body); return m.group(1);
  }

  @Test void aLinkConfirmsTheAddressOnceAndOnlyForThatAddress() throws Exception {
    String s = PlanningIT.newStudent("verify");
    assertFalse(call("GET", "/api/v1/me", s, null).body().get("emailVerified").asBoolean());
    var r = call("POST", "/api/v1/me/email/verify-request", s, o());
    assertEquals(200, r.status(), r.body().toString()); assertTrue(r.body().get("sent").asBoolean());
    String token = link(s);
    assertEquals(400, ApiSupport.call("POST", "/api/v1/auth/verify-email", null, o().put("token", "not-a-real-token")).status());
    var ok = ApiSupport.call("POST", "/api/v1/auth/verify-email", null, o().put("token", token));
    assertEquals(200, ok.status(), ok.body().toString());
    assertTrue(call("GET", "/api/v1/me", s, null).body().get("emailVerified").asBoolean());
    assertEquals(400, ApiSupport.call("POST", "/api/v1/auth/verify-email", null, o().put("token", token)).status(), "single use");
    assertTrue(call("POST", "/api/v1/me/email/verify-request", s, o()).body().get("verified").asBoolean(), "already verified: nothing is sent");
    assertTrue(call("GET", "/api/v1/me/security", s, null).body().toString().contains("EMAIL_VERIFIED"));

    // a link sent before the address changed does not confirm the new address
    String t2 = PlanningIT.newStudent("verify2");
    call("POST", "/api/v1/me/email/verify-request", t2, o()); String old = link(t2);
    PlanningIT.sql("UPDATE users SET email = 'changed-" + UUID.randomUUID().toString().substring(0, 6) + "@demo.neetiitpro.local' WHERE email = '" + t2 + "'");
    assertEquals(400, ApiSupport.call("POST", "/api/v1/auth/verify-email", null, o().put("token", old)).status());
    // at most three links an hour
    String t3 = PlanningIT.newStudent("verify3");
    for (int i = 0; i < 3; i++) assertEquals(200, call("POST", "/api/v1/me/email/verify-request", t3, o()).status());
    assertEquals(429, call("POST", "/api/v1/me/email/verify-request", t3, o()).status());
  }

  @Test void aPasswordResetLinkAlsoConfirmsTheAddress() throws Exception {
    String s = PlanningIT.newStudent("reset-verify");
    ApiSupport.call("POST", "/api/v1/auth/forgot", null, o().put("email", s));
    assertEquals(200, ApiSupport.call("POST", "/api/v1/auth/reset", null, o().put("token", AccountSecurityIT.linkToken(s)).put("newPassword", "Another#Pass2027")).status());
    ApiSupport.forget(s);
    assertEquals(1, PrivacyIT.count("SELECT count(*) AS n FROM users WHERE email = ? AND email_verified_at IS NOT NULL", s));
  }

  @Test void notificationEmailGoesOnlyToConfirmedAddresses() throws Exception {
    String a = PlanningIT.newStudent("unconfirmed"), b = PlanningIT.newStudent("confirmed");
    UUID ua = PrivacyIT.uid(a), ub = PrivacyIT.uid(b);
    PlanningIT.sql("UPDATE users SET email_verified_at = now() WHERE id = '" + ub + "'");
    long[] ids = ApiSupport.db().tx(c -> {
      UUID tenant = Db.one(c, "SELECT tenant_id FROM users WHERE id = ?", ua).orElseThrow().uuid("tenant_id");
      Outbox.enqueue(c, tenant, ua, "SUPPORT", "Reply", "There is a reply", Instant.now(), "ev:" + UUID.randomUUID(), "EMAIL");
      Outbox.enqueue(c, tenant, ub, "SUPPORT", "Reply", "There is a reply", Instant.now(), "ev:" + UUID.randomUUID(), "EMAIL");
      return new long[] {((Number) Db.one(c, "SELECT max(id) AS id FROM notification_outbox WHERE user_id = ?", ua).orElseThrow().get("id")).longValue(), ((Number) Db.one(c, "SELECT max(id) AS id FROM notification_outbox WHERE user_id = ?", ub).orElseThrow().get("id")).longValue()};
    });
    new NotificationModule(ApiSupport.db(), null, new app.neetiitpro.notify.DevLoggingPushAdapter(), new DevEmailProvider(ApiSupport.db()), new SmsProvider.Dev()).deliverDue(null, 500);
    assertEquals("SKIPPED_UNVERIFIED", NotificationDeliveryIT.row(ids[0]).str("status"));
    assertEquals("LOGGED_DEV", NotificationDeliveryIT.row(ids[1]).str("status"));
  }
}
