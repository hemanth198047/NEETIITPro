package app.neetiitpro.identity;

import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Identity, sessions, roles, tenancy context and parent-link approval. */
public final class IdentityModule {
  public static final String COOKIE = "neetiitpro_session";
  private static final SecureRandom RNG = new SecureRandom();
  private static final int MAX_FAILURES_PER_PAIR = 8;   // same email from the same address
  private static final int MAX_FAILURES_PER_IP = 40;     // any email from one address
  private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);

  private final Db db;
  private final Config cfg;
  /** Injected by the progress module to avoid a cyclic dependency. */
  private Function<UUID, ObjectNode> childSummary = id -> Json.obj();

  public IdentityModule(Db db, Config cfg) { this.db = db; this.cfg = cfg; }
  public void setChildSummaryProvider(Function<UUID, ObjectNode> f) { this.childSummary = f; }

  public void register(Http http) {
    http.route("POST", "/api/v1/auth/login", this::login);
    http.route("POST", "/api/v1/auth/logout", this::logout);
    http.route("POST", "/api/v1/auth/mfa", this::mfaLogin);
    http.route("POST", "/api/v1/me/password", this::changePassword);
    http.route("POST", "/api/v1/auth/sessions/revoke-all", this::revokeAll);
    http.route("GET", "/api/v1/me", ctx -> me(require(ctx)));
    http.route("POST", "/api/v1/parent/links", this::requestLink);
    http.route("GET", "/api/v1/parent/links", this::parentLinks);
    http.route("GET", "/api/v1/parent/children/{studentId}/summary", this::childSummary);
    http.route("GET", "/api/v1/me/parent-links", this::studentLinks);
    http.route("POST", "/api/v1/me/parent-links/{id}/decision", this::decide);
  }

  // ---------------------------------------------------------------- authentication
  private Object login(Http.Ctx ctx) throws Exception {
    var b = ctx.body();
    String email = b.path("email").asText("").trim().toLowerCase();
    String password = b.path("password").asText("");
    if (email.isEmpty() || password.isEmpty()) throw ApiException.badRequest("Email and password are required");
    String ip = ctx.remoteIp();
    String pairKey = "e:" + sha256(email).substring(0, 24) + "|" + ip, ipKey = "ip:" + ip;
    throttle(pairKey, ipKey);
    String token = db.tx(c -> {
      var u = Db.one(c, "SELECT id, tenant_id, password_hash, status FROM users WHERE email = ?", email);
      if (u.isEmpty() || !u.get().str("status").equals("ACTIVE") || !PasswordHasher.verify(password, u.get().str("password_hash"))) {
        Log.warn("auth.login_failed", "emailHash", sha256(email).substring(0, 12));
        return null; // recorded outside this transaction so the failure count is not rolled back
      }
      if (Db.one(c, "SELECT 1 FROM mfa_credentials WHERE user_id = ? AND enabled_at IS NOT NULL", u.get().uuid("id")).isPresent()) {
        byte[] ch = new byte[32]; RNG.nextBytes(ch); String chal = Base64.getUrlEncoder().withoutPadding().encodeToString(ch); // password was right: a short-lived challenge, not a session
        Db.update(c, "INSERT INTO mfa_challenges(token_hash, user_id, expires_at) VALUES (?,?,?)", sha256(chal), u.get().uuid("id"), Instant.now().plus(Duration.ofMinutes(5)));
        return "MFA:" + chal;
      }
      return newSession(c, u.get().uuid("id"), u.get().uuid("tenant_id"), ctx.remoteIp());
    });
    if (token == null) { recordFailure(pairKey, ipKey); app.neetiitpro.platform.Metrics.event("login_failed"); throw new ApiException(401, "INVALID_CREDENTIALS", "Email or password is incorrect"); }
    db.tx(c -> Db.update(c, "DELETE FROM login_failures WHERE key = ?", pairKey));
    if (token.startsWith("MFA:")) return Json.obj().put("mfaRequired", true).put("challenge", token.substring(4)).put("note", "Enter the 6-digit code from your authenticator app, or a backup code.");
    return loginResponse(ctx, token);
  }

  /** Creates a session row and records the sign-in as a security event. */
  String newSession(java.sql.Connection c, UUID userId, UUID tenantId, String ip) throws Exception {
    byte[] raw = new byte[32]; RNG.nextBytes(raw);
    String t = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    Db.update(c, "INSERT INTO sessions(token_hash, user_id, expires_at) VALUES (?,?,?)", sha256(t), userId, Instant.now().plus(Duration.ofHours(cfg.sessionTtlHours())));
    Db.audit(c, tenantId, userId, "auth.login", "user", userId.toString(), null);
    Db.update(c, "INSERT INTO security_events(user_id, kind, ip) VALUES (?, 'LOGIN', ?)", userId, ip);
    return t;
  }

  private Object loginResponse(Http.Ctx ctx, String token) {
    String secure = cfg.appEnv().equals("dev") ? "" : "; Secure";
    ctx.addHeader("Set-Cookie", COOKIE + "=" + token + "; HttpOnly; SameSite=Strict; Path=/; Max-Age=" + cfg.sessionTtlHours() * 3600 + secure);
    ObjectNode out = Json.obj();
    // Only native clients get the token in the body (they keep it in the OS secure store). Browsers rely on the HttpOnly cookie,
    // so page JavaScript can never read a session token.
    if ("mobile".equalsIgnoreCase(ctx.header("X-NeetIITPro-Client"))) out.put("token", token);
    out.set("user", me(resolve(token).orElseThrow()));
    return out;
  }

  private Object mfaLogin(Http.Ctx ctx) throws Exception {
    String chal = ctx.body().path("challenge").asText(""), code = ctx.body().path("code").asText("").trim();
    String ip = ctx.remoteIp();
    String token = db.tx(c -> {
      var ch = Db.one(c, "SELECT * FROM mfa_challenges WHERE token_hash = ? AND expires_at > now() FOR UPDATE", sha256(chal)).orElseThrow(() -> new ApiException(401, "MFA_CHALLENGE_INVALID", "That sign-in attempt expired. Start again."));
      if (ch.integer("attempts") >= 5) throw new ApiException(429, "TOO_MANY_ATTEMPTS", "Too many wrong codes. Start again."); // locked even for the right code; it expires on its own in 5 minutes
      UUID uid = ch.uuid("user_id");
      boolean ok = app.neetiitpro.security.MfaService.verifyAndConsume(c, uid, code, java.time.Instant.now().getEpochSecond());
      if (!ok) { Db.update(c, "UPDATE mfa_challenges SET attempts = attempts + 1 WHERE token_hash = ?", sha256(chal)); return null; }
      Db.update(c, "DELETE FROM mfa_challenges WHERE token_hash = ?", sha256(chal));
      return newSession(c, uid, Db.one(c, "SELECT tenant_id FROM users WHERE id = ?", uid).orElseThrow().uuid("tenant_id"), ip);
    });
    if (token == null) { db.tx(c -> Db.update(c, "INSERT INTO security_events(user_id, kind, ip, detail) SELECT user_id, 'MFA_FAILED', ?, NULL FROM mfa_challenges WHERE token_hash = ?", ip, sha256(chal))); throw new ApiException(401, "MFA_CODE_INVALID", "That code is not correct."); }
    return loginResponse(ctx, token);
  }

  /** Failure-only, database-backed limiter: survives restarts and works across instances. */
  private void throttle(String pairKey, String ipKey) {
    long[] n = db.tx(c -> new long[]{count(c, pairKey), count(c, ipKey)});
    if (n[0] >= MAX_FAILURES_PER_PAIR || n[1] >= MAX_FAILURES_PER_IP) {
      app.neetiitpro.platform.Metrics.event("login_rate_limited");
      throw new ApiException(429, "TOO_MANY_ATTEMPTS", "Too many failed sign-in attempts. Try again in 15 minutes.");
    }
  }

  private static long count(java.sql.Connection c, String key) throws Exception {
    return ((Number) Db.one(c, "SELECT count(*) AS n FROM login_failures WHERE key = ? AND at > now() - interval '15 minutes'", key).get().get("n")).longValue();
  }

  private void recordFailure(String pairKey, String ipKey) {
    db.tx(c -> {
      Db.update(c, "INSERT INTO login_failures(key) VALUES (?), (?)", pairKey, ipKey);
      return Db.update(c, "DELETE FROM login_failures WHERE at < now() - interval '1 day'");
    });
  }


  private Object logout(Http.Ctx ctx) {
    String t = token(ctx);
    if (t != null) db.tx(c -> Db.update(c, "UPDATE sessions SET revoked_at = now() WHERE token_hash = ? AND revoked_at IS NULL", sha256(t)));
    ctx.addHeader("Set-Cookie", COOKIE + "=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0");
    return Json.obj().put("ok", true);
  }

  private Object revokeAll(Http.Ctx ctx) {
    Principal p = require(ctx);
    int n = db.tx(c -> {
      int k = Db.update(c, "UPDATE sessions SET revoked_at = now() WHERE user_id = ? AND revoked_at IS NULL", p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "auth.revoke_all", "user", p.userId().toString(), null);
      return k;
    });
    return Json.obj().put("revoked", n);
  }

  private Object changePassword(Http.Ctx ctx) throws Exception {
    Principal p = require(ctx);
    String cur = ctx.body().path("currentPassword").asText(""), next = ctx.body().path("newPassword").asText("");
    if (next.length() < 10 || !next.matches(".*[A-Za-z].*") || !next.matches(".*\\d.*")) throw ApiException.badRequest("The new password needs at least 10 characters including a letter and a number");
    if (next.equals(cur)) throw ApiException.badRequest("Choose a password different from the current one");
    String keep = sha256(token(ctx));
    return db.tx(c -> {
      var u = Db.one(c, "SELECT password_hash FROM users WHERE id = ?", p.userId()).orElseThrow();
      if (!PasswordHasher.verify(cur, u.str("password_hash"))) throw new ApiException(401, "INVALID_CREDENTIALS", "The current password is not correct");
      Db.update(c, "UPDATE users SET password_hash = ?, must_change_password = false WHERE id = ?", PasswordHasher.hash(next), p.userId());
      int revoked = Db.update(c, "UPDATE sessions SET revoked_at = now() WHERE user_id = ? AND token_hash <> ? AND revoked_at IS NULL", p.userId(), keep); // other devices sign out
      Db.update(c, "INSERT INTO security_events(user_id, kind, ip) VALUES (?, 'PASSWORD_CHANGED', ?)", p.userId(), ctx.remoteIp());
      Db.audit(c, p.tenantId(), p.userId(), "auth.password_changed", "USER", p.userId().toString(), Json.obj().put("otherSessionsRevoked", revoked));
      return Json.obj().put("ok", true).put("otherSessionsRevoked", revoked);
    });
  }

  public Principal require(Http.Ctx ctx) {
    if (ctx.principal instanceof Principal p) return p;
    String t = token(ctx);
    if (t == null) throw ApiException.unauthorized();
    Principal p = resolve(t).orElseThrow(ApiException::unauthorized);
    // an account made with a temporary password can do nothing except change it
    if (p.mustChangePassword() && !ctx.path.equals("/api/v1/me") && !ctx.path.equals("/api/v1/me/password") && !ctx.path.equals("/api/v1/auth/logout"))
      throw new ApiException(403, "PASSWORD_CHANGE_REQUIRED", "Please change your temporary password first.");
    // the password comes first: with a temporary password the only way forward is /me/password, so the MFA gate must not block it
    if (p.mfaEnrollmentRequired() && !p.mustChangePassword() && !ctx.path.equals("/api/v1/me") && !ctx.path.equals("/api/v1/auth/logout") && !ctx.path.startsWith("/api/v1/me/mfa/"))
      throw new ApiException(403, "MFA_ENROLLMENT_REQUIRED", "Your role requires a second sign-in factor. Set up an authenticator app first.");
    // a minor (or a student whose date of birth is not recorded) needs a parent's or guardian's consent first, where the policy is on;
    // they can still see their account, approve their parent's link, read consents and notices, download or ask to delete their data
    if (p.guardianConsentRequired() && !p.mustChangePassword() && !GUARDIAN_GATE_OPEN.contains(ctx.path) && !ctx.path.startsWith("/api/v1/me/parent-links") && !ctx.path.startsWith("/api/v1/me/mfa/"))
      throw new ApiException(403, "GUARDIAN_CONSENT_REQUIRED", "A parent or guardian needs to give consent before you can continue. Ask them to link to your account and record consent.");
    ctx.principal = p;
    return p;
  }

  static final Set<String> GUARDIAN_GATE_OPEN = Set.of("/api/v1/me", "/api/v1/auth/logout", "/api/v1/me/password", "/api/v1/me/consents", "/api/v1/me/export",
      "/api/v1/me/deletion-request", "/api/v1/me/security", "/api/v1/me/guardian-status", "/api/v1/legal/notices", "/api/v1/notices");
  /** Roles that see other people's data and must use two-step sign-in where the policy is on. Teachers were added at the owner's request (Phase 8). */
  public static final java.util.function.Predicate<Role> PRIVILEGED = (r) -> r == Role.INSTITUTE_ADMIN || r == Role.PLATFORM_ADMIN || r == Role.CONTENT_AUTHOR || r == Role.CONTENT_REVIEWER || r == Role.CONTENT_APPROVER || r == Role.TEACHER;

  public Optional<Principal> resolve(String token) {
    return db.tx(c -> {
      var r = Db.one(c, """
          SELECT u.id, u.tenant_id, u.email, u.display_name, u.must_change_password, t.demo_content_enabled, EXISTS (SELECT 1 FROM mfa_credentials m WHERE m.user_id = u.id AND m.enabled_at IS NOT NULL) AS mfa_on
          FROM sessions s JOIN users u ON u.id = s.user_id JOIN tenants t ON t.id = u.tenant_id
          WHERE s.token_hash = ? AND s.revoked_at IS NULL AND s.expires_at > now() AND u.status = 'ACTIVE'""", sha256(token));
      if (r.isEmpty()) return Optional.empty();
      Set<Role> roles = EnumSet.noneOf(Role.class);
      for (var rr : Db.query(c, "SELECT role FROM user_roles WHERE user_id = ?", r.get().uuid("id"))) roles.add(Role.valueOf(rr.str("role")));
      boolean privileged = roles.stream().anyMatch(PRIVILEGED);
      boolean needMfa = app.neetiitpro.security.SecurityPolicy.mfaRequiredForPrivileged && privileged && !r.get().bool("mfa_on");
      boolean needGuardian = app.neetiitpro.security.SecurityPolicy.guardianConsentForMinors && roles.contains(Role.STUDENT) && !privileged
          && app.neetiitpro.privacy.LegalModule.guardianConsentMissing(c, r.get().uuid("id"));
      return Optional.of(new Principal(r.get().uuid("id"), r.get().uuid("tenant_id"), r.get().str("email"),
          r.get().str("display_name"), roles, r.get().bool("demo_content_enabled"), r.get().bool("must_change_password"), needMfa, needGuardian));
    });
  }

  private static String token(Http.Ctx ctx) {
    String h = ctx.header("Authorization");
    if (h != null && h.startsWith("Bearer ")) return h.substring(7).trim();
    String cookie = ctx.header("Cookie");
    if (cookie != null) for (String part : cookie.split(";")) {
      String s = part.trim();
      if (s.startsWith(COOKIE + "=")) return s.substring(COOKIE.length() + 1);
    }
    return null;
  }

  private ObjectNode me(Principal p) {
    return db.tx(c -> {
      ObjectNode n = Json.obj();
      n.put("id", p.userId().toString()); n.put("email", p.email()); n.put("displayName", p.displayName()); n.put("mustChangePassword", p.mustChangePassword()); n.put("mfaEnrollmentRequired", p.mfaEnrollmentRequired()); n.put("guardianConsentRequired", p.guardianConsentRequired());
      var roles = n.putArray("roles"); p.roles().forEach(r -> roles.add(r.name()));
      n.put("emailVerified", Db.one(c, "SELECT email_verified_at FROM users WHERE id = ?", p.userId()).orElseThrow().get("email_verified_at") != null); // ID-06
      var t = Db.one(c, "SELECT id, name, slug, demo_content_enabled FROM tenants WHERE id = ?", p.tenantId()).orElseThrow();
      ObjectNode tn = n.putObject("tenant");
      tn.put("id", t.str("id")); tn.put("name", t.str("name")); tn.put("slug", t.str("slug"));
      tn.put("demoContentEnabled", t.bool("demo_content_enabled"));
      var prof = Db.one(c, "SELECT * FROM student_profiles WHERE user_id = ?", p.userId());
      if (prof.isPresent()) {
        ObjectNode pn = n.putObject("studentProfile");
        pn.put("examTrack", prof.get().str("exam_track")); pn.put("targetYear", prof.get().integer("target_year"));
        pn.put("classLevel", prof.get().str("class_level")); pn.put("preferredLanguage", prof.get().str("preferred_language"));
        if (prof.get().integer("weekly_study_hours") != null) pn.put("weeklyStudyHours", prof.get().integer("weekly_study_hours"));
      }
      return n;
    });
  }

  // ---------------------------------------------------------------- parent links
  private Object requestLink(Http.Ctx ctx) throws Exception {
    Principal p = require(ctx).require(Role.PARENT);
    String email = ctx.body().path("studentEmail").asText("").trim().toLowerCase();
    if (email.isEmpty()) throw ApiException.badRequest("studentEmail is required");
    db.tx(c -> {
      var s = Db.one(c, """
          SELECT u.id FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'STUDENT'
          WHERE u.email = ? AND u.tenant_id = ?""", email, p.tenantId());
      if (s.isPresent()) {
        Db.update(c, """
            INSERT INTO parent_links(id, tenant_id, parent_id, student_id, status) VALUES (?,?,?,?,'PENDING')
            ON CONFLICT (parent_id, student_id) DO UPDATE SET status = 'PENDING', requested_at = now(), decided_at = NULL
            WHERE parent_links.status IN ('REJECTED','REVOKED')""", UUID.randomUUID(), p.tenantId(), p.userId(), s.get().uuid("id"));
        Db.audit(c, p.tenantId(), p.userId(), "parent_link.requested", "user", s.get().str("id"), null);
      }
      return null;
    });
    ctx.status(202);
    // Identical response whether or not the student exists: avoids account enumeration.
    return Json.obj().put("message", "If a student with that email is in your institute, they will see your request and can approve it.");
  }

  private Object parentLinks(Http.Ctx ctx) {
    Principal p = require(ctx).require(Role.PARENT);
    return db.tx(c -> {
      var arr = Json.arr();
      for (var r : Db.query(c, """
          SELECT l.id, l.status, l.requested_at, u.id AS student_id, u.display_name, u.email
          FROM parent_links l JOIN users u ON u.id = l.student_id WHERE l.parent_id = ? ORDER BY l.requested_at""", p.userId())) {
        ObjectNode n = arr.addObject();
        n.put("id", r.str("id")); n.put("status", r.str("status"));
        boolean ok = r.str("status").equals("APPROVED");
        n.put("studentId", ok ? r.str("student_id") : null);
        n.put("studentName", ok ? r.str("display_name") : null);
        n.put("studentEmail", ok ? r.str("email") : mask(r.str("email")));
      }
      return Json.obj().set("links", arr);
    });
  }

  private Object childSummary(Http.Ctx ctx) {
    Principal p = require(ctx).require(Role.PARENT);
    UUID studentId = parseUuid(ctx.param("studentId"));
    boolean linked = db.tx(c -> Db.one(c, "SELECT 1 FROM parent_links WHERE parent_id = ? AND student_id = ? AND status = 'APPROVED' AND tenant_id = ?",
        p.userId(), studentId, p.tenantId()).isPresent());
    if (!linked) throw ApiException.notFound("Child");
    boolean progress = db.tx(c -> app.neetiitpro.classroom.TeachingExtrasModule.shares(c, studentId, "progress"));
    if (!progress) return Json.obj().put("notShared", true).put("note", "Your child has chosen not to share learning progress.");
    return childSummary.apply(studentId);
  }

  private Object studentLinks(Http.Ctx ctx) {
    Principal p = require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var arr = Json.arr();
      for (var r : Db.query(c, """
          SELECT l.id, l.status, l.requested_at, u.display_name, u.email FROM parent_links l JOIN users u ON u.id = l.parent_id
          WHERE l.student_id = ? ORDER BY l.requested_at""", p.userId())) {
        ObjectNode n = arr.addObject();
        n.put("id", r.str("id")); n.put("status", r.str("status")); n.put("parentName", r.str("display_name"));
        n.put("parentEmail", r.str("email")); n.put("requestedAt", r.instant("requested_at").toString());
      }
      ObjectNode out = Json.obj();
      out.set("links", arr);
      out.put("sharingPolicy", "Approved parents see lesson progress, practice accuracy, test scores and mastery states. They never see private notes or individual answers.");
      return out;
    });
  }

  private Object decide(Http.Ctx ctx) throws Exception {
    Principal p = require(ctx).require(Role.STUDENT);
    UUID id = parseUuid(ctx.param("id"));
    String decision = ctx.body().path("decision").asText("");
    String newStatus = switch (decision) {
      case "APPROVE" -> "APPROVED"; case "REJECT" -> "REJECTED"; case "REVOKE" -> "REVOKED";
      default -> throw ApiException.badRequest("decision must be APPROVE, REJECT or REVOKE");
    };
    return db.tx(c -> {
      var l = Db.one(c, "SELECT status FROM parent_links WHERE id = ? AND student_id = ? FOR UPDATE", id, p.userId())
          .orElseThrow(() -> ApiException.notFound("Link request"));
      String cur = l.str("status");
      boolean legal = (cur.equals("PENDING") && !newStatus.equals("REVOKED")) || (cur.equals("APPROVED") && newStatus.equals("REVOKED"));
      if (!legal) throw ApiException.conflict("ILLEGAL_TRANSITION", "Cannot change a " + cur + " link to " + newStatus);
      Db.update(c, "UPDATE parent_links SET status = ?, decided_at = now() WHERE id = ?", newStatus, id);
      Db.audit(c, p.tenantId(), p.userId(), "parent_link." + newStatus.toLowerCase(), "parent_link", id.toString(), null);
      return Json.obj().put("id", id.toString()).put("status", newStatus);
    });
  }

  // ---------------------------------------------------------------- utilities
  public static UUID parseUuid(String s) {
    try { return UUID.fromString(s); } catch (Exception e) { throw ApiException.notFound("Resource"); }
  }

  static String mask(String email) {
    int at = email.indexOf('@');
    return at <= 1 ? "***" : email.charAt(0) + "***" + email.substring(at);
  }

  public static String sha256(String s) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
    catch (Exception e) { throw new IllegalStateException(e); }
  }

  /** Utility for other modules that need a connection-scoped check. */
  public static boolean sameTenant(Connection c, UUID tenant, UUID user) throws Exception {
    return Db.one(c, "SELECT 1 FROM users WHERE id = ? AND tenant_id = ?", user, tenant).isPresent();
  }
}
