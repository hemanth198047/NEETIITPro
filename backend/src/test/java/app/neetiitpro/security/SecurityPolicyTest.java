package app.neetiitpro.security;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Blank values (an empty line copied from .env.example) must count as unset, never as "off". */
class SecurityPolicyTest {
  private final SecretBox box = SecurityPolicy.box; private final boolean req = SecurityPolicy.mfaRequiredForPrivileged, inbox = SecurityPolicy.devInbox; private final String url = SecurityPolicy.publicUrl;
  @AfterEach void restore() { SecurityPolicy.box = box; SecurityPolicy.mfaRequiredForPrivileged = req; SecurityPolicy.devInbox = inbox; SecurityPolicy.publicUrl = url; } // exactly as the test server had it

  @Test void blankMfaRequirementKeepsTheSafeDefault() {
    SecurityPolicy.fromEnv(Map.of("APP_ENV", "production", "MFA_ENCRYPTION_KEY", "a-sixteen-plus-key-123", "MFA_REQUIRED_FOR_PRIVILEGED", "  "));
    assertTrue(SecurityPolicy.mfaRequiredForPrivileged, "blank outside dev must keep MFA required");
    SecurityPolicy.fromEnv(Map.of("APP_ENV", "production", "MFA_ENCRYPTION_KEY", "a-sixteen-plus-key-123", "MFA_REQUIRED_FOR_PRIVILEGED", "false"));
    assertFalse(SecurityPolicy.mfaRequiredForPrivileged, "an explicit choice is respected");
    SecurityPolicy.fromEnv(Map.of("APP_ENV", "dev", "MFA_REQUIRED_FOR_PRIVILEGED", ""));
    assertFalse(SecurityPolicy.mfaRequiredForPrivileged);
  }

  @Test void outsideDevAMissingOrShortKeyStopsStartUp() {
    assertThrows(IllegalStateException.class, () -> SecurityPolicy.fromEnv(Map.of("APP_ENV", "production")));
    assertThrows(IllegalStateException.class, () -> SecurityPolicy.fromEnv(Map.of("APP_ENV", "production", "MFA_ENCRYPTION_KEY", "short")));
  }

  @Test void blankPublicUrlKeepsTheDefault() {
    SecurityPolicy.fromEnv(Map.of("APP_ENV", "dev", "PUBLIC_URL", ""));
    assertTrue(SecurityPolicy.publicUrl.startsWith("http"), SecurityPolicy.publicUrl);
  }
}
