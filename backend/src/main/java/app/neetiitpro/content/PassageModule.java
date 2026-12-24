package app.neetiitpro.content;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.util.*;

/**
 * ASM-07: linked passages (comprehension or data sets shared by several questions). A passage is immutable once created,
 * because each question version pins it and a student must always see exactly the text they answered against; to change
 * one, create a new passage and revise the questions. Unused passages can be deleted. Hindi/Telugu text is shown only
 * after a second person approves it, like every other translation.
 */
@Controller
public final class PassageModule {
  private static final Set<String> SUBJECTS = Set.of("PHYSICS", "CHEMISTRY", "BIOLOGY", "MATHEMATICS");
  private final Db db;
  private final IdentityModule id;
  private final ContentModule content;

  public PassageModule(Db db, IdentityModule id, ContentModule content) { this.db = db; this.id = id; this.content = content; }


  /** Passages an author may link: platform passages for platform staff, otherwise the author's institute's own. */
  static boolean usableBy(Connection c, Principal p, String passageId, String subject, ContentModule content) throws Exception {
    var r = Db.one(c, "SELECT tenant_id, subject FROM question_passages WHERE id = ?", passageId);
    if (r.isEmpty()) return false;
    UUID scope = content.isPlatformStaff(c, p) ? null : p.tenantId();
    return Objects.equals(r.get().get("tenant_id") == null ? null : r.get().uuid("tenant_id"), scope) && r.get().str("subject").equals(subject);
  }

  @PostMapping("/api/v1/studio/passages")
  public Object create(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    var b = ctx.body();
    String subject = b.path("subject").asText("").toUpperCase(), title = b.path("title").asText("").trim(), body = b.path("body").asText("").trim();
    if (!SUBJECTS.contains(subject)) throw ApiException.badRequest("subject must be PHYSICS, CHEMISTRY, BIOLOGY or MATHEMATICS");
    if (title.length() < 3 || title.length() > 120) throw ApiException.badRequest("title must be 3-120 characters");
    if (body.length() < 40 || body.length() > 8000) throw ApiException.badRequest("body must be 40-8000 characters");
    return db.tx(c -> {
      String pid = "p-" + UUID.randomUUID().toString().substring(0, 8);
      UUID tenant = content.isPlatformStaff(c, p) ? null : p.tenantId();
      Db.update(c, "INSERT INTO question_passages(id, tenant_id, subject, title, body, created_by) VALUES (?,?,?,?,?,?)", pid, tenant, subject, title, body, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "passage.create", "PASSAGE", pid, Json.obj().put("subject", subject));
      ctx.status(201);
      return Json.obj().put("id", pid).put("subject", subject).put("title", title).put("body", body);
    });
  }

  @GetMapping("/api/v1/studio/passages")
  public Object list(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER);
    String subject = ctx.query("subject");
    return db.tx(c -> {
      UUID scope = content.isPlatformStaff(c, p) ? null : p.tenantId();
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, """
          SELECT qp.*, (SELECT count(DISTINCT question_id) FROM question_versions qv WHERE qv.passage_id = qp.id) AS questions,
                 (SELECT string_agg(language || ':' || status, ',' ORDER BY language) FROM passage_translations pt WHERE pt.passage_id = qp.id) AS tr
          FROM question_passages qp WHERE qp.tenant_id IS NOT DISTINCT FROM ? AND (?::text IS NULL OR qp.subject = ?::text) ORDER BY qp.created_at DESC LIMIT 200""", scope, subject, subject)) {
        ObjectNode n = arr.addObject().put("id", r.str("id")).put("subject", r.str("subject")).put("title", r.str("title")).put("body", r.str("body")).put("questionCount", r.integer("questions"));
        n.put("translations", r.str("tr"));
      }
      ObjectNode out = Json.obj(); out.set("passages", arr);
      out.put("note", "Passages cannot be edited once created: questions pin the exact text. To change one, create a new passage and revise its questions.");
      return out;
    });
  }

  @DeleteMapping("/api/v1/studio/passages/{pid}")
  public Object delete(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    return db.tx(c -> {
      UUID scope = content.isPlatformStaff(c, p) ? null : p.tenantId();
      var r = Db.one(c, "SELECT id FROM question_passages WHERE id = ? AND tenant_id IS NOT DISTINCT FROM ?", ctx.param("pid"), scope).orElseThrow(() -> ApiException.notFound("Passage"));
      if (Db.one(c, "SELECT 1 FROM question_versions WHERE passage_id = ?", r.str("id")).isPresent()) throw ApiException.conflict("PASSAGE_IN_USE", "A question version uses this passage, so it is kept.");
      Db.update(c, "DELETE FROM question_passages WHERE id = ?", r.str("id"));
      Db.audit(c, p.tenantId(), p.userId(), "passage.delete", "PASSAGE", r.str("id"), Json.obj());
      return Json.obj().put("deleted", true);
    });
  }

  @PutMapping("/api/v1/studio/passages/{pid}/translations/{lang}")
  public Object saveTranslation(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    String lang = ctx.param("lang"); if (!lang.matches("hi|te")) throw ApiException.notFound("Language");
    var b = ctx.body(); String title = b.path("title").asText("").trim(), body = b.path("body").asText("").trim();
    if (title.length() < 3 || title.length() > 120 || body.length() < 20 || body.length() > 8000) throw ApiException.badRequest("title 3-120 and body 20-8000 characters");
    return db.tx(c -> {
      visible(c, p, ctx.param("pid"));
      Db.update(c, """
          INSERT INTO passage_translations(passage_id, language, title, body, status, translator_id) VALUES (?,?,?,?,'DRAFT',?)
          ON CONFLICT (passage_id, language) DO UPDATE SET title = EXCLUDED.title, body = EXCLUDED.body, status = 'DRAFT', translator_id = EXCLUDED.translator_id, reviewer_id = NULL, updated_at = now()""",
          ctx.param("pid"), lang, title, body, p.userId());
      return Json.obj().put("status", "DRAFT").put("note", "A second person must approve this translation before learners see it.");
    });
  }

  @PostMapping("/api/v1/studio/passages/{pid}/translations/{lang}/approve")
  public Object approveTranslation(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER);
    String lang = ctx.param("lang");
    return db.tx(c -> {
      visible(c, p, ctx.param("pid"));
      var t = Db.one(c, "SELECT translator_id FROM passage_translations WHERE passage_id = ? AND language = ?", ctx.param("pid"), lang).orElseThrow(() -> ApiException.notFound("Translation"));
      if (t.uuid("translator_id").equals(p.userId())) throw ApiException.forbidden("A second person must approve a translation; you wrote this one");
      Db.update(c, "UPDATE passage_translations SET status = 'APPROVED', reviewer_id = ?, updated_at = now() WHERE passage_id = ? AND language = ?", p.userId(), ctx.param("pid"), lang);
      Db.audit(c, p.tenantId(), p.userId(), "passage.translation_approved", "PASSAGE", ctx.param("pid"), Json.obj().put("language", lang));
      return Json.obj().put("status", "APPROVED");
    });
  }

  private void visible(Connection c, Principal p, String pid) throws Exception {
    if (Db.one(c, "SELECT 1 FROM question_passages WHERE id = ? AND (tenant_id IS NULL OR tenant_id = ?)", pid, p.tenantId()).isEmpty()) throw ApiException.notFound("Passage");
  }

  /**
   * Adds the passage of a client question (if any) as {@code passage}, in the requested language when an approved translation
   * exists; with {@code bilingual} the English text is added as {@code passage.english}.
   */
  public static void attach(Connection c, ObjectNode q, String passageId, String lang, boolean bilingual) throws Exception {
    if (passageId == null) return;
    var r = Db.one(c, "SELECT id, title, body FROM question_passages WHERE id = ?", passageId).orElseThrow();
    ObjectNode n = q.putObject("passage").put("id", r.str("id")).put("title", r.str("title")).put("body", r.str("body")).put("language", "en");
    q.put("passageId", r.str("id"));
    if (lang != null && lang.matches("hi|te")) {
      var t = Db.one(c, "SELECT title, body FROM passage_translations WHERE passage_id = ? AND language = ? AND status = 'APPROVED'", passageId, lang);
      if (t.isPresent()) {
        if (bilingual) n.putObject("english").put("title", r.str("title")).put("body", r.str("body"));
        n.put("title", t.get().str("title")).put("body", t.get().str("body")).put("language", lang);
      }
    }
  }
}
