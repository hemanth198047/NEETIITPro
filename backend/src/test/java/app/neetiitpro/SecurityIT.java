package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Config;
import app.neetiitpro.platform.Json;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Phase 2 carry-over fixes for KI-02 (token exposure), KI-03 (limiter), KI-04 (demo users outside dev). */
class SecurityIT {
  private static ApiSupport.Resp login(String email, String pw, boolean mobile) throws Exception {
    return ApiSupport.call("POST", "/api/v1/auth/login", null, Json.obj().put("email", email).put("password", pw),
        mobile ? Map.of("X-NeetIITPro-Client", "mobile") : Map.of());
  }

  @Test void sessionTokenIsInTheBodyOnlyForMobileClients() throws Exception {
    var web = login("student@demo.neetiitpro.local", ApiSupport.PW, false);
    assertEquals(200, web.status());
    assertFalse(web.body().has("token"), "browsers must not receive the token in JSON (HttpOnly cookie only)");
    assertTrue(web.body().has("user"));
    var mobile = login("student@demo.neetiitpro.local", ApiSupport.PW, true);
    assertTrue(mobile.body().hasNonNull("token"));
  }

  @Test void repeatedFailuresLockOnlyThatEmailFromThatAddressAndSurviveInDatabase() throws Exception {
    String victim = "lockout-victim@demo.neetiitpro.local";
    for (int i = 0; i < 8; i++) assertEquals(401, login(victim, "wrong-password-" + i, false).status());
    var locked = login(victim, "wrong-again", false);
    assertEquals(429, locked.status());
    assertEquals("TOO_MANY_ATTEMPTS", locked.body().path("error").asText());
    // another account from the same address is still served (no cross-account lockout below the per-address ceiling)
    assertEquals(200, login("student2@demo.neetiitpro.local", ApiSupport.PW, false).status());
    // the counter lives in PostgreSQL, not in memory
    long n = ApiSupport.db().tx(c -> ((Number) app.neetiitpro.platform.Db.one(c, "SELECT count(*) AS n FROM login_failures WHERE key LIKE 'e:%'").get().get("n")).longValue());
    assertTrue(n >= 8);
  }

  @Test void demoUsersCannotBeEnabledOutsideDev() {
    assertThrows(IllegalStateException.class, () -> Config.from(Map.of("APP_ENV", "staging", "DB_PASSWORD", "x", "SEED_DEMO_USERS", "true")));
    assertDoesNotThrow(() -> Config.from(Map.of("APP_ENV", "staging", "DB_PASSWORD", "x")));
    assertDoesNotThrow(() -> Config.from(Map.of("APP_ENV", "dev")));
    assertThrows(IllegalStateException.class, () -> Config.from(Map.of("APP_ENV", "production")), "DB_PASSWORD is mandatory outside dev");
  }
}
