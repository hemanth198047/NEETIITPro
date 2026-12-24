package app.neetiitpro;

import app.neetiitpro.platform.*;
import java.time.Instant;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Health, readiness, system information and Prometheus metrics (open in development; elsewhere only with METRICS_TOKEN). */
@Controller
public final class SystemController {
  private final Db db; private final Config cfg; private final String metricsToken;
  public SystemController(Db db, Config cfg, String metricsToken) { this.db = db; this.cfg = cfg; this.metricsToken = metricsToken; }

  @GetMapping("/api/v1/metrics")
  public Object metrics(Http.Ctx ctx) {
    int access = Metrics.access(cfg.appEnv().equals("dev"), metricsToken, ctx.header("Authorization"));
    if (access == 404) throw ApiException.notFound("Route");
    if (access == 401) throw ApiException.unauthorized();
    StringBuilder extra = new StringBuilder(Metrics.render());
    db.tx(c -> { // queue depths read at scrape time; small indexed counts
      var r = Db.one(c, "SELECT (SELECT count(*) FROM notification_outbox WHERE status = 'PENDING') AS notif, (SELECT count(*) FROM orders WHERE status = 'CREATED' AND created_at < now() - interval '1 hour') AS stale_orders, (SELECT count(*) FROM deletion_requests WHERE status = 'REQUESTED') AS deletions").orElseThrow();
      extra.append("# TYPE neetiitpro_notification_outbox_pending gauge\nneetiitpro_notification_outbox_pending ").append(r.get("notif")).append('\n');
      extra.append("# TYPE neetiitpro_orders_unpaid_over_1h gauge\nneetiitpro_orders_unpaid_over_1h ").append(r.get("stale_orders")).append('\n');
      extra.append("# TYPE neetiitpro_deletion_requests_open gauge\nneetiitpro_deletion_requests_open ").append(r.get("deletions")).append('\n');
      return null; });
    return new Http.Text("text/plain; version=0.0.4; charset=utf-8", extra.toString());
  }

  @GetMapping("/api/v1/health")
  public Object health(Http.Ctx ctx) { return Json.obj().put("status", "ok").put("version", App.VERSION); }

  @GetMapping("/api/v1/ready")
  public Object ready(Http.Ctx ctx) {
    boolean ok = db.ping();
    if (!ok) ctx.status(503);
    return Json.obj().put("ready", ok).put("database", ok ? "up" : "down");
  }

  @GetMapping("/api/v1/system")
  public Object system(Http.Ctx ctx) {
    return Json.obj().put("version", App.VERSION).put("appEnv", cfg.appEnv()).put("aiEnabled", false).put("aiMode", "NO_AI")
        .put("aiNote", cfg.aiEnabled() ? "AI_ENABLED was set, but no AI provider adapter exists in Phase 1; running in no-AI mode." : "AI is disabled. All features work without AI.")
        .put("serverTime", Instant.now().toString());
  }
}
