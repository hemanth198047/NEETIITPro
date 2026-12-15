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
  public static final String VERSION = "0.7.0-phase7";
  public final Db db;
  public final Http http;
  public final app.neetiitpro.ai.AiModule ai;
  final AssessmentModule assessment;
  private final Config cfg;

  public App(Config cfg) {
    this.cfg = cfg;
    db = new Db(cfg);
    http = new Http(cfg.webDist());
    IdentityModule identity = new IdentityModule(db, cfg);
    ProgressModule progress = new ProgressModule(db, identity);
    identity.setChildSummaryProvider(progress::childSummary);
    assessment = new AssessmentModule(db, identity);
    identity.register(http);
    new CurriculumModule(db, identity).register(http);
    ContentModule contentModule = new ContentModule(db, identity);
    contentModule.register(http);
    new app.neetiitpro.content.StudioModule(db, identity, contentModule).register(http);
    new PracticeModule(db, identity).register(http);
    assessment.register(http);
    new app.neetiitpro.assessment.AssignmentModule(db, identity).register(http);
    new app.neetiitpro.planning.PlanningModule(db, identity).register(http);
    new app.neetiitpro.offline.OfflineModule(db, identity).register(http);
    new app.neetiitpro.classroom.ClassroomModule(db, identity).register(http);
    new app.neetiitpro.doubts.DoubtsModule(db, identity).register(http);
    new app.neetiitpro.admin.AdminModule(db, identity).register(http);
    ai = new app.neetiitpro.ai.AiModule(db, identity, app.neetiitpro.ai.AiModule.Config.fromEnv(System.getenv()));
    ai.register(http);
    new app.neetiitpro.notify.NotificationModule(db, identity, new app.neetiitpro.notify.DevLoggingPushAdapter()).register(http);
    progress.register(http);
    http.route("GET", "/api/v1/health", ctx -> Json.obj().put("status", "ok").put("version", VERSION));
    http.route("GET", "/api/v1/ready", ctx -> {
      boolean ok = db.ping();
      if (!ok) ctx.status(503);
      return Json.obj().put("ready", ok).put("database", ok ? "up" : "down");
    });
    http.route("GET", "/api/v1/system", ctx -> Json.obj().put("version", VERSION).put("appEnv", cfg.appEnv())
        .put("aiEnabled", false).put("aiMode", "NO_AI")
        .put("aiNote", cfg.aiEnabled() ? "AI_ENABLED was set, but no AI provider adapter exists in Phase 1; running in no-AI mode." : "AI is disabled. All features work without AI.")
        .put("serverTime", Instant.now().toString()));
  }

  public void migrateAndSeed() throws Exception { Migrator.migrate(db); SeedLoader.load(db, cfg); }

  public void serve() throws Exception { http.start(cfg.port()); assessment.startSweeper(); Log.info("server.started", "port", http.port(), "env", cfg.appEnv()); }

  @Override public void close() { assessment.stopSweeper(); http.stop(); db.close(); }

  public static void main(String[] args) throws Exception {
    // The JDBC driver sends the JVM zone to PostgreSQL. Windows reports the legacy name "Asia/Calcutta", which current PostgreSQL images reject. Times are stored in UTC anyway.
    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
    Config cfg = Config.fromEnv();
    String mode = args.length > 0 ? args[0] : "";
    App app = new App(cfg);
    switch (mode) {
      case "--migrate-only" -> { Migrator.migrate(app.db); app.close(); return; }
      case "--seed-only" -> { SeedLoader.load(app.db, cfg); app.close(); return; }
      default -> { }
    }
    app.migrateAndSeed();
    app.serve();
    Runtime.getRuntime().addShutdownHook(new Thread(() -> { Log.info("server.stopping"); app.close(); }));
  }
}
