package app.neetiitpro.notices;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.sql.Connection;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/**
 * BIZ-03 admission notices. Rules: every notice has an https source and at least one dated item; a content author drafts,
 * a DIFFERENT approver (or platform admin) checks the source and publishes; published notices cannot be edited, only withdrawn;
 * promises of admission or selection are refused outright; cut-off figures are allowed only when the source is an official
 * exam or counselling website. Learners see published notices until they expire.
 */
@Controller
public final class NoticesModule {
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  static final Set<String> EXAMS = Set.of("NEET_UG", "JEE_MAIN", "JEE_ADVANCED", "COUNSELLING", "OTHER");
  /** Official domains (and their sub-domains). Anything else is shown as "not an official source". */
  static final List<String> OFFICIAL = List.of("nta.ac.in", "nta.nic.in", "jeeadv.ac.in", "mcc.nic.in", "josaa.nic.in", "nic.in", "gov.in", "ncert.nic.in", "cbse.gov.in");
  /** Phrases that promise outcomes nobody can promise. Matched case-insensitively. */
  static final Pattern PROMISE = Pattern.compile("(?i)\\b(guarantee[ds]?|guaranteeing|assured (seat|admission|selection|rank)|100\\s*%\\s*(selection|admission|result)|sure[- ]shot|confirmed seat)\\b");
  static final Pattern CUTOFF = Pattern.compile("(?i)\\bcut[- ]?offs?\\b|\\bclosing rank");

  private final Db db; private final IdentityModule id;
  public NoticesModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  public static boolean official(String url) {
    try {
      String host = URI.create(url).getHost(); if (host == null) return false; host = host.toLowerCase(Locale.ROOT);
      for (String d : OFFICIAL) if (host.equals(d) || host.endsWith("." + d)) return true;
      return false;
    } catch (IllegalArgumentException e) { return false; }
  }

  /** Validates the editable fields; returns the normalised dates. Throws 400 with a specific code on any problem. */
  static ArrayNode validate(JsonNode b) {
    String exam = b.path("exam").asText(""), title = b.path("title").asText("").trim(), body = b.path("body").asText("").trim(), url = b.path("sourceUrl").asText("").trim(), src = b.path("sourceName").asText("").trim();
    if (!EXAMS.contains(exam)) throw ApiException.badRequest("exam must be one of " + EXAMS);
    if (title.length() < 5 || title.length() > 160) throw ApiException.badRequest("title needs 5-160 characters");
    if (body.length() < 10 || body.length() > 4000) throw ApiException.badRequest("body needs 10-4000 characters");
    if (!url.startsWith("https://") || url.length() > 500) throw new ApiException(400, "SOURCE_REQUIRED", "Every notice needs the https address of its source");
    try { if (URI.create(url).getHost() == null) throw new IllegalArgumentException(); } catch (IllegalArgumentException e) { throw new ApiException(400, "SOURCE_REQUIRED", "The source address is not valid"); }
    if (src.length() < 3) throw new ApiException(400, "SOURCE_REQUIRED", "Name the source (for example: National Testing Agency)");
    String all = title + "\n" + body;
    for (JsonNode d : b.path("keyDates")) all += "\n" + d.path("label").asText("");
    var m = PROMISE.matcher(all);
    if (m.find()) throw new ApiException(400, "PROMISE_NOT_ALLOWED", "Notices must not promise admission or results (found: \"" + m.group() + "\")");
    if (CUTOFF.matcher(all).find() && !official(url))
      throw new ApiException(400, "UNVERIFIED_CUTOFF", "Cut-off or closing-rank figures may only be published from an official exam or counselling website");
    ArrayNode dates = Json.arr();
    for (JsonNode d : b.path("keyDates")) {
      String label = d.path("label").asText("").trim();
      if (label.length() < 3 || label.length() > 120) throw ApiException.badRequest("each date needs a label of 3-120 characters");
      LocalDate day; try { day = LocalDate.parse(d.path("date").asText("")); } catch (DateTimeException e) { throw ApiException.badRequest("dates must be YYYY-MM-DD"); }
      dates.add(Json.obj().put("label", label).put("date", day.toString()));
    }
    if (dates.isEmpty() || dates.size() > 12) throw new ApiException(400, "DATES_REQUIRED", "Give 1-12 dated items (for example: last date to apply)");
    return dates;
  }

  static Instant defaultExpiry(ArrayNode dates) {
    LocalDate last = LocalDate.MIN; for (JsonNode d : dates) { LocalDate x = LocalDate.parse(d.get("date").asText()); if (x.isAfter(last)) last = x; }
    return last.plusDays(8).atStartOfDay(IST).toInstant(); // visible through the 7th day after the last date
  }

  private Principal staff(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    if (!p.has(Role.CONTENT_AUTHOR) && !p.has(Role.CONTENT_REVIEWER) && !p.has(Role.CONTENT_APPROVER) && !p.has(Role.PLATFORM_ADMIN)) throw ApiException.forbidden("Content staff only");
    return p;
  }

  @PostMapping("/api/v1/studio/notices")
  public Object create(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); if (!p.has(Role.CONTENT_AUTHOR) && !p.has(Role.PLATFORM_ADMIN)) throw ApiException.forbidden("Content authors draft notices");
    JsonNode b = ctx.body(); ArrayNode dates = validate(b); UUID nid = UUID.randomUUID(); String url = b.get("sourceUrl").asText().trim();
    db.tx(c -> {
      Db.update(c, "INSERT INTO admission_notices(id, exam, title, body, key_dates, source_url, source_name, official_source, created_by) VALUES (?,?,?,?,?::jsonb,?,?,?,?)",
          nid, b.get("exam").asText(), b.get("title").asText().trim(), b.get("body").asText().trim(), dates.toString(), url, b.get("sourceName").asText().trim(), official(url), p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "notice.drafted", "NOTICE", nid.toString(), null); return null; });
    ctx.status(201); return one(nid, true);
  }

  @PutMapping("/api/v1/studio/notices/{nid}")
  public Object edit(Http.Ctx ctx) throws Exception {
    Principal p = staff(ctx); JsonNode b = ctx.body(); ArrayNode dates = validate(b); UUID nid = IdentityModule.parseUuid(ctx.param("nid")); String url = b.get("sourceUrl").asText().trim();
    db.tx(c -> {
      var n = Db.one(c, "SELECT * FROM admission_notices WHERE id = ? FOR UPDATE", nid).orElseThrow(() -> ApiException.notFound("Notice"));
      if (!n.str("status").equals("DRAFT")) throw ApiException.conflict("NOT_A_DRAFT", "Published or closed notices cannot be edited; withdraw it and write a new one");
      if (!n.uuid("created_by").equals(p.userId())) throw ApiException.forbidden("Only the author edits a draft");
      Db.update(c, "UPDATE admission_notices SET exam = ?, title = ?, body = ?, key_dates = ?::jsonb, source_url = ?, source_name = ?, official_source = ?, updated_at = now() WHERE id = ?",
          b.get("exam").asText(), b.get("title").asText().trim(), b.get("body").asText().trim(), dates.toString(), url, b.get("sourceName").asText().trim(), official(url), nid);
      Db.audit(c, p.tenantId(), p.userId(), "notice.edited", "NOTICE", nid.toString(), null); return null; });
    return one(nid, true);
  }

  /** The checker confirms they opened the source and that the dates match it; recorded with today's date. */
  @PostMapping("/api/v1/studio/notices/{nid}/publish")
  public Object publish(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); if (!p.has(Role.CONTENT_APPROVER) && !p.has(Role.PLATFORM_ADMIN)) throw ApiException.forbidden("Only approvers publish notices");
    JsonNode b = ctx.body(); UUID nid = IdentityModule.parseUuid(ctx.param("nid"));
    if (!b.path("sourceChecked").asBoolean(false)) throw new ApiException(400, "SOURCE_NOT_CHECKED", "Open the source and confirm every date and fact matches it before publishing");
    db.tx(c -> {
      var n = Db.one(c, "SELECT * FROM admission_notices WHERE id = ? FOR UPDATE", nid).orElseThrow(() -> ApiException.notFound("Notice"));
      if (!n.str("status").equals("DRAFT")) throw ApiException.conflict("NOT_A_DRAFT", "Only drafts can be published");
      if (n.uuid("created_by").equals(p.userId())) throw ApiException.forbidden("A different person must check and publish a notice");
      ArrayNode dates = (ArrayNode) n.json("key_dates"); Instant exp = defaultExpiry(dates);
      if (!exp.isAfter(Instant.now())) throw ApiException.conflict("ALREADY_PAST", "Every date in this notice has passed");
      Db.update(c, "UPDATE admission_notices SET status = 'PUBLISHED', checked_by = ?, source_checked_on = ?, published_at = now(), expires_at = ?, updated_at = now() WHERE id = ?",
          p.userId(), LocalDate.now(IST), java.sql.Timestamp.from(exp), nid);
      Db.audit(c, p.tenantId(), p.userId(), "notice.published", "NOTICE", nid.toString(), Json.obj().put("sourceUrl", n.str("source_url"))); return null; });
    return one(nid, true);
  }

  /** Withdraw a published notice or reject a draft; a reason is always required and shown to staff. */
  @PostMapping("/api/v1/studio/notices/{nid}/close")
  public Object close(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); if (!p.has(Role.CONTENT_APPROVER) && !p.has(Role.PLATFORM_ADMIN)) throw ApiException.forbidden("Only approvers withdraw or reject notices");
    String reason = ctx.body().path("reason").asText("").trim(); if (reason.length() < 5) throw ApiException.badRequest("Give a reason (5+ characters)");
    UUID nid = IdentityModule.parseUuid(ctx.param("nid"));
    db.tx(c -> {
      var n = Db.one(c, "SELECT status FROM admission_notices WHERE id = ? FOR UPDATE", nid).orElseThrow(() -> ApiException.notFound("Notice"));
      String to = switch (n.str("status")) { case "PUBLISHED" -> "WITHDRAWN"; case "DRAFT" -> "REJECTED"; default -> throw ApiException.conflict("ALREADY_CLOSED", "This notice is already closed"); };
      Db.update(c, "UPDATE admission_notices SET status = ?, closed_by = ?, closed_at = now(), closed_reason = ?, updated_at = now() WHERE id = ?", to, p.userId(), reason, nid);
      Db.audit(c, p.tenantId(), p.userId(), "notice." + to.toLowerCase(Locale.ROOT), "NOTICE", nid.toString(), Json.obj().put("reason", reason)); return null; });
    return one(nid, true);
  }

  @GetMapping("/api/v1/studio/notices")
  public Object staffList(Http.Ctx ctx) throws Exception {
    staff(ctx);
    return db.tx(c -> { ArrayNode arr = Json.arr(); for (var r : Db.query(c, "SELECT * FROM admission_notices ORDER BY CASE status WHEN 'DRAFT' THEN 0 WHEN 'PUBLISHED' THEN 1 ELSE 2 END, updated_at DESC LIMIT 200")) arr.add(render(c, r, true)); return Json.obj().set("notices", arr); });
  }

  /** What learners, parents and teachers see: published and not expired, soonest upcoming date first. */
  @GetMapping("/api/v1/notices")
  public Object live(Http.Ctx ctx) throws Exception {
    id.require(ctx); String exam = ctx.query("exam");
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM admission_notices WHERE status = 'PUBLISHED' AND expires_at > now() AND (?::text IS NULL OR exam = ?::text) ORDER BY published_at DESC LIMIT 100", exam, exam)) arr.add(render(c, r, false));
      List<JsonNode> list = new ArrayList<>(); arr.forEach(list::add);
      list.sort(Comparator.comparing((JsonNode n) -> n.path("nextDate").asText("9999-12-31")));
      ArrayNode sorted = Json.arr(); list.forEach(sorted::add);
      ObjectNode out = Json.obj(); out.set("notices", sorted);
      return out.put("disclaimer",
          "Dates are copied from the named source and checked by our team on the date shown. The official website is always the final word: check it before you act. NEETIITPro does not predict cut-offs or promise admission.");
    });
  }

  private ObjectNode one(UUID nid, boolean staff) { return db.tx(c -> render(c, Db.one(c, "SELECT * FROM admission_notices WHERE id = ?", nid).orElseThrow(), staff)); }

  private ObjectNode render(Connection c, Db.Row r, boolean staff) throws Exception {
    LocalDate today = LocalDate.now(IST); ArrayNode dates = Json.arr(); String next = null;
    for (JsonNode d : r.json("key_dates")) {
      LocalDate day = LocalDate.parse(d.get("date").asText()); boolean past = day.isBefore(today);
      if (!past && (next == null || day.toString().compareTo(next) < 0)) next = day.toString();
      dates.add(Json.obj().put("label", d.get("label").asText()).put("date", day.toString()).put("passed", past).put("daysLeft", past ? 0 : (int) java.time.temporal.ChronoUnit.DAYS.between(today, day)));
    }
    ObjectNode n = Json.obj().put("id", r.str("id")).put("exam", r.str("exam")).put("title", r.str("title")).put("body", r.str("body"))
        .put("sourceUrl", r.str("source_url")).put("sourceName", r.str("source_name")).put("officialSource", r.bool("official_source"))
        .put("sourceCheckedOn", r.get("source_checked_on") == null ? null : r.get("source_checked_on").toString()).put("nextDate", next);
    n.set("keyDates", dates);
    if (staff) {
      n.put("status", r.str("status")).put("createdBy", name(c, r.uuid("created_by"))).put("checkedBy", r.get("checked_by") == null ? null : name(c, r.uuid("checked_by")))
          .put("closedReason", r.str("closed_reason")).put("expiresAt", r.get("expires_at") == null ? null : r.get("expires_at").toString());
    }
    return n;
  }
  private static String name(Connection c, UUID u) throws Exception { return Db.one(c, "SELECT display_name FROM users WHERE id = ?", u).map((x) -> x.str("display_name")).orElse("?"); }
}
