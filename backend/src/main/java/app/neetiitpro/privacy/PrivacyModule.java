package app.neetiitpro.privacy;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.util.*;

/**
 * Consent records, a person's own data export, erasure with an approval step, and the retention job. This is a technical implementation of the mechanisms only:
 * the wording of the notices, the lawful basis, the retention periods and the treatment of minors need review by a qualified privacy professional before launch.
 */
public final class PrivacyModule {
  static final Set<String> KINDS = Set.of("TERMS", "PRIVACY", "GUARDIAN", "AI_HELPERS", "MARKETING");
  private final Db db; private final IdentityModule id;

  public PrivacyModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) {
    http.route("GET", "/api/v1/me/consents", this::myConsents);
    http.route("POST", "/api/v1/me/consents", this::setConsent);
    http.route("POST", "/api/v1/parent/children/{sid}/consent", this::guardianConsent);
    http.route("GET", "/api/v1/me/export", this::export);
    http.route("POST", "/api/v1/me/deletion-request", this::requestDeletion);
    http.route("GET", "/api/v1/admin/privacy/requests", this::listRequests);
    http.route("POST", "/api/v1/admin/privacy/requests/{rid}/decide", this::decide);
    http.route("POST", "/api/v1/admin/retention/run", this::retention);
  }

  // ------------------------------------------------------------------ consent
  private ObjectNode consentState(Connection c, UUID user) throws Exception {
    ObjectNode out = Json.obj();
    for (String k : KINDS) {
      var r = Db.one(c, "SELECT * FROM consents WHERE user_id = ? AND kind = ? ORDER BY id DESC LIMIT 1", user, k);
      out.putObject(k).put("granted", r.isPresent() && r.get().bool("granted")).put("version", r.map((x) -> x.str("version")).orElse(null)).put("at", r.map((x) -> x.instant("at").toString()).orElse(null)).put("recordedByGuardian", r.isPresent() && r.get().get("granted_by") != null && !r.get().uuid("granted_by").equals(user));
    }
    return out;
  }

  private Object myConsents(Http.Ctx ctx) { Principal p = id.require(ctx); return db.tx(c -> Json.obj().set("consents", consentState(c, p.userId()))); }

  private Object setConsent(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); String kind = ctx.body().path("kind").asText(""), version = ctx.body().path("version").asText("").trim(); boolean granted = ctx.body().path("granted").asBoolean(false);
    if (!KINDS.contains(kind) || kind.equals("GUARDIAN")) throw ApiException.badRequest("kind must be TERMS, PRIVACY, AI_HELPERS or MARKETING (guardian consent is recorded by the guardian)");
    if (version.isEmpty() || version.length() > 40) throw ApiException.badRequest("version of the notice is required");
    return db.tx(c -> { Db.update(c, "INSERT INTO consents(user_id, kind, version, granted, granted_by) VALUES (?,?,?,?,?)", p.userId(), kind, version, granted, p.userId()); Db.audit(c, p.tenantId(), p.userId(), "privacy.consent", "USER", p.userId().toString(), Json.obj().put("kind", kind).put("granted", granted)); return Json.obj().set("consents", consentState(c, p.userId())); });
  }

  private Object guardianConsent(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.PARENT); UUID child = IdentityModule.parseUuid(ctx.param("sid")); boolean granted = ctx.body().path("granted").asBoolean(false); String version = ctx.body().path("version").asText("").trim();
    if (version.isEmpty()) throw ApiException.badRequest("version of the notice is required");
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM parent_links WHERE parent_id = ? AND student_id = ? AND status = 'APPROVED' AND tenant_id = ?", p.userId(), child, p.tenantId()).isEmpty()) throw ApiException.notFound("Child");
      Db.update(c, "INSERT INTO consents(user_id, kind, version, granted, granted_by) VALUES (?, 'GUARDIAN', ?, ?, ?)", child, version, granted, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "privacy.guardian_consent", "USER", child.toString(), Json.obj().put("granted", granted));
      return Json.obj().set("consents", consentState(c, child));
    });
  }

  // ------------------------------------------------------------------ export of the person's own data
  private ArrayNode rows(Connection c, String sql, Object... args) throws Exception {
    ArrayNode a = Json.arr();
    for (var r : Db.query(c, sql, args)) {
      ObjectNode o = a.addObject();
      for (var e : r.entrySet()) {
        Object v = e.getValue();
        if (v == null) o.putNull(e.getKey());
        else if (v instanceof Boolean x) o.put(e.getKey(), x);
        else if (v instanceof Integer || v instanceof Long || v instanceof Short) o.put(e.getKey(), ((Number) v).longValue());
        else if (v instanceof java.sql.Timestamp t) o.put(e.getKey(), t.toInstant().toString());
        else o.put(e.getKey(), v.toString());
      }
    }
    return a;
  }

  private Object export(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      UUID u = p.userId(); ObjectNode out = Json.obj();
      out.put("exportedAt", java.time.Instant.now().toString()); out.put("about", "Everything NEETIITPro holds about you that is linked to your account. Other people's data is never included.");
      out.set("account", rows(c, "SELECT email, display_name, status, created_at FROM users WHERE id = ?", u).get(0));
      out.set("studyProfile", rows(c, "SELECT exam_track, target_year, class_level, preferred_language, weekly_study_hours, study_days_per_week, goal_note, target_exam_date, accessibility FROM student_profiles WHERE user_id = ?", u));
      out.set("consents", rows(c, "SELECT kind, version, granted, at FROM consents WHERE user_id = ? ORDER BY id", u));
      out.set("practiceAnswers", rows(c, "SELECT question_id, question_version, outcome, confidence, hints_used, time_ms, source, created_at FROM practice_responses WHERE user_id = ? ORDER BY created_at", u));
      out.set("lessonProgress", rows(c, "SELECT lesson_id, status, self_rating, updated_at FROM lesson_progress WHERE user_id = ?", u));
      out.set("tests", rows(c, "SELECT test_id, status, score, max_score, started_at, submitted_at FROM test_attempts WHERE user_id = ? ORDER BY started_at", u));
      out.set("studyPlan", rows(c, "SELECT plan_date, kind, title, minutes, status FROM plan_items WHERE user_id = ? ORDER BY plan_date", u));
      out.set("errorNotebook", rows(c, "SELECT question_id, outcome, suggested_cause, cause, note, created_at FROM error_notebook WHERE user_id = ?", u));
      out.set("doubts", rows(c, "SELECT d.title, d.subject, d.status, d.created_at, (SELECT string_agg(m.body, E'\\n---\\n' ORDER BY m.id) FROM doubt_messages m WHERE m.doubt_id = d.id AND NOT m.hidden) AS conversation FROM doubts d WHERE d.student_id = ? ORDER BY d.created_at", u));
      out.set("aiReplies", rows(c, "SELECT feature, mode, created_at, response->>'text' AS reply FROM ai_interactions WHERE user_id = ? ORDER BY created_at", u));
      out.set("classAttendance", rows(c, "SELECT s.title, s.starts_at, a.status FROM attendance a JOIN class_sessions s ON s.id = a.session_id WHERE a.student_id = ?", u));
      out.set("orders", rows(c, "SELECT o.plan_id, o.amount_minor, o.currency, o.status, o.created_at, i.number AS invoice FROM orders o LEFT JOIN invoices i ON i.order_id = o.id WHERE o.user_id = ?", u));
      out.set("securityEvents", rows(c, "SELECT kind, detail, ip, created_at FROM security_events WHERE user_id = ? ORDER BY id", u));
      out.set("devices", rows(c, "SELECT platform, app_version, created_at FROM devices WHERE user_id = ?", u));
      out.set("meetings", rows(c, "SELECT topic, status, proposed_at, created_at FROM meetings WHERE student_id = ? OR parent_id = ? ORDER BY created_at", u, u));
      // study tools, classes, community and support (V017)
      out.set("phone", rows(c, "SELECT phone FROM users WHERE id = ?", u).get(0));
      out.set("bookmarks", rows(c, "SELECT item_type, item_id, collection, created_at FROM bookmarks WHERE user_id = ? ORDER BY created_at", u));
      out.set("highlights", rows(c, "SELECT lesson_id, lesson_version, section_id, excerpt, colour, created_at FROM highlights WHERE user_id = ? ORDER BY created_at", u));
      out.set("privateNotes", rows(c, "SELECT item_type, item_id, body, created_at, updated_at FROM private_notes WHERE user_id = ? ORDER BY created_at", u));
      out.set("formulaNotebook", rows(c, "SELECT subject, title, latex, note, source_lesson_id, created_at FROM formula_notebook WHERE user_id = ? ORDER BY created_at", u));
      out.set("flashcardReviews", rows(c, "SELECT * FROM flashcard_reviews WHERE user_id = ?", u));
      out.set("studySessions", rows(c, "SELECT mode, planned_minutes, focus_minutes, interruptions, topic, started_at, ended_at FROM study_sessions WHERE user_id = ? ORDER BY started_at", u));
      out.set("effortBoard", rows(c, "SELECT alias, opted_in_at FROM leaderboard_optin WHERE user_id = ?", u));
      out.set("sharingWithParents", rows(c, "SELECT share_progress, share_tests, share_attendance, share_study_time, updated_at FROM sharing_settings WHERE student_id = ?", u));
      // update 7: timetable, calendar blocks, verified-email status, test visits and paper language
      out.set("timetable", rows(c, "SELECT day_of_week, starts, ends, kind, label FROM timetable_entries WHERE user_id = ? ORDER BY day_of_week, starts", u));
      out.set("calendarBlocks", rows(c, "SELECT on_date, starts, ends, label FROM calendar_blocks WHERE user_id = ? ORDER BY on_date, starts", u));
      out.set("emailVerifiedAt", rows(c, "SELECT email_verified_at FROM users WHERE id = ?", u).get(0));
      out.set("testQuestionVisits", rows(c, "SELECT a.test_id, v.question_id, v.first_at FROM attempt_visits v JOIN test_attempts a ON a.id = v.attempt_id WHERE a.user_id = ? ORDER BY v.first_at", u));
      out.set("testErrorCauses", rows(c, "SELECT e.question_id, e.cause, e.note, e.updated_at FROM attempt_error_causes e JOIN test_attempts a ON a.id = e.attempt_id WHERE a.user_id = ?", u));
      out.set("rubricFeedback", rows(c, "SELECT work_title, scores, total, feedback, scored_at FROM rubric_scores WHERE student_id = ? ORDER BY scored_at", u));
      out.set("officeHourBookings", rows(c, "SELECT o.starts_at, o.place, b.topic FROM office_hour_bookings b JOIN office_hours o ON o.id = b.slot_id WHERE b.student_id = ?", u));
      out.set("paperAnswerEntries", rows(c, "SELECT answers, status, student_note, created_at, decided_at FROM omr_entries WHERE student_id = ?", u));
      out.set("communityPosts", rows(c, "SELECT subject, title, body, status, created_at FROM community_posts WHERE author_id = ? ORDER BY created_at", u));
      out.set("communityReplies", rows(c, "SELECT body, status, created_at FROM community_replies WHERE author_id = ? ORDER BY created_at", u));
      out.set("supportRequests", rows(c, "SELECT t.category, t.subject, t.status, t.created_at, (SELECT string_agg(m.body, E'\\n---\\n' ORDER BY m.id) FROM ticket_messages m WHERE m.ticket_id = t.id) AS conversation FROM support_tickets t WHERE t.user_id = ? ORDER BY t.created_at", u));
      Db.audit(c, p.tenantId(), p.userId(), "privacy.export", "USER", u.toString(), null);
      return out;
    });
  }

  // ------------------------------------------------------------------ erasure
  private Object requestDeletion(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); String reason = ctx.body().path("reason").asText("").trim();
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM deletion_requests WHERE user_id = ? AND status = 'REQUESTED'", p.userId()).isPresent()) throw ApiException.conflict("ALREADY_REQUESTED", "A deletion request is already waiting for your institute.");
      UUID rid = UUID.randomUUID(); Db.update(c, "INSERT INTO deletion_requests(id, tenant_id, user_id, status, reason) VALUES (?,?,?,'REQUESTED',?)", rid, p.tenantId(), p.userId(), reason.isEmpty() ? null : reason.substring(0, Math.min(500, reason.length())));
      Db.audit(c, p.tenantId(), p.userId(), "privacy.deletion_requested", "USER", p.userId().toString(), null);
      ctx.status(201);
      return Json.obj().put("requestId", rid.toString()).put("note", "Your institute administrator will review this (a parent or guardian may be asked to confirm for a minor). When approved, your learning data is erased and your account is closed. Payment records are kept as the law may require.");
    });
  }

  private Object listRequests(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT r.*, u.display_name FROM deletion_requests r JOIN users u ON u.id = r.user_id WHERE r.tenant_id = ? ORDER BY r.requested_at DESC LIMIT 100", p.tenantId()))
        arr.addObject().put("requestId", r.str("id")).put("status", r.str("status")).put("person", r.str("display_name")).put("reason", r.str("reason")).put("requestedAt", r.instant("requested_at").toString());
      return Json.obj().set("requests", arr);
    });
  }

  private Object decide(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN); boolean approve = ctx.body().path("approve").asBoolean(false);
    return db.tx(c -> {
      var r = Db.one(c, "SELECT * FROM deletion_requests WHERE id = ? AND tenant_id = ? FOR UPDATE", IdentityModule.parseUuid(ctx.param("rid")), p.tenantId()).orElseThrow(() -> ApiException.notFound("Request"));
      if (!r.str("status").equals("REQUESTED")) throw ApiException.conflict("ALREADY_DECIDED", "This request was already decided.");
      UUID u = r.uuid("user_id");
      if (!approve) { Db.update(c, "UPDATE deletion_requests SET status = 'REJECTED', decided_by = ?, decided_at = now() WHERE id = ?", p.userId(), r.uuid("id")); return Json.obj().put("status", "REJECTED"); }
      if (Db.query(c, "SELECT 1 FROM user_roles WHERE user_id = ? AND role IN ('INSTITUTE_ADMIN','PLATFORM_ADMIN')", u).size() > 0) throw ApiException.forbidden("Administrator accounts cannot be erased here");
      ObjectNode erased = erase(c, u);
      Db.update(c, "UPDATE deletion_requests SET status = 'COMPLETED', decided_by = ?, decided_at = now() WHERE id = ?", p.userId(), r.uuid("id"));
      Db.audit(c, p.tenantId(), p.userId(), "privacy.erased", "USER", u.toString(), erased);
      return Json.obj().put("status", "COMPLETED").set("erased", erased);
    });
  }

  /** Removes personal learning data and closes the account. Test results, orders and invoices stay attached to an anonymous account (no name, no email) because they may have to be kept. */
  static ObjectNode erase(Connection c, UUID u) throws Exception {
    ObjectNode n = Json.obj();
    String email = Db.one(c, "SELECT email FROM users WHERE id = ?", u).map((r) -> r.str("email")).orElse(null);
    n.put("emailCopies", email == null ? 0 : Db.update(c, "DELETE FROM email_outbox WHERE lower(to_email) = lower(?)", email));
    String[][] deletes = {
        {"practiceAnswers", "DELETE FROM practice_responses WHERE user_id = ?"}, {"lessonProgress", "DELETE FROM lesson_progress WHERE user_id = ?"}, {"errorNotebook", "DELETE FROM error_notebook WHERE user_id = ?"},
        {"planHistory", "DELETE FROM plan_item_history WHERE plan_item_id IN (SELECT id FROM plan_items WHERE user_id = ?)"}, {"planItems", "DELETE FROM plan_items WHERE user_id = ?"},
        {"aiReplies", "DELETE FROM ai_interactions WHERE user_id = ?"}, {"doubts", "DELETE FROM doubts WHERE student_id = ?"}, {"studyProfile", "DELETE FROM student_profiles WHERE user_id = ?"},
        {"devices", "DELETE FROM devices WHERE user_id = ?"}, {"notifications", "DELETE FROM notification_outbox WHERE user_id = ?"}, {"consents", "DELETE FROM consents WHERE user_id = ?"},
        {"classMemberships", "DELETE FROM class_members WHERE student_id = ?"}, {"attendance", "DELETE FROM attendance WHERE student_id = ?"}, {"mfa", "DELETE FROM mfa_credentials WHERE user_id = ?"},
        {"sessions", "DELETE FROM sessions WHERE user_id = ?"}, {"resetLinks", "DELETE FROM password_resets WHERE user_id = ?"}, {"securityEvents", "DELETE FROM security_events WHERE user_id = ?"}, {"meetings", "DELETE FROM meetings WHERE student_id = ? OR parent_id = ?"}, {"parentLinks", "DELETE FROM parent_links WHERE student_id = ? OR parent_id = ?"},
        {"notificationSettings", "DELETE FROM notification_prefs WHERE user_id = ?"}, {"aiSettings", "DELETE FROM ai_user_prefs WHERE user_id = ?"},
        // study tools, classes, community and support (V017). The account row is kept anonymously, so ON DELETE CASCADE never fires: delete explicitly.
        {"bookmarks", "DELETE FROM bookmarks WHERE user_id = ?"}, {"highlights", "DELETE FROM highlights WHERE user_id = ?"}, {"privateNotes", "DELETE FROM private_notes WHERE user_id = ?"},
        {"formulaNotebook", "DELETE FROM formula_notebook WHERE user_id = ?"}, {"flashcardReviews", "DELETE FROM flashcard_reviews WHERE user_id = ?"}, {"dailySets", "DELETE FROM daily_sets WHERE user_id = ?"},
        {"studySessions", "DELETE FROM study_sessions WHERE user_id = ?"}, {"effortBoard", "DELETE FROM leaderboard_optin WHERE user_id = ?"}, {"sharingSettings", "DELETE FROM sharing_settings WHERE student_id = ?"},
        {"testErrorCauses", "DELETE FROM attempt_error_causes WHERE attempt_id IN (SELECT id FROM test_attempts WHERE user_id = ?)"},
        {"classGroups", "DELETE FROM class_group_members WHERE student_id = ?"}, {"officeHourBookings", "DELETE FROM office_hour_bookings WHERE student_id = ?"},
        {"extraTime", "DELETE FROM assignment_accommodations WHERE student_id = ?"}, {"rubricFeedback", "DELETE FROM rubric_scores WHERE student_id = ?"}, {"paperAnswerEntries", "DELETE FROM omr_entries WHERE student_id = ?"},
        {"communityReportsMade", "DELETE FROM community_reports WHERE reporter_id = ?"},
        {"communityReportsAbout", "DELETE FROM community_reports WHERE target_id IN (SELECT id FROM community_posts WHERE author_id = ?) OR target_id IN (SELECT id FROM community_replies WHERE author_id = ?)"},
        {"communityReplies", "DELETE FROM community_replies WHERE author_id = ?"}, {"communityPosts", "DELETE FROM community_posts WHERE author_id = ?"},
        {"supportRequests", "DELETE FROM support_tickets WHERE user_id = ?"},
        // update 7
        {"timetable", "DELETE FROM timetable_entries WHERE user_id = ?"}, {"calendarBlocks", "DELETE FROM calendar_blocks WHERE user_id = ?"},
        {"emailVerificationLinks", "DELETE FROM email_verifications WHERE user_id = ?"}, {"testQuestionVisits", "DELETE FROM attempt_visits WHERE attempt_id IN (SELECT id FROM test_attempts WHERE user_id = ?)"}};
    for (String[] d : deletes) n.put(d[0], d[1].chars().filter((ch) -> ch == '?').count() == 2 ? Db.update(c, d[1], u, u) : Db.update(c, d[1], u));
    Db.update(c, "UPDATE test_attempts SET result = jsonb_set(coalesce(result, '{}'::jsonb), '{note}', '\"learner erased\"'::jsonb) WHERE user_id = ?", u);
    Db.update(c, "UPDATE users SET email = 'erased-' || replace(id::text, '-', '') || '@erased.invalid', display_name = 'Erased user', password_hash = 'ERASED', status = 'DISABLED', must_change_password = false, date_of_birth = NULL, phone = NULL, email_verified_at = NULL WHERE id = ?", u);
    n.put("accountClosed", true); return n;
  }

  // ------------------------------------------------------------------ retention
  /** Deletes operational data past its retention period. Periods are placeholders for the privacy review to confirm. */
  static ObjectNode purge(Connection c) throws Exception {
    ObjectNode n = Json.obj();
    n.put("expiredSessions", Db.update(c, "DELETE FROM sessions WHERE expires_at < now() - interval '30 days' OR revoked_at < now() - interval '30 days'"));
    n.put("loginFailures", Db.update(c, "DELETE FROM login_failures WHERE at < now() - interval '1 day'"));
    n.put("usedOrExpiredResetLinks", Db.update(c, "DELETE FROM password_resets WHERE expires_at < now() - interval '1 day'"));
    n.put("usedOrExpiredEmailLinks", Db.update(c, "DELETE FROM email_verifications WHERE expires_at < now() - interval '1 day'"));
    n.put("pastCalendarBlocks", Db.update(c, "DELETE FROM calendar_blocks WHERE on_date < current_date - 30"));
    n.put("mfaChallenges", Db.update(c, "DELETE FROM mfa_challenges WHERE expires_at < now() - interval '1 day'"));
    n.put("aiCache", Db.update(c, "DELETE FROM ai_cache WHERE created_at < now() - interval '7 days'"));
    n.put("emailOutbox", Db.update(c, "DELETE FROM email_outbox WHERE created_at < now() - interval '30 days'"));
    n.put("notificationOutbox", Db.update(c, "DELETE FROM notification_outbox WHERE status <> 'PENDING' AND created_at < now() - interval '90 days'"));
    n.put("securityEvents", Db.update(c, "DELETE FROM security_events WHERE created_at < now() - interval '400 days'"));
    n.put("webhookEvents", Db.update(c, "DELETE FROM webhook_events WHERE received_at < now() - interval '400 days'"));
    n.put("dailySets", Db.update(c, "DELETE FROM daily_sets WHERE set_date < current_date - 30"));
    return n;
  }

  private Object retention(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.PLATFORM_ADMIN); // the purge is platform-wide, not per institute
    return db.tx(c -> { ObjectNode r = purge(c); Db.audit(c, p.tenantId(), p.userId(), "privacy.retention_run", "TENANT", p.tenantId().toString(), r); return Json.obj().put("note", "Periods are placeholders until the privacy review confirms them (docs/PRIVACY.md).").set("deleted", r); });
  }
}
