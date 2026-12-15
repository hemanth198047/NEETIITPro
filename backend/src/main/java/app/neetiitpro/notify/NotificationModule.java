package app.neetiitpro.notify;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.planning.PlanningModule;
import app.neetiitpro.platform.*;
import app.neetiitpro.progress.ProgressModule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.time.*;
import java.util.*;

/** Devices, notification preferences and an outbox. Quiet hours and preferences are honoured; delivery goes through a PushAdapter (development adapter only). */
public final class NotificationModule {
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  private final Db db;
  private final IdentityModule id;
  private final PushAdapter adapter;

  public NotificationModule(Db db, IdentityModule id, PushAdapter adapter) { this.db = db; this.id = id; this.adapter = adapter; }

  public void register(Http http) {
    http.route("POST", "/api/v1/me/devices", this::registerDevice);
    http.route("DELETE", "/api/v1/me/devices/{did}", this::removeDevice);
    http.route("GET", "/api/v1/me/notification-prefs", this::getPrefs);
    http.route("PUT", "/api/v1/me/notification-prefs", this::putPrefs);
    http.route("GET", "/api/v1/me/notifications", this::inbox);
    http.route("POST", "/api/v1/admin/notifications/run", this::run);
  }

  private Object registerDevice(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx);
    String platform = ctx.body().path("platform").asText(""), token = ctx.body().path("pushToken").asText("");
    if (!platform.equals("ANDROID") && !platform.equals("IOS")) throw ApiException.badRequest("platform must be ANDROID or IOS");
    if (token.length() < 20 || token.length() > 4096) throw ApiException.badRequest("pushToken looks invalid");
    return db.tx(c -> {
      UUID did = UUID.randomUUID();
      Db.update(c, "INSERT INTO devices(id, tenant_id, user_id, platform, push_token, app_version) VALUES (?,?,?,?,?,?) ON CONFLICT (user_id, push_token) DO UPDATE SET last_seen_at = now(), platform = EXCLUDED.platform, app_version = EXCLUDED.app_version",
          did, p.tenantId(), p.userId(), platform, token, ctx.body().path("appVersion").asText(null));
      var d = Db.one(c, "SELECT id FROM devices WHERE user_id = ? AND push_token = ?", p.userId(), token).orElseThrow();
      ctx.status(201);
      return Json.obj().put("id", d.str("id")).put("note", "Registered. Push delivery is not connected to a provider yet, so nothing will reach this device (see docs/NOTIFICATIONS.md).");
    });
  }

  private Object removeDevice(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    UUID did = IdentityModule.parseUuid(ctx.param("did"));
    return db.tx(c -> { if (Db.update(c, "DELETE FROM devices WHERE id = ? AND user_id = ?", did, p.userId()) != 1) throw ApiException.notFound("Device"); return Json.obj().put("ok", true); });
  }

  private ObjectNode prefsJson(Db.Row r) {
    return Json.obj().put("revisionDue", r == null || r.bool("revision_due")).put("testWindow", r == null || r.bool("test_window")).put("contentReports", r == null || r.bool("content_reports"));
  }

  private Object getPrefs(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> prefsJson(Db.one(c, "SELECT * FROM notification_prefs WHERE user_id = ?", p.userId()).orElse(null)));
  }

  private Object putPrefs(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx);
    JsonNode b = ctx.body();
    return db.tx(c -> {
      Db.update(c, "INSERT INTO notification_prefs(user_id, revision_due, test_window, content_reports) VALUES (?,?,?,?) ON CONFLICT (user_id) DO UPDATE SET revision_due = EXCLUDED.revision_due, test_window = EXCLUDED.test_window, content_reports = EXCLUDED.content_reports, updated_at = now()",
          p.userId(), b.path("revisionDue").asBoolean(true), b.path("testWindow").asBoolean(true), b.path("contentReports").asBoolean(true));
      return prefsJson(Db.one(c, "SELECT * FROM notification_prefs WHERE user_id = ?", p.userId()).orElseThrow());
    });
  }

  private Object inbox(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM notification_outbox WHERE user_id = ? ORDER BY created_at DESC LIMIT 50", p.userId()))
        arr.addObject().put("id", ((Number) r.get("id")).longValue()).put("category", r.str("category")).put("title", r.str("title")).put("body", r.str("body")).put("status", r.str("status")).put("deliverAfter", r.instant("deliver_after").toString());
      return Json.obj().set("notifications", arr);
    });
  }

  /** Builds due notifications for the caller's institute and hands them to the adapter. Meant to be run by a scheduler (Phase 8); callable by an admin for now. */
  private Object run(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN);
    return db.tx(c -> {
      Instant now = Instant.now(); int enqueued = 0;
      LocalDate today = LocalDate.now(IST);
      for (var u : Db.query(c, "SELECT u.id, sp.quiet_start, sp.quiet_end, np.revision_due, np.test_window FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'STUDENT' LEFT JOIN student_profiles sp ON sp.user_id = u.id LEFT JOIN notification_prefs np ON np.user_id = u.id WHERE u.tenant_id = ? AND u.status = 'ACTIVE'", p.tenantId())) {
        UUID uid = u.uuid("id");
        LocalTime qs = u.get("quiet_start") == null ? null : ((java.sql.Time) u.get("quiet_start")).toLocalTime(), qe = u.get("quiet_end") == null ? null : ((java.sql.Time) u.get("quiet_end")).toLocalTime();
        Instant when = QuietHours.nextAllowed(now, IST, qs, qe);
        boolean wantRevision = u.get("revision_due") == null || u.bool("revision_due"), wantTest = u.get("test_window") == null || u.bool("test_window");
        if (wantRevision) {
          long due = PlanningModule.dueList(ProgressModule.evidence(c, uid), now).stream().filter(d -> !d.dueAt().isAfter(now)).count();
          if (due > 0) enqueued += enqueue(c, p, uid, "REVISION_DUE", "Revision is ready", due + (due == 1 ? " topic is" : " topics are") + " ready for a quick review.", when, "REVISION_DUE:" + today);
        }
        if (wantTest) for (var a : Db.query(c, "SELECT a.id, t.title FROM test_assignments a JOIN tests t ON t.id = a.test_id WHERE a.tenant_id = ? AND a.opens_at <= ? AND a.closes_at > ? AND a.closes_at < ? AND NOT EXISTS (SELECT 1 FROM test_attempts x WHERE x.assignment_id = a.id AND x.user_id = ?) AND " + app.neetiitpro.assessment.AssignmentModule.visibleTo("a"),
            p.tenantId(), now, now, now.plus(Duration.ofHours(24)), uid, uid))
          enqueued += enqueue(c, p, uid, "TEST_WINDOW", "A test closes soon", a.str("title") + " closes within 24 hours. You get one attempt.", when, "TEST_WINDOW:" + a.str("id"));
      }
      Map<String, Integer> outcome = new TreeMap<>();
      for (var o : Db.query(c, "SELECT * FROM notification_outbox WHERE tenant_id = ? AND status = 'PENDING' AND deliver_after <= ? ORDER BY id LIMIT 500", p.tenantId(), now)) {
        UUID uid = o.uuid("user_id"); String status;
        var prefs = Db.one(c, "SELECT * FROM notification_prefs WHERE user_id = ?", uid);
        boolean allowed = prefs.isEmpty() || prefs.get().bool(o.str("category").equals("REVISION_DUE") ? "revision_due" : o.str("category").equals("TEST_WINDOW") ? "test_window" : "content_reports");
        var devs = Db.query(c, "SELECT platform, push_token FROM devices WHERE user_id = ?", uid);
        if (!allowed) status = "SKIPPED_PREFERENCE";
        else if (devs.isEmpty()) status = "SKIPPED_NO_DEVICE";
        else {
          try { for (var d : devs) adapter.send(d.str("platform"), d.str("push_token"), o.str("title"), o.str("body")); status = adapter.realDelivery() ? "SENT" : "LOGGED_DEV"; }
          catch (Exception ex) { status = "FAILED"; }
        }
        Db.update(c, "UPDATE notification_outbox SET status = ?, adapter = ?, processed_at = now() WHERE id = ?", status, adapter.name(), ((Number) o.get("id")).longValue());
        outcome.merge(status, 1, Integer::sum);
      }
      ObjectNode out = Json.obj(); out.put("enqueued", enqueued); out.put("adapter", adapter.name()); out.put("realDelivery", adapter.realDelivery());
      ObjectNode oc = out.putObject("processed"); outcome.forEach(oc::put);
      out.put("note", adapter.realDelivery() ? "Handed to the push provider." : "The development adapter only logs. No notification was delivered to any phone.");
      return out;
    });
  }

  private int enqueue(Connection c, Principal p, UUID uid, String cat, String title, String body, Instant when, String dedupe) throws Exception {
    return Db.update(c, "INSERT INTO notification_outbox(tenant_id, user_id, category, title, body, deliver_after, dedupe_key) VALUES (?,?,?,?,?,?,?) ON CONFLICT (user_id, dedupe_key) DO NOTHING",
        p.tenantId(), uid, cat, title, body, java.sql.Timestamp.from(when), dedupe);
  }
}
