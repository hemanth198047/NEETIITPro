package app.neetiitpro.admin;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.PasswordHasher;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.SecureRandom;
import java.sql.Connection;
import java.util.*;

/** Institute administration: accounts, seats, safe role changes, settings, an aggregate report and a roster export. All of it stays inside the admin's own institute. */
@Controller
public final class AdminModule {
  /** Roles an institute admin may grant or remove. Privileged roles (admins, content staff) are never changeable here. */
  static final Set<String> GRANTABLE = Set.of("STUDENT", "TEACHER", "PARENT");
  private static final SecureRandom RNG = new SecureRandom();
  private final Db db;
  private final IdentityModule id;

  public AdminModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  private Principal admin(Http.Ctx ctx) { return id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN); }

  @GetMapping("/api/v1/admin/users")
  public Object listUsers(Http.Ctx ctx) {
    Principal p = admin(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var u : Db.query(c, "SELECT u.id, u.email, u.display_name, u.status, u.must_change_password, (SELECT string_agg(r.role, ',' ORDER BY r.role) FROM user_roles r WHERE r.user_id = u.id) AS roles FROM users u WHERE u.tenant_id = ? ORDER BY u.display_name LIMIT 1000", p.tenantId())) {
        ObjectNode n = arr.addObject(); n.put("id", u.str("id")).put("email", u.str("email")).put("name", u.str("display_name")).put("status", u.str("status")).put("mustChangePassword", u.bool("must_change_password"));
        ArrayNode rs = n.putArray("roles"); if (u.str("roles") != null) for (String r : u.str("roles").split(",")) rs.add(r);
      }
      var t = Db.one(c, "SELECT seat_limit, (SELECT count(*) FROM users x JOIN user_roles r ON r.user_id = x.id AND r.role = 'STUDENT' WHERE x.tenant_id = t.id AND x.status = 'ACTIVE') AS students FROM tenants t WHERE t.id = ?", p.tenantId()).orElseThrow();
      return Json.obj().put("seatLimit", t.integer("seat_limit")).put("activeStudents", t.integer("students")).set("users", arr);
    });
  }

  public static String temporaryPassword() {
    String letters = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ", digits = "23456789", all = letters + digits;
    char[] pw = new char[14]; for (int i = 0; i < pw.length; i++) pw[i] = all.charAt(RNG.nextInt(all.length()));
    pw[0] = letters.charAt(RNG.nextInt(letters.length())); pw[1] = digits.charAt(RNG.nextInt(digits.length())); // always a letter and a digit
    return new String(pw);
  }

  private static void checkSeat(Connection c, UUID tenant) throws Exception {
    var t = Db.one(c, "SELECT seat_limit, (SELECT count(*) FROM users x JOIN user_roles r ON r.user_id = x.id AND r.role = 'STUDENT' WHERE x.tenant_id = t.id AND x.status = 'ACTIVE') AS n FROM tenants t WHERE t.id = ? FOR UPDATE", tenant).orElseThrow();
    if (t.get("seat_limit") != null && t.integer("n") >= t.integer("seat_limit")) throw ApiException.conflict("SEATS_EXHAUSTED", "All " + t.integer("seat_limit") + " student seats are in use");
  }

  @PostMapping("/api/v1/admin/users")
  public Object createUser(Http.Ctx ctx) throws Exception {
    Principal p = admin(ctx); JsonNode b = ctx.body();
    String email = b.path("email").asText("").trim().toLowerCase(), name = b.path("displayName").asText("").trim(), role = b.path("role").asText("");
    if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") || email.length() > 200) throw ApiException.badRequest("Enter a valid email address");
    if (name.length() < 2 || name.length() > 100) throw ApiException.badRequest("displayName must be 2-100 characters");
    if (!GRANTABLE.contains(role)) throw ApiException.badRequest("role must be STUDENT, TEACHER or PARENT");
    String temp = temporaryPassword();
    return db.tx(c -> {
      if (role.equals("STUDENT")) checkSeat(c, p.tenantId());
      UUID uid = UUID.randomUUID();
      try { Db.update(c, "INSERT INTO users(id, tenant_id, email, display_name, password_hash, status, must_change_password) VALUES (?,?,?,?,?,'ACTIVE',true)", uid, p.tenantId(), email, name, PasswordHasher.hash(temp)); }
      catch (java.sql.SQLException e) { throw ApiException.conflict("EMAIL_UNAVAILABLE", "That email address cannot be used"); } // deliberately does not say whether it exists elsewhere
      Db.update(c, "INSERT INTO user_roles(user_id, role) VALUES (?,?)", uid, role);
      Db.audit(c, p.tenantId(), p.userId(), "admin.user_create", "USER", uid.toString(), Json.obj().put("role", role));
      ctx.status(201);
      return Json.obj().put("id", uid.toString()).put("email", email).put("role", role).put("temporaryPassword", temp)
          .put("note", "Give this temporary password to the person once, through a private channel. It is shown only now and must be changed at first sign-in.");
    });
  }

  @PostMapping("/api/v1/admin/users/{uid}/status")
  public Object setStatus(Http.Ctx ctx) throws Exception {
    Principal p = admin(ctx); UUID uid = IdentityModule.parseUuid(ctx.param("uid")); String status = ctx.body().path("status").asText("");
    if (!status.equals("ACTIVE") && !status.equals("DISABLED")) throw ApiException.badRequest("status must be ACTIVE or DISABLED");
    if (uid.equals(p.userId())) throw ApiException.badRequest("You cannot change your own account status");
    return db.tx(c -> {
      var u = Db.one(c, "SELECT id, status FROM users WHERE id = ? AND tenant_id = ?", uid, p.tenantId()).orElseThrow(() -> ApiException.notFound("User"));
      boolean privileged = !Db.query(c, "SELECT 1 FROM user_roles WHERE user_id = ? AND role IN ('INSTITUTE_ADMIN','PLATFORM_ADMIN')", uid).isEmpty();
      if (privileged) throw ApiException.forbidden("Administrator accounts cannot be changed here");
      if (status.equals("ACTIVE") && u.str("status").equals("DISABLED") && !Db.query(c, "SELECT 1 FROM user_roles WHERE user_id = ? AND role = 'STUDENT'", uid).isEmpty()) checkSeat(c, p.tenantId());
      Db.update(c, "UPDATE users SET status = ? WHERE id = ?", status, uid);
      int revoked = status.equals("DISABLED") ? Db.update(c, "UPDATE sessions SET revoked_at = now() WHERE user_id = ? AND revoked_at IS NULL", uid) : 0; // signed out everywhere immediately
      Db.audit(c, p.tenantId(), p.userId(), "admin.user_status", "USER", uid.toString(), Json.obj().put("status", status).put("sessionsRevoked", revoked));
      return Json.obj().put("ok", true).put("sessionsRevoked", revoked);
    });
  }

  @PostMapping("/api/v1/admin/users/{uid}/roles")
  public Object setRoles(Http.Ctx ctx) throws Exception {
    Principal p = admin(ctx); UUID uid = IdentityModule.parseUuid(ctx.param("uid")); JsonNode b = ctx.body();
    List<String> add = new ArrayList<>(), remove = new ArrayList<>();
    b.path("add").forEach(x -> add.add(x.asText())); b.path("remove").forEach(x -> remove.add(x.asText()));
    for (String r : add) if (!GRANTABLE.contains(r)) throw ApiException.badRequest("Only STUDENT, TEACHER and PARENT can be granted here");
    for (String r : remove) if (!GRANTABLE.contains(r)) throw ApiException.badRequest("Only STUDENT, TEACHER and PARENT can be removed here");
    return db.tx(c -> {
      Db.one(c, "SELECT id FROM users WHERE id = ? AND tenant_id = ?", uid, p.tenantId()).orElseThrow(() -> ApiException.notFound("User"));
      if (!Db.query(c, "SELECT 1 FROM user_roles WHERE user_id = ? AND role NOT IN ('STUDENT','TEACHER','PARENT')", uid).isEmpty()) throw ApiException.forbidden("This account holds privileged roles that cannot be changed here");
      if (add.contains("STUDENT") && Db.query(c, "SELECT 1 FROM user_roles WHERE user_id = ? AND role = 'STUDENT'", uid).isEmpty()) checkSeat(c, p.tenantId());
      for (String r : add) Db.update(c, "INSERT INTO user_roles(user_id, role) VALUES (?,?) ON CONFLICT DO NOTHING", uid, r);
      for (String r : remove) Db.update(c, "DELETE FROM user_roles WHERE user_id = ? AND role = ?", uid, r);
      if (Db.query(c, "SELECT 1 FROM user_roles WHERE user_id = ?", uid).isEmpty()) throw ApiException.badRequest("A user must keep at least one role");
      Db.audit(c, p.tenantId(), p.userId(), "admin.user_roles", "USER", uid.toString(), Json.obj().put("add", add.toString()).put("remove", remove.toString()));
      return Json.obj().put("ok", true);
    });
  }

  @PutMapping("/api/v1/admin/institute")
  public Object settings(Http.Ctx ctx) throws Exception {
    Principal p = admin(ctx); JsonNode b = ctx.body();
    String title = b.hasNonNull("displayTitle") ? b.get("displayTitle").asText().trim() : null, color = b.hasNonNull("brandColor") ? b.get("brandColor").asText() : null;
    if (title != null && (title.length() < 2 || title.length() > 80)) throw ApiException.badRequest("displayTitle must be 2-80 characters");
    if (color != null && !color.matches("^#[0-9a-fA-F]{6}$")) throw ApiException.badRequest("brandColor must look like #0e5c61");
    if (b.has("seatLimit") && !p.has(Role.PLATFORM_ADMIN)) throw ApiException.forbidden("Seat limits are part of the institute's licence and are set by the platform administrator");
    return db.tx(c -> {
      Db.update(c, "UPDATE tenants SET display_title = COALESCE(?, display_title), brand_color = COALESCE(?, brand_color) WHERE id = ?", title, color, p.tenantId());
      if (b.has("seatLimit")) Db.update(c, "UPDATE tenants SET seat_limit = ? WHERE id = ?", b.get("seatLimit").isNull() ? null : b.get("seatLimit").asInt(), p.tenantId());
      Db.audit(c, p.tenantId(), p.userId(), "admin.institute_settings", "TENANT", p.tenantId().toString(), Json.obj());
      return Json.obj().put("ok", true);
    });
  }

  @GetMapping("/api/v1/admin/report")
  public Object report(Http.Ctx ctx) {
    Principal p = admin(ctx);
    return db.tx(c -> {
      var r = Db.one(c, """
          SELECT (SELECT count(*) FROM users u JOIN user_roles x ON x.user_id = u.id AND x.role = 'STUDENT' WHERE u.tenant_id = ?1 AND u.status = 'ACTIVE') AS students,
                 (SELECT count(*) FROM users u JOIN user_roles x ON x.user_id = u.id AND x.role = 'TEACHER' WHERE u.tenant_id = ?1 AND u.status = 'ACTIVE') AS teachers,
                 (SELECT count(*) FROM users u JOIN user_roles x ON x.user_id = u.id AND x.role = 'PARENT' WHERE u.tenant_id = ?1 AND u.status = 'ACTIVE') AS parents,
                 (SELECT count(*) FROM classes WHERE tenant_id = ?1 AND NOT archived) AS classes,
                 (SELECT count(DISTINCT user_id) FROM practice_responses WHERE tenant_id = ?1 AND created_at > now() - interval '7 days') AS practising_students,
                 (SELECT count(*) FROM test_attempts WHERE tenant_id = ?1 AND status <> 'IN_PROGRESS' AND submitted_at > now() - interval '7 days') AS tests_submitted,
                 (SELECT count(*) FROM attendance a JOIN class_sessions s ON s.id = a.session_id WHERE s.tenant_id = ?1 AND a.status <> 'EXCUSED') AS attendance_counted,
                 (SELECT count(*) FROM attendance a JOIN class_sessions s ON s.id = a.session_id WHERE s.tenant_id = ?1 AND a.status IN ('PRESENT','LATE')) AS attendance_present,
                 (SELECT seat_limit FROM tenants WHERE id = ?1) AS seat_limit""".replace("?1", "?"), p.tenantId(), p.tenantId(), p.tenantId(), p.tenantId(), p.tenantId(), p.tenantId(), p.tenantId(), p.tenantId(), p.tenantId()).orElseThrow();
      ObjectNode out = Json.obj();
      for (String k : List.of("students", "teachers", "parents", "classes")) out.put(k, r.integer(k));
      out.put("seatLimit", r.integer("seat_limit")); out.put("studentsPractisingLast7Days", r.integer("practising_students")); out.put("testsSubmittedLast7Days", r.integer("tests_submitted"));
      out.put("attendancePercent", r.integer("attendance_counted") < 20 ? null : Math.round(100.0 * r.integer("attendance_present") / r.integer("attendance_counted")) + "%"); out.put("attendanceSample", r.integer("attendance_counted"));
      out.put("note", "Aggregates for your institute only. Nothing here identifies a student; percentages appear after 20 marked attendance records.");
      return out;
    });
  }

  private static String csv(String v) {
    if (v == null) return "";
    String s = v.replace("\"", "\"\"");
    if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s; // spreadsheet formula injection guard
    return "\"" + s + "\"";
  }

  @GetMapping("/api/v1/admin/export/roster")
  public Object exportRoster(Http.Ctx ctx) {
    Principal p = admin(ctx);
    return db.tx(c -> {
      StringBuilder sb = new StringBuilder("name,email,roles,status,classes\n");
      for (var u : Db.query(c, """
          SELECT u.display_name, u.email, u.status, (SELECT string_agg(r.role, ';' ORDER BY r.role) FROM user_roles r WHERE r.user_id = u.id) AS roles,
                 (SELECT string_agg(k.name, ';' ORDER BY k.name) FROM class_members m JOIN classes k ON k.id = m.class_id WHERE m.student_id = u.id) AS classes
          FROM users u WHERE u.tenant_id = ? ORDER BY u.display_name""", p.tenantId()))
        sb.append(csv(u.str("display_name"))).append(',').append(csv(u.str("email"))).append(',').append(csv(u.str("roles"))).append(',').append(csv(u.str("status"))).append(',').append(csv(u.str("classes"))).append('\n');
      Db.audit(c, p.tenantId(), p.userId(), "admin.export_roster", "TENANT", p.tenantId().toString(), Json.obj());
      return Json.obj().put("filename", "roster.csv").put("csv", sb.toString());
    });
  }
}
