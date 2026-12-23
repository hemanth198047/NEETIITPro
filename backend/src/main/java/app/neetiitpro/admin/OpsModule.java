package app.neetiitpro.admin;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.PasswordHasher;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.notify.Outbox;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.time.*;
import java.util.*;

/**
 * Operations consoles [BIZ-01]: audit viewer, announcements, feature flags, support tickets, provider health, usage.
 * Institute administration [TEN-02]: campuses, logo, read-only integration API keys and the endpoints they open.
 * Moderated community [DBT-01]: students post inside their institute; nothing is visible until a teacher or admin approves it.
 */
public final class OpsModule {
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  static final Set<String> AUDIENCE = Set.of("STUDENT", "PARENT", "TEACHER", "CONTENT_AUTHOR", "CONTENT_REVIEWER", "CONTENT_APPROVER", "INSTITUTE_ADMIN", "PLATFORM_ADMIN");
  static final Set<String> SCOPES = Set.of("roster:read", "gradebook:read", "attendance:read");
  private final Db db; private final IdentityModule id;
  public OpsModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) {
    http.route("GET", "/api/v1/admin/audit", this::audit);
    http.route("GET", "/api/v1/announcements", this::myAnnouncements);
    http.route("GET", "/api/v1/admin/announcements", this::listAnnouncements);
    http.route("POST", "/api/v1/admin/announcements", this::createAnnouncement);
    http.route("POST", "/api/v1/admin/announcements/{aid}/withdraw", this::withdrawAnnouncement);
    http.route("GET", "/api/v1/admin/flags", this::flags);
    http.route("PUT", "/api/v1/admin/flags/{key}", this::putFlag);
    http.route("GET", "/api/v1/me/flags", this::myFlags);
    http.route("POST", "/api/v1/support/tickets", this::openTicket);
    http.route("GET", "/api/v1/support/tickets", this::myTickets);
    http.route("GET", "/api/v1/support/tickets/{tid}", this::ticket);
    http.route("POST", "/api/v1/support/tickets/{tid}/messages", this::replyTicket);
    http.route("POST", "/api/v1/support/tickets/{tid}/close", this::closeTicket);
    http.route("GET", "/api/v1/admin/support/tickets", this::staffTickets);
    http.route("GET", "/api/v1/admin/providers", this::providers);
    http.route("GET", "/api/v1/admin/usage", this::usage);
    http.route("GET", "/api/v1/admin/campuses", this::campuses);
    http.route("POST", "/api/v1/admin/campuses", this::createCampus);
    http.route("PUT", "/api/v1/admin/classes/{cid}/campus", this::setClassCampus);
    http.route("PUT", "/api/v1/admin/branding/logo", this::setLogo);
    http.route("GET", "/api/v1/branding", this::branding);
    http.route("GET", "/api/v1/admin/api-keys", this::apiKeys);
    http.route("POST", "/api/v1/admin/api-keys", this::createApiKey);
    http.route("POST", "/api/v1/admin/api-keys/{kid}/revoke", this::revokeApiKey);
    http.route("GET", "/api/v1/integration/roster", this::intRoster);
    http.route("GET", "/api/v1/integration/gradebook", this::intGradebook);
    http.route("GET", "/api/v1/integration/attendance", this::intAttendance);
    http.route("GET", "/api/v1/community/posts", this::posts);
    http.route("POST", "/api/v1/community/posts", this::createPost);
    http.route("GET", "/api/v1/community/posts/{pid}", this::post);
    http.route("POST", "/api/v1/community/posts/{pid}/replies", this::reply);
    http.route("POST", "/api/v1/community/report", this::report);
    http.route("GET", "/api/v1/community/moderation", this::modQueue);
    http.route("POST", "/api/v1/community/moderation/{type}/{tid}/{decision}", this::moderate);
  }

  static String text(JsonNode b, String k, int min, int max) { String v = b.path(k).asText("").trim(); if (v.length() < min || v.length() > max) throw ApiException.badRequest(k + ": " + min + "-" + max + " characters"); return v; }
  static Instant time(JsonNode b, String k) { try { return Instant.parse(b.path(k).asText("")); } catch (DateTimeException e) { throw ApiException.badRequest(k + " must be an ISO-8601 time"); } }

  // ------------------------------------------------------------------ audit viewer
  /** Institute admins see their institute's entries; the platform admin sees everything. Filters: action prefix, actor email, from, to. */
  private Object audit(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN); boolean platform = p.has(Role.PLATFORM_ADMIN);
    String action = ctx.query("action"), actor = ctx.query("actor"); int limit; Instant from, to;
    try { limit = ctx.query("limit") == null ? 100 : Math.min(500, Math.max(1, Integer.parseInt(ctx.query("limit"))));
      from = ctx.query("from") == null ? Instant.EPOCH : Instant.parse(ctx.query("from")); to = ctx.query("to") == null ? Instant.now().plusSeconds(60) : Instant.parse(ctx.query("to")); }
    catch (RuntimeException e) { throw ApiException.badRequest("limit must be a number; from and to must be ISO-8601 times"); }
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, """
          SELECT a.*, u.email AS actor_email FROM audit_log a LEFT JOIN users u ON u.id = a.actor_id
          WHERE (? OR a.tenant_id = ?) AND (?::text IS NULL OR a.action LIKE ?::text || '%') AND (?::text IS NULL OR lower(u.email) = lower(?::text)) AND a.at >= ? AND a.at <= ?
          ORDER BY a.id DESC LIMIT ?""", platform, p.tenantId(), action, action, actor, actor, from, to, limit))
        arr.addObject().put("id", ((Number) r.get("id")).longValue()).put("at", r.instant("at").toString()).put("actor", r.str("actor_email")).put("action", r.str("action"))
            .put("targetType", r.str("target_type")).put("targetId", r.str("target_id")).set("details", r.json("details"));
      ObjectNode out = Json.obj(); out.set("entries", arr); return out.put("scope", platform ? "all institutes" : "your institute");
    });
  }

  // ------------------------------------------------------------------ announcements
  private Object myAnnouncements(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr(); String[] roles = p.roles().stream().map(Enum::name).toArray(String[]::new);
      for (var r : Db.query(c, "SELECT * FROM announcements WHERE NOT withdrawn AND starts_at <= now() AND ends_at > now() AND (tenant_id IS NULL OR tenant_id = ?) AND audience && ? ORDER BY starts_at DESC LIMIT 10", p.tenantId(), roles))
        arr.addObject().put("id", r.str("id")).put("title", r.str("title")).put("body", r.str("body")).put("from", r.get("tenant_id") == null ? "NEETIITPro" : "Your institute").put("endsAt", r.instant("ends_at").toString());
      ObjectNode out = Json.obj(); out.set("announcements", arr); return out;
    });
  }
  private Object listAnnouncements(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN);
    return db.tx(c -> { ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT a.*, u.display_name FROM announcements a JOIN users u ON u.id = a.created_by WHERE " + (p.has(Role.PLATFORM_ADMIN) ? "a.tenant_id IS NULL" : "a.tenant_id = ?") + " ORDER BY a.created_at DESC LIMIT 100", p.has(Role.PLATFORM_ADMIN) ? new Object[0] : new Object[] {p.tenantId()}))
        arr.addObject().put("id", r.str("id")).put("title", r.str("title")).put("body", r.str("body")).put("audience", String.join(",", (String[]) ((java.sql.Array) r.get("audience")).getArray()))
            .put("startsAt", r.instant("starts_at").toString()).put("endsAt", r.instant("ends_at").toString()).put("withdrawn", r.bool("withdrawn")).put("by", r.str("display_name"));
      ObjectNode o = Json.obj(); o.set("announcements", arr); return o; });
  }
  private Object createAnnouncement(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN); JsonNode b = ctx.body();
    String title = text(b, "title", 3, 120), body = text(b, "body", 3, 2000); Instant s = time(b, "startsAt"), e = time(b, "endsAt");
    if (!e.isAfter(s) || e.isBefore(Instant.now())) throw ApiException.badRequest("endsAt must be after startsAt and in the future");
    if (Duration.between(s, e).toDays() > 90) throw ApiException.badRequest("An announcement runs for at most 90 days");
    List<String> aud = new ArrayList<>(); b.path("audience").forEach((x) -> aud.add(x.asText()));
    if (aud.isEmpty() || !AUDIENCE.containsAll(aud)) throw ApiException.badRequest("audience: one or more of " + AUDIENCE);
    boolean platform = p.has(Role.PLATFORM_ADMIN);
    return db.tx(c -> { UUID aid = UUID.randomUUID();
      Db.update(c, "INSERT INTO announcements(id, tenant_id, title, body, audience, starts_at, ends_at, created_by) VALUES (?,?,?,?,?,?,?,?)", aid, platform ? null : p.tenantId(), title, body, aud.toArray(new String[0]), s, e, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "announcement.created", "ANNOUNCEMENT", aid.toString(), Json.obj().put("title", title));
      ctx.status(201); return Json.obj().put("id", aid.toString()); });
  }
  private Object withdrawAnnouncement(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN); UUID aid = IdentityModule.parseUuid(ctx.param("aid"));
    return db.tx(c -> { int n = p.has(Role.PLATFORM_ADMIN) ? Db.update(c, "UPDATE announcements SET withdrawn = true WHERE id = ? AND tenant_id IS NULL", aid) : Db.update(c, "UPDATE announcements SET withdrawn = true WHERE id = ? AND tenant_id = ?", aid, p.tenantId());
      if (n == 0) throw ApiException.notFound("Announcement"); Db.audit(c, p.tenantId(), p.userId(), "announcement.withdrawn", "ANNOUNCEMENT", aid.toString(), null); return Json.obj().put("withdrawn", true); });
  }

  // ------------------------------------------------------------------ feature flags
  private Object flags(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN);
    return db.tx(c -> { ArrayNode arr = Json.arr();
      for (var f : Db.query(c, "SELECT f.*, o.enabled AS mine FROM feature_flags f LEFT JOIN feature_flag_overrides o ON o.key = f.key AND o.tenant_id = ? ORDER BY f.key", p.tenantId()))
        arr.addObject().put("key", f.str("key")).put("description", f.str("description")).put("platformDefault", f.bool("enabled")).put("instituteOverride", f.get("mine") == null ? null : f.bool("mine")).put("effective", Flags.on(c, f.str("key"), p.tenantId()));
      ObjectNode o = Json.obj(); o.set("flags", arr); return o; });
  }
  /** Platform admin sets the default; an institute admin sets (or clears, with null) the override for their institute. */
  private Object putFlag(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN); String key = ctx.param("key"); JsonNode b = ctx.body();
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM feature_flags WHERE key = ?", key).isEmpty()) throw ApiException.notFound("Flag");
      if (p.has(Role.PLATFORM_ADMIN) && b.has("platformDefault")) { if (!b.get("platformDefault").isBoolean()) throw ApiException.badRequest("platformDefault must be true or false");
        Db.update(c, "UPDATE feature_flags SET enabled = ?, updated_by = ?, updated_at = now() WHERE key = ?", b.get("platformDefault").asBoolean(), p.userId(), key); }
      else if (b.has("instituteOverride")) {
        if (!p.has(Role.INSTITUTE_ADMIN)) throw ApiException.forbidden("Institute overrides are set by the institute admin");
        if (b.get("instituteOverride").isNull()) Db.update(c, "DELETE FROM feature_flag_overrides WHERE key = ? AND tenant_id = ?", key, p.tenantId());
        else if (b.get("instituteOverride").isBoolean()) Db.update(c, "INSERT INTO feature_flag_overrides(key, tenant_id, enabled) VALUES (?,?,?) ON CONFLICT (key, tenant_id) DO UPDATE SET enabled = EXCLUDED.enabled", key, p.tenantId(), b.get("instituteOverride").asBoolean());
        else throw ApiException.badRequest("instituteOverride must be true, false or null");
      } else throw ApiException.badRequest("Send platformDefault (platform admin) or instituteOverride (institute admin)");
      Db.audit(c, p.tenantId(), p.userId(), "flag.changed", "FLAG", key, b);
      return Json.obj().put("key", key).put("effective", Flags.on(c, key, p.tenantId()));
    });
  }
  private Object myFlags(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> { ObjectNode o = Json.obj(); for (var f : Db.query(c, "SELECT key FROM feature_flags ORDER BY key")) o.put(f.str("key"), Flags.on(c, f.str("key"), p.tenantId())); return Json.obj().set("flags", o); });
  }

  // ------------------------------------------------------------------ support tickets
  static final String CATS = "ACCOUNT|CONTENT|BILLING|TECHNICAL|PRIVACY|OTHER";
  private Object openTicket(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); JsonNode b = ctx.body(); String cat = b.path("category").asText(""), subject = text(b, "subject", 5, 140), body = text(b, "message", 2, 4000);
    if (!cat.matches(CATS)) throw ApiException.badRequest("category must be one of " + CATS.replace("|", ", "));
    return db.tx(c -> {
      if (LaunchCount.n(c, "SELECT count(*) AS n FROM support_tickets WHERE user_id = ? AND status <> 'CLOSED'", p.userId()) >= 10) throw ApiException.conflict("TOO_MANY_OPEN", "Close some of your open requests first");
      UUID tid = UUID.randomUUID();
      Db.update(c, "INSERT INTO support_tickets(id, tenant_id, user_id, category, subject) VALUES (?,?,?,?,?)", tid, p.tenantId(), p.userId(), cat, subject);
      Db.update(c, "INSERT INTO ticket_messages(ticket_id, author_id, staff, body) VALUES (?,?,false,?)", tid, p.userId(), body);
      ctx.status(201); return Json.obj().put("id", tid.toString()).put("status", "OPEN");
    });
  }
  static ObjectNode ticketJson(Connection c, Db.Row t, boolean withMessages) throws Exception {
    ObjectNode n = Json.obj().put("id", t.str("id")).put("category", t.str("category")).put("subject", t.str("subject")).put("status", t.str("status")).put("updatedAt", t.instant("updated_at").toString());
    if (withMessages) { ArrayNode m = n.putArray("messages");
      for (var r : Db.query(c, "SELECT m.*, u.display_name FROM ticket_messages m JOIN users u ON u.id = m.author_id WHERE ticket_id = ? ORDER BY id", t.uuid("id")))
        m.addObject().put("author", r.str("display_name")).put("staff", r.bool("staff")).put("body", r.str("body")).put("at", r.instant("at").toString()); }
    return n;
  }
  static boolean supportStaff(Principal p) { return p.has(Role.INSTITUTE_ADMIN) || p.has(Role.PLATFORM_ADMIN); }
  /** Owner, institute admin of the same institute, or the platform admin. */
  static Db.Row visibleTicket(Connection c, Principal p, UUID tid) throws Exception {
    var t = Db.one(c, "SELECT * FROM support_tickets WHERE id = ?", tid).orElseThrow(() -> ApiException.notFound("Request"));
    boolean ok = t.uuid("user_id").equals(p.userId()) || p.has(Role.PLATFORM_ADMIN) || (p.has(Role.INSTITUTE_ADMIN) && t.uuid("tenant_id").equals(p.tenantId()));
    if (!ok) throw ApiException.notFound("Request"); return t;
  }
  private Object myTickets(Http.Ctx ctx) { Principal p = id.require(ctx);
    return db.tx(c -> { ArrayNode arr = Json.arr(); for (var t : Db.query(c, "SELECT * FROM support_tickets WHERE user_id = ? ORDER BY updated_at DESC LIMIT 100", p.userId())) arr.add(ticketJson(c, t, false)); ObjectNode o = Json.obj(); o.set("tickets", arr); return o; }); }
  private Object ticket(Http.Ctx ctx) { Principal p = id.require(ctx); UUID tid = IdentityModule.parseUuid(ctx.param("tid")); return db.tx(c -> ticketJson(c, visibleTicket(c, p, tid), true)); }
  private Object replyTicket(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); UUID tid = IdentityModule.parseUuid(ctx.param("tid")); String body = text(ctx.body(), "message", 2, 4000);
    return db.tx(c -> {
      var t = visibleTicket(c, p, tid); boolean staff = !t.uuid("user_id").equals(p.userId()) && supportStaff(p);
      if (t.str("status").equals("CLOSED")) throw ApiException.conflict("CLOSED", "This request is closed; open a new one");
      Db.update(c, "INSERT INTO ticket_messages(ticket_id, author_id, staff, body) VALUES (?,?,?,?)", tid, p.userId(), staff, body);
      Db.update(c, "UPDATE support_tickets SET status = ?, updated_at = now() WHERE id = ?", staff ? "ANSWERED" : "OPEN", tid);
      if (staff) Outbox.enqueue(c, t.uuid("tenant_id"), t.uuid("user_id"), "SUPPORT", "Reply to your request", "There is a reply to: " + t.str("subject"), Instant.now(), "SUPPORT:" + tid + ":" + System.nanoTime(), "PUSH");
      return ticketJson(c, Db.one(c, "SELECT * FROM support_tickets WHERE id = ?", tid).orElseThrow(), true);
    });
  }
  private Object closeTicket(Http.Ctx ctx) { Principal p = id.require(ctx); UUID tid = IdentityModule.parseUuid(ctx.param("tid"));
    return db.tx(c -> { visibleTicket(c, p, tid); Db.update(c, "UPDATE support_tickets SET status = 'CLOSED', updated_at = now() WHERE id = ?", tid); return Json.obj().put("status", "CLOSED"); }); }
  private Object staffTickets(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN); String status = ctx.query("status");
    return db.tx(c -> { ArrayNode arr = Json.arr();
      for (var t : Db.query(c, "SELECT t.*, u.display_name FROM support_tickets t JOIN users u ON u.id = t.user_id WHERE (? OR t.tenant_id = ?) AND (?::text IS NULL OR t.status = ?::text) ORDER BY CASE t.status WHEN 'OPEN' THEN 0 WHEN 'ANSWERED' THEN 1 ELSE 2 END, t.updated_at LIMIT 200",
          p.has(Role.PLATFORM_ADMIN), p.tenantId(), status, status)) arr.add(ticketJson(c, t, false).put("from", t.str("display_name")));
      ObjectNode o = Json.obj(); o.set("tickets", arr); return o; });
  }

  // ------------------------------------------------------------------ provider health and usage
  private Object providers(Http.Ctx ctx) {
    id.require(ctx).require(Role.PLATFORM_ADMIN);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var i : Providers.all().values()) arr.addObject().put("kind", i.kind()).put("adapter", i.adapter()).put("realDelivery", i.realDelivery()).put("note", i.note()).put("lastError", Providers.lastError(i.kind()));
      ObjectNode out = Json.obj(); out.set("providers", arr);
      ObjectNode q = out.putObject("queues");
      for (var r : Db.query(c, "SELECT channel, status, count(*) AS n FROM notification_outbox WHERE created_at > now() - interval '7 days' GROUP BY 1, 2 ORDER BY 1, 2")) q.put(r.str("channel") + ":" + r.str("status"), ((Number) r.get("n")).longValue());
      out.put("database", true).put("note", "'realDelivery: false' means a development adapter: nothing reaches a phone, inbox or bank.");
      return out;
    });
  }
  private Object usage(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN); boolean platform = p.has(Role.PLATFORM_ADMIN);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var t : Db.query(c, "SELECT id, name FROM tenants WHERE ? OR id = ? ORDER BY name", platform, p.tenantId())) {
        UUID tid = t.uuid("id");
        arr.addObject().put("institute", t.str("name"))
            .put("activeLearners7d", LaunchCount.n(c, "SELECT count(DISTINCT user_id) AS n FROM practice_responses WHERE tenant_id = ? AND created_at > now() - interval '7 days'", tid))
            .put("practiceAnswers7d", LaunchCount.n(c, "SELECT count(*) AS n FROM practice_responses WHERE tenant_id = ? AND created_at > now() - interval '7 days'", tid))
            .put("testsSubmitted7d", LaunchCount.n(c, "SELECT count(*) AS n FROM test_attempts WHERE tenant_id = ? AND submitted_at > now() - interval '7 days'", tid))
            .put("doubtsOpened7d", LaunchCount.n(c, "SELECT count(*) AS n FROM doubts WHERE tenant_id = ? AND created_at > now() - interval '7 days'", tid))
            .put("aiRequests7d", LaunchCount.n(c, "SELECT count(*) AS n FROM ai_interactions WHERE tenant_id = ? AND created_at > now() - interval '7 days'", tid))
            .put("accounts", LaunchCount.n(c, "SELECT count(*) AS n FROM users WHERE tenant_id = ? AND status = 'ACTIVE'", tid));
      }
      ObjectNode o = Json.obj(); o.set("institutes", arr); return o.put("note", "Counts only, for capacity and support planning. No individual activity is shown here.");
    });
  }

  // ------------------------------------------------------------------ campuses and branding
  private Object campuses(Http.Ctx ctx) { Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN);
    return db.tx(c -> { ArrayNode arr = Json.arr(); for (var r : Db.query(c, "SELECT k.*, (SELECT count(*) FROM classes WHERE campus_id = k.id) AS classes FROM campuses k WHERE tenant_id = ? ORDER BY name", p.tenantId()))
      arr.addObject().put("id", r.str("id")).put("name", r.str("name")).put("city", r.str("city")).put("classes", ((Number) r.get("classes")).longValue()); ObjectNode o = Json.obj(); o.set("campuses", arr); return o; }); }
  private Object createCampus(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN); JsonNode b = ctx.body(); String name = text(b, "name", 2, 80), city = b.hasNonNull("city") ? text(b, "city", 0, 80) : null;
    return db.tx(c -> { if (Db.one(c, "SELECT 1 FROM campuses WHERE tenant_id = ? AND name = ?", p.tenantId(), name).isPresent()) throw ApiException.conflict("NAME_TAKEN", "A campus with that name exists");
      UUID k = UUID.randomUUID(); Db.update(c, "INSERT INTO campuses(id, tenant_id, name, city) VALUES (?,?,?,?)", k, p.tenantId(), name, city == null || city.isEmpty() ? null : city); ctx.status(201); return Json.obj().put("id", k.toString()); });
  }
  private Object setClassCampus(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN); UUID cid = IdentityModule.parseUuid(ctx.param("cid")); String k = ctx.body().path("campusId").asText(null);
    return db.tx(c -> {
      UUID kid = k == null ? null : IdentityModule.parseUuid(k);
      if (kid != null && Db.one(c, "SELECT 1 FROM campuses WHERE id = ? AND tenant_id = ?", kid, p.tenantId()).isEmpty()) throw ApiException.notFound("Campus");
      if (Db.update(c, "UPDATE classes SET campus_id = ?, campus = (SELECT name FROM campuses WHERE id = ?) WHERE id = ? AND tenant_id = ?", kid, kid, cid, p.tenantId()) == 0) throw ApiException.notFound("Class");
      return Json.obj().put("campusId", k);
    });
  }
  private Object setLogo(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN); String a = ctx.body().path("assetId").asText(null);
    return db.tx(c -> {
      UUID aid = a == null ? null : IdentityModule.parseUuid(a);
      if (aid != null && Db.one(c, "SELECT 1 FROM assets WHERE id = ? AND tenant_id = ? AND kind = 'LOGO'", aid, p.tenantId()).isEmpty()) throw ApiException.badRequest("Upload the logo as a LOGO asset of your institute first");
      Db.update(c, "UPDATE tenants SET logo_asset_id = ? WHERE id = ?", aid, p.tenantId()); Db.audit(c, p.tenantId(), p.userId(), "branding.logo", "TENANT", p.tenantId().toString(), null);
      return Json.obj().put("logoAssetId", a);
    });
  }
  private Object branding(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> { var t = Db.one(c, "SELECT t.name, t.display_title, t.brand_color, t.logo_asset_id, a.alt_text FROM tenants t LEFT JOIN assets a ON a.id = t.logo_asset_id WHERE t.id = ?", p.tenantId()).orElseThrow();
      return Json.obj().put("name", t.str("display_title") != null ? t.str("display_title") : t.str("name")).put("brandColor", t.str("brand_color"))
          .put("logoUrl", t.get("logo_asset_id") == null ? null : "/api/v1/assets/" + t.str("logo_asset_id")).put("logoAlt", t.str("alt_text")); });
  }

  // ------------------------------------------------------------------ integration API keys
  static String sha256(String s) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8))); } catch (Exception e) { throw new IllegalStateException(e); } }
  private Object apiKeys(Http.Ctx ctx) { Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN);
    return db.tx(c -> { ArrayNode arr = Json.arr(); for (var r : Db.query(c, "SELECT * FROM api_keys WHERE tenant_id = ? ORDER BY created_at DESC", p.tenantId()))
      arr.addObject().put("id", r.str("id")).put("name", r.str("name")).put("prefix", r.str("prefix")).put("scopes", String.join(",", (String[]) ((java.sql.Array) r.get("scopes")).getArray()))
          .put("createdAt", r.instant("created_at").toString()).put("lastUsedAt", r.get("last_used_at") == null ? null : r.instant("last_used_at").toString()).put("revoked", r.get("revoked_at") != null);
      ObjectNode o = Json.obj(); o.set("keys", arr); return o; }); }
  /** The full key is returned once. Only its SHA-256 is stored; the prefix identifies it in logs and lists. */
  private Object createApiKey(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN); JsonNode b = ctx.body(); String name = text(b, "name", 3, 60);
    List<String> scopes = new ArrayList<>(); b.path("scopes").forEach((x) -> scopes.add(x.asText()));
    if (scopes.isEmpty() || !SCOPES.containsAll(scopes)) throw ApiException.badRequest("scopes: one or more of " + SCOPES);
    byte[] raw = new byte[24]; new SecureRandom().nextBytes(raw); String prefix = "np_" + HexFormat.of().formatHex(raw, 0, 4), key = prefix + "_" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    return db.tx(c -> { UUID kid = UUID.randomUUID();
      Db.update(c, "INSERT INTO api_keys(id, tenant_id, name, prefix, key_hash, scopes, created_by) VALUES (?,?,?,?,?,?,?)", kid, p.tenantId(), name, prefix, sha256(key), scopes.toArray(new String[0]), p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "api_key.created", "API_KEY", kid.toString(), Json.obj().put("prefix", prefix).put("scopes", String.join(",", scopes)));
      ctx.status(201); return Json.obj().put("id", kid.toString()).put("key", key).put("note", "Copy this key now: it is shown only once. Send it as 'Authorization: ApiKey <key>'."); });
  }
  private Object revokeApiKey(Http.Ctx ctx) { Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN); UUID kid = IdentityModule.parseUuid(ctx.param("kid"));
    return db.tx(c -> { if (Db.update(c, "UPDATE api_keys SET revoked_at = now() WHERE id = ? AND tenant_id = ? AND revoked_at IS NULL", kid, p.tenantId()) == 0) throw ApiException.notFound("Key");
      Db.audit(c, p.tenantId(), p.userId(), "api_key.revoked", "API_KEY", kid.toString(), null); return Json.obj().put("revoked", true); }); }
  /** Resolves "Authorization: ApiKey <key>" to its institute, checking the scope; constant-time comparison of hashes. */
  UUID apiTenant(Connection c, Http.Ctx ctx, String scope) throws Exception {
    String h = ctx.header("Authorization"); if (h == null || !h.startsWith("ApiKey ")) throw ApiException.unauthorized();
    String key = h.substring(7).trim(); int us = key.indexOf('_', 3); if (us < 0) throw ApiException.unauthorized();
    var r = Db.one(c, "SELECT * FROM api_keys WHERE prefix = ? AND revoked_at IS NULL", key.substring(0, us)).orElseThrow(ApiException::unauthorized);
    if (!MessageDigest.isEqual(sha256(key).getBytes(java.nio.charset.StandardCharsets.UTF_8), r.str("key_hash").getBytes(java.nio.charset.StandardCharsets.UTF_8))) throw ApiException.unauthorized();
    if (!Arrays.asList((String[]) ((java.sql.Array) r.get("scopes")).getArray()).contains(scope)) throw ApiException.forbidden("This key lacks the " + scope + " scope");
    Db.update(c, "UPDATE api_keys SET last_used_at = now() WHERE id = ?", r.uuid("id")); Metrics.event("api_key_used");
    return r.uuid("tenant_id");
  }
  private Object intRoster(Http.Ctx ctx) {
    return db.tx(c -> { UUID t = apiTenant(c, ctx, "roster:read"); ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT c.id, c.name, k.name AS campus, (SELECT json_agg(json_build_object('id', u.id, 'name', u.display_name) ORDER BY u.display_name) FROM class_members m JOIN users u ON u.id = m.student_id WHERE m.class_id = c.id) AS students FROM classes c LEFT JOIN campuses k ON k.id = c.campus_id WHERE c.tenant_id = ? AND NOT c.archived ORDER BY c.name", t))
        arr.addObject().put("classId", r.str("id")).put("name", r.str("name")).put("campus", r.str("campus")).set("students", r.get("students") == null ? Json.arr() : Json.parse(r.get("students").toString()));
      ObjectNode o = Json.obj(); o.set("classes", arr); return o.put("note", "Names and ids only; no emails, phone numbers or learning data."); });
  }
  private Object intGradebook(Http.Ctx ctx) {
    return db.tx(c -> { UUID t = apiTenant(c, ctx, "gradebook:read"); ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT a.id AS assignment_id, te.title, ta.user_id, ta.score, ta.max_score, ta.submitted_at FROM test_assignments a JOIN tests te ON te.id = a.test_id JOIN test_attempts ta ON ta.assignment_id = a.id WHERE a.tenant_id = ? AND ta.status <> 'IN_PROGRESS' ORDER BY a.id, ta.submitted_at LIMIT 10000", t))
        arr.addObject().put("assignmentId", r.str("assignment_id")).put("test", r.str("title")).put("studentId", r.str("user_id")).put("score", r.str("score")).put("max", r.str("max_score")).put("submittedAt", r.instant("submitted_at").toString());
      ObjectNode o = Json.obj(); o.set("results", arr); return o; });
  }
  private Object intAttendance(Http.Ctx ctx) {
    return db.tx(c -> { UUID t = apiTenant(c, ctx, "attendance:read"); ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT s.id, s.class_id, s.starts_at, a.student_id, a.status FROM class_sessions s JOIN attendance a ON a.session_id = s.id WHERE s.tenant_id = ? ORDER BY s.starts_at DESC LIMIT 10000", t))
        arr.addObject().put("sessionId", r.str("id")).put("classId", r.str("class_id")).put("startsAt", r.instant("starts_at").toString()).put("studentId", r.str("student_id")).put("status", r.str("status"));
      ObjectNode o = Json.obj(); o.set("attendance", arr); return o; });
  }

  // ------------------------------------------------------------------ moderated community
  static boolean moderator(Principal p) { return p.has(Role.TEACHER) || p.has(Role.INSTITUTE_ADMIN); }
  private Object posts(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT, Role.TEACHER, Role.INSTITUTE_ADMIN); String subject = ctx.query("subject");
    return db.tx(c -> { Flags.require(c, "community.enabled", p.tenantId()); ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT cp.*, u.display_name, (SELECT count(*) FROM community_replies x WHERE x.post_id = cp.id AND x.status = 'PUBLISHED') AS replies FROM community_posts cp JOIN users u ON u.id = cp.author_id WHERE cp.tenant_id = ? AND (cp.status = 'PUBLISHED' OR cp.author_id = ?) AND (?::text IS NULL OR cp.subject = ?::text) ORDER BY cp.created_at DESC LIMIT 100",
          p.tenantId(), p.userId(), subject, subject))
        arr.addObject().put("id", r.str("id")).put("subject", r.str("subject")).put("title", r.str("title")).put("author", r.str("display_name")).put("status", r.str("status")).put("replies", ((Number) r.get("replies")).longValue()).put("at", r.instant("created_at").toString());
      ObjectNode o = Json.obj(); o.set("posts", arr); return o.put("rules", "Be kind, stay on study topics, never share phone numbers, addresses or social media handles. Every post and reply is checked by a teacher before others see it."); });
  }
  static final java.util.regex.Pattern CONTACT = java.util.regex.Pattern.compile("(?i)(\\+?\\d[\\d\\s-]{8,}\\d)|([A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,})|(instagram|snapchat|whatsapp|telegram)\\b");
  static void noContactDetails(String s) { if (CONTACT.matcher(s).find()) throw new ApiException(400, "CONTACT_DETAILS", "Posts cannot contain phone numbers, emails or social media handles."); }
  private Object createPost(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT, Role.TEACHER); JsonNode b = ctx.body(); String subject = b.path("subject").asText(""), title = text(b, "title", 5, 140), body = text(b, "body", 10, 4000);
    if (!subject.matches("PHYSICS|CHEMISTRY|BIOLOGY|MATHEMATICS|GENERAL")) throw ApiException.badRequest("subject must be PHYSICS, CHEMISTRY, BIOLOGY, MATHEMATICS or GENERAL");
    noContactDetails(title + " " + body);
    return db.tx(c -> { Flags.require(c, "community.enabled", p.tenantId());
      if (LaunchCount.n(c, "SELECT count(*) AS n FROM community_posts WHERE author_id = ? AND created_at > now() - interval '1 hour'", p.userId()) >= 5) throw new ApiException(429, "SLOW_DOWN", "At most 5 posts an hour");
      UUID pid = UUID.randomUUID(); boolean teacher = moderator(p);
      Db.update(c, "INSERT INTO community_posts(id, tenant_id, author_id, subject, title, body, status, moderated_by, moderated_at) VALUES (?,?,?,?,?,?,?,?,?)", pid, p.tenantId(), p.userId(), subject, title, body,
          teacher ? "PUBLISHED" : "PENDING", teacher ? p.userId() : null, teacher ? Instant.now() : null);
      ctx.status(201); return Json.obj().put("id", pid.toString()).put("status", teacher ? "PUBLISHED" : "PENDING").put("note", teacher ? "Published." : "Thanks. A teacher will check it before others can see it."); });
  }
  private Object post(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT, Role.TEACHER, Role.INSTITUTE_ADMIN); UUID pid = IdentityModule.parseUuid(ctx.param("pid"));
    return db.tx(c -> { Flags.require(c, "community.enabled", p.tenantId());
      var r = Db.one(c, "SELECT cp.*, u.display_name FROM community_posts cp JOIN users u ON u.id = cp.author_id WHERE cp.id = ? AND cp.tenant_id = ? AND (cp.status = 'PUBLISHED' OR cp.author_id = ? OR ?)", pid, p.tenantId(), p.userId(), moderator(p)).orElseThrow(() -> ApiException.notFound("Post"));
      ObjectNode n = Json.obj().put("id", r.str("id")).put("subject", r.str("subject")).put("title", r.str("title")).put("body", r.str("body")).put("author", r.str("display_name")).put("status", r.str("status"));
      ArrayNode rs = n.putArray("replies");
      for (var x : Db.query(c, "SELECT x.*, u.display_name, EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id = x.author_id AND ur.role = 'TEACHER') AS teacher FROM community_replies x JOIN users u ON u.id = x.author_id WHERE post_id = ? AND (x.status = 'PUBLISHED' OR x.author_id = ?) ORDER BY x.created_at", pid, p.userId()))
        rs.addObject().put("id", x.str("id")).put("author", x.str("display_name")).put("teacher", x.bool("teacher")).put("body", x.str("body")).put("status", x.str("status")).put("at", x.instant("created_at").toString());
      return n; });
  }
  private Object reply(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT, Role.TEACHER); UUID pid = IdentityModule.parseUuid(ctx.param("pid")); String body = text(ctx.body(), "body", 2, 4000); noContactDetails(body);
    return db.tx(c -> { Flags.require(c, "community.enabled", p.tenantId());
      Db.one(c, "SELECT 1 FROM community_posts WHERE id = ? AND tenant_id = ? AND status = 'PUBLISHED'", pid, p.tenantId()).orElseThrow(() -> ApiException.notFound("Post"));
      UUID rid = UUID.randomUUID(); boolean teacher = moderator(p);
      Db.update(c, "INSERT INTO community_replies(id, post_id, author_id, body, status, moderated_by, moderated_at) VALUES (?,?,?,?,?,?,?)", rid, pid, p.userId(), body, teacher ? "PUBLISHED" : "PENDING", teacher ? p.userId() : null, teacher ? Instant.now() : null);
      ctx.status(201); return Json.obj().put("id", rid.toString()).put("status", teacher ? "PUBLISHED" : "PENDING"); });
  }
  private Object report(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); JsonNode b = ctx.body(); String type = b.path("targetType").asText(""), reason = text(b, "reason", 5, 500); UUID tid = IdentityModule.parseUuid(b.path("targetId").asText(""));
    if (!type.matches("POST|REPLY")) throw ApiException.badRequest("targetType must be POST or REPLY");
    return db.tx(c -> {
      String sql = type.equals("POST") ? "SELECT 1 FROM community_posts WHERE id = ? AND tenant_id = ?" : "SELECT 1 FROM community_replies x JOIN community_posts cp ON cp.id = x.post_id WHERE x.id = ? AND cp.tenant_id = ?";
      if (Db.one(c, sql, tid, p.tenantId()).isEmpty()) throw ApiException.notFound("Item");
      Db.update(c, "INSERT INTO community_reports(target_type, target_id, reporter_id, reason) VALUES (?,?,?,?) ON CONFLICT DO NOTHING", type, tid, p.userId(), reason);
      return Json.obj().put("reported", true); });
  }
  private Object modQueue(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.TEACHER, Role.INSTITUTE_ADMIN);
    return db.tx(c -> { ObjectNode out = Json.obj(); ArrayNode ps = out.putArray("posts"), rs = out.putArray("replies"), rep = out.putArray("reports");
      for (var r : Db.query(c, "SELECT cp.*, u.display_name FROM community_posts cp JOIN users u ON u.id = cp.author_id WHERE cp.tenant_id = ? AND cp.status = 'PENDING' ORDER BY cp.created_at", p.tenantId()))
        ps.addObject().put("id", r.str("id")).put("title", r.str("title")).put("body", r.str("body")).put("author", r.str("display_name")).put("subject", r.str("subject"));
      for (var r : Db.query(c, "SELECT x.*, u.display_name, cp.title FROM community_replies x JOIN community_posts cp ON cp.id = x.post_id JOIN users u ON u.id = x.author_id WHERE cp.tenant_id = ? AND x.status = 'PENDING' ORDER BY x.created_at", p.tenantId()))
        rs.addObject().put("id", r.str("id")).put("post", r.str("title")).put("body", r.str("body")).put("author", r.str("display_name"));
      for (var r : Db.query(c, """
          SELECT r.*, u.display_name, left(coalesce((SELECT cp.title || ': ' || cp.body FROM community_posts cp WHERE cp.id = r.target_id), (SELECT x.body FROM community_replies x WHERE x.id = r.target_id)), 300) AS excerpt
          FROM community_reports r JOIN users u ON u.id = r.reporter_id WHERE NOT r.resolved AND u.tenant_id = ? ORDER BY r.created_at""", p.tenantId()))
        rep.addObject().put("id", ((Number) r.get("id")).longValue()).put("targetType", r.str("target_type")).put("targetId", r.str("target_id")).put("reason", r.str("reason")).put("reporter", r.str("display_name")).put("excerpt", r.str("excerpt"));
      return out; });
  }
  /** decision: approve | reject | hide. Hiding resolves any open reports on the item. */
  private Object moderate(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.TEACHER, Role.INSTITUTE_ADMIN); String type = ctx.param("type"), decision = ctx.param("decision"); UUID tid = IdentityModule.parseUuid(ctx.param("tid"));
    String to = switch (decision) { case "approve" -> "PUBLISHED"; case "reject" -> "REJECTED"; case "hide" -> "HIDDEN"; default -> throw ApiException.notFound("Route"); };
    String note = ctx.body().path("note").asText(null);
    return db.tx(c -> {
      int n = switch (type) {
        case "post" -> Db.update(c, "UPDATE community_posts SET status = ?, moderated_by = ?, moderated_at = now(), moderation_note = ? WHERE id = ? AND tenant_id = ?", to, p.userId(), note, tid, p.tenantId());
        case "reply" -> Db.update(c, "UPDATE community_replies x SET status = ?, moderated_by = ?, moderated_at = now() FROM community_posts cp WHERE cp.id = x.post_id AND x.id = ? AND cp.tenant_id = ?", to, p.userId(), tid, p.tenantId());
        default -> throw ApiException.notFound("Route"); };
      if (n == 0) throw ApiException.notFound("Item");
      if (!to.equals("PUBLISHED")) Db.update(c, "UPDATE community_reports SET resolved = true WHERE target_id = ?", tid);
      Db.audit(c, p.tenantId(), p.userId(), "community." + decision, type.toUpperCase(Locale.ROOT), tid.toString(), note == null ? null : Json.obj().put("note", note));
      return Json.obj().put("status", to);
    });
  }

  static final class LaunchCount { static long n(Connection c, String sql, Object... a) throws Exception { return ((Number) Db.one(c, sql, a).orElseThrow().get("n")).longValue(); } }
}
