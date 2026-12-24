package app.neetiitpro.notify;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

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
@Controller
public final class NotificationModule {
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  private final Db db;
  private final IdentityModule id;
  private final PushAdapter adapter;
  private final app.neetiitpro.security.EmailProvider email; private final SmsProvider sms;

  public NotificationModule(Db db, IdentityModule id, PushAdapter adapter) { this(db, id, adapter, null, new SmsProvider.Dev()); }
  public NotificationModule(Db db, IdentityModule id, PushAdapter adapter, app.neetiitpro.security.EmailProvider email, SmsProvider sms) { this.db = db; this.id = id; this.adapter = adapter; this.email = email; this.sms = sms; }


  @PostMapping("/api/v1/me/devices")
  public Object registerDevice(Http.Ctx ctx) throws Exception {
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
      return Json.obj().put("id", d.str("id")).put("pushConnected", adapter.realDelivery())
          .put("note", adapter.realDelivery() ? "Registered for notifications." : "Registered. This server uses the development push adapter, so nothing will reach this device (see docs/NOTIFICATIONS.md).");
    });
  }

  @DeleteMapping("/api/v1/me/devices/{did}")
  public Object removeDevice(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    UUID did = IdentityModule.parseUuid(ctx.param("did"));
    return db.tx(c -> { if (Db.update(c, "DELETE FROM devices WHERE id = ? AND user_id = ?", did, p.userId()) != 1) throw ApiException.notFound("Device"); return Json.obj().put("ok", true); });
  }

  private ObjectNode prefsJson(Db.Row r) {
    return Json.obj().put("revisionDue", r == null || r.bool("revision_due")).put("testWindow", r == null || r.bool("test_window")).put("contentReports", r == null || r.bool("content_reports"))
        .put("weeklySummary", r == null || r.bool("weekly_summary")).put("emailEnabled", r == null || r.bool("email_enabled")).put("smsEnabled", r != null && r.bool("sms_enabled"));
  }

  /** Sets or clears the phone number (E.164, e.g. +919876543210). Clearing it also switches SMS off. */
  @PutMapping("/api/v1/me/phone")
  public Object putPhone(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); String phone = ctx.body().path("phone").asText("").replaceAll("[\\s-]", "");
    if (!phone.isEmpty() && !phone.matches("\\+[1-9][0-9]{7,14}")) throw ApiException.badRequest("phone must be in international form, for example +919876543210");
    return db.tx(c -> {
      Db.update(c, "UPDATE users SET phone = ? WHERE id = ?", phone.isEmpty() ? null : phone, p.userId());
      if (phone.isEmpty()) Db.update(c, "UPDATE notification_prefs SET sms_enabled = false WHERE user_id = ?", p.userId());
      return Json.obj().put("phoneSet", !phone.isEmpty());
    });
  }

  @GetMapping("/api/v1/me/notification-prefs")
  public Object getPrefs(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> prefsJson(Db.one(c, "SELECT * FROM notification_prefs WHERE user_id = ?", p.userId()).orElse(null)));
  }

  @PutMapping("/api/v1/me/notification-prefs")
  public Object putPrefs(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx);
    JsonNode b = ctx.body();
    return db.tx(c -> {
      if (b.path("smsEnabled").asBoolean(false) && Db.one(c, "SELECT phone FROM users WHERE id = ?", p.userId()).orElseThrow().get("phone") == null) throw ApiException.badRequest("Add a phone number before switching SMS on");
      Db.update(c, "INSERT INTO notification_prefs(user_id, revision_due, test_window, content_reports, weekly_summary, email_enabled, sms_enabled) VALUES (?,?,?,?,?,?,?) ON CONFLICT (user_id) DO UPDATE SET revision_due = EXCLUDED.revision_due, test_window = EXCLUDED.test_window, content_reports = EXCLUDED.content_reports, weekly_summary = EXCLUDED.weekly_summary, email_enabled = EXCLUDED.email_enabled, sms_enabled = EXCLUDED.sms_enabled, updated_at = now()",
          p.userId(), b.path("revisionDue").asBoolean(true), b.path("testWindow").asBoolean(true), b.path("contentReports").asBoolean(true), b.path("weeklySummary").asBoolean(true), b.path("emailEnabled").asBoolean(true), b.path("smsEnabled").asBoolean(false));
      return prefsJson(Db.one(c, "SELECT * FROM notification_prefs WHERE user_id = ?", p.userId()).orElseThrow());
    });
  }

  @GetMapping("/api/v1/me/notifications")
  public Object inbox(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM notification_outbox WHERE user_id = ? ORDER BY created_at DESC LIMIT 50", p.userId()))
        arr.addObject().put("id", ((Number) r.get("id")).longValue()).put("category", r.str("category")).put("title", r.str("title")).put("body", r.str("body")).put("status", r.str("status")).put("deliverAfter", r.instant("deliver_after").toString());
      return Json.obj().set("notifications", arr);
    });
  }

  /** Builds due notifications for the caller's institute and hands them to the adapter. Meant to be run by a scheduler (Phase 8); callable by an admin for now. */
  /** Admin "run now": queue this institute's reminders, then deliver what is due for it. The background scheduler does the same for every institute. */
  @PostMapping("/api/v1/admin/notifications/run")
  public Object run(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN);
    int enqueued = db.tx(c -> queueReminders(c, p.tenantId()));
    ObjectNode out = deliverDue(p.tenantId(), 500);
    out.put("enqueued", enqueued);
    return out;
  }

  /** Revision and closing-test reminders for one institute's students. Idempotent per day and per assignment (dedupe keys). */
  public int queueReminders(Connection c, UUID tenant) throws Exception {
    Instant now = Instant.now(); int enqueued = 0; LocalDate today = LocalDate.now(IST);
    for (var u : Db.query(c, "SELECT u.id, sp.quiet_start, sp.quiet_end, np.revision_due, np.test_window FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'STUDENT' LEFT JOIN student_profiles sp ON sp.user_id = u.id LEFT JOIN notification_prefs np ON np.user_id = u.id WHERE u.tenant_id = ? AND u.status = 'ACTIVE'", tenant)) {
      UUID uid = u.uuid("id");
      LocalTime qs = u.get("quiet_start") == null ? null : ((java.sql.Time) u.get("quiet_start")).toLocalTime(), qe = u.get("quiet_end") == null ? null : ((java.sql.Time) u.get("quiet_end")).toLocalTime();
      Instant when = QuietHours.nextAllowed(now, IST, qs, qe);
      boolean wantRevision = u.get("revision_due") == null || u.bool("revision_due"), wantTest = u.get("test_window") == null || u.bool("test_window");
      if (wantRevision) {
        long due = PlanningModule.dueList(ProgressModule.evidence(c, uid), now).stream().filter(d -> !d.dueAt().isAfter(now)).count();
        if (due > 0) enqueued += enqueue(c, tenant, uid, "REVISION_DUE", "Revision is ready", due + (due == 1 ? " topic is" : " topics are") + " ready for a quick review.", when, "REVISION_DUE:" + today);
      }
      if (wantTest) for (var a : Db.query(c, "SELECT a.id, t.title FROM test_assignments a JOIN tests t ON t.id = a.test_id WHERE a.tenant_id = ? AND a.opens_at <= ? AND a.closes_at > ? AND a.closes_at < ? AND NOT EXISTS (SELECT 1 FROM test_attempts x WHERE x.assignment_id = a.id AND x.user_id = ?) AND " + app.neetiitpro.assessment.AssignmentModule.visibleTo("a"),
          tenant, now, now, now.plus(Duration.ofHours(24)), uid, uid))
        enqueued += enqueue(c, tenant, uid, "TEST_WINDOW", "A test closes soon", a.str("title") + " closes within 24 hours. You get one attempt.", when, "TEST_WINDOW:" + a.str("id"));
    }
    return enqueued;
  }

  public static final int MAX_ATTEMPTS = 3;

  /**
   * Delivers due notifications (one institute, or all when tenant is null). Rows are first claimed (SENDING) in a short
   * transaction with SKIP LOCKED, so two runs never send the same row; sending happens outside any transaction, because a slow
   * provider must not hold database locks. A failed send is retried up to MAX_ATTEMPTS times, five minutes apart per attempt.
   * A row left SENDING by a crash is reclaimed after 15 minutes.
   */
  public ObjectNode deliverDue(UUID tenant, int max) {
    List<Db.Row> claimed = db.tx(c -> Db.query(c, """
        UPDATE notification_outbox SET status = 'SENDING', claimed_at = now(), attempts = attempts + 1
        WHERE id IN (SELECT id FROM notification_outbox WHERE (status = 'PENDING' AND deliver_after <= now() OR status = 'SENDING' AND claimed_at < now() - interval '15 minutes')
                     AND (?::uuid IS NULL OR tenant_id = ?::uuid) ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED)
        RETURNING *""", tenant, tenant, max));
    Map<String, Integer> outcome = new TreeMap<>();
    for (var o : claimed) {
      long oid = ((Number) o.get("id")).longValue(); UUID uid = o.uuid("user_id");
      String[] result = db.tx(c -> decide(c, o));  // {status or "SEND", channel target}
      String status, used = result[1];
      if (!result[0].equals("SEND")) status = result[0];
      else status = send(o, uid, result);
      boolean retry = status.equals("FAILED") && o.integer("attempts") < MAX_ATTEMPTS;
      final String fs = retry ? "PENDING" : status, fu = used;
      db.tx(c -> Db.update(c, retry ? "UPDATE notification_outbox SET status = 'PENDING', adapter = ?, deliver_after = now() + make_interval(mins => 5 * attempts), claimed_at = NULL WHERE id = ?"
          : "UPDATE notification_outbox SET status = ?, adapter = ?, processed_at = now(), claimed_at = NULL WHERE id = ?", retry ? new Object[] {fu, oid} : new Object[] {fs, fu, oid}));
      outcome.merge(retry ? "RETRY_LATER" : status, 1, Integer::sum);
    }
    ObjectNode out = Json.obj(); out.put("adapter", adapter.name()); out.put("realDelivery", adapter.realDelivery());
    ObjectNode oc = out.putObject("processed"); outcome.forEach(oc::put);
    out.put("note", adapter.realDelivery() ? "Handed to the providers." : "Development adapters only log. No notification was delivered to any phone.");
    return out;
  }

  /** Inside a transaction: preference checks and the address to use. Returns {SEND | SKIPPED_..., adapter name, address}. */
  private String[] decide(Connection c, Db.Row o) throws Exception {
    UUID uid = o.uuid("user_id"); var prefs = Db.one(c, "SELECT * FROM notification_prefs WHERE user_id = ?", uid);
    String cat = o.str("category"), channel = o.str("channel");
    String prefCol = switch (cat) { case "REVISION_DUE" -> "revision_due"; case "TEST_WINDOW" -> "test_window"; case "CONTENT_REPORT" -> "content_reports"; case "WEEKLY_SUMMARY" -> "weekly_summary"; default -> null; };
    boolean allowed = prefs.isEmpty() ? !channel.equals("SMS") : (prefCol == null || prefs.get().bool(prefCol))
        && (!channel.equals("EMAIL") || prefs.get().bool("email_enabled")) && (!channel.equals("SMS") || prefs.get().bool("sms_enabled"));
    if (!allowed) return new String[] {"SKIPPED_PREFERENCE", channel.equals("EMAIL") ? (email == null ? "none" : email.name()) : channel.equals("SMS") ? sms.name() : adapter.name(), null};
    return switch (channel) {
      case "EMAIL" -> { if (email == null) yield new String[] {"SKIPPED_NO_DEVICE", "none", null};
        var u = Db.one(c, "SELECT email, email_verified_at FROM users WHERE id = ?", uid).orElseThrow(); // ID-06: never mail an address nobody has confirmed
        yield u.get("email_verified_at") == null ? new String[] {"SKIPPED_UNVERIFIED", email.name(), null} : new String[] {"SEND", email.name(), u.str("email")}; }
      case "SMS" -> { Object phone = Db.one(c, "SELECT phone FROM users WHERE id = ?", uid).orElseThrow().get("phone");
        yield phone == null ? new String[] {"SKIPPED_NO_DEVICE", sms.name(), null} : new String[] {"SEND", sms.name(), phone.toString()}; }
      default -> Db.query(c, "SELECT 1 FROM devices WHERE user_id = ?", uid).isEmpty() ? new String[] {"SKIPPED_NO_DEVICE", adapter.name(), null} : new String[] {"SEND", adapter.name(), null};
    };
  }

  /** Outside any transaction: hands one notification to its provider. */
  private String send(Db.Row o, UUID uid, String[] target) {
    String channel = o.str("channel");
    try {
      switch (channel) {
        case "EMAIL" -> { email.send(target[2], o.str("title"), o.str("body")); return email.real() ? "SENT" : "LOGGED_DEV"; }
        case "SMS" -> { sms.send(target[2], o.str("title") + ": " + o.str("body")); return sms.realDelivery() ? "SENT" : "LOGGED_DEV"; }
        default -> {
          int ok = 0;
          for (var d : db.tx(c -> Db.query(c, "SELECT id, platform, push_token FROM devices WHERE user_id = ?", uid))) {
            try { adapter.send(d.str("platform"), d.str("push_token"), o.str("title"), o.str("body")); ok++; }
            catch (ExpoPushAdapter.DeviceGone gone) { db.tx(c -> Db.update(c, "DELETE FROM devices WHERE id = ?", d.uuid("id"))); } // the phone uninstalled the app or revoked permission
            catch (Exception ex) { Log.warn("notify.push_failed", "error", ex.getClass().getSimpleName()); }
          }
          return ok == 0 ? "FAILED" : adapter.realDelivery() ? "SENT" : "LOGGED_DEV";
        }
      }
    } catch (Exception ex) { Log.warn("notify.send_failed", "channel", channel, "error", ex.getClass().getSimpleName()); return "FAILED"; }
  }

  private int enqueue(Connection c, UUID tenant, UUID uid, String cat, String title, String body, Instant when, String dedupe) throws Exception {
    return Db.update(c, "INSERT INTO notification_outbox(tenant_id, user_id, category, title, body, deliver_after, dedupe_key) VALUES (?,?,?,?,?,?,?) ON CONFLICT (user_id, dedupe_key) DO NOTHING",
        tenant, uid, cat, title, body, java.sql.Timestamp.from(when), dedupe);
  }
}
