package app.neetiitpro.planning;

import app.neetiitpro.assessment.AssessmentModule;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import app.neetiitpro.practice.PracticeModule;
import app.neetiitpro.progress.MasteryRules;
import app.neetiitpro.progress.ProgressModule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.time.*;
import java.util.*;

/**
 * Phase 4: study profile and baseline diagnostic, spaced revision, a realistic daily plan with override history,
 * the error notebook, and descriptive outcome measures. Every rule is versioned and every recommendation says why.
 */
public final class PlanningModule {
  public static final String PLANNER_VERSION = "planner-rules-v1";
  public static final String REVISION_VERSION = "revision-rules-v1";
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  static final int[] INTERVAL_DAYS = {1, 3, 7, 14, 30, 60};
  static final Set<String> CAUSES = Set.of("KNOWLEDGE_GAP", "MISCONCEPTION", "CALCULATION", "READING", "TIME_PRESSURE", "GUESSING");

  private final Db db;
  private final IdentityModule id;

  public PlanningModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) {
    http.route("GET", "/api/v1/me/study-profile", this::getProfile);
    http.route("PUT", "/api/v1/me/study-profile", this::putProfile);
    http.route("GET", "/api/v1/diagnostic", this::diagnostic);
    http.route("GET", "/api/v1/revision", this::revision);
    http.route("GET", "/api/v1/plan/today", this::planToday);
    http.route("GET", "/api/v1/plan/week", this::planWeek);
    http.route("POST", "/api/v1/plan/items/{iid}/override", ctx -> override(ctx, false));
    http.route("POST", "/api/v1/teacher/plan/items/{iid}/override", ctx -> override(ctx, true));
    http.route("GET", "/api/v1/notebook", this::notebook);
    http.route("POST", "/api/v1/notebook/{nid}", this::classify);
    http.route("POST", "/api/v1/notebook/{nid}/review", this::markReviewed);
    http.route("GET", "/api/v1/progress/outcomes", this::outcomes);
  }

  // ------------------------------------------------------------------ study profile
  private Object getProfile(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var r = Db.one(c, "SELECT * FROM student_profiles WHERE user_id = ?", p.userId());
      if (r.isEmpty()) return Json.obj().put("onboarded", false);
      return profileJson(r.get());
    });
  }

  private static ObjectNode profileJson(Db.Row r) {
    ObjectNode n = Json.obj();
    n.put("onboarded", r.get("onboarded_at") != null); n.put("examTrack", r.str("exam_track")); n.put("targetYear", r.integer("target_year")); n.put("classLevel", r.str("class_level"));
    n.put("preferredLanguage", r.str("preferred_language")); n.put("weeklyStudyHours", r.integer("weekly_study_hours")); n.put("studyDaysPerWeek", r.integer("study_days_per_week"));
    n.put("goalNote", r.str("goal_note")); n.put("targetExamDate", r.str("target_exam_date")); n.put("quietStart", r.str("quiet_start")); n.put("quietEnd", r.str("quiet_end"));
    n.set("accessibility", r.json("accessibility"));
    return n;
  }

  private Object putProfile(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    JsonNode b = ctx.body();
    String track = b.path("examTrack").asText(""), cls = b.path("classLevel").asText(""), lang = b.path("preferredLanguage").asText("en");
    if (!Set.of("NEET_UG", "JEE_MAIN_P1", "JEE_ADVANCED", "NEET_AND_JEE").contains(track)) throw ApiException.badRequest("examTrack must be NEET_UG, JEE_MAIN_P1, JEE_ADVANCED or NEET_AND_JEE");
    if (!Set.of("CLASS_11", "CLASS_12", "DROP_YEAR").contains(cls)) throw ApiException.badRequest("classLevel must be CLASS_11, CLASS_12 or DROP_YEAR");
    int year = b.path("targetYear").asInt(0), hours = b.path("weeklyStudyHours").asInt(0), days = b.path("studyDaysPerWeek").asInt(6);
    if (year < 2026 || year > 2032) throw ApiException.badRequest("targetYear must be between 2026 and 2032");
    if (hours < 1 || hours > 80) throw ApiException.badRequest("weeklyStudyHours must be 1-80");
    if (days < 1 || days > 7) throw ApiException.badRequest("studyDaysPerWeek must be 1-7");
    if (hours * 60.0 / days > 600) throw ApiException.badRequest("That is more than 10 hours a day. Please spread study over more days.");
    if (!lang.matches("[a-z]{2}")) throw ApiException.badRequest("preferredLanguage must be a two-letter code");
    String goal = b.path("goalNote").asText(null); if (goal != null && goal.length() > 300) throw ApiException.badRequest("goalNote is limited to 300 characters");
    LocalDate exam = null; if (b.hasNonNull("targetExamDate")) { try { exam = LocalDate.parse(b.get("targetExamDate").asText()); } catch (Exception e) { throw ApiException.badRequest("targetExamDate must be YYYY-MM-DD"); } }
    LocalTime qs = null, qe = null;
    try { if (b.hasNonNull("quietStart")) qs = LocalTime.parse(b.get("quietStart").asText()); if (b.hasNonNull("quietEnd")) qe = LocalTime.parse(b.get("quietEnd").asText()); } catch (Exception e) { throw ApiException.badRequest("quiet hours must be HH:mm"); }
    ObjectNode acc = Json.obj(); for (String k : List.of("largeText", "reducedMotion", "highContrast", "textFirst")) acc.put(k, b.path("accessibility").path(k).asBoolean(false));
    final LocalDate examF = exam; final LocalTime qsF = qs, qeF = qe;
    return db.tx(c -> {
      Db.update(c, """
          INSERT INTO student_profiles(user_id, exam_track, target_year, class_level, preferred_language, weekly_study_hours, study_days_per_week, goal_note, target_exam_date, quiet_start, quiet_end, accessibility, onboarded_at)
          VALUES (?,?,?,?,?,?,?,?,?,?,?,?::jsonb, now())
          ON CONFLICT (user_id) DO UPDATE SET exam_track = EXCLUDED.exam_track, target_year = EXCLUDED.target_year, class_level = EXCLUDED.class_level, preferred_language = EXCLUDED.preferred_language,
            weekly_study_hours = EXCLUDED.weekly_study_hours, study_days_per_week = EXCLUDED.study_days_per_week, goal_note = EXCLUDED.goal_note, target_exam_date = EXCLUDED.target_exam_date,
            quiet_start = EXCLUDED.quiet_start, quiet_end = EXCLUDED.quiet_end, accessibility = EXCLUDED.accessibility, onboarded_at = COALESCE(student_profiles.onboarded_at, now())""",
          p.userId(), track, year, cls, lang, hours, days, goal, examF == null ? null : java.sql.Date.valueOf(examF), qsF == null ? null : java.sql.Time.valueOf(qsF), qeF == null ? null : java.sql.Time.valueOf(qeF), acc);
      Db.audit(c, p.tenantId(), p.userId(), "profile.update", "USER", p.userId().toString(), Json.obj().put("track", track));
      return profileJson(Db.one(c, "SELECT * FROM student_profiles WHERE user_id = ?", p.userId()).orElseThrow());
    });
  }

  private static Set<String> subjectsFor(String track) {
    return switch (track) { case "NEET_UG" -> Set.of("PHYSICS", "CHEMISTRY", "BIOLOGY"); case "NEET_AND_JEE" -> Set.of("PHYSICS", "CHEMISTRY", "BIOLOGY", "MATHEMATICS"); default -> Set.of("PHYSICS", "CHEMISTRY", "MATHEMATICS"); };
  }

  // ------------------------------------------------------------------ baseline diagnostic (one fresh question per concept, through the normal practice flow)
  private Object diagnostic(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var prof = Db.one(c, "SELECT exam_track FROM student_profiles WHERE user_id = ?", p.userId()).orElseThrow(() -> new ApiException(409, "ONBOARDING_REQUIRED", "Complete your study profile first."));
      Set<String> subjects = subjectsFor(prof.str("exam_track"));
      List<Db.Row> qs = Db.query(c, "SELECT qv.*, ci.subject, ci.concept_code, ci.academic_status " + PracticeModule.VISIBLE_QUESTIONS + " ORDER BY ci.subject, ci.concept_code, qv.question_id", p.tenantId(), p.demoContentEnabled());
      Map<String, List<Db.Row>> byConcept = new LinkedHashMap<>();
      for (var q : qs) if (subjects.contains(q.str("subject"))) byConcept.computeIfAbsent(q.str("concept_code"), k -> new ArrayList<>()).add(q);
      Set<String> answered = new HashSet<>();
      for (var r : Db.query(c, "SELECT DISTINCT ci.concept_code FROM practice_responses pr JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = pr.question_id WHERE pr.user_id = ?", p.userId())) answered.add(r.str("concept_code"));
      List<String> pending = byConcept.keySet().stream().filter(k -> !answered.contains(k)).toList();
      ObjectNode out = Json.obj(); out.put("total", byConcept.size()); out.put("done", byConcept.size() - pending.size()); out.put("complete", pending.isEmpty());
      out.put("note", "One medium-difficulty question per topic, answered through normal practice. It gives a starting point only: three or more answers per topic are needed before a mastery state is shown.");
      if (!pending.isEmpty()) {
        var best = byConcept.get(pending.get(0)).stream().min(Comparator.comparingInt((Db.Row r) -> Math.abs(r.integer("difficulty") - 3)).thenComparing(r -> r.str("question_id"))).orElseThrow();
        out.set("question", PracticeModule.clientQuestion(best)); out.put("conceptCode", pending.get(0));
      }
      return out;
    });
  }

  // ------------------------------------------------------------------ spaced revision (revision-rules-v1)
  public record Due(String concept, int streak, Instant dueAt, Instant lastAt, String state, String why) {}

  /** Wrong or unsure last answer: review tomorrow. Otherwise the gap grows with each consecutive solid (correct, no hints, not "guessing") fresh answer. */
  public static List<Due> dueList(Map<String, List<MasteryRules.Evidence>> ev, Instant now) {
    List<Due> out = new ArrayList<>();
    for (var e : ev.entrySet()) {
      Map<String, MasteryRules.Evidence> firstByQ = new LinkedHashMap<>();
      e.getValue().stream().sorted(Comparator.comparing(MasteryRules.Evidence::at)).forEach(x -> firstByQ.putIfAbsent(x.questionId(), x));
      List<MasteryRules.Evidence> fresh = new ArrayList<>(firstByQ.values());
      if (fresh.isEmpty()) continue;
      int streak = 0;
      for (int i = fresh.size() - 1; i >= 0; i--) { var x = fresh.get(i); if (x.correct() && x.hintsUsed() == 0 && !"LOW".equals(x.confidence())) streak++; else break; }
      var last = fresh.get(fresh.size() - 1);
      int days = INTERVAL_DAYS[Math.min(streak, INTERVAL_DAYS.length - 1)];
      Instant due = last.at().plus(Duration.ofDays(days));
      var assess = MasteryRules.assess(e.getValue(), now);
      String why = !last.correct() ? "Your last fresh answer was wrong, so this comes back after 1 day."
          : streak == 0 ? "Your last answer was correct but unsure or hinted, so this comes back after 1 day."
          : streak + " solid fresh answer(s) in a row, so the next review is after " + days + " days.";
      if (assess.state() == MasteryRules.State.NEEDS_REPAIR) { due = last.at(); why += " Mastery is below the repair line, so it is due now."; }
      out.add(new Due(e.getKey(), streak, due, last.at(), assess.state().name(), why));
    }
    out.sort(Comparator.comparing(Due::dueAt));
    return out;
  }

  private Object revision(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      Map<String, String> titles = conceptTitles(c); Instant now = Instant.now();
      ArrayNode arr = Json.arr();
      for (Due d : dueList(ProgressModule.evidence(c, p.userId()), now)) {
        arr.addObject().put("conceptCode", d.concept()).put("title", titles.getOrDefault(d.concept(), d.concept())).put("dueAt", d.dueAt().toString()).put("overdue", !d.dueAt().isAfter(now))
            .put("solidStreak", d.streak()).put("masteryState", d.state()).put("why", d.why());
      }
      return Json.obj().put("algorithmVersion", REVISION_VERSION).put("intervalsDays", "1, 3, 7, 14, 30, 60").set("items", arr);
    });
  }

  private static Map<String, String> conceptTitles(Connection c) throws Exception {
    Map<String, String> m = new HashMap<>(); for (var r : Db.query(c, "SELECT code, title FROM concepts")) m.put(r.str("code"), r.str("title")); return m;
  }

  // ------------------------------------------------------------------ the daily plan (planner-rules-v1)
  private record Cand(String kind, String ref, String title, int minutes, String why) {}

  private ObjectNode planJson(Connection c, Principal p, LocalDate date, boolean generated) throws Exception {
    ObjectNode out = Json.obj(); ArrayNode items = out.putArray("items"); int used = 0;
    for (var r : Db.query(c, "SELECT * FROM plan_items WHERE user_id = ? AND plan_date = ? ORDER BY id", p.userId(), date)) {
      ObjectNode n = items.addObject(); n.put("id", ((Number) r.get("id")).longValue()); n.put("kind", r.str("kind")); n.put("ref", r.str("ref")); n.put("title", r.str("title")); n.put("minutes", r.integer("minutes"));
      n.put("status", r.str("status")); n.put("why", r.str("why")); if (r.get("evidence") != null) n.set("evidence", r.json("evidence")); n.put("overrideReason", r.str("override_reason"));
      if (r.str("status").equals("PLANNED") || r.str("status").equals("DONE")) used += r.integer("minutes");
    }
    out.put("date", date.toString()); out.put("plannedMinutes", used); out.put("breakMinutes", (used / 25) * 5); out.put("algorithmVersion", PLANNER_VERSION);
    return out;
  }

  private Object planToday(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    String q = ctx.query("date");
    LocalDate date; try { date = q == null ? LocalDate.now(IST) : LocalDate.parse(q); } catch (Exception e) { throw ApiException.badRequest("date must be YYYY-MM-DD"); }
    if (date.isBefore(LocalDate.now(IST).minusDays(7)) || date.isAfter(LocalDate.now(IST).plusDays(7))) throw ApiException.badRequest("Plans are made for dates within a week of today");
    return db.tx(c -> {
      var prof = Db.one(c, "SELECT * FROM student_profiles WHERE user_id = ? AND onboarded_at IS NOT NULL", p.userId()).orElseThrow(() -> new ApiException(409, "ONBOARDING_REQUIRED", "Complete your study profile first so the plan can fit your week."));
      // serialise concurrent generation for the same student
      Db.one(c, "SELECT user_id FROM student_profiles WHERE user_id = ? FOR UPDATE", p.userId());
      boolean exists = Db.one(c, "SELECT 1 FROM plan_items WHERE user_id = ? AND plan_date = ? LIMIT 1", p.userId(), date).isPresent();
      List<String> messages = new ArrayList<>(); ArrayNode deferred = Json.arr();
      int weekly = prof.integer("weekly_study_hours"), days = prof.integer("study_days_per_week");
      double daily = Math.max(20, Math.min(240, weekly * 60.0 / days));
      boolean rest = date.getDayOfWeek().getValue() > days; // Monday=1; with 6 study days Sunday is a rest day
      Instant now = Instant.now();
      if (!exists) {
        Instant lastActive = lastActivity(c, p.userId());
        boolean returning = lastActive != null && Duration.between(lastActive, now).toDays() >= 3 && date.equals(LocalDate.now(IST));
        double budget = rest ? 0 : daily * 0.85 * (returning ? 0.6 : 1.0); // 15% of the day is kept for breaks
        if (returning) messages.add("Welcome back. It has been a few days, so today is a lighter day. There is nothing to catch up on with a penalty.");
        if (rest) { messages.add("Today is one of your rest days. One optional light revision is suggested; skip it freely."); budget = 15; }
        // carry unfinished work forward (at most 2 items; the rest is simply dropped, never piled on)
        int carried = 0; int usedMin = 0;
        for (var old : Db.query(c, "SELECT * FROM plan_items WHERE user_id = ? AND plan_date < ? AND status = 'PLANNED' ORDER BY plan_date DESC, id LIMIT 6", p.userId(), date)) {
          Db.update(c, "UPDATE plan_items SET status = 'MOVED', updated_at = now() WHERE id = ?", ((Number) old.get("id")).longValue());
          if (carried < 2 && usedMin + old.integer("minutes") <= budget && insert(c, p, date, new Cand(old.str("kind"), old.str("ref"), old.str("title"), old.integer("minutes"), "Carried over from " + old.get("plan_date") + "; it was not finished, which is fine."))) { carried++; usedMin += old.integer("minutes"); }
        }
        Map<String, String> titles = conceptTitles(c);
        var ev = ProgressModule.evidence(c, p.userId());
        List<Cand> cands = new ArrayList<>();
        int rev = 0;
        for (Due d : dueList(ev, now)) {
          if (rev >= 4 || d.dueAt().isAfter(date.plusDays(1).atStartOfDay(IST).toInstant())) continue;
          cands.add(new Cand("REVISION", d.concept(), "Revise: " + titles.getOrDefault(d.concept(), d.concept()), 12, d.why())); rev++;
        }
        Set<String> repaired = new HashSet<>(); int rep = 0;
        for (var e : ev.entrySet()) {
          var a = MasteryRules.assess(e.getValue(), now);
          boolean baselineWrong = a.state() == MasteryRules.State.INSUFFICIENT_EVIDENCE && a.weightedScore() == 0;
          if (!(a.state() == MasteryRules.State.NEEDS_REPAIR || baselineWrong) || rep >= 2) continue;
          String target = e.getKey(); String why = baselineWrong ? "Your first question here was wrong; more practice will show whether this is a real gap." : a.explanation();
          for (var pr : Db.query(c, "SELECT prerequisite_code FROM concept_prerequisites WHERE concept_code = ?", target)) { // fix the foundation first
            var pe = ev.get(pr.str("prerequisite_code"));
            if (pe != null && MasteryRules.assess(pe, now).state() == MasteryRules.State.NEEDS_REPAIR) { target = pr.str("prerequisite_code"); why = "A prerequisite of " + titles.getOrDefault(e.getKey(), e.getKey()) + " needs repair first. " + MasteryRules.assess(pe, now).explanation(); break; }
          }
          if (repaired.add(target)) { cands.add(new Cand("REPAIR", target, "Repair: " + titles.getOrDefault(target, target), 25, why)); rep++; }
        }
        for (var a : Db.query(c, "SELECT a.closes_at, t.id, t.title, t.duration_sec FROM test_assignments a JOIN tests t ON t.id = a.test_id WHERE a.tenant_id = ? AND a.opens_at <= ? AND a.closes_at > ? AND a.closes_at < ? AND NOT EXISTS (SELECT 1 FROM test_attempts x WHERE x.assignment_id = a.id AND x.user_id = ?) AND " + app.neetiitpro.assessment.AssignmentModule.visibleTo("a") + " ORDER BY a.closes_at LIMIT 1",
            p.tenantId(), now.plus(Duration.ofHours(6)), now, now.plus(Duration.ofHours(48)), p.userId(), p.userId()))
          cands.add(new Cand("TEST", a.str("id"), "Take: " + a.str("title"), Math.min(240, Math.max(5, a.integer("duration_sec") / 60)), "Assigned by your teacher; the window closes " + a.instant("closes_at").atZone(IST).toLocalDate() + " (one attempt)."));
        var lesson = Db.query(c, """
            SELECT ci.item_id, lv.title, lp.status FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version
            LEFT JOIN lesson_progress lp ON lp.lesson_id = ci.item_id AND lp.user_id = ? WHERE ci.item_type = 'LESSON' AND""" + app.neetiitpro.content.ContentModule.VISIBLE + " ORDER BY ci.subject, lv.title", p.userId(), p.tenantId(), p.demoContentEnabled()).stream()
            .filter(r -> !"RECALL_CHECKED".equals(r.str("status"))).min(Comparator.comparingInt(r -> r.str("status") == null ? 1 : 0)).orElse(null);
        if (lesson != null) cands.add(new Cand("LESSON", lesson.str("item_id"), (lesson.str("status") == null ? "Start: " : "Finish: ") + lesson.str("title"), 25, lesson.str("status") == null ? "The next lesson you have not opened yet." : "You started this lesson but have not passed its recall check."));
        for (Cand cd : cands) {
          if (usedMin + cd.minutes() <= budget) { if (insert(c, p, date, cd)) usedMin += cd.minutes(); }
          else deferred.addObject().put("title", cd.title()).put("minutes", cd.minutes()).put("why", "Did not fit today's time (" + (int) budget + " minutes of study after breaks). " + cd.why());
        }
        if (!rest && usedMin == 0 && cands.isEmpty()) messages.add("Nothing urgent. Pick any lesson or topic you like.");
      }
      ObjectNode out = planJson(c, p, date, !exists);
      out.put("restDay", rest); out.put("dailyMinutes", (int) daily); out.put("usableMinutes", (int) (daily * 0.85));
      out.put("generated", !exists); out.set("deferred", deferred); ArrayNode m = out.putArray("messages"); messages.forEach(m::add);
      var exam = prof.get("target_exam_date");
      if (exam != null) out.put("daysToExam", java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(IST), ((java.sql.Date) exam).toLocalDate())).put("examDateNote", "The exam date is the one you entered; check it against the official schedule.");
      out.put("note", "No streaks are kept. Missing a day never reduces a plan or counts against you.");
      return out;
    });
  }

  private boolean insert(Connection c, Principal p, LocalDate date, Cand cd) throws Exception {
    return Db.update(c, "INSERT INTO plan_items(tenant_id, user_id, plan_date, kind, ref, title, minutes, why, algorithm_version, evidence) VALUES (?,?,?,?,?,?,?,?,?,?::jsonb) ON CONFLICT (user_id, plan_date, kind, ref) DO NOTHING",
        p.tenantId(), p.userId(), date, cd.kind(), cd.ref(), cd.title(), cd.minutes(), cd.why(), PLANNER_VERSION, evidenceSnapshot(c, p.userId(), cd)) == 1;
  }

  /** PRG-02: the inputs the rule saw when it made this item, frozen at that moment, so the recommendation can be explained later. */
  static ObjectNode evidenceSnapshot(Connection c, UUID user, Cand cd) throws Exception {
    ObjectNode ev = Json.obj().put("rule", PLANNER_VERSION).put("kind", cd.kind()).put("ref", cd.ref()).put("why", cd.why()).put("capturedAt", Instant.now().toString());
    var r = Db.one(c, """
        SELECT count(*) AS n, count(*) FILTER (WHERE pr.is_correct) AS ok, count(*) FILTER (WHERE pr.created_at > now() - interval '14 days') AS recent, max(pr.created_at) AS last
        FROM practice_responses pr JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = pr.question_id WHERE pr.user_id = ? AND ci.concept_code = ?""", user, cd.ref());
    if (r.isPresent() && ((Number) r.get().get("n")).longValue() > 0)
      ev.putObject("practice").put("answers", ((Number) r.get().get("n")).longValue()).put("correct", ((Number) r.get().get("ok")).longValue())
          .put("answersLast14Days", ((Number) r.get().get("recent")).longValue()).put("lastAnsweredAt", r.get().instant("last").toString());
    return ev;
  }

  private static Instant lastActivity(Connection c, UUID user) throws Exception {
    var r = Db.one(c, "SELECT greatest((SELECT max(created_at) FROM practice_responses WHERE user_id = ?), (SELECT max(updated_at) FROM lesson_progress WHERE user_id = ?), (SELECT max(started_at) FROM test_attempts WHERE user_id = ?)) AS t", user, user, user).orElseThrow();
    return r.instant("t");
  }

  private Object planWeek(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    LocalDate from = LocalDate.now(IST);
    return db.tx(c -> {
      ArrayNode days = Json.arr();
      for (int i = 0; i < 7; i++) days.add(planJson(c, p, from.plusDays(i), false));
      return Json.obj().set("days", days);
    });
  }

  /** Student or teacher/admin of the same institute. Every change needs a reason (except marking done) and is kept in history. */
  private Object override(Http.Ctx ctx, boolean staff) throws Exception {
    Principal p = staff ? id.require(ctx).require(Role.TEACHER, Role.INSTITUTE_ADMIN) : id.require(ctx).require(Role.STUDENT);
    long iid; try { iid = Long.parseLong(ctx.param("iid")); } catch (NumberFormatException e) { throw ApiException.notFound("Plan item"); }
    JsonNode b = ctx.body();
    String action = b.path("action").asText(""), reason = b.path("reason").asText("").trim();
    if (!Set.of("DONE", "SKIP", "MOVE_TOMORROW", "CHANGE_MINUTES").contains(action)) throw ApiException.badRequest("action must be DONE, SKIP, MOVE_TOMORROW or CHANGE_MINUTES");
    if (!action.equals("DONE") && reason.length() < 5) throw ApiException.badRequest("Give a short reason (at least 5 characters); it is kept in the history");
    return db.tx(c -> {
      var it = Db.one(c, "SELECT * FROM plan_items WHERE id = ? AND tenant_id = ?" + (staff ? "" : " AND user_id = ?") + " FOR UPDATE", staff ? new Object[]{iid, p.tenantId()} : new Object[]{iid, p.tenantId(), p.userId()}).orElseThrow(() -> ApiException.notFound("Plan item"));
      if (!it.str("status").equals("PLANNED")) throw ApiException.conflict("NOT_PLANNED", "This item is already " + it.str("status").toLowerCase() + ".");
      UUID owner = it.uuid("user_id");
      switch (action) {
        case "DONE" -> Db.update(c, "UPDATE plan_items SET status = 'DONE', updated_at = now() WHERE id = ?", iid);
        case "SKIP" -> Db.update(c, "UPDATE plan_items SET status = 'SKIPPED', override_reason = ?, overridden_by = ?, updated_at = now() WHERE id = ?", reason, p.userId(), iid);
        case "MOVE_TOMORROW" -> {
          LocalDate next = ((java.sql.Date) it.get("plan_date")).toLocalDate().plusDays(1);
          Db.update(c, "UPDATE plan_items SET status = 'MOVED', override_reason = ?, overridden_by = ?, updated_at = now() WHERE id = ?", reason, p.userId(), iid);
          Db.update(c, "INSERT INTO plan_items(tenant_id, user_id, plan_date, kind, ref, title, minutes, why, algorithm_version, override_reason, overridden_by) VALUES (?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (user_id, plan_date, kind, ref) DO NOTHING",
              p.tenantId(), owner, next, it.str("kind"), it.str("ref"), it.str("title"), it.integer("minutes"), "Moved from " + it.get("plan_date") + (staff ? " by your teacher" : " by you") + ": " + reason, PLANNER_VERSION, reason, p.userId());
        }
        default -> {
          int m = b.path("minutes").asInt(0); if (m < 5 || m > 120) throw ApiException.badRequest("minutes must be 5-120");
          Db.update(c, "UPDATE plan_items SET minutes = ?, override_reason = ?, overridden_by = ?, updated_at = now() WHERE id = ?", m, reason, p.userId(), iid);
        }
      }
      Db.update(c, "INSERT INTO plan_item_history(plan_item_id, actor_id, actor_role, action, reason) VALUES (?,?,?,?,?)", iid, p.userId(), staff ? "TEACHER" : "STUDENT", action, reason.isEmpty() ? null : reason);
      Db.audit(c, p.tenantId(), p.userId(), "plan.override", "PLAN_ITEM", String.valueOf(iid), Json.obj().put("action", action).put("owner", owner.toString()));
      return Json.obj().put("ok", true).put("action", action);
    });
  }

  // ------------------------------------------------------------------ error notebook
  private void syncNotebook(Connection c, Principal p) throws Exception {
    for (var r : Db.query(c, "SELECT pr.id, pr.question_id, pr.question_version, pr.outcome, pr.slow, ci.concept_code FROM practice_responses pr JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = pr.question_id WHERE pr.user_id = ? AND pr.outcome IN ('WRONG','CONFIDENTLY_WRONG')", p.userId()))
      Db.update(c, "INSERT INTO error_notebook(tenant_id, user_id, source, source_ref, question_id, question_version, concept_code, outcome, suggested_cause) VALUES (?,?,'PRACTICE',?,?,?,?,?,?) ON CONFLICT (user_id, source, source_ref, question_id) DO NOTHING",
          p.tenantId(), p.userId(), r.str("id"), r.str("question_id"), r.integer("question_version"), r.str("concept_code"), r.str("outcome"), r.str("outcome").equals("CONFIDENTLY_WRONG") ? "MISCONCEPTION" : r.bool("slow") ? "TIME_PRESSURE" : null);
    for (var a : Db.query(c, "SELECT * FROM test_attempts WHERE user_id = ? AND status <> 'IN_PROGRESS'", p.userId())) {
      if (!AssessmentModule.releaseInfo(c, a).released()) continue; // never reveal which answers were wrong while solutions are withheld
      for (JsonNode it : a.json("result").get("items")) if (it.get("outcome").asText().equals("WRONG"))
        Db.update(c, "INSERT INTO error_notebook(tenant_id, user_id, source, source_ref, question_id, question_version, concept_code, outcome) VALUES (?,?,'TEST',?,?,?,?,'WRONG') ON CONFLICT (user_id, source, source_ref, question_id) DO NOTHING",
            p.tenantId(), p.userId(), a.str("id"), it.get("questionId").asText(), it.get("questionVersion").asInt(), it.get("conceptCode").asText());
    }
  }

  private Object notebook(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    String show = ctx.query("show");
    return db.tx(c -> {
      syncNotebook(c, p);
      Map<String, String> titles = conceptTitles(c);
      ArrayNode arr = Json.arr(); Map<String, Integer> byCause = new TreeMap<>();
      for (var r : Db.query(c, "SELECT n.*, qv.stem FROM error_notebook n JOIN question_versions qv ON qv.question_id = n.question_id AND qv.version = n.question_version WHERE n.user_id = ?" + ("open".equals(show) ? " AND n.reviewed_at IS NULL" : "") + " ORDER BY n.created_at DESC LIMIT 200", p.userId())) {
        ObjectNode n = arr.addObject(); n.put("id", ((Number) r.get("id")).longValue()); n.put("source", r.str("source")); n.put("questionId", r.str("question_id")); n.put("stem", r.str("stem"));
        n.put("conceptCode", r.str("concept_code")); n.put("conceptTitle", titles.getOrDefault(r.str("concept_code"), r.str("concept_code"))); n.put("outcome", r.str("outcome"));
        n.put("suggestedCause", r.str("suggested_cause")); n.put("cause", r.str("cause")); n.put("note", r.str("note")); n.put("reviewed", r.get("reviewed_at") != null); n.put("createdAt", r.instant("created_at").toString());
        if (r.str("cause") != null) byCause.merge(r.str("cause"), 1, Integer::sum);
      }
      ObjectNode out = Json.obj(); out.set("entries", arr); out.set("byCause", Json.obj().setAll(toNode(byCause)));
      out.put("note", "“Suggested cause” is a guess from how you answered. “Your cause” is what you decide, and only that is counted below.");
      return out;
    });
  }

  private static ObjectNode toNode(Map<String, Integer> m) { ObjectNode n = Json.obj(); m.forEach(n::put); return n; }

  private Object classify(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    String cause = ctx.body().path("cause").asText(null), note = ctx.body().path("note").asText(null);
    if (cause != null && !CAUSES.contains(cause)) throw ApiException.badRequest("cause must be one of " + CAUSES);
    if (note != null && note.length() > 500) throw ApiException.badRequest("note is limited to 500 characters");
    long nid; try { nid = Long.parseLong(ctx.param("nid")); } catch (NumberFormatException e) { throw ApiException.notFound("Entry"); }
    return db.tx(c -> {
      if (Db.update(c, "UPDATE error_notebook SET cause = ?, note = ? WHERE id = ? AND user_id = ?", cause, note, nid, p.userId()) != 1) throw ApiException.notFound("Entry");
      return Json.obj().put("ok", true);
    });
  }

  private Object markReviewed(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    long nid; try { nid = Long.parseLong(ctx.param("nid")); } catch (NumberFormatException e) { throw ApiException.notFound("Entry"); }
    return db.tx(c -> { if (Db.update(c, "UPDATE error_notebook SET reviewed_at = now() WHERE id = ? AND user_id = ?", nid, p.userId()) != 1) throw ApiException.notFound("Entry"); return Json.obj().put("ok", true); });
  }

  // ------------------------------------------------------------------ outcome measures (descriptive; four separate signals)
  private Object outcomes(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      Instant now = Instant.now(); var ev = ProgressModule.evidence(c, p.userId());
      ObjectNode out = Json.obj();
      // 1 syllabus mastery: concepts with content vs states
      int withContent = Db.one(c, "SELECT count(DISTINCT ci.concept_code) AS n " + PracticeModule.VISIBLE_QUESTIONS, p.tenantId(), p.demoContentEnabled()).orElseThrow().integer("n");
      Map<String, Integer> states = new TreeMap<>(); ev.values().forEach(v -> states.merge(MasteryRules.assess(v, now).state().name(), 1, Integer::sum));
      ObjectNode m = out.putObject("syllabusMastery"); m.put("conceptsWithContent", withContent); m.put("conceptsAttempted", ev.size()); m.set("byState", toNode(states));
      m.put("secureShare", withContent == 0 ? null : Math.round(100.0 * states.getOrDefault("SECURE", 0) / withContent) + "%");
      m.put("meaning", "How many topics (that have questions on this platform) are secure. It is not a share of the official syllabus: the platform currently holds demo content only.");
      // 2 recall retention: later fresh answer after a gap of >= 7 days
      int n = 0, ok = 0;
      for (var e : ev.values()) {
        Map<String, MasteryRules.Evidence> f = new LinkedHashMap<>(); e.stream().sorted(Comparator.comparing(MasteryRules.Evidence::at)).forEach(x -> f.putIfAbsent(x.questionId(), x));
        List<MasteryRules.Evidence> l = new ArrayList<>(f.values());
        for (int i = 1; i < l.size(); i++) if (Duration.between(l.get(i - 1).at(), l.get(i).at()).toDays() >= 7) { n++; if (l.get(i).correct()) ok++; }
      }
      ObjectNode rr = out.putObject("recallRetention"); rr.put("revisitsAfterAWeek", n); rr.put("correct", ok); rr.put("rate", n < 5 ? null : Math.round(100.0 * ok / n) + "%");
      rr.put("meaning", n < 5 ? "Not enough revisits yet (at least 5 are needed before a rate is shown)." : "Share of fresh questions answered correctly when a topic was revisited a week or more later.");
      // 3 accuracy under time pressure: timed tests vs untimed practice
      var pr = Db.one(c, "SELECT count(*) FILTER (WHERE is_correct) AS ok, count(*) AS n, count(*) FILTER (WHERE slow) AS slow FROM practice_responses WHERE user_id = ? AND is_correct IS NOT NULL", p.userId()).orElseThrow();
      int tn = 0, tok = 0;
      for (var a : Db.query(c, "SELECT * FROM test_attempts WHERE user_id = ? AND status <> 'IN_PROGRESS'", p.userId())) {
        if (!AssessmentModule.releaseInfo(c, a).released()) continue;
        for (JsonNode it : a.json("result").get("items")) { String o = it.get("outcome").asText(); if (!o.equals("UNANSWERED")) { tn++; if (o.equals("CORRECT")) tok++; } }
      }
      ObjectNode tp = out.putObject("accuracyUnderTimePressure"); tp.put("timedTestAnswers", tn); tp.put("timedTestAccuracy", tn < 10 ? null : Math.round(100.0 * tok / tn) + "%");
      tp.put("practiceAnswers", pr.integer("n")); tp.put("practiceAccuracy", pr.integer("n") < 10 ? null : Math.round(100.0 * pr.integer("ok") / pr.integer("n")) + "%"); tp.put("slowPracticeAnswers", pr.integer("slow"));
      tp.put("meaning", "Compare the two once each has at least 10 answers. A gap can reflect test difficulty as well as time pressure.");
      // 4 consistency across different mocks
      List<Double> pcts = new ArrayList<>(); Set<String> seen = new HashSet<>();
      for (var a : Db.query(c, "SELECT * FROM test_attempts WHERE user_id = ? AND status <> 'IN_PROGRESS' AND max_score > 0 ORDER BY submitted_at DESC", p.userId()))
        if (pcts.size() < 5 && seen.add(a.str("test_id")) && AssessmentModule.releaseInfo(c, a).released()) pcts.add(100.0 * Double.parseDouble(a.str("score")) / Double.parseDouble(a.str("max_score")));
      ObjectNode cs = out.putObject("consistencyAcrossMocks"); cs.put("testsCounted", pcts.size());
      if (pcts.size() >= 3) { double mean = pcts.stream().mapToDouble(x -> x).average().orElse(0); double sd = Math.sqrt(pcts.stream().mapToDouble(x -> (x - mean) * (x - mean)).sum() / (pcts.size() - 1)); cs.put("meanPercentOfMarks", Math.round(mean)); cs.put("spreadPercentPoints", Math.round(sd)); }
      cs.put("meaning", pcts.size() < 3 ? "Needs at least 3 different tests." : "Raw marks as a percent of the maximum, across your latest different tests, and how much they vary. Not a rank or an estimated exam score.");
      out.put("caution", "These four signals are descriptive and are kept separate on purpose. They do not predict an exam score, and a change in them does not by itself show that studying here caused it.");
      return out;
    });
  }
}
