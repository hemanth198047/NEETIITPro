package app.neetiitpro.classroom;

import app.neetiitpro.assessment.AssignmentModule;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Classes and rosters, live-class sessions through a provider seam (only a manual-link provider exists), attendance,
 * and parent-teacher meetings. Teachers act only on classes they teach; institute admins on all classes of their institute.
 */
public final class ClassroomModule {
  private static final Role[] STAFF = {Role.TEACHER, Role.INSTITUTE_ADMIN};
  private static final Set<String> ATTENDANCE = Set.of("PRESENT", "ABSENT", "LATE", "EXCUSED");
  private final Db db;
  private final IdentityModule id;

  public ClassroomModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) {
    http.route("POST", "/api/v1/classes", this::createClass);
    http.route("GET", "/api/v1/classes", this::listClasses);
    http.route("GET", "/api/v1/classes/{cid}", this::classDetail);
    http.route("POST", "/api/v1/classes/{cid}/teachers", this::addTeacher);
    http.route("POST", "/api/v1/classes/{cid}/students", this::importRoster);
    http.route("DELETE", "/api/v1/classes/{cid}/students/{sid}", this::removeStudent);
    http.route("GET", "/api/v1/live/provider", this::provider);
    http.route("POST", "/api/v1/classes/{cid}/sessions", this::createSession);
    http.route("GET", "/api/v1/classes/{cid}/sessions", this::listSessions);
    http.route("PUT", "/api/v1/sessions/{sid}/replay", this::setReplay);
    http.route("POST", "/api/v1/sessions/{sid}/cancel", this::cancelSession);
    http.route("PUT", "/api/v1/sessions/{sid}/attendance", this::markAttendance);
    http.route("GET", "/api/v1/sessions/{sid}/attendance", this::sessionAttendance);
    http.route("GET", "/api/v1/me/attendance", this::myAttendance);
    http.route("GET", "/api/v1/parent/children/{sid}/attendance", this::childAttendance);
    http.route("POST", "/api/v1/meetings", this::requestMeeting);
    http.route("GET", "/api/v1/meetings", this::listMeetings);
    http.route("POST", "/api/v1/meetings/{mid}/{action}", this::meetingAction);
  }

  private UUID cid(Http.Ctx ctx) { return IdentityModule.parseUuid(ctx.param("cid")); }

  // ------------------------------------------------------------------ classes and rosters
  private Object createClass(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF);
    String name = ctx.body().path("name").asText("").trim();
    if (name.length() < 2 || name.length() > 80) throw ApiException.badRequest("name must be 2-80 characters");
    return db.tx(c -> {
      UUID cid = UUID.randomUUID();
      try { Db.update(c, "INSERT INTO classes(id, tenant_id, name, campus, academic_year, created_by) VALUES (?,?,?,?,?,?)", cid, p.tenantId(), name, ctx.body().path("campus").asText(null), ctx.body().path("academicYear").asText(null), p.userId()); }
      catch (java.sql.SQLException e) { throw ApiException.conflict("CLASS_EXISTS", "A class with this name already exists"); }
      if (p.has(Role.TEACHER)) Db.update(c, "INSERT INTO class_teachers(class_id, teacher_id) VALUES (?,?)", cid, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "class.create", "CLASS", cid.toString(), Json.obj().put("name", name));
      ctx.status(201);
      return Json.obj().put("id", cid.toString()).put("name", name);
    });
  }

  private Object listClasses(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      String where = p.has(Role.INSTITUTE_ADMIN) ? "k.tenant_id = ?" : p.has(Role.TEACHER) ? "k.tenant_id = ? AND k.id IN (SELECT class_id FROM class_teachers WHERE teacher_id = ?)" : "k.tenant_id = ? AND k.id IN (SELECT class_id FROM class_members WHERE student_id = ?)";
      Object[] args = p.has(Role.INSTITUTE_ADMIN) ? new Object[]{p.tenantId()} : new Object[]{p.tenantId(), p.userId()};
      ArrayNode arr = Json.arr();
      for (var k : Db.query(c, "SELECT k.*, (SELECT count(*) FROM class_members m WHERE m.class_id = k.id) AS students FROM classes k WHERE " + where + " AND NOT k.archived ORDER BY k.name", args))
        arr.addObject().put("id", k.str("id")).put("name", k.str("name")).put("campus", k.str("campus")).put("academicYear", k.str("academic_year")).put("students", k.integer("students"));
      return Json.obj().set("classes", arr);
    });
  }

  private Object classDetail(Http.Ctx ctx) {
    Principal p = id.require(ctx); UUID cid = cid(ctx);
    return db.tx(c -> {
      var k = Db.one(c, "SELECT * FROM classes WHERE id = ? AND tenant_id = ?", cid, p.tenantId()).orElseThrow(() -> ApiException.notFound("Class"));
      boolean staff = AssignmentModule.mayManageClass(c, p, cid), member = Db.one(c, "SELECT 1 FROM class_members WHERE class_id = ? AND student_id = ?", cid, p.userId()).isPresent();
      if (!staff && !member) throw ApiException.notFound("Class");
      ObjectNode out = Json.obj().put("id", cid.toString()).put("name", k.str("name")).put("campus", k.str("campus")).put("academicYear", k.str("academic_year"));
      ArrayNode ts = out.putArray("teachers");
      for (var t : Db.query(c, "SELECT u.display_name FROM class_teachers ct JOIN users u ON u.id = ct.teacher_id WHERE ct.class_id = ? ORDER BY 1", cid)) ts.add(t.str("display_name"));
      if (staff) { // a student never sees the class roster
        ArrayNode st = out.putArray("students");
        for (var s : Db.query(c, "SELECT u.id, u.display_name, u.email FROM class_members m JOIN users u ON u.id = m.student_id WHERE m.class_id = ? ORDER BY u.display_name", cid)) st.addObject().put("id", s.str("id")).put("name", s.str("display_name")).put("email", s.str("email"));
      }
      return out;
    });
  }

  private Object addTeacher(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN); UUID cid = cid(ctx);
    String email = ctx.body().path("email").asText("").trim().toLowerCase();
    return db.tx(c -> {
      if (!AssignmentModule.mayManageClass(c, p, cid)) throw ApiException.notFound("Class");
      var t = Db.one(c, "SELECT u.id FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'TEACHER' WHERE lower(u.email) = ? AND u.tenant_id = ? AND u.status = 'ACTIVE'", email, p.tenantId()).orElseThrow(() -> ApiException.notFound("Teacher in your institute"));
      Db.update(c, "INSERT INTO class_teachers(class_id, teacher_id) VALUES (?,?) ON CONFLICT DO NOTHING", cid, t.uuid("id"));
      Db.audit(c, p.tenantId(), p.userId(), "class.teacher_add", "CLASS", cid.toString(), Json.obj().put("teacher", t.str("id")));
      return Json.obj().put("ok", true);
    });
  }

  private Object importRoster(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF); UUID cid = cid(ctx);
    JsonNode emails = ctx.body().path("emails");
    if (!emails.isArray() || emails.isEmpty() || emails.size() > 200) throw ApiException.badRequest("emails must list 1-200 addresses");
    return db.tx(c -> {
      if (!AssignmentModule.mayManageClass(c, p, cid)) throw ApiException.notFound("Class");
      ArrayNode results = Json.arr(); int added = 0;
      for (JsonNode e : emails) {
        String email = e.asText("").trim().toLowerCase(); ObjectNode r = results.addObject(); r.put("email", email);
        var s = Db.one(c, "SELECT u.id FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'STUDENT' WHERE lower(u.email) = ? AND u.tenant_id = ? AND u.status = 'ACTIVE'", email, p.tenantId());
        if (s.isEmpty()) { r.put("status", "NOT_FOUND").put("reason", "No active student with this email in your institute"); continue; } // never reveals other institutes
        boolean newly = Db.update(c, "INSERT INTO class_members(class_id, student_id) VALUES (?,?) ON CONFLICT DO NOTHING", cid, s.get().uuid("id")) == 1;
        r.put("status", newly ? "ADDED" : "ALREADY_IN_CLASS"); if (newly) added++;
      }
      Db.audit(c, p.tenantId(), p.userId(), "class.roster_import", "CLASS", cid.toString(), Json.obj().put("requested", emails.size()).put("added", added));
      return Json.obj().put("added", added).set("results", results);
    });
  }

  private Object removeStudent(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STAFF); UUID cid = cid(ctx), sid = IdentityModule.parseUuid(ctx.param("sid"));
    return db.tx(c -> {
      if (!AssignmentModule.mayManageClass(c, p, cid)) throw ApiException.notFound("Class");
      if (Db.update(c, "DELETE FROM class_members WHERE class_id = ? AND student_id = ?", cid, sid) != 1) throw ApiException.notFound("Student in this class");
      Db.audit(c, p.tenantId(), p.userId(), "class.student_remove", "CLASS", cid.toString(), Json.obj().put("student", sid.toString()));
      return Json.obj().put("ok", true);
    });
  }

  // ------------------------------------------------------------------ live sessions (provider seam: manual link, or Jitsi rooms)
  /** DBT-01 live-class adapter: LIVE_PROVIDER=jitsi with JITSI_BASE_URL (https, ideally the institute's own Jitsi server) gives each session an unguessable room. Null: manual links only. */
  private volatile String jitsi;
  public void jitsi(String baseUrl) {
    if (baseUrl == null) { jitsi = null; return; }
    if (!baseUrl.startsWith("https://") || baseUrl.contains(" ") || baseUrl.length() > 200) throw new IllegalStateException("JITSI_BASE_URL must be an https:// address");
    jitsi = baseUrl.replaceAll("/+$", "");
  }
  String jitsiRoom() { byte[] b = new byte[15]; new java.security.SecureRandom().nextBytes(b); return jitsi + "/NEETIITPro-" + java.util.HexFormat.of().formatHex(b); }

  private Object provider(Http.Ctx ctx) {
    id.require(ctx); String j = jitsi;
    if (j != null) return Json.obj().put("provider", "JITSI").put("integrated", true).put("server", j)
        .put("note", "Sessions get a private Jitsi room automatically (a teacher may still paste another link). Recording and captions depend on the Jitsi server's set-up.");
    return Json.obj().put("provider", "MANUAL_LINK").put("integrated", false)
        .put("note", "No live-streaming provider is connected. A teacher pastes a meeting link from a tool the institute already uses; NEETIITPro only schedules, shows the link to class members and records attendance. Streaming, recording and captions are not provided by NEETIITPro.");
  }

  private static String https(String url, String field) {
    if (url == null || url.isBlank()) return null;
    if (url.length() > 500 || !url.startsWith("https://") || url.contains(" ")) throw ApiException.badRequest(field + " must be an https:// link");
    return url;
  }

  private Object createSession(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF); UUID cid = cid(ctx);
    JsonNode b = ctx.body(); Instant starts, ends;
    try { starts = Instant.parse(b.path("startsAt").asText()); ends = Instant.parse(b.path("endsAt").asText()); } catch (Exception e) { throw ApiException.badRequest("startsAt and endsAt must be ISO-8601 instants"); }
    String title = b.path("title").asText("").trim();
    if (title.length() < 3 || title.length() > 120) throw ApiException.badRequest("title must be 3-120 characters");
    if (!ends.isAfter(starts) || Duration.between(starts, ends).toHours() > 8) throw ApiException.badRequest("A session must end after it starts and last at most 8 hours");
    String given = https(b.path("joinUrl").asText(null), "joinUrl"); boolean room = given == null && jitsi != null; String url = room ? jitsiRoom() : given;
    return db.tx(c -> {
      if (!AssignmentModule.mayManageClass(c, p, cid)) throw ApiException.notFound("Class");
      UUID sid = UUID.randomUUID();
      Db.update(c, "INSERT INTO class_sessions(id, tenant_id, class_id, title, starts_at, ends_at, join_url, created_by, provider) VALUES (?,?,?,?,?,?,?,?,?)", sid, p.tenantId(), cid, title, starts, ends, url, p.userId(), room ? "JITSI" : "MANUAL_LINK");
      ctx.status(201);
      return Json.obj().put("id", sid.toString());
    });
  }

  private ObjectNode sessionJson(Db.Row s, boolean staff) {
    ObjectNode n = Json.obj().put("id", s.str("id")).put("title", s.str("title")).put("startsAt", s.instant("starts_at").toString()).put("endsAt", s.instant("ends_at").toString()).put("status", s.str("status")).put("provider", s.str("provider"));
    n.put("joinUrl", s.str("join_url")); n.put("captionsAvailable", s.bool("captions_available")); n.put("replayVisible", s.bool("replay_visible"));
    if (staff || s.bool("replay_visible")) n.put("replayUrl", s.str("replay_url")); // students see a replay link only once the teacher releases it
    return n;
  }

  private Object listSessions(Http.Ctx ctx) {
    Principal p = id.require(ctx); UUID cid = cid(ctx);
    return db.tx(c -> {
      boolean staff = AssignmentModule.mayManageClass(c, p, cid);
      if (!staff && Db.one(c, "SELECT 1 FROM class_members m JOIN classes k ON k.id = m.class_id WHERE m.class_id = ? AND m.student_id = ? AND k.tenant_id = ?", cid, p.userId(), p.tenantId()).isEmpty()) throw ApiException.notFound("Class");
      ArrayNode arr = Json.arr();
      for (var s : Db.query(c, "SELECT * FROM class_sessions WHERE class_id = ? ORDER BY starts_at DESC LIMIT 100", cid)) arr.add(sessionJson(s, staff));
      return Json.obj().set("sessions", arr);
    });
  }

  private Db.Row managedSession(Connection c, Principal p, Http.Ctx ctx) throws Exception {
    var s = Db.one(c, "SELECT * FROM class_sessions WHERE id = ? AND tenant_id = ?", IdentityModule.parseUuid(ctx.param("sid")), p.tenantId()).orElseThrow(() -> ApiException.notFound("Session"));
    if (!AssignmentModule.mayManageClass(c, p, s.uuid("class_id"))) throw ApiException.notFound("Session");
    return s;
  }

  private Object setReplay(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF); JsonNode b = ctx.body();
    String url = https(b.path("replayUrl").asText(null), "replayUrl");
    return db.tx(c -> {
      var s = managedSession(c, p, ctx);
      Db.update(c, "UPDATE class_sessions SET replay_url = ?, captions_available = ?, replay_visible = ? WHERE id = ?", url, b.path("captionsAvailable").asBoolean(false), b.path("replayVisible").asBoolean(false) && url != null, s.uuid("id"));
      return Json.obj().put("ok", true).put("note", "Replays are visible only to members of this class once released. Captions are a flag you set; NEETIITPro does not generate them.");
    });
  }

  private Object cancelSession(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STAFF);
    return db.tx(c -> { var s = managedSession(c, p, ctx); Db.update(c, "UPDATE class_sessions SET status = 'CANCELLED' WHERE id = ?", s.uuid("id")); return Json.obj().put("ok", true); });
  }

  // ------------------------------------------------------------------ attendance
  private Object markAttendance(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF); JsonNode recs = ctx.body().path("records");
    if (!recs.isArray() || recs.isEmpty() || recs.size() > 300) throw ApiException.badRequest("records must list 1-300 entries");
    return db.tx(c -> {
      var s = managedSession(c, p, ctx);
      if (s.str("status").equals("CANCELLED")) throw ApiException.conflict("CANCELLED", "This session was cancelled");
      if (s.instant("starts_at").isAfter(Instant.now().plus(Duration.ofMinutes(15)))) throw ApiException.conflict("NOT_STARTED", "Attendance can be marked once the session has started");
      int saved = 0;
      for (JsonNode r : recs) {
        String st = r.path("status").asText(""); UUID stu = IdentityModule.parseUuid(r.path("studentId").asText(""));
        if (!ATTENDANCE.contains(st)) throw ApiException.badRequest("status must be PRESENT, ABSENT, LATE or EXCUSED");
        if (Db.one(c, "SELECT 1 FROM class_members WHERE class_id = ? AND student_id = ?", s.uuid("class_id"), stu).isEmpty()) throw ApiException.badRequest("A listed student is not in this class");
        saved += Db.update(c, "INSERT INTO attendance(session_id, student_id, status, note, marked_by) VALUES (?,?,?,?,?) ON CONFLICT (session_id, student_id) DO UPDATE SET status = EXCLUDED.status, note = EXCLUDED.note, marked_by = EXCLUDED.marked_by, marked_at = now()",
            s.uuid("id"), stu, st, r.path("note").asText(null), p.userId());
      }
      Db.audit(c, p.tenantId(), p.userId(), "attendance.mark", "SESSION", s.str("id"), Json.obj().put("records", saved));
      return Json.obj().put("saved", saved);
    });
  }

  private Object sessionAttendance(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STAFF);
    return db.tx(c -> {
      var s = managedSession(c, p, ctx); ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT u.id, u.display_name, a.status, a.note FROM class_members m JOIN users u ON u.id = m.student_id LEFT JOIN attendance a ON a.session_id = ? AND a.student_id = m.student_id WHERE m.class_id = ? ORDER BY u.display_name", s.uuid("id"), s.uuid("class_id")))
        arr.addObject().put("studentId", r.str("id")).put("student", r.str("display_name")).put("status", r.str("status") == null ? "NOT_MARKED" : r.str("status")).put("note", r.str("note"));
      return Json.obj().put("session", s.str("title")).set("students", arr);
    });
  }

  private ObjectNode attendanceSummary(Connection c, UUID student) throws Exception {
    Map<String, Integer> n = new TreeMap<>(); ArrayNode recs = Json.arr();
    for (var r : Db.query(c, "SELECT s.title, s.starts_at, a.status FROM attendance a JOIN class_sessions s ON s.id = a.session_id WHERE a.student_id = ? ORDER BY s.starts_at DESC LIMIT 100", student)) {
      n.merge(r.str("status"), 1, Integer::sum); recs.addObject().put("title", r.str("title")).put("startsAt", r.instant("starts_at").toString()).put("status", r.str("status"));
    }
    int total = n.values().stream().mapToInt(x -> x).sum(), counted = total - n.getOrDefault("EXCUSED", 0);
    ObjectNode out = Json.obj(); out.put("sessionsMarked", total); ObjectNode by = out.putObject("byStatus"); n.forEach(by::put);
    out.put("attendedPercent", counted < 5 ? null : Math.round(100.0 * (n.getOrDefault("PRESENT", 0) + n.getOrDefault("LATE", 0)) / counted) + "%");
    out.put("note", counted < 5 ? "A percentage is shown after 5 counted sessions. Excused absences are not counted against attendance." : "Present and late count as attended; excused sessions are left out.");
    out.set("records", recs);
    return out;
  }

  private Object myAttendance(Http.Ctx ctx) { Principal p = id.require(ctx).require(Role.STUDENT); return db.tx(c -> attendanceSummary(c, p.userId())); }

  private Object childAttendance(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.PARENT); UUID stu = IdentityModule.parseUuid(ctx.param("sid"));
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM parent_links WHERE parent_id = ? AND student_id = ? AND status = 'APPROVED' AND tenant_id = ?", p.userId(), stu, p.tenantId()).isEmpty()) throw ApiException.notFound("Child");
      if (!TeachingExtrasModule.shares(c, stu, "attendance")) throw new ApiException(403, "NOT_SHARED", "Your child has chosen not to share attendance.");
      return attendanceSummary(c, stu);
    });
  }

  // ------------------------------------------------------------------ parent-teacher meetings
  private ObjectNode meetingJson(Db.Row m) {
    return Json.obj().put("id", m.str("id")).put("topic", m.str("topic")).put("status", m.str("status")).put("proposedAt", m.get("proposed_at") == null ? null : m.instant("proposed_at").toString())
        .put("parent", m.str("parent_name")).put("teacher", m.str("teacher_name")).put("student", m.str("student_name"));
  }
  private static final String MEETING_SELECT = "SELECT m.*, pu.display_name AS parent_name, tu.display_name AS teacher_name, su.display_name AS student_name FROM meetings m JOIN users pu ON pu.id = m.parent_id JOIN users tu ON tu.id = m.teacher_id JOIN users su ON su.id = m.student_id WHERE ";

  private Object requestMeeting(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.PARENT); JsonNode b = ctx.body();
    UUID stu = IdentityModule.parseUuid(b.path("studentId").asText("")), tea = IdentityModule.parseUuid(b.path("teacherId").asText(""));
    String topic = b.path("topic").asText("").trim();
    if (topic.length() < 5 || topic.length() > 200) throw ApiException.badRequest("topic must be 5-200 characters");
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM parent_links WHERE parent_id = ? AND student_id = ? AND status = 'APPROVED' AND tenant_id = ?", p.userId(), stu, p.tenantId()).isEmpty()) throw ApiException.notFound("Child");
      if (Db.one(c, "SELECT 1 FROM class_teachers ct JOIN class_members m ON m.class_id = ct.class_id JOIN classes k ON k.id = ct.class_id WHERE ct.teacher_id = ? AND m.student_id = ? AND k.tenant_id = ?", tea, stu, p.tenantId()).isEmpty())
        throw ApiException.badRequest("That teacher does not teach your child's class");
      UUID mid = UUID.randomUUID();
      Db.update(c, "INSERT INTO meetings(id, tenant_id, parent_id, student_id, teacher_id, topic) VALUES (?,?,?,?,?,?)", mid, p.tenantId(), p.userId(), stu, tea, topic);
      ctx.status(201);
      return meetingJson(Db.one(c, MEETING_SELECT + "m.id = ?", mid).orElseThrow());
    });
  }

  private Object listMeetings(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      String col = p.has(Role.PARENT) ? "m.parent_id = ?" : p.has(Role.TEACHER) ? "m.teacher_id = ?" : p.has(Role.STUDENT) ? "m.student_id = ?" : p.has(Role.INSTITUTE_ADMIN) ? "m.tenant_id = ?" : null;
      if (col == null) throw ApiException.forbidden("Not available for your role");
      ArrayNode arr = Json.arr();
      for (var m : Db.query(c, MEETING_SELECT + col + " AND m.tenant_id = ? ORDER BY m.created_at DESC LIMIT 100", p.has(Role.INSTITUTE_ADMIN) && !p.has(Role.PARENT) && !p.has(Role.TEACHER) && !p.has(Role.STUDENT) ? p.tenantId() : p.userId(), p.tenantId())) arr.add(meetingJson(m));
      return Json.obj().set("meetings", arr);
    });
  }

  private Object meetingAction(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); String action = ctx.param("action");
    return db.tx(c -> {
      var m = Db.one(c, "SELECT * FROM meetings WHERE id = ? AND tenant_id = ? FOR UPDATE", IdentityModule.parseUuid(ctx.param("mid")), p.tenantId()).orElseThrow(() -> ApiException.notFound("Meeting"));
      boolean isParent = m.uuid("parent_id").equals(p.userId()), isTeacher = m.uuid("teacher_id").equals(p.userId());
      if (!isParent && !isTeacher) throw ApiException.notFound("Meeting");
      String st = m.str("status"), to; Instant at = null;
      switch (action) {
        case "propose" -> { if (!isTeacher || !(st.equals("REQUESTED") || st.equals("PROPOSED"))) throw ApiException.conflict("NOT_ALLOWED", "Only the teacher can propose a time for an open request");
          try { at = Instant.parse(ctx.body().path("proposedAt").asText()); } catch (Exception e) { throw ApiException.badRequest("proposedAt must be an ISO-8601 instant"); }
          if (!at.isAfter(Instant.now())) throw ApiException.badRequest("Propose a time in the future"); to = "PROPOSED"; }
        case "confirm" -> { if (!isParent || !st.equals("PROPOSED")) throw ApiException.conflict("NOT_ALLOWED", "Only the parent can confirm a proposed time"); to = "CONFIRMED"; }
        case "decline" -> { if (!(st.equals("REQUESTED") || st.equals("PROPOSED"))) throw ApiException.conflict("NOT_ALLOWED", "This meeting can no longer be declined"); to = "DECLINED"; }
        case "cancel" -> { if (!isParent || st.equals("COMPLETED") || st.equals("DECLINED") || st.equals("CANCELLED")) throw ApiException.conflict("NOT_ALLOWED", "Only the parent can cancel an open meeting"); to = "CANCELLED"; }
        case "complete" -> { if (!isTeacher || !st.equals("CONFIRMED") || m.instant("proposed_at").isAfter(Instant.now())) throw ApiException.conflict("NOT_ALLOWED", "A confirmed meeting can be completed after its time"); to = "COMPLETED"; }
        default -> throw ApiException.notFound("Action");
      }
      Db.update(c, "UPDATE meetings SET status = ?, proposed_at = COALESCE(?, proposed_at), updated_at = now() WHERE id = ?", to, at, m.uuid("id"));
      Db.audit(c, p.tenantId(), p.userId(), "meeting." + action, "MEETING", m.str("id"), Json.obj().put("to", to));
      return meetingJson(Db.one(c, MEETING_SELECT + "m.id = ?", m.uuid("id")).orElseThrow());
    });
  }
}
