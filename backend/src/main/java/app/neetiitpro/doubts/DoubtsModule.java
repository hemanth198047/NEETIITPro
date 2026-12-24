package app.neetiitpro.doubts;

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
 * Human doubt support. A doubt is a structured thread between ONE student and the staff it is routed to; there is no free private messaging.
 * Parents never see doubts. Institute admins see all doubts of their institute for oversight and moderation.
 */
public final class DoubtsModule {
  public static final int SLA_HOURS = 24;
  static final int MAX_IMAGE_BYTES = 2_000_000, MAX_ATTACHMENTS = 3;
  static final Set<String> SUBJECTS = Set.of("PHYSICS", "CHEMISTRY", "BIOLOGY", "MATHEMATICS");

  private final Db db;
  private final IdentityModule id;

  public DoubtsModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) {
    http.route("PUT", "/api/v1/me/subjects", this::setSubjects);
    http.route("POST", "/api/v1/doubts", this::create);
    http.route("GET", "/api/v1/doubts", this::list);
    http.route("GET", "/api/v1/doubts/stats", this::stats);
    http.route("GET", "/api/v1/doubts/{did}", this::thread);
    http.route("POST", "/api/v1/doubts/{did}/messages", this::addMessage);
    http.route("POST", "/api/v1/doubts/{did}/resolve", this::resolve);
    http.route("POST", "/api/v1/doubts/{did}/feedback", this::feedback);
    http.route("POST", "/api/v1/doubts/{did}/escalate", this::escalate);
    http.route("POST", "/api/v1/doubts/{did}/messages/{mid}/report", this::report);
    http.route("POST", "/api/v1/doubts/{did}/messages/{mid}/hide", this::hide);
    http.route("GET", "/api/v1/doubts/attachments/{aid}", this::attachment);
    http.route("POST", "/api/v1/doubts/attachments/{aid}/read-text", this::readText);
  }

  private Object setSubjects(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.TEACHER);
    JsonNode s = ctx.body().path("subjects");
    if (!s.isArray() || s.size() > 4) throw ApiException.badRequest("subjects must list up to 4 subjects");
    return db.tx(c -> {
      for (JsonNode x : s) if (!SUBJECTS.contains(x.asText())) throw ApiException.badRequest("Unknown subject " + x.asText());
      Db.update(c, "DELETE FROM staff_subjects WHERE user_id = ?", p.userId());
      for (JsonNode x : s) Db.update(c, "INSERT INTO staff_subjects(user_id, subject) VALUES (?,?) ON CONFLICT DO NOTHING", p.userId(), x.asText());
      return Json.obj().put("ok", true);
    });
  }

  // ------------------------------------------------------------------ attachment validation (type by content, size-limited, malware-scanned when a scanner is configured)
  record Image(String type, byte[] bytes, String scan) {}

  static Image validImage(JsonNode a) {
    String type = a.path("contentType").asText(""); byte[] b;
    try { b = Base64.getDecoder().decode(a.path("dataBase64").asText("")); } catch (IllegalArgumentException e) { throw ApiException.badRequest("The photo is not valid base64"); }
    if (b.length == 0 || b.length > MAX_IMAGE_BYTES) throw ApiException.badRequest("A photo must be between 1 byte and 2 MB");
    boolean png = b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G', jpg = b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
    if (!(type.equals("image/png") && png) && !(type.equals("image/jpeg") && jpg)) throw ApiException.badRequest("Only PNG or JPEG photos are accepted, and the file must really be that type");
    return new Image(type, b, app.neetiitpro.platform.UploadScanner.scan(b).name()); // called before any transaction opens
  }

  // ------------------------------------------------------------------ visibility
  private static final String TEACHER_SCOPE = "(d.assigned_to = ? OR (d.assigned_to IS NULL AND d.subject IN (SELECT subject FROM staff_subjects WHERE user_id = ?)) OR d.student_id IN (SELECT m.student_id FROM class_members m JOIN class_teachers t ON t.class_id = m.class_id WHERE t.teacher_id = ?))";

  private boolean canSee(Connection c, Principal p, Db.Row d) throws Exception {
    if (!d.uuid("tenant_id").equals(p.tenantId())) return false;
    if (d.uuid("student_id").equals(p.userId())) return true;
    if (p.has(Role.INSTITUTE_ADMIN)) return true;
    return p.has(Role.TEACHER) && Db.one(c, "SELECT 1 FROM doubts d WHERE d.id = ? AND " + TEACHER_SCOPE, d.uuid("id"), p.userId(), p.userId(), p.userId()).isPresent();
  }

  private Db.Row doubt(Connection c, Principal p, Http.Ctx ctx, boolean lock) throws Exception {
    var d = Db.one(c, "SELECT * FROM doubts WHERE id = ?" + (lock ? " FOR UPDATE" : ""), IdentityModule.parseUuid(ctx.param("did"))).orElseThrow(() -> ApiException.notFound("Doubt"));
    if (!canSee(c, p, d)) throw ApiException.notFound("Doubt");
    return d;
  }

  // ------------------------------------------------------------------ create, route, list
  private Object create(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT); JsonNode b = ctx.body();
    String subject = b.path("subject").asText(""), title = b.path("title").asText("").trim(), body = b.path("body").asText("").trim();
    if (!SUBJECTS.contains(subject)) throw ApiException.badRequest("subject must be PHYSICS, CHEMISTRY, BIOLOGY or MATHEMATICS");
    if (title.length() < 5 || title.length() > 140) throw ApiException.badRequest("title must be 5-140 characters");
    if (body.length() < 10 || body.length() > 4000) throw ApiException.badRequest("Describe your doubt in 10-4000 characters");
    Image img = b.hasNonNull("attachment") ? validImage(b.get("attachment")) : null;
    return db.tx(c -> {
      if (Db.one(c, "SELECT count(*) AS n FROM doubts WHERE student_id = ? AND created_at > now() - interval '1 day'", p.userId()).orElseThrow().integer("n") >= 10)
        throw new ApiException(429, "TOO_MANY_DOUBTS", "You have asked many doubts today. Please wait until tomorrow or resolve the open ones.");
      // route to the matching teacher with the fewest open doubts; otherwise it waits in the subject queue
      var t = Db.one(c, """
          SELECT u.id FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'TEACHER' JOIN staff_subjects s ON s.user_id = u.id AND s.subject = ?
          WHERE u.tenant_id = ? AND u.status = 'ACTIVE' ORDER BY (SELECT count(*) FROM doubts x WHERE x.assigned_to = u.id AND x.status IN ('OPEN','ANSWERED','ESCALATED')), u.id LIMIT 1""", subject, p.tenantId());
      UUID did = UUID.randomUUID();
      Db.update(c, "INSERT INTO doubts(id, tenant_id, student_id, subject, concept_code, title, assigned_to, due_at) VALUES (?,?,?,?,?,?,?,?)", did, p.tenantId(), p.userId(), subject, b.path("conceptCode").asText(null), title, t.map(r -> r.uuid("id")).orElse(null), Instant.now().plus(Duration.ofHours(SLA_HOURS)));
      long mid = ((Number) Db.one(c, "INSERT INTO doubt_messages(doubt_id, author_id, author_role, body) VALUES (?,?,'STUDENT',?) RETURNING id", did, p.userId(), body).orElseThrow().get("id")).longValue();
      if (img != null) Db.update(c, "INSERT INTO doubt_attachments(id, doubt_id, message_id, content_type, size_bytes, data, scan_status) VALUES (?,?,?,?,?,?,?)", UUID.randomUUID(), did, mid, img.type(), img.bytes().length, img.bytes(), img.scan());
      ctx.status(201);
      return Json.obj().put("id", did.toString()).put("routing", t.isPresent() ? "ASSIGNED" : "QUEUE").put("respondByHours", SLA_HOURS)
          .put("note", t.isPresent() ? "A teacher for this subject has been assigned." : "No teacher has chosen this subject yet, so it is waiting in the queue.");
    });
  }

  private ObjectNode summary(Db.Row d, boolean staff) {
    ObjectNode n = Json.obj().put("id", d.str("id")).put("title", d.str("title")).put("subject", d.str("subject")).put("status", d.str("status")).put("createdAt", d.instant("created_at").toString()).put("dueAt", d.instant("due_at").toString());
    n.put("overdue", d.str("status").equals("OPEN") && d.instant("due_at").isBefore(Instant.now())); n.put("assignedTo", d.str("assigned_name")); n.put("messages", d.integer("messages"));
    if (staff) n.put("student", d.str("student_name"));
    return n;
  }

  private Object list(Http.Ctx ctx) {
    Principal p = id.require(ctx); String status = ctx.query("status");
    boolean staff = !p.has(Role.STUDENT) || p.has(Role.TEACHER) || p.has(Role.INSTITUTE_ADMIN);
    if (!p.has(Role.STUDENT) && !p.has(Role.TEACHER) && !p.has(Role.INSTITUTE_ADMIN)) throw ApiException.forbidden("Not available for your role");
    return db.tx(c -> {
      boolean student = p.has(Role.STUDENT) && !p.has(Role.TEACHER) && !p.has(Role.INSTITUTE_ADMIN);
      List<Object> a = new ArrayList<>(); String where;
      if (student) { where = "d.student_id = ?"; a.add(p.userId()); }
      else if (p.has(Role.INSTITUTE_ADMIN)) { where = "d.tenant_id = ?"; a.add(p.tenantId()); }
      else { where = "d.tenant_id = ? AND " + TEACHER_SCOPE; a.add(p.tenantId()); a.add(p.userId()); a.add(p.userId()); a.add(p.userId()); }
      if (status != null) { where += " AND d.status = ?"; a.add(status); }
      ArrayNode arr = Json.arr();
      for (var d : Db.query(c, "SELECT d.*, su.display_name AS student_name, au.display_name AS assigned_name, (SELECT count(*) FROM doubt_messages m WHERE m.doubt_id = d.id) AS messages FROM doubts d JOIN users su ON su.id = d.student_id LEFT JOIN users au ON au.id = d.assigned_to WHERE " + where + " ORDER BY (d.status = 'RESOLVED'), d.due_at LIMIT 200", a.toArray()))
        arr.add(summary(d, !student));
      return Json.obj().set("doubts", arr);
    });
  }

  private Object thread(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      var d = doubt(c, p, ctx, false);
      boolean owner = d.uuid("student_id").equals(p.userId()), admin = p.has(Role.INSTITUTE_ADMIN);
      var full = Db.one(c, "SELECT d.*, su.display_name AS student_name, au.display_name AS assigned_name, 0 AS messages FROM doubts d JOIN users su ON su.id = d.student_id LEFT JOIN users au ON au.id = d.assigned_to WHERE d.id = ?", d.uuid("id")).orElseThrow();
      ObjectNode out = summary(full, !owner); if (d.get("helpful") != null) out.put("helpful", d.bool("helpful")); out.put("conceptCode", d.str("concept_code"));
      ArrayNode msgs = out.putArray("messages");
      for (var m : Db.query(c, "SELECT m.*, u.display_name FROM doubt_messages m JOIN users u ON u.id = m.author_id WHERE m.doubt_id = ? ORDER BY m.id", d.uuid("id"))) {
        ObjectNode n = msgs.addObject(); n.put("id", ((Number) m.get("id")).longValue()); n.put("authorRole", m.str("author_role")); n.put("author", m.str("display_name")); n.put("at", m.instant("created_at").toString());
        boolean hidden = m.bool("hidden");
        n.put("hidden", hidden); n.put("body", hidden && !admin ? "[removed by a moderator]" : m.str("body"));
        if (hidden && admin) n.put("hiddenReason", m.str("hidden_reason"));
        if (admin || !owner) n.put("reported", m.bool("reported"));
        ArrayNode at = n.putArray("attachments");
        if (!hidden || admin) for (var x : Db.query(c, "SELECT id, content_type, size_bytes FROM doubt_attachments WHERE message_id = ?", ((Number) m.get("id")).longValue())) at.addObject().put("id", x.str("id")).put("contentType", x.str("content_type")).put("bytes", x.integer("size_bytes"));
      }
      return out;
    });
  }

  private Object attachment(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      var a = Db.one(c, "SELECT a.*, m.hidden FROM doubt_attachments a JOIN doubt_messages m ON m.id = a.message_id WHERE a.id = ?", IdentityModule.parseUuid(ctx.param("aid"))).orElseThrow(() -> ApiException.notFound("Attachment"));
      var d = Db.one(c, "SELECT * FROM doubts WHERE id = ?", a.uuid("doubt_id")).orElseThrow();
      if (!canSee(c, p, d) || (a.bool("hidden") && !p.has(Role.INSTITUTE_ADMIN))) throw ApiException.notFound("Attachment");
      return Json.obj().put("contentType", a.str("content_type")).put("dataBase64", Base64.getEncoder().encodeToString((byte[]) a.get("data")));
    });
  }

  /**
   * DBT-01: teachers can ask for the text in a student's photo (typed or handwritten) to be machine-read by the configured OCR
   * service. The result is stored with the photo, labelled as machine-read, and never shown to other students.
   */
  private Object readText(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.TEACHER, Role.INSTITUTE_ADMIN);
    UUID aid = IdentityModule.parseUuid(ctx.param("aid"));
    Db.Row a = db.tx(c -> {
      var r = Db.one(c, "SELECT a.id, a.doubt_id, a.content_type, a.data, a.ocr_text, a.ocr_at, m.hidden FROM doubt_attachments a JOIN doubt_messages m ON m.id = a.message_id WHERE a.id = ?", aid).orElseThrow(() -> ApiException.notFound("Attachment"));
      var d = Db.one(c, "SELECT * FROM doubts WHERE id = ?", r.uuid("doubt_id")).orElseThrow();
      if (!canSee(c, p, d) || (r.bool("hidden") && !p.has(Role.INSTITUTE_ADMIN))) throw ApiException.notFound("Attachment");
      return r;
    });
    ObjectNode out = Json.obj().put("machineRead", true).put("note", "Read by an OCR service. Handwriting, symbols and equations are often misread: check against the photo.");
    if (a.get("ocr_at") != null) return out.put("text", a.str("ocr_text")).put("cached", true);
    if (!app.neetiitpro.platform.Ocr.enabled()) throw new ApiException(409, "OCR_NOT_CONFIGURED", "No OCR service is configured for this installation, so photos cannot be read automatically.");
    String text = app.neetiitpro.platform.Ocr.read((byte[]) a.get("data"), a.str("content_type")); // outside any transaction: a network call
    if (text == null) throw new ApiException(503, "OCR_FAILED", "The OCR service could not read this photo right now. Try again later.");
    String clean = text.strip(); if (clean.length() > 8000) clean = clean.substring(0, 8000);
    final String stored = clean;
    db.tx(c -> { Db.update(c, "UPDATE doubt_attachments SET ocr_text = ?, ocr_at = now() WHERE id = ?", stored, aid);
      Db.audit(c, p.tenantId(), p.userId(), "doubt.photo_read", "DOUBT", a.str("doubt_id"), Json.obj().put("attachment", aid.toString()).put("characters", stored.length())); return null; });
    return out.put("text", stored).put("cached", false);
  }

  // ------------------------------------------------------------------ replies, status changes
  private Object addMessage(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); JsonNode b = ctx.body();
    String body = b.path("body").asText("").trim();
    if (body.isEmpty() || body.length() > 4000) throw ApiException.badRequest("A message must be 1-4000 characters");
    Image img = b.hasNonNull("attachment") ? validImage(b.get("attachment")) : null;
    return db.tx(c -> {
      var d = doubt(c, p, ctx, true);
      boolean owner = d.uuid("student_id").equals(p.userId());
      if (d.str("status").equals("RESOLVED")) throw ApiException.conflict("RESOLVED", "This doubt is resolved. Ask a new doubt if you need more help.");
      if (img != null && Db.one(c, "SELECT count(*) AS n FROM doubt_attachments WHERE doubt_id = ?", d.uuid("id")).orElseThrow().integer("n") >= MAX_ATTACHMENTS) throw ApiException.badRequest("At most " + MAX_ATTACHMENTS + " photos per doubt");
      long mid = ((Number) Db.one(c, "INSERT INTO doubt_messages(doubt_id, author_id, author_role, body) VALUES (?,?,?,?) RETURNING id", d.uuid("id"), p.userId(), owner ? "STUDENT" : "STAFF", body).orElseThrow().get("id")).longValue();
      if (img != null) Db.update(c, "INSERT INTO doubt_attachments(id, doubt_id, message_id, content_type, size_bytes, data, scan_status) VALUES (?,?,?,?,?,?,?)", UUID.randomUUID(), d.uuid("id"), mid, img.type(), img.bytes().length, img.bytes(), img.scan());
      if (owner) { if (d.str("status").equals("ANSWERED")) Db.update(c, "UPDATE doubts SET status = 'OPEN', due_at = ?, updated_at = now() WHERE id = ?", Instant.now().plus(Duration.ofHours(SLA_HOURS)), d.uuid("id")); else Db.update(c, "UPDATE doubts SET updated_at = now() WHERE id = ?", d.uuid("id")); }
      else Db.update(c, "UPDATE doubts SET status = 'ANSWERED', assigned_to = COALESCE(assigned_to, ?), first_response_at = COALESCE(first_response_at, now()), updated_at = now() WHERE id = ?", p.userId(), d.uuid("id"));
      ctx.status(201);
      return Json.obj().put("id", mid);
    });
  }

  private Object resolve(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var d = doubt(c, p, ctx, true);
      if (!d.uuid("student_id").equals(p.userId())) throw ApiException.forbidden("Only the student who asked can mark a doubt resolved");
      Db.update(c, "UPDATE doubts SET status = 'RESOLVED', resolved_at = now(), updated_at = now(), helpful = COALESCE(?, helpful) WHERE id = ?", ctx.body().hasNonNull("helpful") ? ctx.body().get("helpful").asBoolean() : null, d.uuid("id"));
      return Json.obj().put("ok", true);
    });
  }

  private Object feedback(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    if (!ctx.body().hasNonNull("helpful")) throw ApiException.badRequest("helpful (true or false) is required");
    return db.tx(c -> {
      var d = doubt(c, p, ctx, true);
      if (!d.uuid("student_id").equals(p.userId())) throw ApiException.forbidden("Only the student who asked can rate the answer");
      if (d.get("first_response_at") == null) throw ApiException.conflict("NO_ANSWER_YET", "There is no answer to rate yet");
      Db.update(c, "UPDATE doubts SET helpful = ? WHERE id = ?", ctx.body().get("helpful").asBoolean(), d.uuid("id"));
      return Json.obj().put("ok", true);
    });
  }

  private Object escalate(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      var d = doubt(c, p, ctx, true);
      boolean owner = d.uuid("student_id").equals(p.userId());
      boolean overdue = d.str("status").equals("OPEN") && d.instant("due_at").isBefore(Instant.now());
      if (owner && !overdue) throw ApiException.conflict("NOT_OVERDUE", "You can escalate a doubt once it has waited longer than " + SLA_HOURS + " hours");
      if (d.str("status").equals("RESOLVED") || d.str("status").equals("ESCALATED")) throw ApiException.conflict("NOT_ALLOWED", "This doubt is already " + d.str("status").toLowerCase());
      Db.update(c, "UPDATE doubts SET status = 'ESCALATED', escalated_at = now(), updated_at = now() WHERE id = ?", d.uuid("id"));
      Db.audit(c, p.tenantId(), p.userId(), "doubt.escalate", "DOUBT", d.str("id"), Json.obj().put("by", owner ? "STUDENT" : "STAFF"));
      return Json.obj().put("ok", true).put("note", "Your institute admin can now see this doubt marked as escalated.");
    });
  }

  private Object report(Http.Ctx ctx) {
    Principal p = id.require(ctx); long mid = parseLong(ctx.param("mid"));
    return db.tx(c -> {
      var d = doubt(c, p, ctx, false);
      if (Db.update(c, "UPDATE doubt_messages SET reported = true WHERE id = ? AND doubt_id = ?", mid, d.uuid("id")) != 1) throw ApiException.notFound("Message");
      return Json.obj().put("ok", true).put("note", "Thank you. An institute admin will review this message.");
    });
  }

  private Object hide(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN); long mid = parseLong(ctx.param("mid"));
    String reason = ctx.body().path("reason").asText("").trim();
    if (reason.length() < 5) throw ApiException.badRequest("Give a reason (at least 5 characters)");
    return db.tx(c -> {
      var d = doubt(c, p, ctx, false);
      if (Db.update(c, "UPDATE doubt_messages SET hidden = true, hidden_by = ?, hidden_reason = ? WHERE id = ? AND doubt_id = ?", p.userId(), reason, mid, d.uuid("id")) != 1) throw ApiException.notFound("Message");
      Db.audit(c, p.tenantId(), p.userId(), "doubt.message_hidden", "DOUBT", d.str("id"), Json.obj().put("message", mid).put("reason", reason));
      return Json.obj().put("ok", true);
    });
  }

  private static long parseLong(String s) { try { return Long.parseLong(s); } catch (NumberFormatException e) { throw ApiException.notFound("Message"); } }

  // ------------------------------------------------------------------ operations view for institute admins
  private Object stats(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN);
    return db.tx(c -> {
      var r = Db.one(c, """
          SELECT count(*) FILTER (WHERE status = 'OPEN') AS open, count(*) FILTER (WHERE status = 'OPEN' AND due_at < now()) AS overdue, count(*) FILTER (WHERE status = 'ESCALATED') AS escalated,
                 count(*) FILTER (WHERE status = 'ANSWERED') AS answered, count(*) FILTER (WHERE status = 'RESOLVED') AS resolved, count(*) FILTER (WHERE assigned_to IS NULL AND status <> 'RESOLVED') AS unassigned,
                 count(*) FILTER (WHERE helpful IS NOT NULL) AS rated, count(*) FILTER (WHERE helpful) AS helpful,
                 percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM (first_response_at - created_at)) / 3600) FILTER (WHERE first_response_at IS NOT NULL) AS median_hours,
                 count(*) FILTER (WHERE first_response_at IS NOT NULL) AS answered_n
          FROM doubts WHERE tenant_id = ?""", p.tenantId()).orElseThrow();
      int reported = Db.one(c, "SELECT count(*) AS n FROM doubt_messages m JOIN doubts d ON d.id = m.doubt_id WHERE d.tenant_id = ? AND m.reported AND NOT m.hidden", p.tenantId()).orElseThrow().integer("n");
      ObjectNode out = Json.obj(); for (String k : List.of("open", "overdue", "escalated", "answered", "resolved", "unassigned")) out.put(k, r.integer(k));
      out.put("reportedMessagesToReview", reported); out.put("slaHours", SLA_HOURS);
      out.put("medianHoursToFirstResponse", r.integer("answered_n") < 5 || r.get("median_hours") == null ? null : String.format("%.1f", ((Number) r.get("median_hours")).doubleValue())); out.put("answeredSample", r.integer("answered_n"));
      out.put("helpfulPercent", r.integer("rated") < 5 ? null : Math.round(100.0 * r.integer("helpful") / r.integer("rated")) + "%"); out.put("ratedSample", r.integer("rated"));
      out.put("note", "Medians and percentages are shown only after 5 cases, so a few answers are never presented as a trend.");
      return out;
    });
  }
}
