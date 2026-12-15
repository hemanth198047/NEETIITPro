package app.neetiitpro.security;

import java.util.Map;

/** Process-wide security settings read once at startup. Tests switch them through the setters. */
public final class SecurityPolicy {
  private SecurityPolicy() {}
  public static volatile boolean mfaRequiredForPrivileged = false;
  public static volatile SecretBox box = new SecretBox("development-only-key-never-use-in-production");
  public static volatile boolean devInbox = true;
  /** Minors (and students with no recorded date of birth) need guardian consent before using the product. Default on outside dev. */
  public static volatile boolean guardianConsentForMinors = false;
  public static volatile String publicUrl = "http://localhost:8080";

  public static void fromEnv(Map<String, String> e) {
    String env = e.getOrDefault("APP_ENV", "dev"); boolean dev = env.equals("dev");
    String gc = e.get("GUARDIAN_CONSENT_FOR_MINORS"); // blank counts as unset
    guardianConsentForMinors = Boolean.parseBoolean(gc == null || gc.isBlank() ? (dev ? "false" : "true") : gc.trim());
    String req = e.get("MFA_REQUIRED_FOR_PRIVILEGED"); // blank counts as unset, so an empty line copied from .env.example never turns the requirement off
    mfaRequiredForPrivileged = Boolean.parseBoolean(req == null || req.isBlank() ? (dev ? "false" : "true") : req.trim());
    String k = e.get("MFA_ENCRYPTION_KEY");
    if (k == null || k.length() < 16) { if (!dev) throw new IllegalStateException("MFA_ENCRYPTION_KEY (at least 16 characters) must be set outside APP_ENV=dev"); } else box = new SecretBox(k);
    devInbox = dev; String pu = e.get("PUBLIC_URL"); if (pu != null && !pu.isBlank()) publicUrl = pu.trim();
  }
}
