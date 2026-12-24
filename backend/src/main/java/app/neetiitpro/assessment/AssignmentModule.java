package app.neetiitpro.assessment;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import app.neetiitpro.practice.PracticeModule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Phase 3 teacher/institute tooling: blueprint-based test assembly, tenant-built tests, scheduled assignments with windows,
 * a gradebook, and explicit audited regrading. Scope is the caller's institute (class/batch rosters arrive in Phase 6).
 */
public final class AssignmentModule {
  private static final Role[] STAFF = {Role.TEACHER, Role.INSTITUTE_ADMIN};
  private static final ObjectNode PRACTICE_SCHEME = (ObjectNode) Json.parse("""
      {"id":"neetiitpro-practice-v1","label":"+4 correct / -1 wrong / 0 unanswered (practice scheme)","rules":{
       "SINGLE":{"correct":"4","wrong":"-1","unanswered":"0"},"NUMERIC":{"correct":"4","wrong":"-1","unanswered":"0"},
       "MULTI":{"correct":"4","wrong":"-2","unanswered":"0","partialPolicy":"PER_CORRECT_OPTION_IF_NO_WRONG","partialPerOption":"1"}}}""");

  private final Db db;
  private final IdentityModule id;

  /**
   * SQL condition (one `?` for the student id): an assignment is visible to a student if it is institute-wide or targets a
   * class they belong to, and, when it targets a group of that class, only if they are in the group.
   */
  public static String visibleTo(String alias) {
    return "EXISTS (SELECT 1 FROM (SELECT ?::uuid AS sid) vt WHERE (" + alias + ".class_id IS NULL OR EXISTS (SELECT 1 FROM class_members cm WHERE cm.class_id = " + alias + ".class_id AND cm.student_id = vt.sid))"
        + " AND (" + alias + ".group_id IS NULL OR EXISTS (SELECT 1 FROM class_group_members gm WHERE gm.group_id = " + alias + ".group_id AND gm.student_id = vt.sid)))";
  }

  /** Teachers act only on classes they teach; institute admins on every class of their institute. */
  public static boolean mayManageClass(Connection c, Principal p, UUID classId) throws Exception {
    if (Db.one(c, "SELECT 1 FROM classes WHERE id = ? AND tenant_id = ?", classId, p.tenantId()).isEmpty()) return false;
    return p.has(Role.INSTITUTE_ADMIN) || Db.one(c, "SELECT 1 FROM class_teachers WHERE class_id = ? AND teacher_id = ?", classId, p.userId()).isPresent();
  }

  public AssignmentModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) {
    http.route("POST", "/api/v1/teacher/tests/assemble", this::assemblePreview);
    http.route("POST", "/api/v1/teacher/tests", this::createTest);
    http.route("GET", "/api/v1/teacher/tests", this::listTests);
    http.route("POST", "/api/v1/teacher/assignments", this::createAssignment);
    http.route("GET", "/api/v1/teacher/assignments", this::listAssignments);
    http.route("GET", "/api/v1/teacher/assignments/{aid}/results", this::results);
    http.route("POST", "/api/v1/teacher/tests/{tid}/regrade", this::regrade);
    http.route("POST", "/api/v1/teacher/assignments/{aid}/remedial", this::remedial);
  }

  // ------------------------------------------------------------------ scheme resolution
  record Resolved(ObjectNode scheme, String examProfileId, String label) {}

  /** "PRACTICE" or "profile:<id>". A draft profile yields a clearly labelled, non-official scheme; a profile without a scheme is refused. */
  private Resolved resolveScheme(Connection c, String source) throws Exception {
    if (source.equals("PRACTICE")) return new Resolved(PRACTICE_SCHEME.deepCopy(), null, "Practice scheme. Not an official exam simulation. Raw marks only.");
    if (!source.startsWith("profile:")) throw ApiException.badRequest("schemeSource must be PRACTICE or profile:<exam profile id>");
    var prof = Db.one(c, "SELECT id, status, rules FROM exam_profiles WHERE id = ?", source.substring(8)).orElseThrow(() -> ApiException.notFound("Exam profile"));
    JsonNode scheme = prof.json("rules").get("scheme");
    if (scheme == null || scheme.isNull()) throw new ApiException(409, "NO_VERIFIED_SCHEME", "Profile " + prof.str("id") + " has no scoring scheme yet (its paper-specific rules are not extracted and reviewed), so tests cannot be built from it.");
    ScoringEngine.Scheme.fromJson(scheme); // must be well-formed
    String label = prof.str("status").equals("VERIFIED") ? "Scheme from exam profile " + prof.str("id") + ". Raw marks only."
        : "Scheme from DRAFT exam profile " + prof.str("id") + " (not yet verified by a human reviewer). Not an official simulation. Raw marks only.";
    return new Resolved((ObjectNode) scheme.deepCopy(), prof.str("id"), label);
  }

  private static Set<String> allowedTypes(JsonNode scheme) { Set<String> s = new HashSet<>(); scheme.path("rules").fieldNames().forEachRemaining(s::add); return s; }

  // ------------------------------------------------------------------ blueprint assembler
  private static String bucket(int difficulty) { return difficulty <= 2 ? "easy" : difficulty == 3 ? "medium" : "hard"; }

  /** Largest-remainder allocation of `count` over the mix so targets always sum exactly to count. */
  static Map<String, Integer> allocate(int count, JsonNode mix) {
    Map<String, Integer> out = new LinkedHashMap<>(); Map<String, Double> frac = new LinkedHashMap<>();
    double total = 0; for (String b : List.of("easy", "medium", "hard")) total += Math.max(0, mix.path(b).asDouble(0));
    if (total <= 0) throw ApiException.badRequest("difficultyMix needs at least one positive share");
    int used = 0;
    for (String b : List.of("easy", "medium", "hard")) { double share = Math.max(0, mix.path(b).asDouble(0)) / total * count; out.put(b, (int) Math.floor(share)); frac.put(b, share - Math.floor(share)); used += out.get(b); }
    List<String> order = new ArrayList<>(frac.keySet()); order.sort((x, y) -> Double.compare(frac.get(y), frac.get(x)));
    for (int i = 0; used < count; i++, used++) out.merge(order.get(i % order.size()), 1, Integer::sum);
    return out;
  }

  private ObjectNode assemble(Connection c, Principal p, JsonNode bp) throws Exception {
    Resolved rs = resolveScheme(c, bp.path("schemeSource").asText("PRACTICE"));
    Set<String> typesOk = allowedTypes(rs.scheme());
    JsonNode blocks = bp.path("subjects");
    if (!blocks.isArray() || blocks.isEmpty() || blocks.size() > 6) throw ApiException.badRequest("subjects must list 1-6 sections, each with subject and count");
    int maxUses = bp.has("maxQuestionUses") ? bp.get("maxQuestionUses").asInt() : Integer.MAX_VALUE;
    JsonNode mix = bp.get("difficultyMix");
    Random rnd = new Random(bp.path("seed").asLong(1));
    Map<String, Integer> uses = new HashMap<>();
    for (var r : Db.query(c, "SELECT q AS qid, count(*) AS n FROM (SELECT jsonb_array_elements_text(question_ids) AS q FROM tests WHERE tenant_id IS NULL OR tenant_id = ?) x GROUP BY q", p.tenantId())) uses.put(r.str("qid"), r.integer("n"));
    List<Db.Row> all = Db.query(c, "SELECT ci.item_id, ci.subject, ci.concept_code, qv.qtype, qv.difficulty, qv.passage_id " + PracticeModule.VISIBLE_QUESTIONS, p.tenantId(), p.demoContentEnabled());

    ArrayNode selected = Json.arr(), report = Json.arr(), warnings = Json.arr(); boolean ok = true; Set<String> chosenIds = new HashSet<>();
    for (JsonNode b : blocks) {
      String subject = b.path("subject").asText("").toUpperCase(); int count = b.path("count").asInt(0);
      if (count < 1 || count > 200) throw ApiException.badRequest("count must be 1-200 for each section");
      Set<String> wantTypes = new HashSet<>(); b.path("types").forEach(t -> wantTypes.add(t.asText()));
      Set<String> wantConcepts = new HashSet<>(); b.path("conceptCodes").forEach(t -> wantConcepts.add(t.asText()));
      List<Db.Row> pool = new ArrayList<>();
      for (var q : all) {
        if (!q.str("subject").equals(subject) || chosenIds.contains(q.str("item_id")) || !typesOk.contains(q.str("qtype"))) continue;
        if (!wantTypes.isEmpty() && !wantTypes.contains(q.str("qtype"))) continue;
        if (!wantConcepts.isEmpty() && !wantConcepts.contains(q.str("concept_code"))) continue;
        if (uses.getOrDefault(q.str("item_id"), 0) >= maxUses) continue;
        pool.add(q);
      }
      Collections.shuffle(pool, rnd); // seeded: same blueprint and seed give the same paper
      List<Db.Row> chosen = new ArrayList<>(); Set<String> covered = new HashSet<>();
      Map<String, Integer> target = mix == null ? null : allocate(count, mix);
      // linked passages (ASM-07): a passage's questions are taken together or not at all, and stay next to each other
      if (target != null) for (String bk : List.of("easy", "medium", "hard")) while (target.get(bk) > 0) {
        Db.Row best = pick(pool, uses, covered, bk); if (best == null) break;
        List<Db.Row> u = unit(best, pool);
        if (chosen.size() + u.size() > count) { pool.removeAll(u); continue; }
        for (var m : u) { chosen.add(m); pool.remove(m); covered.add(m.str("concept_code")); target.merge(bucket(m.integer("difficulty")), -1, Integer::sum); }
      }
      boolean mixMissed = target != null && target.values().stream().anyMatch(v -> v > 0);
      while (chosen.size() < count) {
        Db.Row best = pick(pool, uses, covered, null); if (best == null) break;
        List<Db.Row> u = unit(best, pool);
        if (chosen.size() + u.size() > count) { pool.removeAll(u); continue; }
        for (var m : u) { chosen.add(m); pool.remove(m); covered.add(m.str("concept_code")); }
      }
      Map<String, Integer> unitMin = new HashMap<>();
      for (var r : chosen) unitMin.merge(unitKey(r), r.integer("difficulty"), Math::min);
      chosen.sort(Comparator.comparingInt((Db.Row r) -> unitMin.get(unitKey(r))).thenComparing(AssignmentModule::unitKey).thenComparingInt(r -> r.integer("difficulty")).thenComparing(r -> r.str("item_id")));
      ObjectNode rep = report.addObject(); rep.put("subject", subject); rep.put("requested", count); rep.put("selected", chosen.size()); rep.put("shortfall", count - chosen.size());
      rep.put("conceptsCovered", covered.size());
      ObjectNode dist = rep.putObject("difficulty"); for (String bk : List.of("easy", "medium", "hard")) dist.put(bk, (int) chosen.stream().filter(r -> bucket(r.integer("difficulty")).equals(bk)).count());
      if (chosen.size() < count) { ok = false; warnings.add(subject + ": only " + chosen.size() + " eligible questions for " + count + " requested (scheme types, concept filter, exposure limit and published content all narrow the pool)."); }
      if (mixMissed) warnings.add(subject + ": the requested difficulty mix could not be met exactly; the closest available questions were used.");
      for (var r : chosen) { chosenIds.add(r.str("item_id")); selected.addObject().put("id", r.str("item_id")).put("subject", subject).put("conceptCode", r.str("concept_code")).put("type", r.str("qtype")).put("difficulty", r.integer("difficulty")).put("previousUses", uses.getOrDefault(r.str("item_id"), 0)).put("passageId", r.str("passage_id")); }
    }
    ObjectNode out = Json.obj(); out.set("selected", selected); out.set("report", report); out.set("warnings", warnings); out.put("complete", ok);
    out.put("schemeLabel", rs.label()); out.put("schemeTypes", String.join(", ", new TreeSet<>(typesOk)));
    return out;
  }

  private static String unitKey(Db.Row r) { return r.get("passage_id") == null ? "q:" + r.str("item_id") : "p:" + r.str("passage_id"); }

  /** The candidate together with every other eligible question of the same passage (just the candidate when it has none). */
  private static List<Db.Row> unit(Db.Row best, List<Db.Row> pool) {
    if (best.get("passage_id") == null) return List.of(best);
    List<Db.Row> u = new ArrayList<>(); for (var q : pool) if (best.str("passage_id").equals(q.str("passage_id"))) u.add(q);
    u.sort(Comparator.comparing(r -> r.str("item_id")));
    return u;
  }

  /** Puts the questions of each passage next to each other, at the place of the passage's first question; other order kept. */
  static List<String> groupPassages(List<String> ids, Map<String, String> passageOf) {
    List<String> out = new ArrayList<>(); Set<String> done = new HashSet<>();
    for (String q : ids) {
      if (done.contains(q)) continue;
      String pid = passageOf.get(q);
      if (pid == null) { out.add(q); done.add(q); continue; }
      for (String r : ids) if (pid.equals(passageOf.get(r)) && done.add(r)) out.add(r);
    }
    return out;
  }

  /** Best candidate: prefers concepts not yet covered, then the least-used question; ties keep the seeded shuffle order. */
  private static Db.Row pick(List<Db.Row> pool, Map<String, Integer> uses, Set<String> covered, String bucket) {
    Db.Row best = null; int bestKey = Integer.MAX_VALUE;
    for (var q : pool) {
      if (bucket != null && !bucket(q.integer("difficulty")).equals(bucket)) continue;
      int key = (covered.contains(q.str("concept_code")) ? 1_000_000 : 0) + uses.getOrDefault(q.str("item_id"), 0);
      if (key < bestKey) { best = q; bestKey = key; }
    }
    return best;
  }

  private Object assemblePreview(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF);
    JsonNode bp = ctx.body();
    return db.tx(c -> assemble(c, p, bp));
  }

  // ------------------------------------------------------------------ tests owned by the institute
  private Object createTest(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF);
    JsonNode b = ctx.body();
    String title = b.path("title").asText("").trim();
    int duration = b.path("durationSec").asInt(0);
    if (title.length() < 3 || title.length() > 120) throw ApiException.badRequest("title must be 3-120 characters");
    if (duration < 60 || duration > 21600) throw ApiException.badRequest("durationSec must be between 60 and 21600");
    JsonNode ids = b.path("questionIds");
    if (!ids.isArray() || ids.isEmpty() || ids.size() > 200) throw ApiException.badRequest("questionIds must list 1-200 questions");
    return db.tx(c -> {
      Resolved rs = resolveScheme(c, b.path("schemeSource").asText("PRACTICE"));
      Set<String> typesOk = allowedTypes(rs.scheme()), seen = new HashSet<>(); boolean demo = false; List<String> order = new ArrayList<>(); Map<String, String> passageOf = new HashMap<>();
      for (JsonNode q : ids) {
        String qid = q.asText();
        if (!seen.add(qid)) throw ApiException.badRequest("Question " + qid + " is listed twice");
        var row = Db.one(c, "SELECT ci.item_id, ci.academic_status, qv.qtype, qv.passage_id " + PracticeModule.VISIBLE_QUESTIONS + " AND ci.item_id = ?", p.tenantId(), p.demoContentEnabled(), qid)
            .orElseThrow(() -> ApiException.badRequest("Question " + qid + " is not available to your institute"));
        if (!typesOk.contains(row.str("qtype"))) throw ApiException.badRequest("Question " + qid + " is of type " + row.str("qtype") + ", which the chosen scheme does not define");
        demo |= row.str("academic_status").equals("DEMO_REVIEW_PENDING"); order.add(qid);
        if (row.get("passage_id") != null) passageOf.put(qid, row.str("passage_id"));
      }
      ArrayNode qids = Json.arr(); groupPassages(order, passageOf).forEach(qids::add); // ASM-07: a passage's questions sit together
      String tid = "t-" + UUID.randomUUID().toString().substring(0, 8);
      Db.update(c, "INSERT INTO tests(id, tenant_id, title, label, exam_profile_id, scheme, duration_sec, question_ids, solution_release, demo, assigned_only, created_by, blueprint) VALUES (?,?,?,?,?,?::jsonb,?,?::jsonb,'AFTER_SUBMIT',?,true,?,?::jsonb)",
          tid, p.tenantId(), title, rs.label() + (demo ? " Contains demo questions whose academic review is pending." : ""), rs.examProfileId(), rs.scheme(), duration, qids, demo, p.userId(), b.get("blueprint"));
      Db.audit(c, p.tenantId(), p.userId(), "test.create", "TEST", tid, Json.obj().put("questions", qids.size()).put("scheme", rs.scheme().path("id").asText()));
      ctx.status(201);
      return Json.obj().put("id", tid).put("title", title).put("questionCount", qids.size()).put("label", rs.label()).put("demo", demo);
    });
  }

  private Object listTests(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STAFF);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var t : Db.query(c, "SELECT t.id, t.title, t.label, t.duration_sec, jsonb_array_length(t.question_ids) AS n, t.demo, (SELECT count(*) FROM test_assignments a WHERE a.test_id = t.id AND a.tenant_id = ?) AS assignments FROM tests t WHERE t.tenant_id = ? OR (t.tenant_id IS NULL AND (NOT t.demo OR ?)) ORDER BY t.title", p.tenantId(), p.tenantId(), p.demoContentEnabled()))
        arr.addObject().put("id", t.str("id")).put("title", t.str("title")).put("label", t.str("label")).put("durationSec", t.integer("duration_sec")).put("questionCount", t.integer("n")).put("demo", t.bool("demo")).put("assignments", t.integer("assignments"));
      return Json.obj().set("tests", arr);
    });
  }

  // ------------------------------------------------------------------ assignments and gradebook
  private Object createAssignment(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF);
    JsonNode b = ctx.body();
    Instant opens, closes;
    try { opens = Instant.parse(b.path("opensAt").asText()); closes = Instant.parse(b.path("closesAt").asText()); } catch (Exception e) { throw ApiException.badRequest("opensAt and closesAt must be ISO-8601 instants, e.g. 2026-11-02T04:30:00Z"); }
    String release = b.path("solutionRelease").asText("AFTER_WINDOW");
    if (!release.equals("AFTER_SUBMIT") && !release.equals("AFTER_WINDOW")) throw ApiException.badRequest("solutionRelease must be AFTER_SUBMIT or AFTER_WINDOW");
    return db.tx(c -> {
      var t = Db.one(c, "SELECT * FROM tests WHERE id = ? AND (tenant_id IS NULL OR tenant_id = ?) AND (NOT demo OR ?)", b.path("testId").asText(""), p.tenantId(), p.demoContentEnabled()).orElseThrow(() -> ApiException.notFound("Test"));
      if (!closes.isAfter(opens)) throw ApiException.badRequest("closesAt must be after opensAt");
      if (Duration.between(opens, closes).getSeconds() < t.integer("duration_sec")) throw ApiException.badRequest("The window must be at least as long as the test (" + t.integer("duration_sec") / 60 + " minutes) so every student can get the full time");
      UUID aid = UUID.randomUUID(); UUID classId = null, groupId = null;
      if (b.hasNonNull("classId")) { classId = IdentityModule.parseUuid(b.get("classId").asText()); if (!mayManageClass(c, p, classId)) throw ApiException.notFound("Class"); }
      else if (!p.has(Role.INSTITUTE_ADMIN)) throw ApiException.badRequest("Choose the class this test is for. Only institute admins can assign to the whole institute.");
      if (b.hasNonNull("groupId")) { // TCH-01: work for one group of the class
        if (classId == null) throw ApiException.badRequest("A group assignment needs the group's classId too");
        groupId = IdentityModule.parseUuid(b.get("groupId").asText());
        if (Db.one(c, "SELECT 1 FROM class_groups WHERE id = ? AND class_id = ?", groupId, classId).isEmpty()) throw ApiException.badRequest("That group is not part of this class");
        if (Db.one(c, "SELECT count(*) AS n FROM class_group_members WHERE group_id = ?", groupId).orElseThrow().integer("n") == 0) throw ApiException.badRequest("That group has no students yet");
      }
      Db.update(c, "INSERT INTO test_assignments(id, tenant_id, test_id, created_by, opens_at, closes_at, solution_release, note, class_id, group_id) VALUES (?,?,?,?,?,?,?,?,?,?)", aid, p.tenantId(), t.str("id"), p.userId(), opens, closes, release, b.path("note").asText(null), classId, groupId);
      Db.audit(c, p.tenantId(), p.userId(), "assignment.create", "TEST", t.str("id"), Json.obj().put("assignment", aid.toString()).put("opens", opens.toString()).put("closes", closes.toString()).put("group", groupId == null ? null : groupId.toString()));
      ctx.status(201);
      return Json.obj().put("id", aid.toString()).put("testId", t.str("id")).put("opensAt", opens.toString()).put("closesAt", closes.toString()).put("solutionRelease", release).put("groupId", groupId == null ? null : groupId.toString());
    });
  }

  private Object listAssignments(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STAFF);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var a : Db.query(c, """
          SELECT a.*, t.title, g.name AS group_name, (SELECT count(*) FROM test_attempts x WHERE x.assignment_id = a.id AND x.status <> 'IN_PROGRESS') AS submitted,
                 (SELECT count(*) FROM test_attempts x WHERE x.assignment_id = a.id AND x.status = 'IN_PROGRESS') AS running
          FROM test_assignments a JOIN tests t ON t.id = a.test_id LEFT JOIN class_groups g ON g.id = a.group_id WHERE a.tenant_id = ?
          AND (? OR a.class_id IN (SELECT class_id FROM class_teachers WHERE teacher_id = ?)) ORDER BY a.opens_at DESC LIMIT 100""", p.tenantId(), p.has(Role.INSTITUTE_ADMIN), p.userId())) {
        Instant now = Instant.now();
        arr.addObject().put("id", a.str("id")).put("testId", a.str("test_id")).put("title", a.str("title")).put("classId", a.str("class_id")).put("opensAt", a.instant("opens_at").toString()).put("closesAt", a.instant("closes_at").toString())
            .put("state", now.isBefore(a.instant("opens_at")) ? "UPCOMING" : now.isBefore(a.instant("closes_at")) ? "OPEN" : "CLOSED").put("solutionRelease", a.str("solution_release")).put("submitted", a.integer("submitted")).put("inProgress", a.integer("running"))
            .put("groupId", a.str("group_id")).put("groupName", a.str("group_name")).put("remedialOf", a.str("remedial_of"));
      }
      return Json.obj().set("assignments", arr);
    });
  }

  private Object results(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STAFF);
    UUID aid = IdentityModule.parseUuid(ctx.param("aid"));
    return db.tx(c -> {
      var a = Db.one(c, "SELECT a.*, t.title FROM test_assignments a JOIN tests t ON t.id = a.test_id WHERE a.id = ? AND a.tenant_id = ?", aid, p.tenantId()).orElseThrow(() -> ApiException.notFound("Assignment"));
      ArrayNode rows = Json.arr(); int submitted = 0; BigDecimal sum = BigDecimal.ZERO;
      UUID cls = a.get("class_id") == null ? null : a.uuid("class_id"), grp = a.get("group_id") == null ? null : a.uuid("group_id");
      if (cls == null && !p.has(Role.INSTITUTE_ADMIN)) throw ApiException.forbidden("Results of an institute-wide assignment are for institute admins");
      if (cls != null && !mayManageClass(c, p, cls)) throw ApiException.notFound("Assignment");
      for (var s : Db.query(c, """
          SELECT u.id AS student_id, u.display_name, x.id AS attempt_id, x.status, x.score, x.max_score, x.submitted_at FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'STUDENT'
          LEFT JOIN test_attempts x ON x.user_id = u.id AND x.assignment_id = ? WHERE u.tenant_id = ? AND u.status = 'ACTIVE'
          AND (?::uuid IS NULL OR EXISTS (SELECT 1 FROM class_members cm WHERE cm.class_id = ?::uuid AND cm.student_id = u.id))
          AND (?::uuid IS NULL OR EXISTS (SELECT 1 FROM class_group_members gm WHERE gm.group_id = ?::uuid AND gm.student_id = u.id)) ORDER BY u.display_name""", aid, p.tenantId(), cls, cls, grp, grp)) {
        ObjectNode n = rows.addObject(); n.put("student", s.str("display_name")).put("studentId", s.str("student_id")).put("attemptId", s.str("attempt_id"));
        n.put("status", s.str("status") == null ? "NOT_STARTED" : s.str("status")); n.put("score", s.str("score")); n.put("maxScore", s.str("max_score"));
        n.put("submittedAt", s.instant("submitted_at") == null ? null : s.instant("submitted_at").toString());
        if (s.str("score") != null && !s.str("status").equals("IN_PROGRESS")) { submitted++; sum = sum.add(new BigDecimal(s.str("score"))); }
      }
      ObjectNode out = Json.obj(); out.put("title", a.str("title")); out.set("rows", rows);
      out.put("submittedCount", submitted); out.put("studentCount", rows.size());
      out.put("meanScore", submitted == 0 ? null : sum.divide(BigDecimal.valueOf(submitted), 2, java.math.RoundingMode.HALF_UP).toPlainString());
      out.put("note", "Scores are raw marks for students of your institute only. This is not a rank or percentile. Class-targeted assignments list only that class (group assignments only that group); institute-wide ones are visible to institute admins only.");
      out.put("groupId", grp == null ? null : grp.toString());
      return out;
    });
  }

  // ------------------------------------------------------------------ TCH-01: generated remedial work
  /**
   * Builds follow-up work from one class assignment: the students who submitted and scored below the threshold, the concepts
   * where those students lost the most marks, and fresh published questions on those concepts (none from the original test,
   * easiest first). With dryRun nothing is written; otherwise it creates a test, a group of those students and an assignment
   * for that group, all audited. Students never see who else is in the group.
   */
  private Object remedial(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF);
    UUID src = IdentityModule.parseUuid(ctx.param("aid")); JsonNode b = ctx.body();
    int threshold = b.path("thresholdPercent").asInt(40), want = b.path("questionCount").asInt(10), maxConcepts = b.path("maxConcepts").asInt(3);
    boolean dry = b.path("dryRun").asBoolean(false);
    if (threshold < 1 || threshold > 100) throw ApiException.badRequest("thresholdPercent must be 1-100");
    if (want < 3 || want > 30) throw ApiException.badRequest("questionCount must be 3-30");
    if (maxConcepts < 1 || maxConcepts > 6) throw ApiException.badRequest("maxConcepts must be 1-6");
    return db.tx(c -> {
      var a = Db.one(c, "SELECT a.*, t.title, t.question_ids FROM test_assignments a JOIN tests t ON t.id = a.test_id WHERE a.id = ? AND a.tenant_id = ?", src, p.tenantId()).orElseThrow(() -> ApiException.notFound("Assignment"));
      if (a.get("class_id") == null) throw ApiException.badRequest("Remedial work is generated for class assignments; this one is institute-wide");
      UUID cls = a.uuid("class_id");
      if (!mayManageClass(c, p, cls)) throw ApiException.notFound("Assignment");
      List<UUID> students = new ArrayList<>(); Map<String, Integer> lostByConcept = new HashMap<>(); Map<String, Double> lostMarks = new HashMap<>();
      for (var x : Db.query(c, """
          SELECT x.user_id, x.score, x.max_score, x.result FROM test_attempts x JOIN class_members cm ON cm.class_id = ? AND cm.student_id = x.user_id
          WHERE x.assignment_id = ? AND x.status <> 'IN_PROGRESS' AND x.max_score > 0 ORDER BY x.user_id""", cls, src)) {
        double pct = new BigDecimal(x.str("score")).doubleValue() * 100 / new BigDecimal(x.str("max_score")).doubleValue();
        if (pct >= threshold) continue;
        students.add(x.uuid("user_id"));
        for (JsonNode it : x.json("result").path("items")) {
          String outcome = it.path("outcome").asText("");
          if (outcome.equals("CORRECT") || it.path("keyPolicy").asText("").startsWith("DROP")) continue;
          var cc = Db.one(c, "SELECT concept_code FROM content_items WHERE item_type = 'QUESTION' AND item_id = ?", it.path("questionId").asText());
          if (cc.isEmpty()) continue;
          lostByConcept.merge(cc.get().str("concept_code"), 1, Integer::sum);
        }
      }
      ObjectNode out = Json.obj(); out.put("dryRun", dry); out.put("thresholdPercent", threshold); out.put("studentCount", students.size());
      if (students.isEmpty()) return out.put("created", false).put("note", "No submitted attempt scored below " + threshold + "%, so there is nothing to generate.");
      List<String> concepts = new ArrayList<>(lostByConcept.keySet());
      concepts.sort((x, y) -> lostByConcept.get(y) - lostByConcept.get(x) != 0 ? lostByConcept.get(y) - lostByConcept.get(x) : x.compareTo(y));
      if (concepts.size() > maxConcepts) concepts = new ArrayList<>(concepts.subList(0, maxConcepts));
      Set<String> exclude = new HashSet<>(); a.json("question_ids").forEach(q -> exclude.add(q.asText()));
      Set<String> typesOk = allowedTypes(PRACTICE_SCHEME);
      Map<String, Integer> uses = new HashMap<>();
      for (var r : Db.query(c, "SELECT q AS qid, count(*) AS n FROM (SELECT jsonb_array_elements_text(question_ids) AS q FROM tests WHERE tenant_id = ?) x GROUP BY q", p.tenantId())) uses.put(r.str("qid"), r.integer("n"));
      Map<String, List<Db.Row>> byConcept = new LinkedHashMap<>(); for (String cc : concepts) byConcept.put(cc, new ArrayList<>());
      for (var q : Db.query(c, "SELECT ci.item_id, ci.concept_code, qv.qtype, qv.difficulty, qv.passage_id " + PracticeModule.VISIBLE_QUESTIONS, p.tenantId(), p.demoContentEnabled())) {
        if (!byConcept.containsKey(q.str("concept_code")) || exclude.contains(q.str("item_id")) || !typesOk.contains(q.str("qtype")) || q.get("passage_id") != null) continue; // passage sets are not split
        byConcept.get(q.str("concept_code")).add(q);
      }
      for (var l : byConcept.values()) l.sort(Comparator.comparingInt((Db.Row r) -> r.integer("difficulty")).thenComparingInt(r -> uses.getOrDefault(r.str("item_id"), 0)).thenComparing(r -> r.str("item_id")));
      List<Db.Row> chosen = new ArrayList<>(); // round-robin over the weakest concepts so each gets a fair share
      for (int round = 0; chosen.size() < want; round++) {
        boolean any = false;
        for (var l : byConcept.values()) if (round < l.size() && chosen.size() < want) { chosen.add(l.get(round)); any = true; }
        if (!any) break;
      }
      ArrayNode cj = out.putArray("concepts"); for (String cc : concepts) cj.addObject().put("conceptCode", cc).put("questionsLost", lostByConcept.get(cc)).put("questionsChosen", (int) chosen.stream().filter(r -> r.str("concept_code").equals(cc)).count());
      ArrayNode qj = out.putArray("questionIds"); chosen.forEach(r -> qj.add(r.str("item_id")));
      if (chosen.size() < 3) return out.put("created", false).put("note", "Only " + chosen.size() + " suitable published questions exist for these concepts (at least 3 are needed). Add questions or choose the work by hand.");
      if (chosen.size() < want) out.put("shortfall", want - chosen.size());
      if (dry) return out.put("created", false).put("note", "Preview only: nothing was created. " + students.size() + " students would get " + chosen.size() + " questions.");
      Instant opens, closes;
      try { opens = Instant.parse(b.path("opensAt").asText()); closes = Instant.parse(b.path("closesAt").asText()); } catch (Exception e) { throw ApiException.badRequest("opensAt and closesAt must be ISO-8601 instants"); }
      int duration = b.path("durationSec").asInt(chosen.size() * 120);
      if (duration < 60 || duration > 21600) throw ApiException.badRequest("durationSec must be 60-21600");
      if (!closes.isAfter(opens) || Duration.between(opens, closes).getSeconds() < duration) throw ApiException.badRequest("The window must be after opensAt and at least as long as the test");
      String day = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString(), base = "Remedial " + day + " " + a.str("title");
      if (base.length() > 52) base = base.substring(0, 52);
      String name = base; for (int n = 2; Db.one(c, "SELECT 1 FROM class_groups WHERE class_id = ? AND name = ?", cls, name).isPresent(); n++) name = base + " (" + n + ")";
      UUID gid = UUID.randomUUID(); Db.update(c, "INSERT INTO class_groups(id, class_id, name) VALUES (?,?,?)", gid, cls, name);
      for (UUID s : students) Db.update(c, "INSERT INTO class_group_members VALUES (?,?)", gid, s);
      String tid = "t-" + UUID.randomUUID().toString().substring(0, 8), title = ("Remedial: " + a.str("title")); if (title.length() > 120) title = title.substring(0, 120);
      ArrayNode ids = Json.arr(); boolean demo = false;
      for (var r : chosen) { ids.add(r.str("item_id")); demo |= Db.one(c, "SELECT 1 FROM content_items WHERE item_type = 'QUESTION' AND item_id = ? AND academic_status = 'DEMO_REVIEW_PENDING'", r.str("item_id")).isPresent(); }
      String label = "Practice scheme. Not an official exam simulation. Raw marks only. Remedial work on " + String.join(", ", concepts) + "." + (demo ? " Contains demo questions whose academic review is pending." : "");
      Db.update(c, "INSERT INTO tests(id, tenant_id, title, label, exam_profile_id, scheme, duration_sec, question_ids, solution_release, demo, assigned_only, created_by, blueprint) VALUES (?,?,?,?,NULL,?::jsonb,?,?::jsonb,'AFTER_SUBMIT',?,true,?,?::jsonb)",
          tid, p.tenantId(), title, label, PRACTICE_SCHEME, duration, ids, demo, p.userId(), Json.obj().put("remedialOf", src.toString()).put("thresholdPercent", threshold));
      UUID nid = UUID.randomUUID();
      Db.update(c, "INSERT INTO test_assignments(id, tenant_id, test_id, created_by, opens_at, closes_at, solution_release, note, class_id, group_id, remedial_of) VALUES (?,?,?,?,?,?,'AFTER_SUBMIT',?,?,?,?)",
          nid, p.tenantId(), tid, p.userId(), opens, closes, "Extra practice on the topics from " + a.str("title"), cls, gid, src);
      Db.audit(c, p.tenantId(), p.userId(), "assignment.remedial", "TEST", tid, Json.obj().put("from", src.toString()).put("assignment", nid.toString()).put("students", students.size()).put("questions", chosen.size()));
      ctx.status(201);
      return out.put("created", true).put("testId", tid).put("assignmentId", nid.toString()).put("groupId", gid.toString()).put("groupName", name)
          .put("note", "Created. Only the " + students.size() + " students in group \"" + name + "\" see this work.");
    });
  }

  // ------------------------------------------------------------------ explicit, audited regrading
  /** Rescores submitted attempts of this institute against a corrected version of one question. Never silent: reasoned, audited, and shown to each student. */
  private Object regrade(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF);
    JsonNode b = ctx.body();
    String qid = b.path("questionId").asText(""), reason = b.path("reason").asText("").trim();
    int to = b.path("toVersion").asInt(-1); boolean dry = b.path("dryRun").asBoolean(false);
    if (reason.length() < 10) throw ApiException.badRequest("Give a reason of at least 10 characters; students will see it");
    return db.tx(c -> {
      var t = Db.one(c, "SELECT * FROM tests WHERE id = ? AND (tenant_id IS NULL OR tenant_id = ?)", ctx.param("tid"), p.tenantId()).orElseThrow(() -> ApiException.notFound("Test"));
      boolean inTest = false; for (JsonNode q : t.json("question_ids")) inTest |= q.asText().equals(qid);
      if (!inTest) throw ApiException.badRequest("That question is not part of this test");
      var target = Db.one(c, "SELECT qtype FROM question_versions WHERE question_id = ? AND version = ?", qid, to).orElseThrow(() -> ApiException.badRequest("Version " + to + " of that question does not exist"));
      ArrayNode changes = Json.arr(); int up = 0, down = 0, same = 0;
      for (var at : Db.query(c, "SELECT a.id FROM test_attempts a JOIN attempt_items i ON i.attempt_id = a.id WHERE a.test_id = ? AND a.tenant_id = ? AND a.status <> 'IN_PROGRESS' AND i.question_id = ? AND i.question_version <> ? ORDER BY a.started_at FOR UPDATE OF a", t.str("id"), p.tenantId(), qid, to)) {
        var a = Db.one(c, "SELECT * FROM test_attempts WHERE id = ?", at.uuid("id")).orElseThrow();
        int from = Db.one(c, "SELECT question_version FROM attempt_items WHERE attempt_id = ? AND question_id = ?", a.uuid("id"), qid).orElseThrow().integer("question_version");
        String oldType = Db.one(c, "SELECT qtype FROM question_versions WHERE question_id = ? AND version = ?", qid, from).orElseThrow().str("qtype");
        if (!oldType.equals(target.str("qtype"))) throw ApiException.conflict("TYPE_CHANGED", "Version " + to + " changes the question type (" + oldType + " to " + target.str("qtype") + "); create a new question instead of regrading");
        java.sql.Savepoint sp = dry ? c.setSavepoint() : null; // a dry run must leave no trace at all
        Db.update(c, "UPDATE attempt_items SET question_version = ? WHERE attempt_id = ? AND question_id = ?", to, a.uuid("id"), qid);
        AssessmentModule.Scored sc = AssessmentModule.scoreAttempt(c, a);
        if (dry) c.rollback(sp);
        BigDecimal old = a.get("score") == null ? BigDecimal.ZERO : new BigDecimal(a.str("score"));
        int cmp = sc.total().compareTo(old); if (cmp > 0) up++; else if (cmp < 0) down++; else same++;
        changes.addObject().put("attemptId", a.str("id")).put("oldScore", old.toPlainString()).put("newScore", sc.total().toPlainString()).put("fromVersion", from);
        if (dry) continue;
        Db.update(c, "UPDATE test_attempts SET score = ?, max_score = ?, result = ?::jsonb, row_version = row_version + 1 WHERE id = ?", sc.total(), sc.max(), sc.result(), a.uuid("id"));
        Db.update(c, "INSERT INTO attempt_regrades(attempt_id, question_id, from_version, to_version, old_score, new_score, reason, actor_id) VALUES (?,?,?,?,?,?,?,?)", a.uuid("id"), qid, from, to, old, sc.total(), reason, p.userId());
        Db.update(c, "INSERT INTO attempt_events(attempt_id, event_type, payload) VALUES (?, 'REGRADED', ?::jsonb)", a.uuid("id"), Json.obj().put("question", qid).put("from", from).put("to", to).put("old", old.toPlainString()).put("new", sc.total().toPlainString()));
      }
      if (!dry) Db.audit(c, p.tenantId(), p.userId(), "test.regrade", "TEST", t.str("id"), Json.obj().put("question", qid).put("toVersion", to).put("reason", reason).put("attempts", changes.size()));
      ObjectNode out = Json.obj(); out.put("dryRun", dry); out.put("attemptsAffected", changes.size()); out.put("scoresUp", up).put("scoresDown", down).put("scoresUnchanged", same);
      out.set("changes", changes);
      out.put("note", dry ? "Dry run: nothing was changed." : "Done. Each affected student now sees the old and new score and your reason on their result. Attempts still in progress keep the version they started with.");
      return out;
    });
  }
}
