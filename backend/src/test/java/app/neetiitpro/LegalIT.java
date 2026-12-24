package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import app.neetiitpro.security.SecurityPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Guardian consent for minors, dates of birth recorded by the institute, and reviewed legal notices with versions. */
class LegalIT {
  static final String ADMIN = "admin@demo.neetiitpro.local", PARENT = "parent@demo.neetiitpro.local", PLATFORM = "platform.admin@neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  @AfterEach void reset() { SecurityPolicy.guardianConsentForMinors = false; }

  @Test void aMinorWithoutGuardianConsentCanOnlyReachTheirAccountUntilTheParentConsents() throws Exception {
    String s = PlanningIT.newStudent("minor"); UUID sid = PrivacyIT.uid(s);
    SecurityPolicy.guardianConsentForMinors = true;
    var blocked = call("GET", "/api/v1/lessons", s, null); assertEquals(403, blocked.status()); assertEquals("GUARDIAN_CONSENT_REQUIRED", blocked.body().get("error").asText());
    assertTrue(call("GET", "/api/v1/me", s, null).body().get("guardianConsentRequired").asBoolean());
    for (String open : new String[] {"/api/v1/me/parent-links", "/api/v1/me/consents", "/api/v1/me/guardian-status", "/api/v1/me/export", "/api/v1/notices"})
      assertEquals(200, call("GET", open, s, null).status(), open + " stays reachable");
    assertFalse(call("GET", "/api/v1/me/guardian-status", s, null).body().get("dateOfBirthRecorded").asBoolean(), "no date of birth is treated as a minor");

    PrivacyIT.link(PARENT, s);
    // consent to the guardian notice in force now (other test classes may already have published one; a stale version rightly stays blocked)
    var current = call("GET", "/api/v1/legal/notices", s, null).body().at("/notices/GUARDIAN/version");
    String version = current.isMissingNode() || current.isNull() ? "guardian-v1" : current.asText();
    assertEquals(200, call("POST", "/api/v1/parent/children/" + sid + "/consent", PARENT, Json.obj().put("version", version).put("granted", true)).status());
    var unlocked = call("GET", "/api/v1/lessons", s, null); assertEquals(200, unlocked.status(), "unlocked by the guardian's consent: " + unlocked.body());

    // a newly published guardian notice needs fresh consent
    var pub = call("POST", "/api/v1/admin/legal-notices", PLATFORM, Json.obj().put("kind", "GUARDIAN").put("version", "g-" + UUID.randomUUID().toString().substring(0, 8)).put("url", "https://example.org/guardian").put("summary", "Guardian consent notice, reviewed").put("legallyReviewed", true));
    assertEquals(201, pub.status(), pub.body().toString()); String v = pub.body().get("version").asText();
    assertEquals("GUARDIAN_CONSENT_REQUIRED", call("GET", "/api/v1/lessons", s, null).body().get("error").asText(), "consent to an older version no longer counts");
    assertEquals(200, call("POST", "/api/v1/parent/children/" + sid + "/consent", PARENT, Json.obj().put("version", v).put("granted", true)).status());
    assertEquals(200, call("GET", "/api/v1/lessons", s, null).status());
    assertEquals(200, call("POST", "/api/v1/parent/children/" + sid + "/consent", PARENT, Json.obj().put("version", v).put("granted", false)).status());
    assertEquals(403, call("GET", "/api/v1/lessons", s, null).status(), "withdrawal blocks again");
  }

  @Test void adultsRecordedByTheInstituteAreNotBlockedAndOnlyStudentsAreAffected() throws Exception {
    String s = PlanningIT.newStudent("adult"); UUID sid = PrivacyIT.uid(s);
    SecurityPolicy.guardianConsentForMinors = true;
    assertEquals(403, call("GET", "/api/v1/lessons", s, null).status());
    String adultDob = LocalDate.now().minusYears(19).toString(), minorDob = LocalDate.now().minusYears(16).toString();
    assertEquals(400, call("PUT", "/api/v1/admin/users/" + sid + "/date-of-birth", ADMIN, Json.obj().put("dateOfBirth", LocalDate.now().minusYears(2).toString())).status(), "not plausible");
    assertEquals(403, call("PUT", "/api/v1/admin/users/" + sid + "/date-of-birth", "teacher@demo.neetiitpro.local", Json.obj().put("dateOfBirth", adultDob)).status());
    assertEquals(404, call("PUT", "/api/v1/admin/users/" + PrivacyIT.uid("student@north.neetiitpro.local") + "/date-of-birth", ADMIN, Json.obj().put("dateOfBirth", adultDob)).status(), "own institute only");
    var set = call("PUT", "/api/v1/admin/users/" + sid + "/date-of-birth", ADMIN, Json.obj().put("dateOfBirth", adultDob)); assertTrue(set.body().get("adult").asBoolean());
    assertEquals(200, call("GET", "/api/v1/lessons", s, null).status(), "an adult needs no guardian consent");
    assertFalse(set.body().toString().contains(adultDob), "the date itself is not echoed back");
    assertEquals(200, call("PUT", "/api/v1/admin/users/" + sid + "/date-of-birth", ADMIN, Json.obj().put("dateOfBirth", minorDob)).status());
    assertEquals(403, call("GET", "/api/v1/lessons", s, null).status(), "16 years old: consent needed");
    assertEquals(200, call("GET", "/api/v1/classes", "teacher@demo.neetiitpro.local", null).status(), "staff are never affected");
    assertEquals(200, call("GET", "/api/v1/parent/links", PARENT, null).status(), "parents are never affected");
  }

  @Test void legalNoticesArePublishedOnlyAfterReviewAndVersionsAreNeverReused() throws Exception {
    String v = "terms-" + UUID.randomUUID().toString().substring(0, 8);
    var body = Json.obj().put("kind", "TERMS").put("version", v).put("url", "https://example.org/terms").put("summary", "Terms of use, reviewed by counsel");
    assertEquals(403, call("POST", "/api/v1/admin/legal-notices", ADMIN, body.deepCopy().put("legallyReviewed", true)).status(), "platform admin only");
    assertEquals("REVIEW_REQUIRED", call("POST", "/api/v1/admin/legal-notices", PLATFORM, body).body().get("error").asText());
    assertEquals(400, call("POST", "/api/v1/admin/legal-notices", PLATFORM, body.deepCopy().put("url", "http://example.org").put("legallyReviewed", true)).status());
    assertEquals(201, call("POST", "/api/v1/admin/legal-notices", PLATFORM, body.deepCopy().put("legallyReviewed", true)).status());
    assertEquals(409, call("POST", "/api/v1/admin/legal-notices", PLATFORM, body.deepCopy().put("legallyReviewed", true)).status(), "versions are never reused");
    var pub = ApiSupport.get("/api/v1/legal/notices", null); assertEquals(200, pub.status(), "readable before sign-in");
    assertEquals(v, pub.body().at("/notices/TERMS/version").asText());
  }
}
