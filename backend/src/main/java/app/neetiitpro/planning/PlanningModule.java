package app.neetiitpro.planning;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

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
@Controller
public final class PlanningModule {
  public static final String PLANNER_VERSION = "planner-rules-v1";
  public static final String REVISION_VERSION = "revision-rules-v1";
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  static final int[] INTERVAL_DAYS = {1, 3, 7, 14, 30, 60};
  static final Set<String> CAUSES = Set.of("KNOWLEDGE_GAP", "MISCONCEPTION", "CALCULATION", "READING", "TIME_PRESSURE", "GUESSING");

  private final Db db;
  private final IdentityModule id;

  public PlanningModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  @PostMapping("/api/v1/plan/items/{iid}/override")
  public Object studentOverride(Http.Ctx ctx) throws Exception { return override(ctx, false); }
  @PostMapping("/api/v1/teacher/plan/items/{iid}/override")
  public Object teacherOverride(Http.Ctx ctx) throws Exception { return override(ctx, true); }


  // ------------------------------------------------------------------ study profile
  @GetMapping("/api/v1/me/study-profile")
  public Object getProfile(Http.Ctx ctx) {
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
    n.put("studyFrom", r.get("study_from") == null ? null : r.get("study_from").toString().substring(0, 5)).put("studyTo", r.get("study_to") == null ? null : r.get("study_to").toString().substring(0, 5));
    return n;
  }

  @PutMapping("/api/v1/me/study-profile")
  public Object putProfile(Http.Ctx ctx) throws Exception {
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
    LocalTime sf = null, st = null; // LRN-01: the hours the student usually studies (optional; both or neither)
    try { if (b.hasNonNull("studyFrom")) sf = LocalTime.parse(b.get("studyFrom").asText()); if (b.hasNonNull("studyTo")) st = LocalTime.parse(b.get("studyTo").asText()); } catch (Exception e) { throw ApiException.badRequest("study hours must be HH:mm"); }
    if ((sf == null) != (st == null) || (sf != null && !st.isAfter(sf))) throw ApiException.badRequest("Give both studyFrom and studyTo, with the end after the start (or neither)");
    final LocalDate examF = exam; final LocalTime qsF = qs, qeF = qe, sfF = sf, stF = st;
    return db.tx(c -> {
      Db.update(c, """
          INSERT INTO student_profiles(user_id, exam_track, target_year, class_level, preferred_language, weekly_study_hours, study_days_per_week, goal_note, target_exam_date, quiet_start, quiet_end, accessibility, study_from, study_to, onboarded_at)
          VALUES (?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?, now())
          ON CONFLICT (user_id) DO UPDATE SET exam_track = EXCLUDED.exam_track, target_year = EXCLUDED.target_year, class_level = EXCLUDED.class_level, preferred_language = EXCLUDED.preferred_language,
            weekly_study_hours = EXCLUDED.weekly_study_hours, study_days_per_week = EXCLUDED.study_days_per_week, goal_note = EXCLUDED.goal_note, target_exam_date = EXCLUDED.target_exam_date,
            quiet_start = EXCLUDED.quiet_start, quiet_end = EXCLUDED.quiet_end, accessibility = EXCLUDED.accessibility, study_from = EXCLUDED.study_from, study_to = EXCLUDED.study_to,
            onboarded_at = COALESCE(student_profiles.onboarded_at, now())""",
          p.userId(), track, year, cls, lang, hours, days, goal, examF == null ? null : java.sql.Date.valueOf(examF), qsF == null ? null : java.sql.Time.valueOf(qsF), qeF == null ? null : java.sql.Time.valueOf(qeF), acc,
          sfF == null ? null : java.sql.Time.valueOf(sfF), stF == null ? null : java.sql.Time.valueOf(stF));
      Db.audit(c, p.tenantId(), p.userId(), "profile.update", "USER", p.userId().toString(), Json.obj().put("track", track));
      return profileJson(Db.one(c, "SELECT * FROM student_profiles WHERE user_id = ?", p.userId()).orElseThrow());
    });
  }

  private static Set<String> subjectsFor(String track) {
    return switch (track) { case "NEET_UG" -> Set.of("PHYSICS", "CHEMISTRY", "BIOLOGY"); case "NEET_AND_JEE" -> Set.of("PHYSICS", "CHEMISTRY", "BIOLOGY", "MATHEMATICS"); default -> Set.of("PHYSICS", "CHEMISTRY", "MATHEMATICS"); };
  }

  // ------------------------------------------------------------------ baseline diagnostic (one fresh question per concept, through the normal practice flow)
  @GetMapping("/api/v1/diagnostic")
  public Object diagnostic(Http.Ctx ctx) {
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

  @GetMapping("/api/v1/revision")
  public Object revision(Http.Ctx ctx) {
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
      n.put("status", r.str("status")); n.put("why", r.str("why")); n.put("startTime", r.get("start_time") == null ? null : r.get("start_time").toString().substring(0, 5)); if (r.get("evidence") != null) n.set("evidence", r.json("evidence")); n.put("overrideReason", r.str("override_reason"));
      if (r.str("status").equals("PLANNED") || r.str("status").equals("DONE")) used += r.integer("minutes");
    }
    out.put("date", date.toString()); out.put("plannedMinutes", used); out.put("breakMinutes", (used / 25) * 5); out.put("algorithmVersion", PLANNER_VERSION);
    return out;
  }

  @GetMapping("/api/v1/plan/today")
  public Object planToday(Http.Ctx ctx) {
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
        Integer free = freeMinutes(c, p.userId(), prof, date); // school, coaching and one-off blocks leave less time on some days
        if (free != null && !rest && free * 0.85 < budget) { budget = Math.max(0, free * 0.85); messages.add("Your timetable leaves about " + free + " free minutes in your study hours today, so the plan is shorter."); }
        if (returning) messages.add("Welcome back. It has been a few days, so today is a lighter day. There is nothing to catch up on with a penalty.");
        if (rest) { messages.add("Today is one of your rest days. One optional light revision is suggested; skip it freely."); budget = 15; }
        // carry unfinished work forward (at most 2 items; the rest is simply dropped, never piled on)
        int carried = 0; int usedMin = 0;
        for (var old : Db.query(c, "SELECT * FROM plan_items WHERE user_id = ? AND plan_date < ? AND status = 'PLANNED' ORDER BY plan_date DESC, id LIMIT 6", p.userId(), date)) {
          Db.update(c, "UPDATE plan_items SET status = 'MOVED', updated_at = now() WHERE id = ?", ((Number) old.get("id")).longValue());
          if (carried < 2 && usedMin + old.integer("minutes") <= budget && insert(c, p, date, new Cand(old.str("kind"), old.str("ref"), old.str("title"), old.integer("minutes"), "Carried over from " + old.get("plan_date") + "; it was not finished, which is fine."))) { carried++; usedMin += old.integer("minutes"); }
        }
        List<Cand> cands = candidates(c, p, date, now, ProgressModule.evidence(c, p.userId()), conceptTitles(c), new HashSet<>());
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

  /**
   * What the rules propose for one date, in priority order: due revision, repairs (prerequisites first), a teacher's test whose
   * window closes soon, and the next lesson. Nothing is written. {@code taken} holds "KIND:ref" keys already used by earlier days
   * of a forecast, so a forecast does not repeat the same repair or lesson every day.
   */
  private List<Cand> candidates(Connection c, Principal p, LocalDate date, Instant now, Map<String, List<MasteryRules.Evidence>> ev, Map<String, String> titles, Set<String> taken) throws Exception {
    List<Cand> cands = new ArrayList<>();
    int rev = 0;
    for (Due d : dueList(ev, now)) {
      if (rev >= 4 || d.dueAt().isAfter(date.plusDays(1).atStartOfDay(IST).toInstant())) continue;
      if (taken.contains("REVISION:" + d.concept())) continue;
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
      if (!taken.contains("REPAIR:" + target) && repaired.add(target)) { cands.add(new Cand("REPAIR", target, "Repair: " + titles.getOrDefault(target, target), 25, why)); rep++; }
    }
    for (var a : Db.query(c, "SELECT a.closes_at, t.id, t.title, t.duration_sec FROM test_assignments a JOIN tests t ON t.id = a.test_id WHERE a.tenant_id = ? AND a.opens_at <= ? AND a.closes_at > ? AND a.closes_at < ? AND NOT EXISTS (SELECT 1 FROM test_attempts x WHERE x.assignment_id = a.id AND x.user_id = ?) AND " + app.neetiitpro.assessment.AssignmentModule.visibleTo("a") + " ORDER BY a.closes_at LIMIT 1",
        p.tenantId(), now.plus(Duration.ofHours(6)), now, now.plus(Duration.ofHours(48)), p.userId(), p.userId()))
      if (!taken.contains("TEST:" + a.str("id"))) cands.add(new Cand("TEST", a.str("id"), "Take: " + a.str("title"), Math.min(240, Math.max(5, a.integer("duration_sec") / 60)), "Assigned by your teacher; the window closes " + a.instant("closes_at").atZone(IST).toLocalDate() + " (one attempt)."));
    var lesson = Db.query(c, """
        SELECT ci.item_id, lv.title, lp.status FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version
        LEFT JOIN lesson_progress lp ON lp.lesson_id = ci.item_id AND lp.user_id = ? WHERE ci.item_type = 'LESSON' AND""" + app.neetiitpro.content.ContentModule.VISIBLE + " ORDER BY ci.subject, lv.title", p.userId(), p.tenantId(), p.demoContentEnabled()).stream()
        .filter(r -> !"RECALL_CHECKED".equals(r.str("status")) && !taken.contains("LESSON:" + r.str("item_id"))).min(Comparator.comparingInt(r -> r.str("status") == null ? 1 : 0)).orElse(null);
    if (lesson != null) cands.add(new Cand("LESSON", lesson.str("item_id"), (lesson.str("status") == null ? "Start: " : "Finish: ") + lesson.str("title"), 25, lesson.str("status") == null ? "The next lesson you have not opened yet." : "You started this lesson but have not passed its recall check."));
    return cands;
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

  @GetMapping("/api/v1/plan/week")
  public Object planWeek(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    LocalDate from = LocalDate.now(IST);
    return db.tx(c -> {
      ArrayNode days = Json.arr();
      var forecast = forecast(c, p, from, 7);
      for (int i = 0; i < 7; i++) {
        ObjectNode d = planJson(c, p, from.plusDays(i), false);
        if (d.get("items").isEmpty() && forecast.containsKey(from.plusDays(i))) {
          ArrayNode f = forecast.get(from.plusDays(i)); int m = 0; for (JsonNode x : f) m += x.get("minutes").asInt();
          d.set("items", f); d.put("forecast", true).put("plannedMinutes", m).put("breakMinutes", (m / 25) * 5);
        }
        days.add(d);
      }
      return Json.obj().put("forecastNote", FORECAST_NOTE).set("days", days);
    });
  }

  // ------------------------------------------------------------------ LRN-01/03: forecasts, timetable, time blocks and the calendar
  static final String FORECAST_NOTE = "Days after today are a forecast from today's evidence. The real plan for each day is made that morning and can differ as you practise.";

  /** Budgets and candidates for the days after today that have no plan yet; nothing is written. Today's planned items count as taken. */
  private Map<LocalDate, ArrayNode> forecast(Connection c, Principal p, LocalDate today, int days) throws Exception {
    Map<LocalDate, ArrayNode> out = new LinkedHashMap<>();
    var prof = Db.one(c, "SELECT * FROM student_profiles WHERE user_id = ? AND onboarded_at IS NOT NULL", p.userId());
    if (prof.isEmpty()) return out;
    Set<String> taken = new HashSet<>();
    for (var r : Db.query(c, "SELECT kind, ref FROM plan_items WHERE user_id = ? AND plan_date >= ? AND status IN ('PLANNED','DONE')", p.userId(), today)) taken.add(r.str("kind") + ":" + r.str("ref"));
    var ev = ProgressModule.evidence(c, p.userId()); var titles = conceptTitles(c); Instant now = Instant.now();
    int weekly = prof.get().integer("weekly_study_hours"), perWeek = prof.get().integer("study_days_per_week");
    double daily = Math.max(20, Math.min(240, weekly * 60.0 / perWeek));
    for (int i = 1; i < days; i++) {
      LocalDate d = today.plusDays(i);
      if (Db.one(c, "SELECT 1 FROM plan_items WHERE user_id = ? AND plan_date = ? LIMIT 1", p.userId(), d).isPresent()) continue;
      boolean rest = d.getDayOfWeek().getValue() > perWeek;
      double budget = rest ? 15 : daily * 0.85; Integer free = freeMinutes(c, p.userId(), prof.get(), d);
      if (free != null && !rest) budget = Math.min(budget, free * 0.85);
      ArrayNode items = Json.arr(); int used = 0;
      for (Cand cd : candidates(c, p, d, now.plus(Duration.ofDays(i)), ev, titles, taken)) {
        if (used + cd.minutes() > budget) continue;
        used += cd.minutes(); taken.add(cd.kind() + ":" + cd.ref());
        items.addObject().put("kind", cd.kind()).put("ref", cd.ref()).put("title", cd.title()).put("minutes", cd.minutes()).put("status", "FORECAST").put("why", cd.why());
      }
      out.put(d, items);
    }
    return out;
  }

  record Window(java.time.LocalTime from, java.time.LocalTime to, boolean set) {}
  static Window window(Db.Row prof) {
    if (prof.get("study_from") == null) return new Window(Schedule.DEFAULT_FROM, Schedule.DEFAULT_TO, false);
    return new Window(((java.sql.Time) prof.get("study_from")).toLocalTime(), ((java.sql.Time) prof.get("study_to")).toLocalTime(), true);
  }

  /** Weekly timetable entries for that weekday plus one-off blocks on that date. */
  static List<Schedule.Block> busy(Connection c, UUID user, LocalDate date) throws Exception {
    List<Schedule.Block> out = new ArrayList<>();
    for (var r : Db.query(c, "SELECT starts, ends, label, kind FROM timetable_entries WHERE user_id = ? AND day_of_week = ?", user, date.getDayOfWeek().getValue()))
      out.add(new Schedule.Block(((java.sql.Time) r.get("starts")).toLocalTime(), ((java.sql.Time) r.get("ends")).toLocalTime(), r.str("label"), r.str("kind")));
    for (var r : Db.query(c, "SELECT starts, ends, label FROM calendar_blocks WHERE user_id = ? AND on_date = ?", user, date))
      out.add(new Schedule.Block(((java.sql.Time) r.get("starts")).toLocalTime(), ((java.sql.Time) r.get("ends")).toLocalTime(), r.str("label"), "BLOCK"));
    return out;
  }

  /** Free study minutes on a date, or null when the student has set no study hours, timetable or blocks (the plan then uses weekly hours only). */
  static Integer freeMinutes(Connection c, UUID user, Db.Row prof, LocalDate date) throws Exception {
    Window w = window(prof); var b = busy(c, user, date);
    boolean any = w.set() || Db.one(c, "SELECT 1 FROM timetable_entries WHERE user_id = ? LIMIT 1", user).isPresent() || !b.isEmpty();
    return any ? Schedule.minutes(Schedule.free(w.from(), w.to(), b)) : null;
  }

  private ObjectNode dayCalendar(Connection c, Principal p, Db.Row prof, LocalDate d, ArrayNode items) throws Exception {
    Window w = window(prof); var b = busy(c, p.userId(), d);
    List<Schedule.Item> its = new ArrayList<>(); Map<String, ObjectNode> byKey = new LinkedHashMap<>();
    for (JsonNode it : items) {
      if (!it.path("status").asText().equals("PLANNED") && !it.path("status").asText().equals("FORECAST")) continue;
      String key = it.has("id") ? "id:" + it.get("id").asLong() : "f:" + it.get("kind").asText() + ":" + it.get("ref").asText();
      java.time.LocalTime pin = it.hasNonNull("startTime") ? java.time.LocalTime.parse(it.get("startTime").asText()) : null;
      its.add(new Schedule.Item(key, it.get("minutes").asInt(), pin)); byKey.put(key, ((ObjectNode) it).deepCopy());
    }
    var day = Schedule.place(w.from(), w.to(), b, its);
    ObjectNode n = Json.obj().put("date", d.toString()).put("studyFrom", w.from().toString()).put("studyTo", w.to().toString()).put("studyHoursSet", w.set()).put("freeMinutes", day.freeMinutes());
    ArrayNode bj = n.putArray("busy"); for (var x : b) bj.addObject().put("start", x.start().toString()).put("end", x.end().toString()).put("label", x.label()).put("kind", x.kind());
    ArrayNode sj = n.putArray("slots");
    for (var sl : day.placed()) { ObjectNode o = byKey.get(sl.key()); o.put("start", sl.start().toString()).put("end", sl.end().toString()).put("pinned", sl.pinned()); sj.add(o); }
    ArrayNode uj = n.putArray("unscheduled"); for (String k : day.unscheduled()) uj.add(byKey.get(k));
    return n;
  }

  @GetMapping("/api/v1/plan/calendar")
  public Object calendar(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    int days; try { days = ctx.query("days") == null ? 7 : Integer.parseInt(ctx.query("days")); } catch (NumberFormatException e) { throw ApiException.badRequest("days must be 1-14"); }
    if (days < 1 || days > 14) throw ApiException.badRequest("days must be 1-14");
    final int n = days;
    return db.tx(c -> calendarJson(c, p, n));
  }

  private ObjectNode calendarJson(Connection c, Principal p, int days) throws Exception {
    var prof = Db.one(c, "SELECT * FROM student_profiles WHERE user_id = ? AND onboarded_at IS NOT NULL", p.userId()).orElseThrow(() -> new ApiException(409, "ONBOARDING_REQUIRED", "Complete your study profile first."));
    LocalDate today = LocalDate.now(IST); var fc = forecast(c, p, today, days);
    ArrayNode out = Json.arr();
    for (int i = 0; i < days; i++) {
      LocalDate d = today.plusDays(i); ArrayNode items = (ArrayNode) planJson(c, p, d, false).get("items"); boolean isForecast = false;
      if (items.isEmpty() && fc.containsKey(d)) { items = fc.get(d); isForecast = true; }
      out.add(dayCalendar(c, p, prof, d, items).put("forecast", isForecast));
    }
    ObjectNode o = Json.obj().put("algorithmVersion", Schedule.VERSION).put("forecastNote", FORECAST_NOTE);
    o.put("note", "Times are suggestions inside your study hours, around school, coaching and your own blocks, with a 5-minute break after each item. Pin an item to keep it at a time.");
    o.set("days", out); return o;
  }

  /** iCalendar export of the next 7 days' suggested times, for the student's own calendar app. Contains titles only, no marks. */
  @GetMapping("/api/v1/plan/calendar.ics")
  public Object calendarIcs(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      ObjectNode cal = calendarJson(c, p, 7);
      StringBuilder sb = new StringBuilder("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//NEETIITPro//Study plan//EN\r\nCALSCALE:GREGORIAN\r\n");
      String stamp = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").format(java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC));
      for (JsonNode d : cal.get("days")) for (JsonNode sl : d.get("slots")) {
        LocalDate day = LocalDate.parse(d.get("date").asText());
        var st = java.time.ZonedDateTime.of(day, java.time.LocalTime.parse(sl.get("start").asText()), IST).withZoneSameInstant(java.time.ZoneOffset.UTC);
        var en = java.time.ZonedDateTime.of(day, java.time.LocalTime.parse(sl.get("end").asText()), IST).withZoneSameInstant(java.time.ZoneOffset.UTC);
        var f = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
        String uid = Migrator.sha256(p.userId() + "|" + d.get("date").asText() + "|" + sl.path("kind").asText() + "|" + sl.path("ref").asText()).substring(0, 24) + "@neetiitpro";
        sb.append("BEGIN:VEVENT\r\nUID:").append(uid).append("\r\nDTSTAMP:").append(stamp).append("\r\nDTSTART:").append(f.format(st)).append("\r\nDTEND:").append(f.format(en))
            .append("\r\nSUMMARY:").append(icsText(sl.path("title").asText())).append(d.path("forecast").asBoolean() ? " (forecast)" : "").append("\r\nEND:VEVENT\r\n");
      }
      sb.append("END:VCALENDAR\r\n");
      return new Http.Text("text/calendar; charset=utf-8", sb.toString());
    });
  }
  static String icsText(String s) { return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", " ").replace("\r", " "); }

  /** Pins a planned item to a time today or later (inside the study hours and clear of busy blocks), or unpins it with null. */
  @PostMapping("/api/v1/plan/items/{iid}/schedule")
  public Object schedule(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    long iid; try { iid = Long.parseLong(ctx.param("iid")); } catch (NumberFormatException e) { throw ApiException.notFound("Plan item"); }
    JsonNode b = ctx.body();
    java.time.LocalTime at = null;
    if (b.hasNonNull("startTime")) { try { at = java.time.LocalTime.parse(b.get("startTime").asText()); } catch (Exception e) { throw ApiException.badRequest("startTime must be HH:MM"); } }
    final java.time.LocalTime start = at;
    return db.tx(c -> {
      var it = Db.one(c, "SELECT * FROM plan_items WHERE id = ? AND user_id = ? FOR UPDATE", iid, p.userId()).orElseThrow(() -> ApiException.notFound("Plan item"));
      if (!it.str("status").equals("PLANNED")) throw ApiException.conflict("NOT_PLANNED", "Only planned items can be given a time.");
      LocalDate d = ((java.sql.Date) it.get("plan_date")).toLocalDate();
      if (d.isBefore(LocalDate.now(IST))) throw ApiException.conflict("PAST_DAY", "That day has passed.");
      if (start != null) {
        var prof = Db.one(c, "SELECT * FROM student_profiles WHERE user_id = ?", p.userId()).orElseThrow();
        Window w = window(prof); List<Schedule.Block> taken = new ArrayList<>(busy(c, p.userId(), d));
        for (var o : Db.query(c, "SELECT start_time, minutes FROM plan_items WHERE user_id = ? AND plan_date = ? AND status = 'PLANNED' AND start_time IS NOT NULL AND id <> ?", p.userId(), d, iid)) {
          var s0 = ((java.sql.Time) o.get("start_time")).toLocalTime(); taken.add(new Schedule.Block(s0, s0.plusMinutes(o.integer("minutes")), "pinned", "ITEM"));
        }
        if (!Schedule.fits(w.from(), w.to(), taken, start, it.integer("minutes")))
          throw ApiException.conflict("CLASHES", "That time is outside your study hours (" + w.from() + "-" + w.to() + ") or overlaps school, coaching, a block or another pinned item.");
      }
      Db.update(c, "UPDATE plan_items SET start_time = ?, updated_at = now() WHERE id = ?", start == null ? null : java.sql.Time.valueOf(start), iid);
      Db.update(c, "INSERT INTO plan_item_history(plan_item_id, actor_id, actor_role, action, reason) VALUES (?,?,'STUDENT','SCHEDULE',?)", iid, p.userId(), start == null ? "unpinned" : "pinned at " + start);
      return Json.obj().put("ok", true).put("startTime", start == null ? null : start.toString());
    });
  }

  private static java.time.LocalTime time(JsonNode b, String f) {
    try { return java.time.LocalTime.parse(b.path(f).asText("")); } catch (Exception e) { throw ApiException.badRequest(f + " must be HH:MM"); }
  }

  @GetMapping("/api/v1/me/timetable")
  public Object timetable(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM timetable_entries WHERE user_id = ? ORDER BY day_of_week, starts", p.userId()))
        arr.addObject().put("id", r.str("id")).put("dayOfWeek", r.integer("day_of_week")).put("start", r.get("starts").toString().substring(0, 5)).put("end", r.get("ends").toString().substring(0, 5)).put("kind", r.str("kind")).put("label", r.str("label"));
      ArrayNode blocks = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM calendar_blocks WHERE user_id = ? AND on_date >= ? ORDER BY on_date, starts LIMIT 100", p.userId(), LocalDate.now(IST)))
        blocks.addObject().put("id", r.str("id")).put("date", r.get("on_date").toString()).put("start", r.get("starts").toString().substring(0, 5)).put("end", r.get("ends").toString().substring(0, 5)).put("label", r.str("label"));
      ObjectNode out = Json.obj(); out.set("timetable", arr); out.set("blocks", blocks);
      out.put("note", "Your timetable and blocks are private to you. They only change how much is planned and when it is suggested.");
      return out;
    });
  }

  @PostMapping("/api/v1/me/timetable")
  public Object addTimetable(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT); JsonNode b = ctx.body();
    int dow = b.path("dayOfWeek").asInt(0); String kind = b.path("kind").asText("SCHOOL"), label = b.path("label").asText("").trim();
    if (dow < 1 || dow > 7) throw ApiException.badRequest("dayOfWeek must be 1 (Monday) to 7 (Sunday)");
    if (!Set.of("SCHOOL", "COACHING", "TRAVEL", "OTHER").contains(kind)) throw ApiException.badRequest("kind must be SCHOOL, COACHING, TRAVEL or OTHER");
    if (label.isEmpty() || label.length() > 60) throw ApiException.badRequest("label must be 1-60 characters");
    var s0 = time(b, "start"); var e0 = time(b, "end");
    if (!e0.isAfter(s0)) throw ApiException.badRequest("end must be after start");
    return db.tx(c -> {
      if (Db.one(c, "SELECT count(*) AS n FROM timetable_entries WHERE user_id = ?", p.userId()).orElseThrow().integer("n") >= 60) throw ApiException.badRequest("At most 60 timetable entries");
      UUID tid = UUID.randomUUID();
      Db.update(c, "INSERT INTO timetable_entries(id, user_id, day_of_week, starts, ends, kind, label) VALUES (?,?,?,?,?,?,?)", tid, p.userId(), dow, java.sql.Time.valueOf(s0), java.sql.Time.valueOf(e0), kind, label);
      ctx.status(201); return Json.obj().put("id", tid.toString());
    });
  }

  @DeleteMapping("/api/v1/me/timetable/{tid}")
  public Object deleteTimetable(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT); UUID tid = IdentityModule.parseUuid(ctx.param("tid"));
    return db.tx(c -> { if (Db.update(c, "DELETE FROM timetable_entries WHERE id = ? AND user_id = ?", tid, p.userId()) == 0) throw ApiException.notFound("Timetable entry"); return Json.obj().put("deleted", true); });
  }

  @PostMapping("/api/v1/me/calendar-blocks")
  public Object addBlock(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT); JsonNode b = ctx.body();
    LocalDate d; try { d = LocalDate.parse(b.path("date").asText("")); } catch (Exception e) { throw ApiException.badRequest("date must be YYYY-MM-DD"); }
    if (d.isBefore(LocalDate.now(IST)) || d.isAfter(LocalDate.now(IST).plusDays(120))) throw ApiException.badRequest("date must be today or within the next 120 days");
    String label = b.path("label").asText("").trim(); if (label.isEmpty() || label.length() > 60) throw ApiException.badRequest("label must be 1-60 characters");
    var s0 = time(b, "start"); var e0 = time(b, "end"); if (!e0.isAfter(s0)) throw ApiException.badRequest("end must be after start");
    return db.tx(c -> {
      if (Db.one(c, "SELECT count(*) AS n FROM calendar_blocks WHERE user_id = ? AND on_date >= ?", p.userId(), LocalDate.now(IST)).orElseThrow().integer("n") >= 100) throw ApiException.badRequest("At most 100 upcoming blocks");
      UUID bid = UUID.randomUUID();
      Db.update(c, "INSERT INTO calendar_blocks(id, user_id, on_date, starts, ends, label) VALUES (?,?,?,?,?,?)", bid, p.userId(), d, java.sql.Time.valueOf(s0), java.sql.Time.valueOf(e0), label);
      ctx.status(201); return Json.obj().put("id", bid.toString());
    });
  }

  @DeleteMapping("/api/v1/me/calendar-blocks/{bid}")
  public Object deleteBlock(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT); UUID bid = IdentityModule.parseUuid(ctx.param("bid"));
    return db.tx(c -> { if (Db.update(c, "DELETE FROM calendar_blocks WHERE id = ? AND user_id = ?", bid, p.userId()) == 0) throw ApiException.notFound("Block"); return Json.obj().put("deleted", true); });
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
  /** Brings wrong practice answers and released test mistakes into the notebook (also used by practice's "redo my mistakes"). */
  public static void syncNotebook(Connection c, Principal p) throws Exception {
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

  @GetMapping("/api/v1/notebook")
  public Object notebook(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    String show = ctx.query("show");
    return db.tx(c -> {
      syncNotebook(c, p);
      Map<String, String> titles = conceptTitles(c);
      ArrayNode arr = Json.arr(); Map<String, Integer> byCause = new TreeMap<>();
      String filter = "open".equals(show) ? " AND n.reviewed_at IS NULL" : "unfixed".equals(show) ? " AND n.resolved_at IS NULL" : "";
      for (var r : Db.query(c, "SELECT n.*, qv.stem FROM error_notebook n JOIN question_versions qv ON qv.question_id = n.question_id AND qv.version = n.question_version WHERE n.user_id = ?" + filter + " ORDER BY n.created_at DESC LIMIT 200", p.userId())) {
        ObjectNode n = arr.addObject(); n.put("id", ((Number) r.get("id")).longValue()); n.put("source", r.str("source")); n.put("questionId", r.str("question_id")); n.put("stem", r.str("stem"));
        n.put("conceptCode", r.str("concept_code")); n.put("conceptTitle", titles.getOrDefault(r.str("concept_code"), r.str("concept_code"))); n.put("outcome", r.str("outcome"));
        n.put("suggestedCause", r.str("suggested_cause")); n.put("cause", r.str("cause")); n.put("note", r.str("note")); n.put("reviewed", r.get("reviewed_at") != null); n.put("createdAt", r.instant("created_at").toString());
        n.put("fixed", r.get("resolved_at") != null);
        if (r.str("cause") != null) byCause.merge(r.str("cause"), 1, Integer::sum);
      }
      ObjectNode out = Json.obj(); out.set("entries", arr); out.set("byCause", Json.obj().setAll(toNode(byCause)));
      // learning engine (26 Dec 2026): open = not yet answered correctly again; the pattern is taken from the causes of open entries
      var sum = Db.one(c, """
          SELECT count(DISTINCT question_id) FILTER (WHERE resolved_at IS NULL) AS open,
                 count(*) FILTER (WHERE created_at > now() - interval '7 days') AS logged_week,
                 count(DISTINCT question_id) FILTER (WHERE resolved_at > now() - interval '7 days') AS fixed_week,
                 count(DISTINCT question_id) FILTER (WHERE resolved_at IS NOT NULL) AS fixed_all, count(DISTINCT question_id) AS total
          FROM error_notebook WHERE user_id = ?""", p.userId()).orElseThrow();
      ObjectNode s2 = out.putObject("summary");
      for (String k : new String[] {"open", "logged_week", "fixed_week", "fixed_all", "total"}) s2.put(k.replace("_w", "W").replace("_a", "A"), ((Number) sum.get(k)).intValue());
      Map<String, Integer> openCause = new LinkedHashMap<>();
      for (var r : Db.query(c, "SELECT cause, count(*) AS n FROM error_notebook WHERE user_id = ? AND resolved_at IS NULL AND cause IS NOT NULL GROUP BY cause ORDER BY n DESC, cause", p.userId()))
        openCause.put(r.str("cause"), ((Number) r.get("n")).intValue());
      out.set("openByCause", Json.obj().setAll(toNode(openCause)));
      String top = openCause.isEmpty() ? null : openCause.keySet().iterator().next();
      out.put("pattern", top == null ? (((Number) sum.get("open")).intValue() == 0 ? "No open mistakes. Keep going, and tap the reason whenever an answer goes wrong."
              : "Tap why each open mistake happened; the pattern appears here once a few are named.")
          : "Most of your open mistakes are '" + CAUSE_WORDS.get(top) + "' mistakes. " + CAUSE_TIPS.get(top));
      out.put("note", "“Suggested cause” is a guess from how you answered. “Your cause” is what you decide, and only that is counted below.");
      return out;
    });
  }

  private static ObjectNode toNode(Map<String, Integer> m) { ObjectNode n = Json.obj(); m.forEach(n::put); return n; }

  @PostMapping("/api/v1/notebook/{nid}")
  public Object classify(Http.Ctx ctx) throws Exception {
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

  static final Map<String, String> CAUSE_WORDS = Map.of("KNOWLEDGE_GAP", "didn't know the idea", "MISCONCEPTION", "believed something wrong",
      "CALCULATION", "calculation", "READING", "misread the question", "TIME_PRESSURE", "ran out of time", "GUESSING", "guessed");
  static final Map<String, String> CAUSE_TIPS = Map.of(
      "KNOWLEDGE_GAP", "Learn the idea from the chapter's 'Learn from scratch' lesson, then answer the question again tomorrow without help.",
      "MISCONCEPTION", "Open My gaps: it names the wrong belief and the right idea. Fix that one idea and several questions get easier.",
      "CALCULATION", "Slow down on arithmetic: write each step, keep units, and estimate the answer before calculating.",
      "READING", "Underline what is asked and the units before solving; watch words like 'not', 'maximum' and 'in the nth second'.",
      "TIME_PRESSURE", "Practise this type under a timer and learn the shortcut from the worked examples.",
      "GUESSING", "A guess means a gap: read the concept and solve two similar questions before moving on.");

  /** One tap under a wrong answer: name the cause of the open notebook entry for this question (learning engine, 26 Dec 2026). */
  @PostMapping("/api/v1/notebook/by-question")
  public Object classifyByQuestion(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    JsonNode b = ctx.body();
    String qid = b.path("questionId").asText(""), cause = b.path("cause").asText(""), note = b.hasNonNull("note") ? b.get("note").asText().strip() : null;
    if (!CAUSES.contains(cause)) throw ApiException.badRequest("cause must be one of " + new TreeSet<>(CAUSES));
    if (note != null && note.length() > 500) throw ApiException.badRequest("note is limited to 500 characters");
    return db.tx(c -> {
      syncNotebook(c, p);
      int n = Db.update(c, "UPDATE error_notebook SET cause = ?, note = COALESCE(?, note) WHERE user_id = ? AND question_id = ? AND resolved_at IS NULL", cause, note == null || note.isEmpty() ? null : note, p.userId(), qid);
      if (n == 0) throw ApiException.notFound("Open notebook entry for this question");
      return Json.obj().put("ok", true).put("tip", CAUSE_TIPS.get(cause));
    });
  }

  @PostMapping("/api/v1/notebook/{nid}/review")
  public Object markReviewed(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    long nid; try { nid = Long.parseLong(ctx.param("nid")); } catch (NumberFormatException e) { throw ApiException.notFound("Entry"); }
    return db.tx(c -> { if (Db.update(c, "UPDATE error_notebook SET reviewed_at = now() WHERE id = ? AND user_id = ?", nid, p.userId()) != 1) throw ApiException.notFound("Entry"); return Json.obj().put("ok", true); });
  }

  // ------------------------------------------------------------------ outcome measures (descriptive; four separate signals)
  @GetMapping("/api/v1/progress/outcomes")
  public Object outcomes(Http.Ctx ctx) {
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
