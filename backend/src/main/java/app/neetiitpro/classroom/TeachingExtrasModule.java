package app.neetiitpro.classroom;

import app.neetiitpro.assessment.AssessmentModule;
import app.neetiitpro.assessment.AssignmentModule;
import app.neetiitpro.assessment.ScoringEngine;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.notify.Outbox;
import app.neetiitpro.platform.*;
import app.neetiitpro.practice.PracticeModule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.time.*;
import java.util.*;

/**
 * Teacher, parent and assessment additions: class groups, rubrics and rubric scores, concept heatmap, office hours,
 * class topic plan [TCH-01]; test accommodations, printable paper and OMR entry confirmed by the student [ASM-08];
 * dropped-question and accept-any-of key policies with re-scoring [ASM-09]; cohort statistics with a minimum group size [ASM-10];
 * student-controlled sharing and weekly summaries for parents [PAR-02].
 */
public final class TeachingExtrasModule {
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  public static final int COHORT_MIN_N = 10;
  private final Db db; private final IdentityModule id;
  public TeachingExtrasModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) {
    http.route("GET", "/api/v1/classes/{cid}/groups", this::groups);
    http.route("POST", "/api/v1/classes/{cid}/groups", this::createGroup);
    http.route("DELETE", "/api/v1/classes/{cid}/groups/{gid}", this::deleteGroup);
    http.route("GET", "/api/v1/teacher/rubrics", this::rubrics);
    http.route("POST", "/api/v1/teacher/rubrics", this::createRubric);
    http.route("POST", "/api/v1/classes/{cid}/rubric-scores", this::scoreRubric);
    http.route("GET", "/api/v1/classes/{cid}/rubric-scores", this::classRubricScores);
    http.route("GET", "/api/v1/me/rubric-scores", this::myRubricScores);
    http.route("GET", "/api/v1/classes/{cid}/heatmap", this::heatmap);
    http.route("GET", "/api/v1/classes/{cid}/office-hours", this::officeHours);
    http.route("POST", "/api/v1/classes/{cid}/office-hours", this::createOfficeHours);
    http.route("POST", "/api/v1/office-hours/{oid}/book", this::book);
    http.route("DELETE", "/api/v1/office-hours/{oid}/book", this::unbook);
    http.route("POST", "/api/v1/office-hours/{oid}/cancel", this::cancelOfficeHours);
    http.route("GET", "/api/v1/classes/{cid}/topic-plan", this::topicPlan);
    http.route("PUT", "/api/v1/classes/{cid}/topic-plan", this::putTopicPlan);
    http.route("GET", "/api/v1/me/topic-plan", this::myTopicPlan);
    http.route("GET", "/api/v1/teacher/assignments/{aid}/accommodations", this::accommodations);
    http.route("PUT", "/api/v1/teacher/assignments/{aid}/accommodations/{sid}", this::putAccommodation);
    http.route("GET", "/api/v1/teacher/assignments/{aid}/paper", this::paper);
    http.route("POST", "/api/v1/teacher/assignments/{aid}/omr", this::enterOmr);
    http.route("GET", "/api/v1/me/omr", this::myOmr);
    http.route("POST", "/api/v1/me/omr/{eid}/{decision}", this::decideOmr);
    http.route("POST", "/api/v1/teacher/tests/{tid}/key-policy", this::keyPolicy);
    http.route("GET", "/api/v1/teacher/assignments/{aid}/statistics", this::statistics);
    http.route("GET", "/api/v1/me/sharing", this::getSharing);
    http.route("PUT", "/api/v1/me/sharing", this::putSharing);
    http.route("GET", "/api/v1/parent/children/{sid}/weekly", this::weekly);
    http.route("POST", "/api/v1/admin/notifications/weekly-summaries", this::queueWeekly);
  }

  // ------------------------------------------------------------------ access helpers
  static Principal staff(IdentityModule id, Http.Ctx ctx) { return id.require(ctx).require(Role.TEACHER, Role.INSTITUTE_ADMIN); }
  static void manage(Connection c, Principal p, UUID cid) throws Exception { if (!AssignmentModule.mayManageClass(c, p, cid)) throw ApiException.notFound("Class"); }
  static boolean member(Connection c, UUID cid, UUID student) throws Exception { return Db.one(c, "SELECT 1 FROM class_members WHERE class_id = ? AND student_id = ?", cid, student).isPresent(); }
  static UUID cid(Http.Ctx ctx) { return IdentityModule.parseUuid(ctx.param("cid")); }
  static String text(JsonNode b, String k, int min, int max) { String v = b.path(k).asText("").trim(); if (v.length() < min || v.length() > max) throw ApiException.badRequest(k + ": " + min + "-" + max + " characters"); return v; }
  /** The assignment, if the caller may manage its class (institute-wide assignments: institute admins only). */
  static Db.Row assignment(Connection c, Principal p, UUID aid) throws Exception {
    var a = Db.one(c, "SELECT * FROM test_assignments WHERE id = ? AND tenant_id = ?", aid, p.tenantId()).orElseThrow(() -> ApiException.notFound("Assignment"));
    if (a.get("class_id") == null ? !p.has(Role.INSTITUTE_ADMIN) : !AssignmentModule.mayManageClass(c, p, a.uuid("class_id"))) throw ApiException.notFound("Assignment");
    return a;
  }
  static boolean assignedTo(Connection c, Db.Row a, UUID student) throws Exception {
    if (Db.one(c, "SELECT 1 FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'STUDENT' WHERE u.id = ? AND u.tenant_id = ?", student, a.uuid("tenant_id")).isEmpty()) return false;
    return a.get("class_id") == null || member(c, a.uuid("class_id"), student);
  }

  // ------------------------------------------------------------------ groups
  private Object groups(Http.Ctx ctx) {
    Principal p = staff(id, ctx); UUID cid = cid(ctx);
    return db.tx(c -> {
      manage(c, p, cid); ArrayNode arr = Json.arr();
      for (var g : Db.query(c, "SELECT * FROM class_groups WHERE class_id = ? ORDER BY name", cid)) {
        ObjectNode n = arr.addObject().put("id", g.str("id")).put("name", g.str("name")); ArrayNode m = n.putArray("students");
        for (var s : Db.query(c, "SELECT u.id, u.display_name FROM class_group_members gm JOIN users u ON u.id = gm.student_id WHERE gm.group_id = ? ORDER BY u.display_name", g.uuid("id")))
          m.addObject().put("id", s.str("id")).put("name", s.str("display_name"));
      }
      ObjectNode out = Json.obj(); out.set("groups", arr); return out;
    });
  }
  private Object createGroup(Http.Ctx ctx) throws Exception {
    Principal p = staff(id, ctx); UUID cid = cid(ctx); JsonNode b = ctx.body(); String name = text(b, "name", 1, 60);
    return db.tx(c -> {
      manage(c, p, cid);
      if (Db.one(c, "SELECT 1 FROM class_groups WHERE class_id = ? AND name = ?", cid, name).isPresent()) throw ApiException.conflict("NAME_TAKEN", "A group with that name exists");
      UUID gid = UUID.randomUUID(); Db.update(c, "INSERT INTO class_groups(id, class_id, name) VALUES (?,?,?)", gid, cid, name);
      for (JsonNode s : b.path("studentIds")) { UUID sid = IdentityModule.parseUuid(s.asText()); if (!member(c, cid, sid)) throw ApiException.badRequest("Every student must be in the class"); Db.update(c, "INSERT INTO class_group_members VALUES (?,?) ON CONFLICT DO NOTHING", gid, sid); }
      ctx.status(201); return Json.obj().put("id", gid.toString());
    });
  }
  private Object deleteGroup(Http.Ctx ctx) {
    Principal p = staff(id, ctx); UUID cid = cid(ctx), gid = IdentityModule.parseUuid(ctx.param("gid"));
    return db.tx(c -> { manage(c, p, cid);
      if (Db.one(c, "SELECT 1 FROM test_assignments WHERE group_id = ?", gid).isPresent()) throw ApiException.conflict("GROUP_IN_USE", "Work has been assigned to this group, so it is kept (deleting it would show that work to the whole class).");
      return Json.obj().put("deleted", Db.update(c, "DELETE FROM class_groups WHERE id = ? AND class_id = ?", gid, cid) == 1); });
  }

  // ------------------------------------------------------------------ rubrics
  private Object rubrics(Http.Ctx ctx) {
    Principal p = staff(id, ctx);
    return db.tx(c -> { ArrayNode arr = Json.arr(); for (var r : Db.query(c, "SELECT * FROM rubrics WHERE tenant_id = ? ORDER BY created_at DESC", p.tenantId()))
      arr.addObject().put("id", r.str("id")).put("title", r.str("title")).put("maxPoints", r.str("max_points")).set("criteria", r.json("criteria")); ObjectNode o = Json.obj(); o.set("rubrics", arr); return o; });
  }
  /** criteria: [{name, levels: [{label, points}]}]; 1-12 criteria with 2-6 levels each; points 0-100; names unique. */
  static BigDecimal validateRubric(JsonNode criteria) {
    if (!criteria.isArray() || criteria.isEmpty() || criteria.size() > 12) throw ApiException.badRequest("1-12 criteria");
    BigDecimal max = BigDecimal.ZERO; Set<String> names = new HashSet<>();
    for (JsonNode cr : criteria) {
      String n = cr.path("name").asText("").trim(); if (n.isEmpty() || n.length() > 80 || !names.add(n)) throw ApiException.badRequest("Each criterion needs a unique name (1-80 characters)");
      JsonNode lv = cr.path("levels"); if (!lv.isArray() || lv.size() < 2 || lv.size() > 6) throw ApiException.badRequest("Each criterion needs 2-6 levels");
      BigDecimal best = null; Set<String> labels = new HashSet<>();
      for (JsonNode l : lv) {
        if (l.path("label").asText("").isBlank() || !labels.add(l.get("label").asText())) throw ApiException.badRequest("Level labels must be present and unique within a criterion");
        BigDecimal pts; try { pts = new BigDecimal(l.path("points").asText("x")); } catch (NumberFormatException e) { throw ApiException.badRequest("points must be numbers"); }
        if (pts.signum() < 0 || pts.compareTo(BigDecimal.valueOf(100)) > 0) throw ApiException.badRequest("points: 0-100");
        best = best == null || pts.compareTo(best) > 0 ? pts : best;
      }
      max = max.add(best);
    }
    return max;
  }
  private Object createRubric(Http.Ctx ctx) throws Exception {
    Principal p = staff(id, ctx); JsonNode b = ctx.body(); String title = text(b, "title", 3, 120); BigDecimal max = validateRubric(b.path("criteria"));
    return db.tx(c -> { UUID rid = UUID.randomUUID();
      Db.update(c, "INSERT INTO rubrics(id, tenant_id, created_by, title, criteria, max_points) VALUES (?,?,?,?,?::jsonb,?)", rid, p.tenantId(), p.userId(), title, b.get("criteria"), max);
      ctx.status(201); return Json.obj().put("id", rid.toString()).put("maxPoints", max.toPlainString()); });
  }
  /** scores: {criterionName: levelLabel} covering every criterion; the total is computed by the server. */
  private Object scoreRubric(Http.Ctx ctx) throws Exception {
    Principal p = staff(id, ctx); UUID cid = cid(ctx); JsonNode b = ctx.body(); String work = text(b, "workTitle", 3, 120);
    String fb = b.hasNonNull("feedback") ? text(b, "feedback", 0, 4000) : null;
    return db.tx(c -> {
      manage(c, p, cid); UUID sid = IdentityModule.parseUuid(b.path("studentId").asText("")), rid = IdentityModule.parseUuid(b.path("rubricId").asText(""));
      if (!member(c, cid, sid)) throw ApiException.badRequest("That student is not in this class");
      var r = Db.one(c, "SELECT * FROM rubrics WHERE id = ? AND tenant_id = ?", rid, p.tenantId()).orElseThrow(() -> ApiException.notFound("Rubric"));
      BigDecimal total = BigDecimal.ZERO; ObjectNode chosen = Json.obj();
      for (JsonNode cr : r.json("criteria")) {
        String label = b.path("scores").path(cr.get("name").asText()).asText(null); if (label == null) throw ApiException.badRequest("Score every criterion: missing " + cr.get("name").asText());
        JsonNode lvl = null; for (JsonNode l : cr.get("levels")) if (l.get("label").asText().equals(label)) lvl = l;
        if (lvl == null) throw ApiException.badRequest("Unknown level '" + label + "' for " + cr.get("name").asText());
        total = total.add(new BigDecimal(lvl.get("points").asText())); chosen.put(cr.get("name").asText(), label);
      }
      UUID sc = UUID.randomUUID();
      Db.update(c, "INSERT INTO rubric_scores(id, rubric_id, class_id, student_id, work_title, scores, total, feedback, scored_by) VALUES (?,?,?,?,?,?::jsonb,?,?,?)", sc, rid, cid, sid, work, chosen, total, fb == null || fb.isEmpty() ? null : fb, p.userId());
      ctx.status(201); return Json.obj().put("id", sc.toString()).put("total", total.toPlainString()).put("maxPoints", r.str("max_points"));
    });
  }
  static ArrayNode rubricRows(Connection c, String where, Object... args) throws Exception {
    ArrayNode arr = Json.arr();
    for (var r : Db.query(c, "SELECT s.*, r.title AS rubric, r.max_points, u.display_name AS student, t.display_name AS teacher FROM rubric_scores s JOIN rubrics r ON r.id = s.rubric_id JOIN users u ON u.id = s.student_id JOIN users t ON t.id = s.scored_by WHERE " + where + " ORDER BY s.scored_at DESC LIMIT 500", args))
      arr.addObject().put("id", r.str("id")).put("rubric", r.str("rubric")).put("workTitle", r.str("work_title")).put("student", r.str("student")).put("total", r.str("total")).put("maxPoints", r.str("max_points"))
          .put("feedback", r.str("feedback")).put("scoredBy", r.str("teacher")).put("at", r.instant("scored_at").toString()).set("scores", r.json("scores"));
    return arr;
  }
  private Object classRubricScores(Http.Ctx ctx) { Principal p = staff(id, ctx); UUID cid = cid(ctx); return db.tx(c -> { manage(c, p, cid); ObjectNode o = Json.obj(); o.set("scores", rubricRows(c, "s.class_id = ?", cid)); return o; }); }
  private Object myRubricScores(Http.Ctx ctx) { Principal p = id.require(ctx).require(Role.STUDENT); return db.tx(c -> { ObjectNode o = Json.obj(); o.set("scores", rubricRows(c, "s.student_id = ?", p.userId())); return o; }); }

  // ------------------------------------------------------------------ concept heatmap
  /** Students x concepts accuracy over the last N days of practice (default 60). Cells with fewer than 3 answers are marked thin. */
  private Object heatmap(Http.Ctx ctx) {
    Principal p = staff(id, ctx); UUID cid = cid(ctx); int days;
    try { days = ctx.query("days") == null ? 60 : Integer.parseInt(ctx.query("days")); } catch (NumberFormatException e) { throw ApiException.badRequest("days must be a whole number (7-365)"); }
    if (days < 7 || days > 365) throw ApiException.badRequest("days: 7-365");
    return db.tx(c -> {
      manage(c, p, cid);
      List<Db.Row> rows = Db.query(c, """
          SELECT cm.student_id, u.display_name, ci.concept_code, count(*) AS n, count(*) FILTER (WHERE pr.is_correct) AS ok
          FROM class_members cm JOIN users u ON u.id = cm.student_id
          JOIN practice_responses pr ON pr.user_id = cm.student_id AND pr.created_at > now() - make_interval(days => ?)
          JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = pr.question_id
          WHERE cm.class_id = ? GROUP BY 1, 2, 3""", days, cid);
      TreeSet<String> concepts = new TreeSet<>(); Map<String, ObjectNode> students = new TreeMap<>(); Map<String, long[]> byConcept = new TreeMap<>();
      for (var m : Db.query(c, "SELECT u.id, u.display_name FROM class_members cm JOIN users u ON u.id = cm.student_id WHERE cm.class_id = ? ORDER BY u.display_name", cid))
        students.put(m.str("display_name") + "|" + m.str("id"), Json.obj().put("id", m.str("id")).put("name", m.str("display_name")));
      for (var r : rows) {
        long n = ((Number) r.get("n")).longValue(), ok = ((Number) r.get("ok")).longValue(); concepts.add(r.str("concept_code"));
        ObjectNode s = students.get(r.str("display_name") + "|" + r.str("student_id")); if (s == null) continue;
        s.with("cells").putObject(r.str("concept_code")).put("answers", n).put("accuracyPercent", Math.round(ok * 100.0 / n)).put("thin", n < 3);
        long[] agg = byConcept.computeIfAbsent(r.str("concept_code"), (k) -> new long[2]); agg[0] += n; agg[1] += ok;
      }
      ObjectNode out = Json.obj().put("days", days).put("note", "Practice accuracy per student and concept. Cells with fewer than 3 answers are thin evidence: do not act on them alone.");
      ArrayNode cs = out.putArray("concepts"); for (String k : concepts) { long[] a = byConcept.get(k); cs.addObject().put("code", k).put("answers", a[0]).put("accuracyPercent", Math.round(a[1] * 100.0 / a[0])); }
      ArrayNode ss = out.putArray("students"); students.values().forEach(ss::add); return out;
    });
  }

  // ------------------------------------------------------------------ office hours
  private Object officeHours(Http.Ctx ctx) {
    Principal p = id.require(ctx); UUID cid = cid(ctx);
    return db.tx(c -> {
      boolean staffView = AssignmentModule.mayManageClass(c, p, cid);
      if (!staffView && !(p.has(Role.STUDENT) && member(c, cid, p.userId()))) throw ApiException.notFound("Class");
      ArrayNode arr = Json.arr();
      for (var o : Db.query(c, "SELECT o.*, u.display_name AS teacher, (SELECT count(*) FROM office_hour_bookings b WHERE b.slot_id = o.id) AS booked FROM office_hours o JOIN users u ON u.id = o.teacher_id WHERE o.class_id = ? AND o.starts_at > now() - interval '1 day' ORDER BY o.starts_at", cid)) {
        ObjectNode n = arr.addObject().put("id", o.str("id")).put("teacher", o.str("teacher")).put("startsAt", o.instant("starts_at").toString()).put("minutes", o.integer("minutes")).put("capacity", o.integer("capacity"))
            .put("booked", ((Number) o.get("booked")).intValue()).put("place", o.str("place")).put("cancelled", o.bool("cancelled"));
        if (staffView) { ArrayNode b = n.putArray("bookings"); for (var x : Db.query(c, "SELECT u.display_name, b.topic FROM office_hour_bookings b JOIN users u ON u.id = b.student_id WHERE b.slot_id = ? ORDER BY b.booked_at", o.uuid("id"))) b.addObject().put("student", x.str("display_name")).put("topic", x.str("topic")); }
        else n.put("bookedByMe", Db.one(c, "SELECT 1 FROM office_hour_bookings WHERE slot_id = ? AND student_id = ?", o.uuid("id"), p.userId()).isPresent());
      }
      ObjectNode out = Json.obj(); out.set("slots", arr); return out;
    });
  }
  private Object createOfficeHours(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.TEACHER); UUID cid = cid(ctx); JsonNode b = ctx.body();
    Instant at; try { at = Instant.parse(b.path("startsAt").asText("")); } catch (DateTimeException e) { throw ApiException.badRequest("startsAt must be an ISO-8601 time"); }
    int mins = b.path("minutes").asInt(0), cap = b.path("capacity").asInt(0); String place = text(b, "place", 3, 300);
    if (mins < 10 || mins > 180 || cap < 1 || cap > 50) throw ApiException.badRequest("minutes 10-180 and capacity 1-50");
    if (at.isBefore(Instant.now())) throw ApiException.badRequest("Office hours must be in the future");
    if (place.toLowerCase(Locale.ROOT).startsWith("http") && !place.startsWith("https://")) throw ApiException.badRequest("Online links must be https");
    return db.tx(c -> { manage(c, p, cid); UUID oid = UUID.randomUUID();
      Db.update(c, "INSERT INTO office_hours(id, class_id, teacher_id, starts_at, minutes, capacity, place) VALUES (?,?,?,?,?,?,?)", oid, cid, p.userId(), at, mins, cap, place);
      ctx.status(201); return Json.obj().put("id", oid.toString()); });
  }
  private Object book(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT); UUID oid = IdentityModule.parseUuid(ctx.param("oid")); JsonNode b = ctx.body(); String topic = b.hasNonNull("topic") ? text(b, "topic", 0, 300) : null;
    return db.tx(c -> {
      var o = Db.one(c, "SELECT * FROM office_hours WHERE id = ? FOR UPDATE", oid).orElseThrow(() -> ApiException.notFound("Office hours"));
      if (!member(c, o.uuid("class_id"), p.userId())) throw ApiException.notFound("Office hours");
      if (o.bool("cancelled") || o.instant("starts_at").isBefore(Instant.now())) throw ApiException.conflict("NOT_BOOKABLE", "These office hours are cancelled or already started");
      if (Db.one(c, "SELECT 1 FROM office_hour_bookings WHERE slot_id = ? AND student_id = ?", oid, p.userId()).isPresent()) return Json.obj().put("booked", true);
      if (LaunchCount.n(c, "SELECT count(*) AS n FROM office_hour_bookings WHERE slot_id = ?", oid) >= o.integer("capacity")) throw ApiException.conflict("FULL", "These office hours are full");
      Db.update(c, "INSERT INTO office_hour_bookings(slot_id, student_id, topic) VALUES (?,?,?)", oid, p.userId(), topic == null || topic.isEmpty() ? null : topic);
      return Json.obj().put("booked", true);
    });
  }
  private Object unbook(Http.Ctx ctx) { Principal p = id.require(ctx).require(Role.STUDENT); UUID oid = IdentityModule.parseUuid(ctx.param("oid"));
    return db.tx(c -> Json.obj().put("cancelled", Db.update(c, "DELETE FROM office_hour_bookings WHERE slot_id = ? AND student_id = ?", oid, p.userId()) == 1)); }
  private Object cancelOfficeHours(Http.Ctx ctx) {
    Principal p = staff(id, ctx); UUID oid = IdentityModule.parseUuid(ctx.param("oid"));
    return db.tx(c -> {
      var o = Db.one(c, "SELECT * FROM office_hours WHERE id = ?", oid).orElseThrow(() -> ApiException.notFound("Office hours")); manage(c, p, o.uuid("class_id"));
      Db.update(c, "UPDATE office_hours SET cancelled = true WHERE id = ?", oid); int told = 0;
      for (var b : Db.query(c, "SELECT student_id FROM office_hour_bookings WHERE slot_id = ?", oid))
        told += Outbox.enqueue(c, p.tenantId(), b.uuid("student_id"), "OFFICE_HOURS", "Office hours cancelled", "The office hours on " + o.instant("starts_at").atZone(IST).toLocalDate() + " were cancelled by your teacher.", Instant.now(), "OH-CANCEL:" + oid, "PUSH");
      return Json.obj().put("cancelled", true).put("studentsNotified", told);
    });
  }

  // ------------------------------------------------------------------ class topic plan (curriculum planner)
  static ArrayNode plan(Connection c, UUID cid) throws Exception {
    ArrayNode arr = Json.arr();
    for (var r : Db.query(c, "SELECT t.*, co.title FROM class_topic_plan t JOIN concepts co ON co.code = t.concept_code WHERE class_id = ? ORDER BY week_start, concept_code", cid))
      arr.addObject().put("weekStart", r.get("week_start").toString()).put("conceptCode", r.str("concept_code")).put("conceptTitle", r.str("title")).put("note", r.str("note"));
    return arr;
  }
  private Object topicPlan(Http.Ctx ctx) { Principal p = staff(id, ctx); UUID cid = cid(ctx); return db.tx(c -> { manage(c, p, cid); ObjectNode o = Json.obj(); o.set("weeks", plan(c, cid)); return o; }); }
  /** Replaces one week's topics. weekStart is moved to its Monday. */
  private Object putTopicPlan(Http.Ctx ctx) throws Exception {
    Principal p = staff(id, ctx); UUID cid = cid(ctx); JsonNode b = ctx.body();
    LocalDate wk; try { wk = LocalDate.parse(b.path("weekStart").asText("")).with(DayOfWeek.MONDAY); } catch (DateTimeException e) { throw ApiException.badRequest("weekStart must be YYYY-MM-DD"); }
    String note = b.hasNonNull("note") ? text(b, "note", 0, 500) : null;
    if (!b.path("concepts").isArray() || b.get("concepts").size() > 30) throw ApiException.badRequest("concepts: up to 30 codes");
    return db.tx(c -> {
      manage(c, p, cid); Db.update(c, "DELETE FROM class_topic_plan WHERE class_id = ? AND week_start = ?", cid, java.sql.Date.valueOf(wk));
      for (JsonNode k : b.get("concepts")) {
        if (Db.one(c, "SELECT 1 FROM concepts WHERE code = ?", k.asText()).isEmpty()) throw ApiException.badRequest("Unknown concept " + k.asText());
        Db.update(c, "INSERT INTO class_topic_plan(class_id, week_start, concept_code, note, created_by) VALUES (?,?,?,?,?)", cid, java.sql.Date.valueOf(wk), k.asText(), note == null || note.isEmpty() ? null : note, p.userId());
      }
      ObjectNode o = Json.obj(); o.set("weeks", plan(c, cid)); return o;
    });
  }
  private Object myTopicPlan(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> { ArrayNode arr = Json.arr();
      for (var cl : Db.query(c, "SELECT c.id, c.name FROM classes c JOIN class_members m ON m.class_id = c.id WHERE m.student_id = ? AND NOT c.archived ORDER BY c.name", p.userId()))
        arr.addObject().put("classId", cl.str("id")).put("className", cl.str("name")).set("weeks", plan(c, cl.uuid("id")));
      ObjectNode o = Json.obj(); o.set("classes", arr); return o; });
  }

  // ------------------------------------------------------------------ accommodations
  private Object accommodations(Http.Ctx ctx) {
    Principal p = staff(id, ctx); UUID aid = IdentityModule.parseUuid(ctx.param("aid"));
    return db.tx(c -> { assignment(c, p, aid); ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT a.*, u.display_name FROM assignment_accommodations a JOIN users u ON u.id = a.student_id WHERE assignment_id = ? ORDER BY u.display_name", aid))
        arr.addObject().put("studentId", r.str("student_id")).put("student", r.str("display_name")).put("extraTimePercent", r.integer("extra_time_percent")).put("note", r.str("note"));
      ObjectNode o = Json.obj(); o.set("accommodations", arr); return o; });
  }
  private Object putAccommodation(Http.Ctx ctx) throws Exception {
    Principal p = staff(id, ctx); UUID aid = IdentityModule.parseUuid(ctx.param("aid")), sid = IdentityModule.parseUuid(ctx.param("sid")); JsonNode b = ctx.body();
    int pct = b.path("extraTimePercent").asInt(-1); String note = text(b, "note", 5, 300);
    if (pct < 0 || pct > 100) throw ApiException.badRequest("extraTimePercent: 0-100");
    return db.tx(c -> {
      var a = assignment(c, p, aid); if (!assignedTo(c, a, sid)) throw ApiException.badRequest("That student is not assigned this test");
      if (Db.one(c, "SELECT 1 FROM test_attempts WHERE assignment_id = ? AND user_id = ?", aid, sid).isPresent()) throw ApiException.conflict("ALREADY_STARTED", "The student has already started; accommodations apply at the start");
      if (pct == 0) Db.update(c, "DELETE FROM assignment_accommodations WHERE assignment_id = ? AND student_id = ?", aid, sid);
      else Db.update(c, "INSERT INTO assignment_accommodations(assignment_id, student_id, extra_time_percent, note, granted_by) VALUES (?,?,?,?,?) ON CONFLICT (assignment_id, student_id) DO UPDATE SET extra_time_percent = EXCLUDED.extra_time_percent, note = EXCLUDED.note, granted_by = EXCLUDED.granted_by, granted_at = now()", aid, sid, pct, note, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "assignment.accommodation", "ASSIGNMENT", aid.toString(), Json.obj().put("student", sid.toString()).put("extraTimePercent", pct));
      return Json.obj().put("extraTimePercent", pct);
    });
  }

  // ------------------------------------------------------------------ printable paper and OMR entry
  /** The question paper for printing: stems and options in order, never keys or solutions. */
  private Object paper(Http.Ctx ctx) {
    Principal p = staff(id, ctx); UUID aid = IdentityModule.parseUuid(ctx.param("aid"));
    return db.tx(c -> {
      var a = assignment(c, p, aid); var t = Db.one(c, "SELECT * FROM tests WHERE id = ?", a.str("test_id")).orElseThrow();
      ObjectNode out = Json.obj().put("title", t.str("title")).put("label", t.str("label")).put("durationMinutes", t.integer("duration_sec") / 60);
      ArrayNode qs = out.putArray("questions"); int pos = 0;
      for (JsonNode q : t.json("question_ids")) {
        var row = Db.one(c, "SELECT qv.* " + PracticeModule.VISIBLE_QUESTIONS + " AND qv.question_id = ?", p.tenantId(), true, q.asText()).orElseThrow(() -> new ApiException(409, "TEST_UNAVAILABLE", "This test references unavailable content."));
        ObjectNode cq = PracticeModule.clientQuestion(row); cq.remove("hintCount"); cq.put("position", ++pos); qs.add(cq);
      }
      return out.put("instructions", "Mark one answer per question unless it says 'one or more'. For numeric answers write the number clearly. Your teacher types your answers in; you confirm them in the app before they count.");
    });
  }
  private Object enterOmr(Http.Ctx ctx) throws Exception {
    Principal p = staff(id, ctx); UUID aid = IdentityModule.parseUuid(ctx.param("aid")); JsonNode b = ctx.body();
    return db.tx(c -> {
      var a = assignment(c, p, aid); UUID sid = IdentityModule.parseUuid(b.path("studentId").asText(""));
      if (!assignedTo(c, a, sid)) throw ApiException.badRequest("That student is not assigned this test");
      if (Db.one(c, "SELECT 1 FROM test_attempts WHERE assignment_id = ? AND user_id = ?", aid, sid).isPresent()) throw ApiException.conflict("ALREADY_ATTEMPTED", "The student already has an attempt for this assignment");
      var t = Db.one(c, "SELECT * FROM tests WHERE id = ?", a.str("test_id")).orElseThrow(); Set<String> qids = new HashSet<>(); t.json("question_ids").forEach((x) -> qids.add(x.asText()));
      JsonNode ans = b.path("answers"); if (!ans.isObject()) throw ApiException.badRequest("answers: {questionId: answer}");
      for (var it = ans.fieldNames(); it.hasNext(); ) {
        String qid = it.next(); if (!qids.contains(qid)) throw ApiException.badRequest("Question " + qid + " is not in this test");
        var q = Db.one(c, "SELECT qv.qtype, qv.options " + PracticeModule.VISIBLE_QUESTIONS + " AND qv.question_id = ?", p.tenantId(), true, qid).orElseThrow();
        Set<String> ids = new HashSet<>(); JsonNode o = q.json("options"); if (o != null) o.forEach((x) -> ids.add(x.path("id").asText()));
        try { ScoringEngine.validateShape(q.str("qtype"), ids, ans.get(qid)); } catch (RuntimeException e) { throw ApiException.badRequest(qid + ": " + e.getMessage()); }
      }
      UUID eid = UUID.randomUUID();
      Db.update(c, "INSERT INTO omr_entries(id, assignment_id, student_id, entered_by, answers) VALUES (?,?,?,?,?::jsonb) ON CONFLICT (assignment_id, student_id) DO UPDATE SET answers = EXCLUDED.answers, entered_by = EXCLUDED.entered_by, status = 'PENDING_STUDENT', student_note = NULL, created_at = now(), decided_at = NULL",
          eid, aid, sid, p.userId(), ans);
      Db.audit(c, p.tenantId(), p.userId(), "assignment.omr_entered", "ASSIGNMENT", aid.toString(), Json.obj().put("student", sid.toString()).put("answered", ans.size()));
      Outbox.enqueue(c, p.tenantId(), sid, "TEST_WINDOW", "Check your paper answers", "Your teacher entered your paper answers for " + t.str("title") + ". Check and confirm them in the app.", Instant.now(), "OMR:" + aid, "PUSH");
      ctx.status(201); return Json.obj().put("status", "PENDING_STUDENT").put("note", "Nothing is scored until the student confirms these answers.");
    });
  }
  private Object myOmr(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> { ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT o.*, t.title, u.display_name AS teacher FROM omr_entries o JOIN test_assignments a ON a.id = o.assignment_id JOIN tests t ON t.id = a.test_id JOIN users u ON u.id = o.entered_by WHERE o.student_id = ? ORDER BY o.created_at DESC", p.userId()))
        arr.addObject().put("id", r.str("id")).put("test", r.str("title")).put("enteredBy", r.str("teacher")).put("status", r.str("status")).put("attemptId", r.str("attempt_id")).set("answers", r.json("answers"));
      ObjectNode o = Json.obj(); o.set("entries", arr); return o; });
  }
  /** CONFIRM creates a submitted attempt from the paper answers and scores it exactly like an online attempt; DISPUTE sends it back with a note. */
  private Object decideOmr(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT); UUID eid = IdentityModule.parseUuid(ctx.param("eid")); String decision = ctx.param("decision"); JsonNode b = ctx.body();
    if (!decision.equals("confirm") && !decision.equals("dispute")) throw ApiException.notFound("Route");
    return db.tx(c -> {
      var e = Db.one(c, "SELECT * FROM omr_entries WHERE id = ? AND student_id = ? FOR UPDATE", eid, p.userId()).orElseThrow(() -> ApiException.notFound("Entry"));
      if (!e.str("status").equals("PENDING_STUDENT")) throw ApiException.conflict("ALREADY_DECIDED", "Already " + e.str("status").toLowerCase(Locale.ROOT));
      if (decision.equals("dispute")) {
        String note = text(b, "note", 5, 500);
        Db.update(c, "UPDATE omr_entries SET status = 'DISPUTED', student_note = ?, decided_at = now() WHERE id = ?", note, eid);
        return Json.obj().put("status", "DISPUTED");
      }
      var a = Db.one(c, "SELECT * FROM test_assignments WHERE id = ?", e.uuid("assignment_id")).orElseThrow(); var t = Db.one(c, "SELECT * FROM tests WHERE id = ?", a.str("test_id")).orElseThrow();
      if (Db.one(c, "SELECT 1 FROM test_attempts WHERE assignment_id = ? AND user_id = ?", a.uuid("id"), p.userId()).isPresent()) throw ApiException.conflict("ALREADY_ATTEMPTED", "You already have an attempt for this test");
      UUID att = UUID.randomUUID(); JsonNode scheme = t.json("scheme"); Instant started = e.instant("created_at");
      Db.update(c, "INSERT INTO test_attempts(id, tenant_id, user_id, test_id, status, started_at, deadline_at, scheme_snapshot, scheme_sha256, assignment_id) VALUES (?,?,?,?,'IN_PROGRESS',?,?,?::jsonb,?,?)",
          att, p.tenantId(), p.userId(), t.str("id"), started, Instant.now().plusSeconds(60), scheme, Migrator.sha256(Json.write(scheme)), a.uuid("id"));
      int pos = 0;
      for (JsonNode qid : t.json("question_ids")) {
        var q = Db.one(c, "SELECT qv.question_id, qv.version " + PracticeModule.VISIBLE_QUESTIONS + " AND qv.question_id = ?", p.tenantId(), true, qid.asText()).orElseThrow(() -> new ApiException(409, "TEST_UNAVAILABLE", "This test references unavailable content."));
        Db.update(c, "INSERT INTO attempt_items(attempt_id, position, question_id, question_version) VALUES (?,?,?,?)", att, ++pos, q.str("question_id"), q.integer("version"));
        JsonNode ans = e.json("answers").get(qid.asText());
        if (ans != null) Db.update(c, "INSERT INTO attempt_responses(attempt_id, question_id, answer) VALUES (?,?,?::jsonb)", att, qid.asText(), ans);
      }
      Db.update(c, "INSERT INTO attempt_events(attempt_id, event_type, payload) VALUES (?,'STARTED',?::jsonb)", att, Json.obj().put("source", "PAPER_OMR").put("entryId", eid.toString()));
      AssessmentModule.finalizeAttempt(c, Db.one(c, "SELECT * FROM test_attempts WHERE id = ?", att).orElseThrow(), "SUBMITTED");
      Db.update(c, "UPDATE omr_entries SET status = 'CONFIRMED', attempt_id = ?, decided_at = now() WHERE id = ?", att, eid);
      return Json.obj().put("status", "CONFIRMED").put("attemptId", att.toString());
    });
  }

  // ------------------------------------------------------------------ key policies (dropped questions, multiple correct keys)
  private Object keyPolicy(Http.Ctx ctx) throws Exception {
    Principal p = staff(id, ctx); JsonNode b = ctx.body(); String tid = ctx.param("tid"), qid = b.path("questionId").asText(""), policy = b.path("policy").asText(""), reason = b.path("reason").asText("").trim();
    boolean dry = b.path("dryRun").asBoolean(false);
    if (!policy.matches("DROP_AWARD_ALL|DROP_EXCLUDE|ACCEPT_ANY_OF|NONE")) throw ApiException.badRequest("policy must be DROP_AWARD_ALL, DROP_EXCLUDE, ACCEPT_ANY_OF or NONE");
    if (reason.length() < 10) throw ApiException.badRequest("Give a reason of at least 10 characters; students will see it");
    return db.tx(c -> {
      // Only the institute's own tests: a policy on a shared platform test would change other institutes' marks.
      // Keys of platform tests are corrected through the content regrade workflow instead.
      var t = Db.one(c, "SELECT * FROM tests WHERE id = ? AND tenant_id = ?", tid, p.tenantId()).orElseThrow(() -> ApiException.notFound("Test"));
      if (!p.has(Role.INSTITUTE_ADMIN) && Db.one(c, "SELECT 1 FROM test_assignments a WHERE a.test_id = ? AND a.class_id IN (SELECT class_id FROM class_teachers WHERE teacher_id = ?)", tid, p.userId()).isEmpty())
        throw ApiException.notFound("Test");
      boolean inTest = false; for (JsonNode q : t.json("question_ids")) inTest |= q.asText().equals(qid);
      if (!inTest) throw ApiException.badRequest("That question is not part of this test");
      JsonNode extra = null;
      if (policy.equals("ACCEPT_ANY_OF")) {
        extra = b.path("extraKeys"); if (!extra.isArray() || extra.isEmpty() || extra.size() > 5) throw ApiException.badRequest("extraKeys: 1-5 alternative keys");
        String qtype = Db.one(c, "SELECT qv.qtype FROM question_versions qv JOIN content_items ci ON ci.item_id = qv.question_id AND qv.version = ci.published_version WHERE qv.question_id = ?", qid).orElseThrow().str("qtype");
        for (JsonNode k : extra) try { ScoringEngine.Key.fromJson(qtype, k); } catch (RuntimeException e) { throw ApiException.badRequest("Invalid alternative key: " + e.getMessage()); }
      }
      java.sql.Savepoint sp = dry ? c.setSavepoint() : null;
      Db.update(c, "DELETE FROM question_key_policies WHERE test_id = ? AND question_id = ?", tid, qid);
      if (!policy.equals("NONE")) Db.update(c, "INSERT INTO question_key_policies(test_id, question_id, policy, extra_keys, reason, actor_id) VALUES (?,?,?,?::jsonb,?,?)", tid, qid, policy, extra, reason, p.userId());
      ArrayNode changes = Json.arr(); int up = 0, down = 0, same = 0;
      for (var a : Db.query(c, "SELECT * FROM test_attempts WHERE test_id = ? AND tenant_id = ? AND status <> 'IN_PROGRESS' ORDER BY id", tid, p.tenantId())) {
        var sc = AssessmentModule.scoreAttempt(c, a); BigDecimal old = a.get("score") == null ? BigDecimal.ZERO : new BigDecimal(a.str("score"));
        int cmp = sc.total().compareTo(old); if (cmp > 0) up++; else if (cmp < 0) down++; else same++;
        changes.addObject().put("attemptId", a.str("id")).put("oldScore", old.toPlainString()).put("newScore", sc.total().toPlainString());
        if (dry) continue;
        // always store the re-scored result: even when the marks stay the same, the student must see the policy and its reason on the question
        Db.update(c, "UPDATE test_attempts SET score = ?, max_score = ?, result = ?::jsonb, row_version = row_version + 1 WHERE id = ?", sc.total(), sc.max(), sc.result(), a.uuid("id"));
        boolean marksChanged = cmp != 0 || sc.max().compareTo(a.get("max_score") == null ? BigDecimal.ZERO : new BigDecimal(a.str("max_score"))) != 0;
        if (!marksChanged) continue;
        int v = Db.one(c, "SELECT question_version FROM attempt_items WHERE attempt_id = ? AND question_id = ?", a.uuid("id"), qid).map((r) -> r.integer("question_version")).orElse(0);
        if (v > 0) Db.update(c, "INSERT INTO attempt_regrades(attempt_id, question_id, from_version, to_version, old_score, new_score, reason, actor_id) VALUES (?,?,?,?,?,?,?,?)", a.uuid("id"), qid, v, v, old, sc.total(), "Key policy " + policy + ": " + reason, p.userId());
        Db.update(c, "INSERT INTO attempt_events(attempt_id, event_type, payload) VALUES (?, 'REGRADED', ?::jsonb)", a.uuid("id"), Json.obj().put("question", qid).put("policy", policy).put("old", old.toPlainString()).put("new", sc.total().toPlainString()));
      }
      if (dry) c.rollback(sp); else Db.audit(c, p.tenantId(), p.userId(), "test.key_policy", "TEST", tid, Json.obj().put("question", qid).put("policy", policy).put("reason", reason));
      ObjectNode out = Json.obj().put("dryRun", dry).put("policy", policy).put("attemptsAffected", changes.size()).put("scoresUp", up).put("scoresDown", down).put("scoresUnchanged", same); out.set("changes", changes);
      return out.put("note", dry ? "Dry run: nothing was changed." : "Done. Every attempt of this test in your institute was re-scored; students see the policy and your reason on the question.");
    });
  }

  // ------------------------------------------------------------------ cohort statistics
  /** Descriptive statistics for one assignment, only for a real group of at least COHORT_MIN_N submitted attempts. No ranks or percentiles of individuals. */
  private Object statistics(Http.Ctx ctx) {
    Principal p = staff(id, ctx); UUID aid = IdentityModule.parseUuid(ctx.param("aid"));
    return db.tx(c -> {
      assignment(c, p, aid);
      List<Db.Row> at = Db.query(c, "SELECT score, max_score, result FROM test_attempts WHERE assignment_id = ? AND status <> 'IN_PROGRESS' AND score IS NOT NULL", aid);
      ObjectNode out = Json.obj().put("n", at.size()).put("minimumN", COHORT_MIN_N)
          .put("methodology", "Raw marks of submitted attempts for this assignment only. Mean, median, standard deviation (population) and quartiles; 10-bin histogram of the percentage of maximum marks. Item facility = share of attempts scoring full marks on the item; discrimination = facility in the top 27% minus the bottom 27% by total. No individual ranks or percentiles are produced, and nothing here predicts an exam result.");
      if (at.size() < COHORT_MIN_N) return out.put("withheld", "Statistics appear once at least " + COHORT_MIN_N + " students have submitted (" + at.size() + " so far): smaller groups give misleading numbers and can identify individuals.");
      double[] pct = new double[at.size()]; double maxScore = 0;
      for (int i = 0; i < at.size(); i++) { double mx = new BigDecimal(at.get(i).str("max_score")).doubleValue(); maxScore = Math.max(maxScore, mx); pct[i] = mx == 0 ? 0 : new BigDecimal(at.get(i).str("score")).doubleValue() * 100 / mx; }
      double[] raw = at.stream().mapToDouble((r) -> new BigDecimal(r.str("score")).doubleValue()).toArray(); double[] sorted = raw.clone(); Arrays.sort(sorted);
      double mean = Arrays.stream(raw).average().orElse(0), sd = Math.sqrt(Arrays.stream(raw).map((x) -> (x - mean) * (x - mean)).average().orElse(0));
      out.put("mean", round(mean)).put("median", round(quantile(sorted, 0.5))).put("sd", round(sd)).put("q1", round(quantile(sorted, 0.25))).put("q3", round(quantile(sorted, 0.75))).put("min", sorted[0]).put("max", sorted[sorted.length - 1]).put("maxPossible", maxScore);
      int[] bins = new int[10]; for (double v : pct) bins[Math.max(0, Math.min(9, (int) Math.floor(v / 10)))]++;
      ArrayNode hist = out.putArray("histogram"); for (int i = 0; i < 10; i++) hist.addObject().put("fromPercent", i * 10).put("toPercent", i * 10 + 10).put("count", bins[i]);
      // item analysis
      Integer[] order = new Integer[at.size()]; for (int i = 0; i < order.length; i++) order[i] = i; Arrays.sort(order, Comparator.comparingDouble((Integer i) -> raw[i]));
      int k = Math.max(1, (int) Math.round(at.size() * 0.27)); Set<Integer> low = new HashSet<>(Arrays.asList(order).subList(0, k)), high = new HashSet<>(Arrays.asList(order).subList(order.length - k, order.length));
      Map<String, int[]> items = new TreeMap<>();
      for (int i = 0; i < at.size(); i++) for (JsonNode it : at.get(i).json("result").path("items")) {
        boolean full = it.path("max").asDouble(0) > 0 && it.path("marks").asDouble(0) >= it.path("max").asDouble(0);
        int[] s = items.computeIfAbsent(it.path("questionId").asText(), (q) -> new int[3]); if (full) { s[0]++; if (high.contains(i)) s[1]++; if (low.contains(i)) s[2]++; }
      }
      ArrayNode ia = out.putArray("items"); for (var en : items.entrySet())
        ia.addObject().put("questionId", en.getKey()).put("facility", round((double) en.getValue()[0] / at.size())).put("discrimination", round((double) en.getValue()[1] / k - (double) en.getValue()[2] / k));
      return out;
    });
  }
  static double quantile(double[] s, double q) { double pos = (s.length - 1) * q; int lo = (int) Math.floor(pos), hi = (int) Math.ceil(pos); return s[lo] + (s[hi] - s[lo]) * (pos - lo); }
  static double round(double v) { return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue(); }

  // ------------------------------------------------------------------ sharing settings and weekly summaries
  public static boolean shares(Connection c, UUID student, String what) throws Exception {
    var s = Db.one(c, "SELECT * FROM sharing_settings WHERE student_id = ?", student);
    return switch (what) { case "progress" -> s.map((r) -> r.bool("share_progress")).orElse(true); case "tests" -> s.map((r) -> r.bool("share_tests")).orElse(true);
      case "attendance" -> s.map((r) -> r.bool("share_attendance")).orElse(true); case "study_time" -> s.map((r) -> r.bool("share_study_time")).orElse(false); default -> false; };
  }
  private Object getSharing(Http.Ctx ctx) { Principal p = id.require(ctx).require(Role.STUDENT); return db.tx(c -> sharingJson(c, p.userId())); }
  static ObjectNode sharingJson(Connection c, UUID s) throws Exception {
    return Json.obj().put("progress", shares(c, s, "progress")).put("tests", shares(c, s, "tests")).put("attendance", shares(c, s, "attendance")).put("studyTime", shares(c, s, "study_time"))
        .put("note", "Approved parents see only what you share here. They never see your private notes, highlights or individual answers.");
  }
  private Object putSharing(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT); JsonNode b = ctx.body();
    for (String k : new String[] {"progress", "tests", "attendance", "studyTime"}) if (!b.path(k).isBoolean()) throw ApiException.badRequest(k + " must be true or false");
    return db.tx(c -> {
      Db.update(c, "INSERT INTO sharing_settings(student_id, share_progress, share_tests, share_attendance, share_study_time) VALUES (?,?,?,?,?) ON CONFLICT (student_id) DO UPDATE SET share_progress = EXCLUDED.share_progress, share_tests = EXCLUDED.share_tests, share_attendance = EXCLUDED.share_attendance, share_study_time = EXCLUDED.share_study_time, updated_at = now()",
          p.userId(), b.get("progress").asBoolean(), b.get("tests").asBoolean(), b.get("attendance").asBoolean(), b.get("studyTime").asBoolean());
      return sharingJson(c, p.userId());
    });
  }
  /** Last 7 days for one approved-link child, limited to what the child shares. */
  public static ObjectNode weeklySummary(Connection c, UUID s) throws Exception {
    Instant since = Instant.now().minus(Duration.ofDays(7)); ObjectNode out = Json.obj().put("from", LocalDate.now(IST).minusDays(7).toString()).put("to", LocalDate.now(IST).toString());
    out.put("name", Db.one(c, "SELECT display_name FROM users WHERE id = ?", s).orElseThrow().str("display_name"));
    ArrayNode hidden = out.putArray("notShared");
    if (shares(c, s, "progress")) {
      var pr = Db.one(c, "SELECT count(*) AS n, count(*) FILTER (WHERE is_correct) AS ok FROM practice_responses WHERE user_id = ? AND created_at >= ?", s, since).orElseThrow();
      long n = ((Number) pr.get("n")).longValue(), ok = ((Number) pr.get("ok")).longValue();
      out.putObject("practice").put("answered", n).put("correct", ok).put("accuracyPercent", n == 0 ? null : Math.round(ok * 100.0 / n));
      out.put("lessonsRead", LaunchCount.n(c, "SELECT count(*) AS n FROM lesson_progress WHERE user_id = ? AND status IN ('READ','RECALL_CHECKED') AND updated_at >= ?", s, since));
    } else hidden.add("progress");
    if (shares(c, s, "tests")) { ArrayNode t = out.putArray("tests");
      for (var r : Db.query(c, "SELECT t.title, a.score, a.max_score, a.submitted_at FROM test_attempts a JOIN tests t ON t.id = a.test_id WHERE a.user_id = ? AND a.status <> 'IN_PROGRESS' AND a.submitted_at >= ? ORDER BY a.submitted_at", s, since))
        t.addObject().put("title", r.str("title")).put("score", r.str("score")).put("max", r.str("max_score")); } else hidden.add("tests");
    if (shares(c, s, "attendance")) {
      var at = Db.one(c, "SELECT count(*) AS n, count(*) FILTER (WHERE a.status IN ('PRESENT','LATE')) AS present FROM attendance a JOIN class_sessions cs ON cs.id = a.session_id WHERE a.student_id = ? AND cs.starts_at >= ?", s, since).orElseThrow();
      out.putObject("attendance").put("sessions", ((Number) at.get("n")).longValue()).put("present", ((Number) at.get("present")).longValue());
    } else hidden.add("attendance");
    if (shares(c, s, "study_time")) out.put("focusMinutes", LaunchCount.n(c, "SELECT coalesce(sum(focus_minutes), 0) AS n FROM study_sessions WHERE user_id = ? AND started_at >= ?", s, since)); else hidden.add("studyTime");
    return out.put("note", "A factual summary of the week. It is not a grade or a prediction.");
  }
  private Object weekly(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.PARENT); UUID sid = IdentityModule.parseUuid(ctx.param("sid"));
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM parent_links WHERE parent_id = ? AND student_id = ? AND status = 'APPROVED' AND tenant_id = ?", p.userId(), sid, p.tenantId()).isEmpty()) throw ApiException.notFound("Child");
      return weeklySummary(c, sid);
    });
  }
  /** Queues one WEEKLY_SUMMARY notification per approved parent link (deduplicated per ISO week). The parent's preference is checked at delivery. */
  private Object queueWeekly(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN);
    return db.tx(c -> Json.obj().put("queued", queueWeeklyFor(c, p.tenantId())).put("week", isoWeek()));
  }
  static String isoWeek() { LocalDate d = LocalDate.now(IST); return d.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR); }
  /** One summary per approved parent link of the institute; at most once per ISO week (dedupe key). Used by the admin button and the scheduler. */
  public static int queueWeeklyFor(Connection c, UUID tenant) throws Exception {
    String wk = isoWeek(); int n = 0;
    {
      for (var l : Db.query(c, "SELECT l.parent_id, l.student_id FROM parent_links l WHERE l.tenant_id = ? AND l.status = 'APPROVED'", tenant)) {
        ObjectNode s = weeklySummary(c, l.uuid("student_id")); StringBuilder b = new StringBuilder(s.get("name").asText() + " this week:");
        if (s.has("practice")) b.append(" ").append(s.at("/practice/answered").asLong()).append(" practice answers, ").append(s.get("lessonsRead").asLong()).append(" lessons read.");
        if (s.has("tests")) b.append(" ").append(s.get("tests").size()).append(" test(s).");
        if (s.has("attendance")) b.append(" Attended ").append(s.at("/attendance/present").asLong()).append(" of ").append(s.at("/attendance/sessions").asLong()).append(" sessions.");
        n += Outbox.enqueue(c, tenant, l.uuid("parent_id"), "WEEKLY_SUMMARY", "Weekly summary", b.toString(), Instant.now(), "WEEKLY:" + wk + ":" + l.uuid("student_id"), "PUSH");
      }
    }
    return n;
  }

  static final class LaunchCount { static long n(Connection c, String sql, Object... a) throws Exception { return ((Number) Db.one(c, sql, a).orElseThrow().get("n")).longValue(); } }
}
