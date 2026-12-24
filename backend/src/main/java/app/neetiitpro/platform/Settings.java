package app.neetiitpro.platform;

import app.neetiitpro.security.SecretBox;
import java.sql.Connection;
import java.util.*;

/**
 * Settings the platform admin edits on the Settings page (update 11). The env file stays the default; a value saved on the page
 * overrides the same name. Start-up essentials (database login, encryption key, port, site address, environment) are file-only, so
 * a mistake on the page can never lock the admin out of the page. Secrets are sealed with MFA_ENCRYPTION_KEY before they are stored.
 * AI settings apply at once; the rest apply at the next start. A saved combination that would stop the server from starting is
 * refused when saving ({@link #validate}); and if one still fails at start-up, the server starts on the file values and says so.
 */
public final class Settings {
  private Settings() {}

  public enum Type { TEXT, SECRET, BOOL, INT, CHOICE, URL }
  public record Def(String key, String group, Type type, String label, String help, List<String> options, long min, long max, boolean live) {}

  private static Def text(String k, String g, String l, String h, boolean live) { return new Def(k, g, Type.TEXT, l, h, List.of(), 0, 0, live); }
  private static Def url(String k, String g, String l, String h, boolean live) { return new Def(k, g, Type.URL, l, h, List.of(), 0, 0, live); }
  private static Def secret(String k, String g, String l, String h, boolean live) { return new Def(k, g, Type.SECRET, l, h, List.of(), 0, 0, live); }
  private static Def bool(String k, String g, String l, String h, boolean live) { return new Def(k, g, Type.BOOL, l, h, List.of(), 0, 0, live); }
  private static Def num(String k, String g, String l, String h, long min, long max, boolean live) { return new Def(k, g, Type.INT, l, h, List.of(), min, max, live); }
  private static Def choice(String k, String g, String l, String h, List<String> o, boolean live) { return new Def(k, g, Type.CHOICE, l, h, o, 0, 0, live); }

  public static final List<String> AI_PROVIDERS = List.of("none", "openrouter", "gemini", "groq", "openai", "anthropic", "custom", "http", "extractive");

  public static final List<Def> DEFS = List.of(
      // ---- AI (the settings page shows these as provider cards; they apply at once)
      bool("AI_ENABLED", "ai", "AI helpers on for this installation", "Each institute still chooses its own helpers on its AI card. Off means no AI anywhere.", true),
      choice("AI_PROVIDER", "ai", "AI service", "Which service answers. 'http' is the older setting with AI_BASE_URL; 'extractive' is the built-in test helper (development only).", AI_PROVIDERS, true),
      text("AI_MODEL", "ai", "Model", "Chosen from the service's own list on the AI card.", true),
      url("AI_BASE_URL", "ai", "Base address (other service)", "For 'Other compatible service': its base address ending in /v1.", true),
      secret("AI_KEY_OPENROUTER", "ai", "OpenRouter key", "Free key from openrouter.ai/keys.", true),
      secret("AI_KEY_GEMINI", "ai", "Google Gemini key", "Free key from aistudio.google.com/apikey.", true),
      secret("AI_KEY_GROQ", "ai", "Groq key", "Free key from console.groq.com/keys.", true),
      secret("AI_KEY_OPENAI", "ai", "OpenAI key", "Paid key from platform.openai.com.", true),
      secret("AI_KEY_ANTHROPIC", "ai", "Anthropic key", "Paid key from platform.claude.com.", true),
      secret("AI_KEY_CUSTOM", "ai", "Other service key", "Key for the other compatible service.", true),
      secret("AI_API_KEY", "ai", "Shared key (older setting)", "Used when the chosen service has no key of its own.", true),
      bool("AI_VISION", "ai", "The model can read photos", "Lets the AI read photos attached to doubts. Set automatically when you pick a model that can.", true),
      num("AI_TIMEOUT_MS", "ai", "Time limit per answer (ms)", "After this the student gets the non-AI answer instead.", 1000, 120000, true),
      num("AI_COST_IN_PER_1K_MICROS", "ai", "Price per 1,000 input tokens (micro-rupees)", "For the monthly budget. 0 for free models.", 0, 1_000_000_000L, true),
      num("AI_COST_OUT_PER_1K_MICROS", "ai", "Price per 1,000 output tokens (micro-rupees)", "For the monthly budget. 0 for free models.", 0, 1_000_000_000L, true),
      text("AI_EVAL_REPORT", "ai", "Evaluation report file", "Outside development a real AI service runs only after this report shows the evaluation gates passed (docs/AI.md).", true),
      // ---- accounts and security
      url("PUBLIC_URL", "security", "Public address of the site", "Used in emailed links, for example https://app.your-institute.in.", false),
      num("SESSION_TTL_HOURS", "security", "Sign-in lasts (hours)", "How long a sign-in stays valid.", 1, 720, false),
      bool("MFA_REQUIRED_FOR_PRIVILEGED", "security", "Two-step sign-in for staff", "Required for admins, teachers and the content team. Strongly recommended.", false),
      bool("GUARDIAN_CONSENT_FOR_MINORS", "security", "Parent consent for students under 18", "Required by India's data protection law for children.", false),
      text("TRUSTED_PROXIES", "security", "Trusted proxy addresses", "Comma-separated IPs whose X-Forwarded-For header is believed (Caddy in production).", false),
      secret("METRICS_TOKEN", "security", "Metrics token", "Bearer token for /api/v1/metrics outside development (16+ characters).", false),
      // ---- email
      choice("EMAIL_PROVIDER", "email", "Email", "'dev' only records messages; 'smtp' sends them.", List.of("dev", "smtp"), false),
      text("SMTP_HOST", "email", "SMTP server", "", false), num("SMTP_PORT", "email", "SMTP port", "587 with STARTTLS, 465 with implicit TLS.", 1, 65535, false),
      text("SMTP_USER", "email", "SMTP user", "", false), secret("SMTP_PASSWORD", "email", "SMTP password", "", false),
      choice("SMTP_TLS", "email", "Encryption", "", List.of("starttls", "implicit", "none"), false),
      text("EMAIL_FROM", "email", "Sender address", "For example NEETIITPro <no-reply@your-institute.in>.", false),
      // ---- phone notifications and SMS
      choice("PUSH_PROVIDER", "push", "Phone notifications", "'expo' sends through Expo's push service.", List.of("dev", "expo"), false),
      secret("EXPO_ACCESS_TOKEN", "push", "Expo access token", "", false), url("EXPO_PUSH_URL", "push", "Expo push address", "", false),
      choice("SMS_PROVIDER", "push", "SMS", "'http' posts JSON to your SMS gateway.", List.of("dev", "http"), false),
      url("SMS_API_URL", "push", "SMS gateway address", "", false), secret("SMS_API_KEY", "push", "SMS gateway key", "", false),
      text("SMS_SENDER", "push", "Sender ID", "DLT-registered sender ID.", false), text("SMS_DLT_TEMPLATE_ID", "push", "DLT template ID", "", false),
      // ---- payments
      choice("PAYMENT_PROVIDER", "payments", "Payments", "'sandbox' moves no money (rehearsals); 'razorpay' needs the owner's account and approval.", List.of("none", "sandbox", "razorpay"), false),
      text("RAZORPAY_KEY_ID", "payments", "Razorpay key ID", "", false), secret("RAZORPAY_KEY_SECRET", "payments", "Razorpay key secret", "", false),
      secret("PAYMENT_WEBHOOK_SECRET", "payments", "Webhook secret", "16+ characters; the same value as in the Razorpay dashboard.", false),
      url("RAZORPAY_API_URL", "payments", "Razorpay API address", "Leave empty for the default.", false),
      // ---- classes, media, uploads
      choice("LIVE_PROVIDER", "classes", "Live classes", "'manual' lets teachers paste a meeting link; 'jitsi' makes a private room on your Jitsi server.", List.of("manual", "jitsi"), false),
      url("JITSI_BASE_URL", "classes", "Jitsi server", "", false),
      text("MEDIA_ORIGINS", "classes", "Allowed video hosts", "Comma-separated https origins lessons may embed, for example https://www.youtube-nocookie.com.", false),
      choice("AV_PROVIDER", "classes", "Virus scanning of uploads", "'clamd' scans every upload with ClamAV.", List.of("none", "clamd"), false),
      text("CLAMD_HOST", "classes", "ClamAV host", "", false), num("CLAMD_PORT", "classes", "ClamAV port", "", 1, 65535, false),
      choice("OCR_PROVIDER", "classes", "Reading text from photos and scans", "'http' calls your OCR service.", List.of("none", "http"), false),
      url("OCR_URL", "classes", "OCR service address", "", false), secret("OCR_API_KEY", "classes", "OCR service key", "", false),
      // ---- background jobs
      num("NOTIFY_EVERY_MINUTES", "jobs", "Send notifications every (minutes)", "0 turns the sender off.", 0, 9999, false),
      num("SOURCE_MONITOR_HOURS", "jobs", "Check official sources every (hours)", "Empty turns the check off.", 1, 9999, false));

  /** Never editable on the page: needed to start, to reach the database, or to read the stored secrets. */
  public static final List<String> FILE_ONLY = List.of("APP_ENV", "DB_URL", "DB_USER", "DB_PASSWORD", "MFA_ENCRYPTION_KEY", "PORT", "SITE_ADDRESS", "SEED_DIR", "WEB_DIST", "SEED_DEMO_USERS", "APP_VERSION");
  public static final List<String> GROUPS = List.of("ai", "security", "email", "push", "payments", "classes", "jobs");

  public static Optional<Def> def(String key) { return DEFS.stream().filter((d) -> d.key().equals(key)).findFirst(); }

  /** A problem met at start-up with the saved settings (null when none): the page shows it. */
  public static volatile String startupProblem;

  static SecretBox box(Map<String, String> fileEnv) {
    String k = fileEnv.get("MFA_ENCRYPTION_KEY");
    if (k == null || k.length() < 16) {
      if (!"dev".equals(fileEnv.getOrDefault("APP_ENV", "dev"))) throw new IllegalStateException("MFA_ENCRYPTION_KEY (at least 16 characters) must be set outside APP_ENV=dev");
      k = "neetiitpro-development-only-settings-key"; // development only; production refuses to start without a real key
    }
    return new SecretBox(k);
  }

  /** Saved values, secrets opened. Empty before the table exists (the first start runs the migration afterwards). */
  public static Map<String, String> stored(Db db, Map<String, String> fileEnv) {
    return db.tx(c -> {
      if (Db.one(c, "SELECT to_regclass('public.platform_settings') IS NOT NULL AS ok").orElseThrow().bool("ok") == false) return Map.<String, String>of();
      Map<String, String> out = new TreeMap<>(); SecretBox box = null;
      for (var r : Db.query(c, "SELECT key, value, secret FROM platform_settings")) {
        String v = r.str("value");
        if (r.bool("secret")) { if (box == null) box = box(fileEnv); try { v = box.open(v); } catch (RuntimeException e) { Log.warn("settings.unreadable_secret", "key", r.str("key")); continue; } }
        if (!FILE_ONLY.contains(r.str("key"))) out.put(r.str("key"), v);
      }
      return out;
    });
  }

  /** The file values with the saved values on top. */
  public static Map<String, String> merge(Map<String, String> fileEnv, Map<String, String> stored) {
    Map<String, String> m = new HashMap<>(fileEnv); m.putAll(stored); return Collections.unmodifiableMap(m);
  }

  /** Stores (or, with null, removes) one saved value. Secrets are sealed first. */
  public static void save(Connection c, Map<String, String> fileEnv, String key, String value, UUID by) throws java.sql.SQLException {
    Def d = def(key).orElseThrow(() -> ApiException.badRequest("Unknown setting " + key));
    if (value == null) { Db.update(c, "DELETE FROM platform_settings WHERE key = ?", key); return; }
    boolean secret = d.type() == Type.SECRET;
    String stored = secret ? box(fileEnv).seal(value) : value;
    Db.update(c, "INSERT INTO platform_settings(key, value, secret, updated_by) VALUES (?,?,?,?) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, secret = EXCLUDED.secret, updated_at = now(), updated_by = EXCLUDED.updated_by",
        key, stored, secret, by);
  }

  /** Checks one value against its definition; returns the cleaned value. */
  public static String clean(Def d, String raw) {
    String v = raw == null ? "" : raw.trim();
    if (v.length() > 2000) throw ApiException.badRequest(d.label() + ": too long");
    if (v.contains("\n") || v.contains("\r")) throw ApiException.badRequest(d.label() + ": one line only");
    switch (d.type()) {
      case BOOL -> { if (!v.matches("true|false")) throw ApiException.badRequest(d.label() + ": true or false"); }
      case INT -> { if (!v.isEmpty()) { try { long n = Long.parseLong(v); if (n < d.min() || n > d.max()) throw new NumberFormatException(); } catch (NumberFormatException e) { throw ApiException.badRequest(d.label() + ": a whole number from " + d.min() + " to " + d.max()); } } }
      case CHOICE -> { if (!v.isEmpty() && !d.options().contains(v)) throw ApiException.badRequest(d.label() + ": one of " + String.join(", ", d.options())); }
      case URL -> { if (!v.isEmpty()) { try { var u = java.net.URI.create(v); if (u.getScheme() == null || !u.getScheme().matches("https?") || u.getHost() == null) throw new IllegalArgumentException(); } catch (IllegalArgumentException e) { throw ApiException.badRequest(d.label() + ": a full address starting with https://"); } } }
      default -> { }
    }
    return v;
  }

  /**
   * The same checks the server makes at start-up, on a whole set of values. Returns a plain-language problem, or null.
   * Saving a combination that fails here is refused, so the page cannot leave the server unable to start.
   */
  public static String validate(Map<String, String> e) {
    boolean dev = "dev".equals(e.getOrDefault("APP_ENV", "dev"));
    String email = e.getOrDefault("EMAIL_PROVIDER", "dev").trim();
    if (!email.isEmpty() && !email.matches("dev|smtp")) return "Email must be dev or smtp.";
    if (email.equals("smtp")) {
      if (blank(e, "SMTP_HOST") || blank(e, "EMAIL_FROM")) return "Email by SMTP needs the SMTP server and the sender address.";
      String tls = e.getOrDefault("SMTP_TLS", "starttls").trim();
      if (tls.equals("none") && !dev) return "Email without encryption is allowed only in development.";
    }
    String push = e.getOrDefault("PUSH_PROVIDER", "dev").trim();
    if (!push.isEmpty() && !push.matches("dev|expo")) return "Phone notifications must be dev or expo.";
    String sms = e.getOrDefault("SMS_PROVIDER", "dev").trim();
    if (!sms.isEmpty() && !sms.matches("dev|http")) return "SMS must be dev or http.";
    if (sms.equals("http") && (blank(e, "SMS_API_URL") || blank(e, "SMS_API_KEY"))) return "SMS by HTTP needs the gateway address and key.";
    String pay = e.getOrDefault("PAYMENT_PROVIDER", "").trim();
    if (!pay.isEmpty() && !pay.matches("none|sandbox|razorpay")) return "Payments must be none, sandbox or razorpay.";
    if (pay.equals("razorpay")) {
      if (blank(e, "RAZORPAY_KEY_ID") || blank(e, "RAZORPAY_KEY_SECRET")) return "Razorpay needs the key ID and key secret.";
      if (e.getOrDefault("PAYMENT_WEBHOOK_SECRET", "").trim().length() < 16) return "Razorpay needs a webhook secret of 16 or more characters.";
    }
    String live = e.getOrDefault("LIVE_PROVIDER", "manual").trim();
    if (!live.isEmpty() && !live.matches("manual|jitsi")) return "Live classes must be manual or jitsi.";
    if (live.equals("jitsi") && blank(e, "JITSI_BASE_URL")) return "Jitsi needs the server address.";
    String av = e.getOrDefault("AV_PROVIDER", "none").trim();
    if (!av.isEmpty() && !av.matches("none|clamd")) return "Virus scanning must be none or clamd.";
    if (av.equals("clamd") && blank(e, "CLAMD_HOST")) return "ClamAV needs its host.";
    String ocr = e.getOrDefault("OCR_PROVIDER", "none").trim();
    if (!ocr.isEmpty() && !ocr.matches("none|http")) return "OCR must be none or http.";
    if (ocr.equals("http") && blank(e, "OCR_URL")) return "OCR needs the service address.";
    String mon = e.getOrDefault("SOURCE_MONITOR_HOURS", "").trim();
    if (!mon.isEmpty() && !mon.matches("[1-9][0-9]{0,3}")) return "Source checks must be a whole number of hours, or empty for off.";
    if (!e.getOrDefault("NOTIFY_EVERY_MINUTES", "5").trim().matches("[0-9]{1,4}")) return "Notification sending must be a whole number of minutes.";
    if (!dev && !blank(e, "METRICS_TOKEN") && e.get("METRICS_TOKEN").trim().length() < 16) return "The metrics token must have 16 or more characters.";
    for (Def d : DEFS) if (d.type() == Type.INT && !blank(e, d.key())) { try { Long.parseLong(e.get(d.key()).trim()); } catch (NumberFormatException x) { return d.label() + " must be a whole number."; } }
    return null;
  }

  private static boolean blank(Map<String, String> e, String k) { String v = e.get(k); return v == null || v.isBlank(); }
}
