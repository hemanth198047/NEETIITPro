package app.neetiitpro.curriculum;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.launch.LaunchModule;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.*;

/**
 * Phase 9 syllabus maps: import from the official document (with its SHA-256), entry-by-entry checking by a subject expert who
 * did not import it, concept mapping (so content can count towards objectives), and a final sign-off that makes the exam
 * profile VERIFIED. Exam rules for a new year are copied from the previous year and labelled provisional until the bulletin.
 */
@Controller
public final class SyllabusModule {
  static final Set<String> LEVELS = Set.of("SUBJECT", "UNIT", "CHAPTER", "SECTION", "TOPIC", "CONCEPT", "OBJECTIVE");
  static final Set<String> SUBJECTS = Set.of("PHYSICS", "CHEMISTRY", "BIOLOGY", "MATHEMATICS");
  static final Map<String, String> EXAM_LABEL = Map.of("NEET_UG", "NEET-UG", "JEE_MAIN_P1", "JEE Main Paper 1", "JEE_ADVANCED", "JEE Advanced");
  private final Db db; private final IdentityModule id;
  public SyllabusModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  static long n(Connection c, String sql, Object... a) throws Exception { return LaunchModule.count(c, sql, a); }

  /** Validates an import body and returns nothing; throws 400 with a specific code on any problem. Shared with source monitoring. */
  public static void validateNodes(JsonNode nodes) {
    if (!nodes.isArray() || nodes.isEmpty() || nodes.size() > 5000) throw ApiException.badRequest("nodes: 1-5000 entries");
    Set<String> seen = new HashSet<>();
    for (JsonNode x : nodes) {
      String nid = x.path("id").asText(""), parent = x.path("parentId").asText(null), level = x.path("level").asText(""), subject = x.path("subject").asText("");
      if (!nid.matches("[A-Za-z0-9._-]{1,80}") || !seen.add(nid)) throw new ApiException(400, "BAD_NODE", "Node id missing, malformed or repeated: " + nid);
      if (parent != null && !seen.contains(parent)) throw new ApiException(400, "BAD_NODE", "Parent " + parent + " of " + nid + " must appear earlier in the list");
      if (parent == null && !level.equals("SUBJECT")) throw new ApiException(400, "BAD_NODE", "Top-level entries must be subjects: " + nid);
      if (!LEVELS.contains(level) || !SUBJECTS.contains(subject) || x.path("title").asText("").isBlank()) throw new ApiException(400, "BAD_NODE", "Level, subject and title are required: " + nid);
    }
  }

  @PostMapping("/api/v1/studio/syllabus/import")
  public Object importMap(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER, Role.PLATFORM_ADMIN); JsonNode b = ctx.body();
    String exam = b.path("examCode").asText(""); int year = b.path("year").asInt(0); JsonNode src = b.path("source"), nodes = b.path("nodes");
    if (!EXAM_LABEL.containsKey(exam)) throw ApiException.badRequest("examCode must be NEET_UG, JEE_MAIN_P1 or JEE_ADVANCED");
    if (year < 2025 || year > 2035) throw ApiException.badRequest("year is out of range");
    String sha = src.path("sha256").asText("").toLowerCase(Locale.ROOT), url = src.path("url").asText(""), title = src.path("title").asText("").trim(), publisher = src.path("publisher").asText("").trim();
    if (!sha.matches("[0-9a-f]{64}")) throw new ApiException(400, "SOURCE_HASH_REQUIRED", "Give the SHA-256 of the official document the map was extracted from");
    if (!url.startsWith("https://") || title.length() < 5 || publisher.length() < 2) throw new ApiException(400, "SOURCE_REQUIRED", "Give the official document's https address, title and publisher");
    validateNodes(nodes);
    String pid = exam + "-" + year, prefix = pid + ":", sid = "src-" + exam.toLowerCase(Locale.ROOT) + "-" + year + "-" + sha.substring(0, 8);
    return db.tx(c -> {
      var prof = Db.one(c, "SELECT status FROM exam_profiles WHERE id = ?", pid);
      if (prof.isPresent() && prof.get().str("status").equals("VERIFIED")) throw ApiException.conflict("PROFILE_VERIFIED", "This syllabus is already signed off");
      if (n(c, "SELECT count(*) AS n FROM syllabus_nodes WHERE exam_profile_id = ? AND verification = 'VERIFIED'", pid) > 0)
        throw ApiException.conflict("CHECKS_IN_PROGRESS", "Experts have already verified parts of this map; correct entries one by one instead of re-importing");
      if (prof.isEmpty()) {
        var prev = Db.one(c, "SELECT rules, rules_sha256, edition_year FROM exam_profiles WHERE exam_code = ? AND edition_year < ? ORDER BY edition_year DESC LIMIT 1", exam, year)
            .orElseThrow(() -> ApiException.conflict("NO_RULES", "No earlier exam profile to copy the exam rules from"));
        Db.update(c, "INSERT INTO exam_profiles(id, exam_code, edition_year, status, label, rules, rules_sha256, source_ids) VALUES (?,?,?,'DRAFT',?,?::jsonb,?,?)", pid, exam, year,
            EXAM_LABEL.get(exam) + " " + year + " (exam rules provisional: copied from " + prev.integer("edition_year") + " until the " + year + " bulletin)", prev.json("rules"), prev.str("rules_sha256"), new String[] {sid});
      } else Db.update(c, "UPDATE exam_profiles SET source_ids = array_append(array_remove(source_ids, ?), ?) WHERE id = ?", sid, sid, pid);
      Db.update(c, """
          INSERT INTO sources(id, title, url, publisher, exam_code, edition_year, retrieved_on, sha256, retrieval_status, verification_status, extraction_notes)
          VALUES (?,?,?,?,?,?,?,?,'RETRIEVED','UNVERIFIED',?) ON CONFLICT (id) DO UPDATE SET extraction_notes = EXCLUDED.extraction_notes""",
          sid, title, url, publisher, exam, year, java.sql.Date.valueOf(src.hasNonNull("retrievedOn") ? LocalDate.parse(src.get("retrievedOn").asText()) : LocalDate.now()), sha, b.path("extractionNotes").asText(null));
      Db.update(c, "DELETE FROM syllabus_concept_map WHERE syllabus_node_id IN (SELECT id FROM syllabus_nodes WHERE exam_profile_id = ?)", pid);
      for (int i = 0; i < 10 && n(c, "SELECT count(*) AS n FROM syllabus_nodes WHERE exam_profile_id = ?", pid) > 0; i++) // children before parents
        Db.update(c, "DELETE FROM syllabus_nodes x WHERE exam_profile_id = ? AND NOT EXISTS (SELECT 1 FROM syllabus_nodes k WHERE k.parent_id = x.id)", pid);
      int ord = 0;
      for (JsonNode x : nodes)
        Db.update(c, "INSERT INTO syllabus_nodes(id, exam_profile_id, parent_id, level, subject, title, ordinal, verification, source_id, imported_by) VALUES (?,?,?,?,?,?,?,'EXTRACTED_PENDING_REVIEW',?,?)",
            prefix + x.get("id").asText(), pid, x.hasNonNull("parentId") ? prefix + x.get("parentId").asText() : null, x.get("level").asText(), x.get("subject").asText(), x.get("title").asText().trim(), ord++, sid, p.userId());
      Db.audit(c, null, p.userId(), "syllabus.imported", "EXAM_PROFILE", pid, Json.obj().put("nodes", nodes.size()).put("sha256", sha));
      ctx.status(201); return summary(c, pid);
    });
  }

  static ObjectNode summary(Connection c, String pid) throws Exception {
    var prof = Db.one(c, "SELECT * FROM exam_profiles WHERE id = ?", pid).orElseThrow(() -> ApiException.notFound("Exam profile"));
    long total = n(c, "SELECT count(*) AS n FROM syllabus_nodes WHERE exam_profile_id = ?", pid), done = n(c, "SELECT count(*) AS n FROM syllabus_nodes WHERE exam_profile_id = ? AND verification = 'VERIFIED'", pid);
    long leaves = n(c, "SELECT count(*) AS n FROM syllabus_nodes x WHERE exam_profile_id = ? AND NOT EXISTS (SELECT 1 FROM syllabus_nodes k WHERE k.parent_id = x.id)", pid);
    long mapped = n(c, "SELECT count(DISTINCT m.syllabus_node_id) AS n FROM syllabus_concept_map m JOIN syllabus_nodes x ON x.id = m.syllabus_node_id WHERE x.exam_profile_id = ? AND NOT EXISTS (SELECT 1 FROM syllabus_nodes k WHERE k.parent_id = x.id)", pid);
    return Json.obj().put("profileId", pid).put("status", prof.str("status")).put("label", prof.str("label")).put("nodes", total).put("verified", done).put("objectives", leaves).put("objectivesMapped", mapped);
  }

  @GetMapping("/api/v1/studio/syllabus/{pid}")
  public Object get(Http.Ctx ctx) {
    id.require(ctx).require(Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER, Role.PLATFORM_ADMIN); String pid = ctx.param("pid");
    return db.tx(c -> {
      ObjectNode out = summary(c, pid); ArrayNode arr = out.putArray("entries");
      for (var r : Db.query(c, """
          SELECT x.*, u.display_name AS checker, (SELECT string_agg(concept_code, ',') FROM syllabus_concept_map m WHERE m.syllabus_node_id = x.id) AS concepts,
            NOT EXISTS (SELECT 1 FROM syllabus_nodes k WHERE k.parent_id = x.id) AS leaf
          FROM syllabus_nodes x LEFT JOIN users u ON u.id = x.verified_by WHERE exam_profile_id = ? ORDER BY ordinal""", pid))
        arr.addObject().put("id", r.str("id")).put("parentId", r.str("parent_id")).put("level", r.str("level")).put("subject", r.str("subject")).put("title", r.str("title"))
            .put("verification", r.str("verification")).put("checkedBy", r.str("checker")).put("concepts", r.str("concepts")).put("objective", r.bool("leaf"));
      return out;
    });
  }

  /** The expert lists the entries they compared with the official document. Never the person who imported or corrected them. */
  @PostMapping("/api/v1/studio/syllabus/{pid}/verify")
  public Object verify(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER); String pid = ctx.param("pid"); JsonNode b = ctx.body();
    if (!b.path("comparedWithOfficialDocument").asBoolean(false)) throw new ApiException(400, "CONFIRMATION_REQUIRED", "Confirm you compared these entries with the official document");
    List<String> ids = new ArrayList<>(); b.path("nodeIds").forEach((x) -> ids.add(x.asText()));
    if (ids.isEmpty() || ids.size() > 2000) throw ApiException.badRequest("nodeIds: 1-2000 entries");
    return db.tx(c -> {
      int k = 0;
      for (String nid : ids) {
        var node = Db.one(c, "SELECT imported_by FROM syllabus_nodes WHERE id = ? AND exam_profile_id = ?", nid, pid).orElseThrow(() -> ApiException.notFound("Entry " + nid));
        if (p.userId().equals(node.uuid("imported_by"))) throw ApiException.forbidden("The person who imported or corrected an entry cannot check it");
        k += Db.update(c, "UPDATE syllabus_nodes SET verification = 'VERIFIED', verified_by = ?, verified_at = now() WHERE id = ? AND verification <> 'VERIFIED'", p.userId(), nid);
      }
      Db.audit(c, null, p.userId(), "syllabus.entries_verified", "EXAM_PROFILE", pid, Json.obj().put("count", k));
      return summary(c, pid);
    });
  }

  /** A correction to an entry's title (from the official text) sends that entry back for checking. */
  @PutMapping("/api/v1/studio/syllabus/{pid}/nodes/{nid}")
  public Object correct(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER, Role.CONTENT_REVIEWER); String pid = ctx.param("pid"), nid = ctx.param("nid"); String title = ctx.body().path("title").asText("").trim();
    if (title.isEmpty() || title.length() > 500) throw ApiException.badRequest("title: 1-500 characters");
    return db.tx(c -> {
      if (Db.one(c, "SELECT status FROM exam_profiles WHERE id = ?", pid).map((r) -> r.str("status")).orElse("").equals("VERIFIED")) throw ApiException.conflict("PROFILE_VERIFIED", "Signed-off syllabus: import the new edition instead");
      if (Db.update(c, "UPDATE syllabus_nodes SET title = ?, verification = 'EXTRACTED_PENDING_REVIEW', verified_by = NULL, verified_at = NULL, imported_by = ? WHERE id = ? AND exam_profile_id = ?", title, p.userId(), nid, pid) == 0) throw ApiException.notFound("Entry");
      Db.audit(c, null, p.userId(), "syllabus.entry_corrected", "SYLLABUS_NODE", nid, Json.obj().put("title", title));
      return summary(c, pid);
    });
  }

  /** Links an objective to platform concepts (creating a concept if new), so content written for the concept counts there. */
  @PutMapping("/api/v1/studio/syllabus/{pid}/nodes/{nid}/concepts")
  public Object mapConcepts(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER, Role.CONTENT_AUTHOR); String pid = ctx.param("pid"), nid = ctx.param("nid"); JsonNode list = ctx.body().path("concepts");
    if (!list.isArray() || list.size() > 20) throw ApiException.badRequest("concepts: up to 20 entries");
    return db.tx(c -> {
      var node = Db.one(c, "SELECT subject FROM syllabus_nodes WHERE id = ? AND exam_profile_id = ?", nid, pid).orElseThrow(() -> ApiException.notFound("Entry"));
      Db.update(c, "DELETE FROM syllabus_concept_map WHERE syllabus_node_id = ?", nid);
      for (JsonNode x : list) {
        String code = x.path("code").asText("").trim(), t = x.path("title").asText("").trim();
        if (!code.matches("[A-Z]{3}(\\.[A-Z0-9_]{2,30}){1,4}")) throw ApiException.badRequest("concept codes look like PHY.KIN.PROJECTILE: " + code);
        var existing = Db.one(c, "SELECT subject FROM concepts WHERE code = ?", code);
        if (existing.isEmpty()) { if (t.length() < 3) throw ApiException.badRequest("new concept " + code + " needs a title"); Db.update(c, "INSERT INTO concepts(code, subject, title) VALUES (?,?,?)", code, node.str("subject"), t); }
        else if (!existing.get().str("subject").equals(node.str("subject"))) throw ApiException.badRequest(code + " belongs to " + existing.get().str("subject"));
        Db.update(c, "INSERT INTO syllabus_concept_map(syllabus_node_id, concept_code) VALUES (?,?) ON CONFLICT DO NOTHING", nid, code);
      }
      Db.audit(c, null, p.userId(), "syllabus.concepts_mapped", "SYLLABUS_NODE", nid, Json.obj().put("count", list.size()));
      return summary(c, pid);
    });
  }

  @PostMapping("/api/v1/studio/syllabus/{pid}/sign-off")
  public Object signOff(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER); String pid = ctx.param("pid");
    if (!ctx.body().path("confirm").asBoolean(false)) throw new ApiException(400, "CONFIRMATION_REQUIRED", "Confirm the whole map matches the official document");
    return db.tx(c -> {
      ObjectNode s = summary(c, pid);
      if (s.get("nodes").asLong() == 0 || s.get("verified").asLong() < s.get("nodes").asLong()) throw ApiException.conflict("NOT_ALL_VERIFIED", (s.get("nodes").asLong() - s.get("verified").asLong()) + " entries are not verified yet");
      if (n(c, "SELECT count(*) AS n FROM syllabus_nodes WHERE exam_profile_id = ? AND imported_by = ?", pid, p.userId()) > 0) throw ApiException.forbidden("Someone who imported or corrected entries cannot sign the map off");
      Db.update(c, "UPDATE exam_profiles SET status = 'VERIFIED' WHERE id = ?", pid);
      Db.update(c, "UPDATE sources SET verification_status = 'VERIFIED_OFFICIAL', human_reviewer = ?, human_reviewed_on = current_date WHERE id IN (SELECT unnest(source_ids) FROM exam_profiles WHERE id = ?)", p.displayName(), pid);
      Db.audit(c, null, p.userId(), "syllabus.signed_off", "EXAM_PROFILE", pid, null);
      return summary(c, pid);
    });
  }
}
