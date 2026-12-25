package app.neetiitpro;

import app.neetiitpro.assessment.AssessmentModule;
import app.neetiitpro.content.ContentModule;
import app.neetiitpro.curriculum.CurriculumModule;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.platform.*;
import app.neetiitpro.practice.PracticeModule;
import app.neetiitpro.progress.ProgressModule;
import app.neetiitpro.seed.SeedLoader;
import java.time.Instant;

/** Modular-monolith entry point. Args: (none) = migrate+seed+serve, --migrate-only, --seed-only. */
public final class App implements AutoCloseable {
  public static final String VERSION = "0.12.0"; // coding complete; not a release
  public final Db db;
  public Http http; // set in build(); not final because construction may be retried with the file settings
  public app.neetiitpro.ai.AiModule ai;
  public app.neetiitpro.billing.BillingModule billing;
  public app.neetiitpro.content.ContentToolsModule contentTools;
  public app.neetiitpro.classroom.ClassroomModule classroom;
  public app.neetiitpro.notify.NotificationModule notifications;
  private String monitorHours, notifyMinutes;
  private java.util.concurrent.ScheduledExecutorService jobs;

  /**
   * Background jobs (production and dev runs; not in tests): notification delivery every NOTIFY_EVERY_MINUTES (default 5, 0 = off),
   * reminders for every institute hourly, parents' weekly summaries from Monday 08:00 IST (once per week by dedupe key), and the
   * optional source monitor every SOURCE_MONITOR_HOURS. Each job logs and carries on after an error.
   */
  public void startJobs() {
    jobs = java.util.concurrent.Executors.newScheduledThreadPool(1, (r) -> { Thread t = new Thread(r, "neetiitpro-jobs"); t.setDaemon(true); return t; });
    int every = Integer.parseInt(notifyMinutes);
    if (every > 0) {
      jobs.scheduleWithFixedDelay(() -> job("notify.deliver", () -> notifications.deliverDue(null, 500)), 1, every, java.util.concurrent.TimeUnit.MINUTES);
      jobs.scheduleWithFixedDelay(() -> job("notify.reminders", () -> {
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Kolkata"));
        boolean weekly = now.getDayOfWeek() == java.time.DayOfWeek.MONDAY && now.getHour() >= 8;
        for (var t : db.tx(c -> Db.query(c, "SELECT id FROM tenants"))) db.tx(c -> {
          notifications.queueReminders(c, t.uuid("id"));
          if (weekly) app.neetiitpro.classroom.TeachingExtrasModule.queueWeeklyFor(c, t.uuid("id"));
          return null;
        });
      }), 2, 60, java.util.concurrent.TimeUnit.MINUTES);
    }
    if (!monitorHours.isEmpty())
      jobs.scheduleWithFixedDelay(() -> job("sources.monitor", () -> contentTools.runSourceChecks(null)), 5, Long.parseLong(monitorHours) * 60, java.util.concurrent.TimeUnit.MINUTES);
    Log.info("jobs.started", "notifyEveryMinutes", every, "sourceMonitorHours", monitorHours.isEmpty() ? "off" : monitorHours);
  }
  private static void job(String name, Runnable r) {
    try { r.run(); } catch (RuntimeException e) { Log.warn(name + "_failed", "error", e.getClass().getSimpleName() + ": " + (e.getMessage() == null ? "" : e.getMessage().length() > 200 ? e.getMessage().substring(0, 200) : e.getMessage())); }
  }
  AssessmentModule assessment;
  private final Config cfg;

  public App(Config cfg) { this(cfg, null); }

  /**
   * {@code settings}: the values to start with. Null means the env file with the Settings page's saved values on top (update 11).
   * If construction fails, everything opened so far is closed before the error goes on.
   */
  public App(Config cfg, java.util.Map<String, String> settings) {
    this.cfg = cfg;
    db = new Db(cfg);
    try {
      build(settings != null ? settings : Settings.merge(System.getenv(), Settings.stored(db, System.getenv())));
    } catch (RuntimeException e) { try { if (http != null) http.stop(); } catch (RuntimeException ignored) { } db.close(); throw e; }
  }

  private void build(java.util.Map<String, String> env) {
    http = new Http(cfg.webDist());
    IdentityModule identity = new IdentityModule(db, cfg);
    ProgressModule progress = new ProgressModule(db, identity);
    identity.setChildSummaryProvider(progress::childSummary);
    assessment = new AssessmentModule(db, identity);
    http.register(identity);
    http.register(new CurriculumModule(db, identity));
    ContentModule contentModule = new ContentModule(db, identity);
    http.register(contentModule);
    http.register(new app.neetiitpro.content.StudioModule(db, identity, contentModule));
    http.register(new app.neetiitpro.content.PassageModule(db, identity, contentModule));
    app.neetiitpro.content.PdfImportModule.configure(env.get("OCR_PROVIDER"), env.get("OCR_URL"), env.get("OCR_API_KEY")); // CNT-07
    http.register(new app.neetiitpro.content.PdfImportModule(db, identity));
    http.register(new PracticeModule(db, identity));
    http.register(new app.neetiitpro.learner.DiagnosisModule(db, identity));
    http.register(new app.neetiitpro.learner.GrowthModule(db, identity));
    http.register(new app.neetiitpro.learner.GuideModule(db, identity));
    http.register(assessment);
    http.register(new app.neetiitpro.assessment.AssignmentModule(db, identity));
    http.register(new app.neetiitpro.assessment.PairModule(db, identity));
    http.register(new app.neetiitpro.planning.PlanningModule(db, identity));
    http.register(new app.neetiitpro.offline.OfflineModule(db, identity));
    app.neetiitpro.platform.MediaPolicy.set(env.get("MEDIA_ORIGINS")); // lesson video hosts; blank = none
    classroom = new app.neetiitpro.classroom.ClassroomModule(db, identity); http.register(classroom);
    String live = env.get("LIVE_PROVIDER"); live = live == null || live.isBlank() ? "manual" : live.trim(); // blank counts as unset
    if (!live.matches("manual|jitsi")) throw new IllegalStateException("LIVE_PROVIDER must be manual or jitsi");
    if (live.equals("jitsi")) { String jb = env.get("JITSI_BASE_URL"); if (jb == null || jb.isBlank()) throw new IllegalStateException("JITSI_BASE_URL is required for LIVE_PROVIDER=jitsi"); classroom.jitsi(jb.trim()); }
    app.neetiitpro.platform.Providers.register("live", live.equals("jitsi") ? "jitsi" : "manual-link", live.equals("jitsi"), live.equals("jitsi") ? "Private Jitsi room per session on the configured server" : "Teachers paste a meeting link; nothing is streamed by NEETIITPro");
    app.neetiitpro.platform.UploadScanner.configure(env.get("AV_PROVIDER"), env.get("CLAMD_HOST"), env.get("CLAMD_PORT")); // DBT-01
    http.register(new app.neetiitpro.doubts.DoubtsModule(db, identity));
    http.register(new app.neetiitpro.admin.AdminModule(db, identity));
    app.neetiitpro.security.SecurityPolicy.fromEnv(env);
    // ---- external providers: development adapters unless configured (docs/DEPLOYMENT.md). Real adapters were tested only against fake servers.
    boolean dev = cfg.appEnv().equals("dev");
    String emailKind = env.getOrDefault("EMAIL_PROVIDER", "dev").trim();
    app.neetiitpro.security.EmailProvider email = switch (emailKind.isEmpty() ? "dev" : emailKind) {
      case "dev" -> new app.neetiitpro.security.DevEmailProvider(db);
      case "smtp" -> new app.neetiitpro.security.SmtpEmailProvider(db, env.get("SMTP_HOST"), port(setting(env, "SMTP_PORT", "587")), env.get("SMTP_USER"), env.get("SMTP_PASSWORD"), env.get("EMAIL_FROM"),
          setting(env, "SMTP_TLS", "starttls"));
      default -> throw new IllegalStateException("EMAIL_PROVIDER must be dev or smtp");
    };
    if (!dev && !email.real()) app.neetiitpro.platform.Log.warn("email.dev_adapter_outside_dev", "note", "password reset emails are not delivered");
    app.neetiitpro.platform.Providers.register("email", email.name(), email.real(), email.real() ? "SMTP submission" : "Recorded in email_outbox only; nothing is delivered");
    String pushKind = env.getOrDefault("PUSH_PROVIDER", "dev").trim();
    app.neetiitpro.notify.PushAdapter push = switch (pushKind.isEmpty() ? "dev" : pushKind) {
      case "dev" -> new app.neetiitpro.notify.DevLoggingPushAdapter();
      case "expo" -> new app.neetiitpro.notify.ExpoPushAdapter(env.getOrDefault("EXPO_PUSH_URL", "https://exp.host/--/api/v2/push/send"), env.get("EXPO_ACCESS_TOKEN"));
      default -> throw new IllegalStateException("PUSH_PROVIDER must be dev or expo");
    };
    app.neetiitpro.platform.Providers.register("push", push.name(), push.realDelivery(), push.realDelivery() ? "Expo push service (FCM/APNs credentials live in the Expo account)" : "Logged only; nothing reaches a phone");
    String smsKind = env.getOrDefault("SMS_PROVIDER", "dev").trim();
    app.neetiitpro.notify.SmsProvider sms = switch (smsKind.isEmpty() ? "dev" : smsKind) {
      case "dev" -> new app.neetiitpro.notify.SmsProvider.Dev();
      case "http" -> new app.neetiitpro.notify.SmsProvider.HttpJson(env.get("SMS_API_URL"), env.get("SMS_API_KEY"), env.getOrDefault("SMS_SENDER", "NEETIQ"), env.get("SMS_DLT_TEMPLATE_ID"));
      default -> throw new IllegalStateException("SMS_PROVIDER must be dev or http");
    };
    app.neetiitpro.platform.Providers.register("sms", sms.name(), sms.realDelivery(), sms.realDelivery() ? "Generic JSON gateway; DLT registration is the business's task" : "Logged only; nothing is sent");
    http.register(new app.neetiitpro.security.SecurityModule(db, identity, email));
    String hook = env.get("PAYMENT_WEBHOOK_SECRET");
    if ((hook == null || hook.length() < 16) && cfg.appEnv().equals("dev")) hook = "sandbox-dev-webhook-secret"; // a built-in secret exists only in development
    billing = new app.neetiitpro.billing.BillingModule(db, identity, new app.neetiitpro.billing.SandboxProvider(), hook);
    // Outside development, checkout stays off until a provider is named. PAYMENT_PROVIDER=sandbox is for staging rehearsals (no money moves); razorpay needs the owner's account and approval.
    String payEnv = env.get("PAYMENT_PROVIDER"); // blank counts as unset
    String payProvider = payEnv == null || payEnv.isBlank() ? (cfg.appEnv().equals("dev") ? "sandbox" : "none") : payEnv.trim();
    billing.checkoutEnabled(payProvider.equals("sandbox"));
    billing.requireCommercialSetup(!cfg.appEnv().equals("dev")); // outside dev: tax treatment and real prices must be confirmed first
    if (!payProvider.matches("sandbox|none|razorpay")) throw new IllegalStateException("PAYMENT_PROVIDER must be none, sandbox or razorpay");
    if (payProvider.equals("razorpay")) {
      if (hook == null || hook.length() < 16) throw new IllegalStateException("PAYMENT_WEBHOOK_SECRET (16+ characters, the Razorpay webhook secret) is required for PAYMENT_PROVIDER=razorpay");
      billing.configure(new app.neetiitpro.billing.RazorpayProvider(env.getOrDefault("RAZORPAY_API_URL", "https://api.razorpay.com"), env.get("RAZORPAY_KEY_ID"), env.get("RAZORPAY_KEY_SECRET"),
          app.neetiitpro.security.SecurityPolicy.publicUrl), hook);
      billing.checkoutEnabled(true);
    }
    app.neetiitpro.platform.Providers.register("payment", payProvider, payProvider.equals("razorpay"), switch (payProvider) {
      case "razorpay" -> "Razorpay Payment Links; tested only against a fake server"; case "sandbox" -> "Sandbox: no money moves"; default -> "Checkout off"; });
    http.register(billing);
    http.register(new app.neetiitpro.privacy.PrivacyModule(db, identity));
    http.register(new app.neetiitpro.notices.NoticesModule(db, identity));
    http.register(new app.neetiitpro.privacy.LegalModule(db, identity));
    http.register(new app.neetiitpro.billing.CommerceAdmin(db, identity));
    http.register(new app.neetiitpro.launch.LaunchModule(db, identity));
    http.register(new app.neetiitpro.launch.QualityModule(db, identity));
    http.register(new app.neetiitpro.curriculum.SyllabusModule(db, identity));
    http.register(new app.neetiitpro.learner.StudyToolsModule(db, identity));
    http.register(new app.neetiitpro.classroom.TeachingExtrasModule(db, identity));
    http.register(new app.neetiitpro.assessment.ScorecardModule(db, identity));
    http.register(new app.neetiitpro.admin.OpsModule(db, identity));
    contentTools = new app.neetiitpro.content.ContentToolsModule(db, identity, cfg.seedDir(), app.neetiitpro.content.ContentToolsModule.httpFetcher());
    http.register(contentTools);
    // background jobs are configured here (checked at start-up) and started only by main(), never in tests
    monitorHours = setting(env, "SOURCE_MONITOR_HOURS", "");
    if (!monitorHours.isEmpty() && !monitorHours.matches("[1-9][0-9]{0,3}")) throw new IllegalStateException("SOURCE_MONITOR_HOURS must be a whole number of hours (1-9999), or empty for off");
    notifyMinutes = setting(env, "NOTIFY_EVERY_MINUTES", "5");
    if (!notifyMinutes.matches("[0-9]{1,4}")) throw new IllegalStateException("NOTIFY_EVERY_MINUTES must be a whole number of minutes (0 = off)");
    ai = new app.neetiitpro.ai.AiModule(db, identity, app.neetiitpro.ai.AiModule.Config.fromEnv(env));
    http.register(ai);
    http.register(new app.neetiitpro.admin.SettingsModule(db, identity, ai, System.getenv())); // update 11: the Settings page
    notifications = new app.neetiitpro.notify.NotificationModule(db, identity, push, email, sms); http.register(notifications);
    http.register(progress);
    // Prometheus text metrics. Open in development; elsewhere a METRICS_TOKEN (16+ characters) is required as a Bearer token, and without one the endpoint does not exist.
    app.neetiitpro.platform.Http.trustProxies(env.get("TRUSTED_PROXIES"));
    String metricsToken = env.get("METRICS_TOKEN");
    app.neetiitpro.platform.Metrics.gauge("neetiitpro_db_pool_active", db::poolActive);
    app.neetiitpro.platform.Metrics.gauge("neetiitpro_db_pool_idle", db::poolIdle);
    app.neetiitpro.platform.Metrics.gauge("neetiitpro_db_pool_waiting", db::poolWaiting);
    http.register(new SystemController(db, cfg, metricsToken)); // health, readiness, system information and metrics
  }

  public void migrateAndSeed() throws Exception { Migrator.migrate(db); SeedLoader.load(db, cfg); }

  public void serve() throws Exception { http.start(cfg.port()); assessment.startSweeper(); Log.info("server.started", "port", http.port(), "env", cfg.appEnv()); }

  @Override public void close() { if (jobs != null) jobs.shutdownNow(); assessment.stopSweeper(); http.stop(); db.close(); }

  public static void main(String[] args) throws Exception {
    // The JDBC driver sends the JVM zone to PostgreSQL. Windows reports the legacy name "Asia/Calcutta", which current PostgreSQL images reject. Times are stored in UTC anyway.
    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
    Config cfg = Config.fromEnv();
    String mode = args.length > 0 ? args[0] : "";
    App app;
    try { app = new App(cfg); }
    catch (IllegalStateException | NumberFormatException e) {
      // a value saved on the Settings page stops the start: start on the env file alone, and show the problem on the page
      java.util.Map<String, String> saved;
      try (var probe = new Db(cfg)) { saved = Settings.stored(probe, System.getenv()); }
      if (saved.isEmpty()) throw e;
      Settings.startupProblem = "Saved settings could not be used (" + e.getMessage() + "). The server started with the settings file only; fix the value on this page and restart.";
      Log.error("settings.ignored_at_start", "error", e.getMessage());
      app = new App(cfg, System.getenv());
    }
    final App started = app; // the shutdown hook below needs a final reference
    switch (mode) {
      case "--migrate-only" -> { Migrator.migrate(app.db); app.close(); return; }
      case "--seed-only" -> { SeedLoader.load(app.db, cfg); app.close(); return; }
      default -> { }
    }
    app.migrateAndSeed();
    app.serve();
    app.startJobs();
    Runtime.getRuntime().addShutdownHook(new Thread(() -> { Log.info("server.stopping"); started.close(); }));
  }

  /** A setting with a default; a blank value counts as unset. */
  static String setting(java.util.Map<String, String> env, String key, String dflt) { String v = env.get(key); return v == null || v.isBlank() ? dflt : v.trim(); }
  static int port(String v) {
    try { int p = Integer.parseInt(v); if (p < 1 || p > 65535) throw new NumberFormatException(); return p; }
    catch (NumberFormatException e) { throw new IllegalStateException("SMTP_PORT must be a port number (1-65535)"); }
  }
}
