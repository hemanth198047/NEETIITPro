package app.neetiitpro.curriculum;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Exam-profile registry, syllabus tree and coverage (syllabus-map completeness vs content completeness). */
public final class CurriculumModule {
  private final Db db;
  private final IdentityModule id;
  public CurriculumModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) {
    http.route("GET", "/api/v1/exam-profiles", this::profiles);
    http.route("GET", "/api/v1/exam-profiles/{id}/syllabus", this::syllabus);
    http.route("GET", "/api/v1/sources", this::sources);
    http.route("GET", "/api/v1/admin/coverage", this::coverage);
  }

  private Object profiles(Http.Ctx ctx) {
    id.require(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, """
          SELECT p.*, (SELECT count(*) FROM syllabus_nodes n WHERE n.exam_profile_id = p.id) AS nodes,
                 (SELECT count(*) FROM syllabus_nodes n WHERE n.exam_profile_id = p.id AND n.verification = 'VERIFIED') AS verified_nodes
          FROM exam_profiles p ORDER BY p.exam_code, p.edition_year""")) {
        ObjectNode n = arr.addObject();
        n.put("id", r.str("id")); n.put("examCode", r.str("exam_code")); n.put("editionYear", r.integer("edition_year"));
        n.put("status", r.str("status")); n.put("label", r.str("label")); n.set("rules", r.json("rules"));
        n.put("rulesSha256", r.str("rules_sha256"));
        n.put("syllabusNodes", ((Number) r.get("nodes")).intValue()); n.put("verifiedSyllabusNodes", ((Number) r.get("verified_nodes")).intValue());
        n.put("officialSimulationAllowed", r.str("status").equals("VERIFIED"));
      }
      return Json.obj().set("profiles", arr);
    });
  }

  private Object syllabus(Http.Ctx ctx) {
    id.require(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, """
          SELECT n.*, array_to_string(ARRAY(SELECT concept_code FROM syllabus_concept_map m WHERE m.syllabus_node_id = n.id), ',') AS concepts
          FROM syllabus_nodes n WHERE n.exam_profile_id = ? ORDER BY n.subject, n.ordinal""", ctx.param("id"))) {
        ObjectNode n = arr.addObject();
        n.put("id", r.str("id")); n.put("parentId", r.str("parent_id")); n.put("level", r.str("level"));
        n.put("subject", r.str("subject")); n.put("title", r.str("title")); n.put("verification", r.str("verification"));
        n.put("sourceId", r.str("source_id")); n.put("conceptCodes", r.str("concepts"));
      }
      return Json.obj().set("nodes", arr);
    });
  }

  private Object sources(Http.Ctx ctx) {
    id.require(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM sources ORDER BY exam_code, edition_year DESC, id")) {
        ObjectNode n = arr.addObject();
        for (String k : new String[]{"id", "title", "url", "publisher", "exam_code", "sha256", "retrieval_status", "verification_status", "extraction_notes", "human_reviewer"})
          n.put(k, r.str(k));
        n.put("retrieved_on", r.str("retrieved_on")); n.put("edition_year", r.integer("edition_year"));
      }
      return Json.obj().set("sources", arr);
    });
  }

  /** Content coverage per syllabus node: separate counts for demo-pending vs human-reviewed material. */
  private Object coverage(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN, Role.PLATFORM_ADMIN, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER, Role.TEACHER);
    String profile = ctx.query("profile");
    if (profile == null) throw ApiException.badRequest("profile query parameter is required");
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      int nodes = 0, nodesWithAny = 0, nodesReviewed = 0;
      for (var r : Db.query(c, """
          SELECT n.id, n.title, n.subject, n.level, n.verification,
            count(DISTINCT ci.item_id) FILTER (WHERE ci.item_type='LESSON' AND ci.academic_status='HUMAN_REVIEWED' AND ci.published_version IS NOT NULL) AS lessons_reviewed,
            count(DISTINCT ci.item_id) FILTER (WHERE ci.item_type='LESSON' AND ci.academic_status='DEMO_REVIEW_PENDING') AS lessons_demo,
            count(DISTINCT ci.item_id) FILTER (WHERE ci.item_type='QUESTION' AND ci.academic_status='HUMAN_REVIEWED' AND ci.published_version IS NOT NULL) AS questions_reviewed,
            count(DISTINCT ci.item_id) FILTER (WHERE ci.item_type='QUESTION' AND ci.academic_status='DEMO_REVIEW_PENDING') AS questions_demo
          FROM syllabus_nodes n
          LEFT JOIN syllabus_concept_map m ON m.syllabus_node_id = n.id
          LEFT JOIN content_items ci ON ci.concept_code = m.concept_code AND (ci.tenant_id IS NULL OR ci.tenant_id = ?)
          WHERE n.exam_profile_id = ? GROUP BY n.id ORDER BY n.subject, n.ordinal""", p.tenantId(), profile)) {
        nodes++;
        long lr = ((Number) r.get("lessons_reviewed")).longValue(), ld = ((Number) r.get("lessons_demo")).longValue();
        long qr = ((Number) r.get("questions_reviewed")).longValue(), qd = ((Number) r.get("questions_demo")).longValue();
        if (lr + ld + qr + qd > 0) nodesWithAny++;
        if (lr > 0 && qr > 0) nodesReviewed++;
        ObjectNode n = arr.addObject();
        n.put("nodeId", r.str("id")); n.put("title", r.str("title")); n.put("subject", r.str("subject")); n.put("level", r.str("level"));
        n.put("syllabusVerification", r.str("verification"));
        n.put("lessonsReviewed", lr); n.put("lessonsDemo", ld); n.put("questionsReviewed", qr); n.put("questionsDemo", qd);
        n.put("releaseStatus", lr > 0 && qr > 0 ? "REVIEWED_CONTENT" : (ld + qd > 0 ? "DEMO_ONLY" : "NO_CONTENT"));
      }
      ObjectNode out = Json.obj();
      out.put("profileId", profile);
      ObjectNode s = out.putObject("summary");
      s.put("syllabusNodes", nodes); s.put("nodesWithAnyContent", nodesWithAny); s.put("nodesWithHumanReviewedContent", nodesReviewed);
      s.put("note", "Syllabus-map completeness and content completeness are reported separately. Demo content is not production-certified.");
      out.set("nodes", arr);
      return out;
    });
  }
}
