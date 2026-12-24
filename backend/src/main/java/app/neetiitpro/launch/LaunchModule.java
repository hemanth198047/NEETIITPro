package app.neetiitpro.launch;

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
import java.sql.Connection;
import java.util.*;

/**
 * Phase 9 release gates. An exam is "complete" for launch only when EVERY leaf objective of its verified syllabus has, in EVERY
 * advertised language, a human-reviewed lesson with enough worked examples and enough independently key-checked, reviewed
 * questions, none held by an audit, with pilot evidence; and the exam-level, legal and software evidence is recorded.
 * Nothing in this class makes anything pass: it only reports what people have done.
 */
@Controller
public final class LaunchModule {
  public static final List<String> ATTESTATIONS = List.of("BACKEND_TESTS", "BROWSER_TESTS", "MANUAL_ACCESSIBILITY", "SECURITY_TEST", "LEGAL_REVIEW", "CA_TAX_REVIEW", "PILOT_REPORT", "DEVICE_TEST");
  static final Set<String> SOURCES = Set.of("UNDECIDED", "EDUCATORS", "LICENSED", "AI_DRAFT_EDUCATOR_REVIEW", "MIXED");
  private final Db db; private final IdentityModule id;
  public LaunchModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  private Principal staff(Http.Ctx ctx) { return id.require(ctx).require(Role.PLATFORM_ADMIN, Role.CONTENT_APPROVER, Role.CONTENT_REVIEWER); }

  public record Gates(int examples, int questions, int mocks, int auditPercent, double auditMaxPer100, int pilotLearners, int pilotMaxUnclear, boolean agreed) {}
  public static Gates gates(Connection c) throws Exception {
    var g = Db.one(c, "SELECT * FROM launch_gates WHERE id = 1").orElseThrow();
    return new Gates(g.integer("min_worked_examples"), g.integer("min_questions"), g.integer("min_mock_tests"), g.integer("audit_sample_percent"),
        ((Number) g.get("audit_max_substantive_per_100")).doubleValue(), g.integer("pilot_min_learners"), g.integer("pilot_max_unclear_percent"), g.get("agreed_at") != null);
  }

  @GetMapping("/api/v1/launch/settings")
  public Object settings(Http.Ctx ctx) {
    staff(ctx);
    return db.tx(c -> {
      ObjectNode out = Json.obj(); Gates g = gates(c);
      out.putObject("gates").put("minWorkedExamples", g.examples()).put("minQuestions", g.questions()).put("minMockTests", g.mocks()).put("auditSamplePercent", g.auditPercent())
          .put("auditMaxSubstantivePer100", g.auditMaxPer100()).put("pilotMinLearners", g.pilotLearners()).put("pilotMaxUnclearPercent", g.pilotMaxUnclear())
          .put("agreed", g.agreed()).put("note", g.agreed() ? "Agreed by the owner." : "PROPOSED defaults from the content production plan; not yet agreed by the owner.");
      ArrayNode scope = out.putArray("scope");
      for (var r : Db.query(c, "SELECT exam_code, edition_year, array_to_string(languages, ',') AS langs FROM launch_scope ORDER BY exam_code"))
        scope.addObject().put("exam", r.str("exam_code")).put("year", r.integer("edition_year")).put("languages", r.str("langs"));
      ArrayNode src = out.putArray("sourcing");
      for (var r : Db.query(c, "SELECT s.*, u.display_name FROM content_sourcing s LEFT JOIN users u ON u.id = s.decided_by ORDER BY exam_code, subject"))
        src.addObject().put("exam", r.str("exam_code")).put("subject", r.str("subject")).put("source", r.str("source")).put("note", r.str("note")).put("decidedBy", r.str("display_name"));
      ArrayNode att = out.putArray("attestations");
      for (var r : Db.query(c, "SELECT DISTINCT ON (a.kind) a.kind, a.evidence, a.at, u.display_name FROM launch_attestations a JOIN users u ON u.id = a.recorded_by ORDER BY a.kind, a.at DESC"))
        att.addObject().put("kind", r.str("kind")).put("evidence", r.str("evidence")).put("at", r.instant("at").toString()).put("by", r.str("display_name"));
      return out;
    });
  }

  @PutMapping("/api/v1/launch/gates")
  public Object putGates(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.PLATFORM_ADMIN); JsonNode b = ctx.body();
    if (!b.path("agree").asBoolean(false)) throw new ApiException(400, "CONFIRMATION_REQUIRED", "Confirm that these thresholds are agreed with the academic lead");
    int ex = range(b, "minWorkedExamples", 1, 20), q = range(b, "minQuestions", 1, 200), m = range(b, "minMockTests", 0, 50), ap = range(b, "auditSamplePercent", 1, 100),
        pl = range(b, "pilotMinLearners", 1, 1000), pu = range(b, "pilotMaxUnclearPercent", 0, 100);
    double am = b.path("auditMaxSubstantivePer100").asDouble(-1); if (am < 0 || am > 100) throw ApiException.badRequest("auditMaxSubstantivePer100 must be 0-100");
    return db.tx(c -> {
      Db.update(c, "UPDATE launch_gates SET min_worked_examples=?, min_questions=?, min_mock_tests=?, audit_sample_percent=?, audit_max_substantive_per_100=?, pilot_min_learners=?, pilot_max_unclear_percent=?, agreed_by=?, agreed_at=now(), updated_at=now() WHERE id=1",
          ex, q, m, ap, am, pl, pu, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "launch.gates_agreed", "LAUNCH", "gates", b);
      return Json.obj().put("agreed", true);
    });
  }
  static int range(JsonNode b, String k, int lo, int hi) {
    if (!b.path(k).canConvertToInt() || b.get(k).asInt() < lo || b.get(k).asInt() > hi) throw ApiException.badRequest(k + " must be a whole number " + lo + "-" + hi);
    return b.get(k).asInt();
  }

  @PutMapping("/api/v1/launch/sourcing/{exam}/{subject}")
  public Object putSourcing(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.PLATFORM_ADMIN); JsonNode b = ctx.body();
    String exam = ctx.param("exam"), subject = ctx.param("subject"), source = b.path("source").asText(""), note = b.path("note").asText("").trim();
    if (!SOURCES.contains(source)) throw ApiException.badRequest("source must be one of " + SOURCES);
    if (source.equals("LICENSED") && note.length() < 5) throw ApiException.badRequest("Name the licence or licensor in the note");
    return db.tx(c -> {
      if (Db.update(c, "UPDATE content_sourcing SET source = ?, note = ?, decided_by = ?, decided_at = now() WHERE exam_code = ? AND subject = ?", source, note.isEmpty() ? null : note, p.userId(), exam, subject) == 0) throw ApiException.notFound("Exam subject");
      Db.audit(c, p.tenantId(), p.userId(), "launch.sourcing_set", "SOURCING", exam + ":" + subject, Json.obj().put("source", source));
      return Json.obj().put("exam", exam).put("subject", subject).put("source", source);
    });
  }

  @PostMapping("/api/v1/launch/attestations")
  public Object attest(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.PLATFORM_ADMIN); JsonNode b = ctx.body();
    String kind = b.path("kind").asText(""), ev = b.path("evidence").asText("").trim();
    if (!ATTESTATIONS.contains(kind)) throw ApiException.badRequest("kind must be one of " + ATTESTATIONS);
    if (ev.length() < 10) throw ApiException.badRequest("Describe the evidence (a link, a report name, a date): 10+ characters");
    return db.tx(c -> {
      Db.update(c, "INSERT INTO launch_attestations(kind, evidence, recorded_by) VALUES (?,?,?)", kind, ev, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "launch.attested", "LAUNCH", kind, Json.obj().put("evidence", ev));
      ctx.status(201); return Json.obj().put("kind", kind);
    });
  }

  @GetMapping("/api/v1/launch/readiness")
  public Object readiness(Http.Ctx ctx) {
    id.require(ctx).require(Role.PLATFORM_ADMIN, Role.CONTENT_APPROVER);
    return db.tx(c -> report(c, true));
  }

  /** Learner-facing: whether each advertised exam may be called complete. No details. */
  @GetMapping("/api/v1/launch/status")
  public Object publicStatus(Http.Ctx ctx) {
    id.require(ctx);
    return db.tx(c -> {
      ObjectNode full = report(c, false), out = Json.obj(); ArrayNode arr = out.putArray("exams");
      for (JsonNode e : full.get("exams")) arr.addObject().put("exam", e.get("exam").asText()).put("year", e.get("year").asInt()).put("complete", e.get("ready").asBoolean())
          .put("label", e.get("ready").asBoolean() ? "Complete for " + e.get("year").asInt() : "In preparation: not every syllabus topic has reviewed content yet");
      return out;
    });
  }

  /** Builds the readiness report. `details` adds per-objective rows (capped) for staff. */
  public static ObjectNode report(Connection c, boolean details) throws Exception {
    Gates g = gates(c); ObjectNode out = Json.obj(); ArrayNode exams = out.putArray("exams");
    Set<String> attested = new HashSet<>(); for (var r : Db.query(c, "SELECT DISTINCT kind FROM launch_attestations")) attested.add(r.str("kind"));
    String taxMode = Db.one(c, "SELECT mode FROM tax_settings WHERE id = 1").map((r) -> r.str("mode")).orElse("NOT_CONFIGURED");
    Set<String> notices = new TreeSet<>(); for (var r : Db.query(c, "SELECT DISTINCT kind FROM legal_notices")) notices.add(r.str("kind"));
    ArrayNode platform = out.putArray("platformGates");
    gate(platform, "GATES_AGREED", g.agreed(), g.agreed() ? "Thresholds agreed" : "Thresholds are proposed defaults; the owner must agree them");
    gate(platform, "LEGAL_NOTICES", notices.containsAll(Set.of("TERMS", "PRIVACY", "GUARDIAN")), "Published reviewed notices: " + notices);
    gate(platform, "TAX_SETUP", !taxMode.equals("NOT_CONFIGURED"), "Tax mode " + taxMode);
    for (String k : ATTESTATIONS) gate(platform, k, attested.contains(k), attested.contains(k) ? "Evidence recorded" : "No evidence recorded");
    boolean platformOk = true; for (JsonNode x : platform) platformOk &= x.get("passed").asBoolean();

    for (var sc : Db.query(c, "SELECT exam_code, edition_year, languages FROM launch_scope ORDER BY exam_code")) {
      String exam = sc.str("exam_code"); int year = sc.integer("edition_year");
      List<String> langs = new ArrayList<>(Arrays.asList((String[]) ((java.sql.Array) sc.get("languages")).getArray()));
      ObjectNode e = exams.addObject().put("exam", exam).put("year", year); e.put("languages", String.join(",", langs));
      ArrayNode eg = e.putArray("examGates");
      var prof = Db.one(c, "SELECT id, status FROM exam_profiles WHERE exam_code = ? AND edition_year = ?", exam, year);
      String profileId = prof.map((r) -> r.str("id")).orElse(null);
      gate(eg, "PROFILE_VERIFIED", prof.isPresent() && prof.get().str("status").equals("VERIFIED"), prof.isEmpty() ? "No exam profile for " + year : "Profile " + profileId + " is " + prof.get().str("status"));
      long nodes = profileId == null ? 0 : count(c, "SELECT count(*) AS n FROM syllabus_nodes WHERE exam_profile_id = ?", profileId);
      long unverified = profileId == null ? 0 : count(c, "SELECT count(*) AS n FROM syllabus_nodes WHERE exam_profile_id = ? AND verification <> 'VERIFIED'", profileId);
      gate(eg, "SYLLABUS_VERIFIED", nodes > 0 && unverified == 0, nodes == 0 ? "No syllabus map imported" : unverified + " of " + nodes + " syllabus entries not yet verified by a subject expert");
      long undecided = count(c, "SELECT count(*) AS n FROM content_sourcing WHERE exam_code = ? AND source = 'UNDECIDED'", exam);
      gate(eg, "SOURCING_DECIDED", undecided == 0, undecided + " subject(s) with no decided content source");
      long mocks = profileId == null ? 0 : count(c, "SELECT count(*) AS n FROM tests WHERE exam_profile_id = ? AND NOT demo AND tenant_id IS NULL", profileId);
      gate(eg, "MOCK_TESTS", mocks >= g.mocks(), mocks + " published full mock test(s); need " + g.mocks());

      List<Db.Row> leaves = profileId == null ? List.of() : Db.query(c, """
          SELECT n.id, n.title, n.subject, array_remove(array_agg(m.concept_code), NULL) AS concepts
          FROM syllabus_nodes n LEFT JOIN syllabus_concept_map m ON m.syllabus_node_id = n.id
          WHERE n.exam_profile_id = ? AND NOT EXISTS (SELECT 1 FROM syllabus_nodes k WHERE k.parent_id = n.id)
          GROUP BY n.id ORDER BY n.subject, n.ordinal""", profileId);
      Map<String, Integer> failCount = new LinkedHashMap<>(); int ready = 0; ArrayNode rows = Json.arr();
      for (var leaf : leaves) {
        String[] concepts = (String[]) ((java.sql.Array) leaf.get("concepts")).getArray();
        List<String> fails = objectiveFailures(c, g, concepts, langs);
        if (fails.isEmpty()) ready++; else for (String f : fails) failCount.merge(f.split(":")[0], 1, Integer::sum);
        if (details && !fails.isEmpty() && rows.size() < 200) { ObjectNode r = rows.addObject().put("nodeId", leaf.str("id")).put("title", leaf.str("title")).put("subject", leaf.str("subject")); ArrayNode fa = r.putArray("missing"); fails.forEach(fa::add); }
      }
      ObjectNode obj = e.putObject("objectives").put("total", leaves.size()).put("ready", ready);
      ObjectNode fc = obj.putObject("failuresByGate"); failCount.forEach(fc::put);
      if (details) e.set("objectivesNotReady", rows);
      boolean examOk = true; for (JsonNode x : eg) examOk &= x.get("passed").asBoolean();
      boolean ok = platformOk && examOk && !leaves.isEmpty() && ready == leaves.size();
      e.put("ready", ok).put("summary", ok ? "All gates pass" : (leaves.isEmpty() ? "No syllabus objectives to check yet" : ready + " of " + leaves.size() + " objectives ready") + (examOk ? "" : "; exam-level gates failing") + (platformOk ? "" : "; platform gates failing"));
    }
    out.put("note", "A gate passes only on recorded human work (reviews, key checks, audits, translations, pilot answers, evidence). Demo content never counts.");
    return out;
  }

  static void gate(ArrayNode arr, String name, boolean passed, String detail) { arr.addObject().put("gate", name).put("passed", passed).put("detail", detail); }
  public static long count(Connection c, String sql, Object... a) throws Exception { return ((Number) Db.one(c, sql, a).orElseThrow().get("n")).longValue(); }

  /** Everything one objective still lacks. Empty list = ready. Codes are stable so the web page can explain them. */
  static List<String> objectiveFailures(Connection c, Gates g, String[] concepts, List<String> langs) throws Exception {
    List<String> f = new ArrayList<>();
    if (concepts.length == 0) { f.add("NOT_MAPPED: no concept is linked to this objective"); return f; }
    var lesson = Db.one(c, """
        SELECT ci.item_id, ci.published_version, lv.body FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version
        WHERE ci.item_type = 'LESSON' AND ci.tenant_id IS NULL AND ci.concept_code = ANY(?) AND ci.workflow_state = 'PUBLISHED' AND ci.academic_status = 'HUMAN_REVIEWED'
          AND ci.rights_status IN ('ORIGINAL','LICENSED') AND ci.provenance <> 'DEMO'
          AND NOT EXISTS (SELECT 1 FROM audit_items a WHERE a.item_type = 'LESSON' AND a.item_id = ci.item_id AND a.version = ci.published_version AND a.outcome = 'SUBSTANTIVE')
        ORDER BY ci.updated_at DESC LIMIT 1""", (Object) concepts);
    if (lesson.isEmpty()) f.add("LESSON: no published, human-reviewed lesson");
    else {
      int examples = 0; for (JsonNode s : lesson.get().json("body").path("sections")) for (JsonNode b : s.path("blocks")) if ("example".equals(b.path("type").asText())) examples++;
      if (examples < g.examples()) f.add("EXAMPLES: " + examples + " worked example(s), need " + g.examples());
      String lid = lesson.get().str("item_id"); int lv = lesson.get().integer("published_version");
      long learners = count(c, "SELECT count(*) AS n FROM item_clarity WHERE item_type = 'LESSON' AND item_id = ?", lid);
      long unclear = count(c, "SELECT count(*) AS n FROM item_clarity WHERE item_type = 'LESSON' AND item_id = ? AND NOT clear", lid);
      if (learners < g.pilotLearners()) f.add("PILOT: " + learners + " pilot learner answer(s), need " + g.pilotLearners());
      else if (unclear * 100 > (long) g.pilotMaxUnclear() * learners) f.add("PILOT_UNCLEAR: " + (unclear * 100 / learners) + "% found it unclear, limit " + g.pilotMaxUnclear() + "%");
      for (String l : langs) if (!l.equals("en") && count(c, "SELECT count(*) AS n FROM lesson_translations WHERE lesson_id = ? AND language = ? AND status = 'APPROVED' AND source_version = ?", lid, l, lv) == 0)
        f.add("TRANSLATION_" + l.toUpperCase(Locale.ROOT) + ": lesson has no reviewed, current " + l + " translation");
    }
    String qualifying = """
        FROM content_items ci WHERE ci.item_type = 'QUESTION' AND ci.tenant_id IS NULL AND ci.concept_code = ANY(?) AND ci.workflow_state = 'PUBLISHED' AND ci.academic_status = 'HUMAN_REVIEWED'
          AND ci.rights_status IN ('ORIGINAL','LICENSED') AND ci.provenance <> 'DEMO'
          AND NOT EXISTS (SELECT 1 FROM audit_items a WHERE a.item_type = 'QUESTION' AND a.item_id = ci.item_id AND a.version = ci.published_version AND a.outcome = 'SUBSTANTIVE')
          AND (SELECT k.matches FROM key_verifications k WHERE k.question_id = ci.item_id AND k.version = ci.published_version AND k.verifier_id IS DISTINCT FROM ci.author_id ORDER BY k.at DESC LIMIT 1) IS TRUE""";
    long reviewedQ = count(c, "SELECT count(*) AS n FROM content_items ci WHERE ci.item_type = 'QUESTION' AND ci.tenant_id IS NULL AND ci.concept_code = ANY(?) AND ci.workflow_state = 'PUBLISHED' AND ci.academic_status = 'HUMAN_REVIEWED' AND ci.provenance <> 'DEMO'", (Object) concepts);
    long okQ = count(c, "SELECT count(*) AS n " + qualifying, (Object) concepts);
    if (okQ < g.questions()) f.add("QUESTIONS: " + okQ + " reviewed question(s) with an independently checked key, need " + g.questions() + (reviewedQ > okQ ? " (" + (reviewedQ - okQ) + " reviewed but key not independently checked or audit finding)" : ""));
    for (String l : langs) if (!l.equals("en")) {
      long tq = count(c, "SELECT count(*) AS n " + qualifying + " AND EXISTS (SELECT 1 FROM question_translations t WHERE t.question_id = ci.item_id AND t.language = ? AND t.status = 'APPROVED' AND t.source_version = ci.published_version)", concepts, l);
      if (tq < g.questions()) f.add("QUESTION_TRANSLATION_" + l.toUpperCase(Locale.ROOT) + ": " + tq + " qualifying question(s) with a reviewed " + l + " translation, need " + g.questions());
    }
    return f;
  }
}
