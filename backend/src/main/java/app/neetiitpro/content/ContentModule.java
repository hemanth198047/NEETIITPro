package app.neetiitpro.content;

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

/** Lessons, figures, learner visibility and the review workflow ("studio"). */
@Controller
public final class ContentModule {
  /** Two parameters: (tenantId, tenantDemoEnabled). Alias of content_items must be ci. */
  public static final String VISIBLE = " (ci.published_version IS NOT NULL AND ci.workflow_state <> 'RETIRED'"
      + " AND (ci.tenant_id IS NULL OR ci.tenant_id = ?)"
      + " AND (ci.academic_status = 'HUMAN_REVIEWED' OR (? AND ci.academic_status = 'DEMO_REVIEW_PENDING'))) ";
  public static final String PLATFORM_TENANT_SLUG = "neetiitpro-platform";

  private final Db db;
  private final IdentityModule id;

  public ContentModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  // ------------------------------------------------------------ learner side
  @GetMapping("/api/v1/lessons")
  public Object listLessons(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    String subject = ctx.query("subject");
    return db.tx(c -> {
      List<Object> params = new ArrayList<>(List.of(p.userId(), p.tenantId(), p.demoContentEnabled()));
      String sql = """
          SELECT ci.item_id, ci.subject, ci.concept_code, ci.academic_status, ci.provenance, ci.published_version, lv.title,
                 lp.status AS progress
          FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version
          LEFT JOIN lesson_progress lp ON lp.lesson_id = ci.item_id AND lp.user_id = ?
          WHERE ci.item_type = 'LESSON' AND""" + VISIBLE;
      if (subject != null) { sql += " AND ci.subject = ?"; params.add(subject.toUpperCase()); }
      sql += " ORDER BY ci.subject, lv.title";
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, sql, params.toArray())) {
        ObjectNode n = arr.addObject();
        n.put("id", r.str("item_id")); n.put("title", r.str("title")); n.put("subject", r.str("subject"));
        n.put("conceptCode", r.str("concept_code")); n.put("version", r.integer("published_version"));
        n.put("academicStatus", r.str("academic_status")); n.put("provenance", r.str("provenance")); n.put("progress", r.str("progress"));
      }
      return Json.obj().set("lessons", arr);
    });
  }

  /** Returns a learner-visible lesson version or throws 404 (never reveals invisible content). */
  public static Db.Row visibleLesson(Connection c, Principal p, String lessonId) throws Exception {
    return Db.one(c, """
        SELECT ci.item_id, ci.subject, ci.concept_code, ci.academic_status, ci.provenance, ci.published_version, ci.author_label, ci.license,
               lv.title, lv.body, lv.language
        FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version
        WHERE ci.item_type = 'LESSON' AND ci.item_id = ? AND""" + VISIBLE, lessonId, p.tenantId(), p.demoContentEnabled())
        .orElseThrow(() -> ApiException.notFound("Lesson"));
  }

  @GetMapping("/api/v1/lessons/{id}")
  public Object getLesson(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    ctx.revalidate();
    boolean lite = "1".equals(ctx.query("lite")); // text-first mode: figures are listed (alt text, caption) but their SVG is not sent
    return db.tx(c -> {
      var r = visibleLesson(c, p, ctx.param("id"));
      ObjectNode body = (ObjectNode) r.json("body");
      String title = r.str("title"), servedLang = r.str("language"), langNote = null, wanted = ctx.query("lang");
      ObjectNode english = null;
      if (wanted != null && !wanted.equals(servedLang)) {
        // only a human-approved translation of the CURRENT published English version is ever served
        var t = Db.one(c, "SELECT title, body FROM lesson_translations WHERE lesson_id = ? AND language = ? AND status = 'APPROVED' AND source_version = ?", r.str("item_id"), wanted, r.integer("published_version"));
        if (t.isPresent()) {
          if ("1".equals(ctx.query("bilingual"))) { // CNT-09: English kept alongside for a side-by-side view
            ObjectNode enBody = body.deepCopy(); enBody.remove("recallCheck"); ContentToolsModule.enrichMedia(c, enBody); english = Json.obj().put("title", title); english.set("body", enBody);
          }
          body = (ObjectNode) t.get().json("body"); title = t.get().str("title"); servedLang = wanted;
        }
        else langNote = "There is no reviewed " + wanted + " translation of this lesson yet, so it is shown in English.";
      }
      ContentToolsModule.enrichMedia(c, body);
      ObjectNode recall = (ObjectNode) body.remove("recallCheck");
      if (recall != null) { // answer key stays on the server
        ObjectNode safe = Json.obj(); safe.put("prompt", recall.get("prompt").asText()); safe.set("options", recall.get("options"));
        body.set("recallCheck", safe);
      }
      ObjectNode n = Json.obj();
      n.put("id", r.str("item_id")); n.put("version", r.integer("published_version")); n.put("title", title);
      n.put("subject", r.str("subject")); n.put("conceptCode", r.str("concept_code")); n.put("language", servedLang); n.put("translationNote", langNote);
      n.put("academicStatus", r.str("academic_status")); n.put("provenance", r.str("provenance")); n.put("authorLabel", r.str("author_label")); n.put("license", r.str("license"));
      n.set("body", body);
      if (english != null) n.set("english", english);
      // figures referenced by the body
      Set<String> figIds = new LinkedHashSet<>();
      collectFigures(body, figIds);
      ArrayNode figs = n.putArray("figures");
      for (String f : figIds) Db.one(c, "SELECT * FROM figures WHERE figure_id = ?", f).ifPresent(fr -> {
        ObjectNode fn = figs.addObject();
        fn.put("id", fr.str("figure_id")); fn.put("title", fr.str("title")); if (lite) fn.put("omitted", true); else fn.put("svg", fr.str("svg"));
        fn.put("altText", fr.str("alt_text")); fn.put("caption", fr.str("caption")); fn.put("unitsNote", fr.str("units_note"));
        fn.put("attribution", fr.str("attribution")); fn.put("license", fr.str("license"));
      });
      Db.one(c, "SELECT status, recall_correct FROM lesson_progress WHERE user_id = ? AND lesson_id = ?", p.userId(), r.str("item_id"))
          .ifPresent(lp -> { n.put("progress", lp.str("status")); if (lp.get("recall_correct") != null) n.put("recallCorrect", lp.bool("recall_correct")); });
      return n;
    });
  }

  /** A lesson as stored on a device for offline reading. The recall check keeps its answer so it can be shown offline; offline recall results are never sent back as evidence. */
  public static ObjectNode offlineLesson(Connection c, Principal p, String lessonId, boolean lite) throws Exception {
    var r = visibleLesson(c, p, lessonId);
    ObjectNode body = (ObjectNode) r.json("body");
    ObjectNode n = Json.obj();
    n.put("id", r.str("item_id")); n.put("version", r.integer("published_version")); n.put("title", r.str("title")); n.put("subject", r.str("subject"));
    n.put("conceptCode", r.str("concept_code")); n.put("academicStatus", r.str("academic_status")); n.put("license", r.str("license")); n.set("body", body);
    Set<String> figIds = new LinkedHashSet<>(); collectFigures(body, figIds);
    ArrayNode figs = n.putArray("figures");
    for (String f : figIds) Db.one(c, "SELECT * FROM figures WHERE figure_id = ?", f).ifPresent(fr -> {
      ObjectNode fn = figs.addObject(); fn.put("id", fr.str("figure_id")); fn.put("title", fr.str("title")); fn.put("altText", fr.str("alt_text")); fn.put("caption", fr.str("caption"));
      if (lite) fn.put("omitted", true); else fn.put("svg", fr.str("svg"));
    });
    return n;
  }

  private static void collectFigures(JsonNode n, Set<String> out) {
    if (n.isObject()) {
      if ("figure".equals(n.path("type").asText()) && n.has("figureId")) out.add(n.get("figureId").asText());
      n.elements().forEachRemaining(ch -> collectFigures(ch, out));
    } else if (n.isArray()) n.forEach(ch -> collectFigures(ch, out));
  }

  @PostMapping("/api/v1/lessons/{id}/progress")
  public Object progress(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    String status = ctx.body().path("status").asText("");
    if (!status.equals("OPENED") && !status.equals("READ")) throw ApiException.badRequest("status must be OPENED or READ");
    Integer selfRating = ctx.body().has("selfRating") ? ctx.body().get("selfRating").asInt() : null;
    if (selfRating != null && (selfRating < 1 || selfRating > 5)) throw ApiException.badRequest("selfRating must be 1-5");
    return db.tx(c -> {
      var r = visibleLesson(c, p, ctx.param("id"));
      // never downgrade RECALL_CHECKED; READ never implies mastery (spec §4)
      Db.update(c, """
          INSERT INTO lesson_progress(user_id, lesson_id, lesson_version, status, self_rating) VALUES (?,?,?,?,?)
          ON CONFLICT (user_id, lesson_id) DO UPDATE SET
            status = CASE WHEN lesson_progress.status = 'RECALL_CHECKED' THEN 'RECALL_CHECKED'
                          WHEN lesson_progress.status = 'READ' AND EXCLUDED.status = 'OPENED' THEN 'READ' ELSE EXCLUDED.status END,
            self_rating = COALESCE(EXCLUDED.self_rating, lesson_progress.self_rating),
            lesson_version = EXCLUDED.lesson_version, updated_at = now()""",
          p.userId(), r.str("item_id"), r.integer("published_version"), status, selfRating);
      return Json.obj().put("ok", true);
    });
  }

  @PostMapping("/api/v1/lessons/{id}/recall")
  public Object recall(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT);
    String selected = ctx.body().path("selected").asText("");
    return db.tx(c -> {
      var r = visibleLesson(c, p, ctx.param("id"));
      JsonNode rc = r.json("body").get("recallCheck");
      if (rc == null) throw ApiException.notFound("Recall check");
      boolean correct = rc.get("correct").asText().equals(selected);
      Db.update(c, """
          INSERT INTO lesson_progress(user_id, lesson_id, lesson_version, status, recall_correct) VALUES (?,?,?,'RECALL_CHECKED',?)
          ON CONFLICT (user_id, lesson_id) DO UPDATE SET status = 'RECALL_CHECKED', recall_correct = EXCLUDED.recall_correct, updated_at = now()""",
          p.userId(), r.str("item_id"), r.integer("published_version"), correct);
      ObjectNode n = Json.obj(); n.put("correct", correct); n.put("correctOption", rc.get("correct").asText());
      n.put("explanation", rc.get("explanation").asText());
      return n;
    });
  }

  // ------------------------------------------------------------ studio (authoring & review)
  private static final Role[] STUDIO = {Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER};

  /** Global items belong to platform content staff; tenant items to that tenant's staff. */
  static String ownershipClause() { return "(ci.tenant_id = ? OR (ci.tenant_id IS NULL AND ?))"; }

  boolean isPlatformStaff(Connection c, Principal p) throws Exception {
    return Db.one(c, "SELECT 1 FROM tenants WHERE id = ? AND slug = ?", p.tenantId(), PLATFORM_TENANT_SLUG).isPresent();
  }

  @GetMapping("/api/v1/studio/items")
  public Object studioList(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STUDIO);
    String state = ctx.query("state");
    return db.tx(c -> {
      boolean platform = isPlatformStaff(c, p);
      List<Object> params = new ArrayList<>(List.of(p.tenantId(), platform));
      String sql = "SELECT ci.* FROM content_items ci WHERE " + ownershipClause();
      if (state != null) { sql += " AND ci.workflow_state = ?"; params.add(state); }
      sql += " ORDER BY ci.updated_at DESC LIMIT 200";
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, sql, params.toArray())) arr.add(itemJson(r, p));
      return Json.obj().set("items", arr);
    });
  }

  static ObjectNode itemJson(Db.Row r, Principal p) {
    ObjectNode n = Json.obj();
    n.put("type", r.str("item_type")); n.put("id", r.str("item_id")); n.put("subject", r.str("subject"));
    n.put("conceptCode", r.str("concept_code")); n.put("latestVersion", r.integer("latest_version"));
    n.put("publishedVersion", r.integer("published_version")); n.put("workflowState", r.str("workflow_state"));
    n.put("academicStatus", r.str("academic_status")); n.put("authorLabel", r.str("author_label"));
    n.put("license", r.str("license")); n.put("rightsStatus", r.str("rights_status")); n.put("rowVersion", r.integer("row_version"));
    n.put("scope", r.get("tenant_id") == null ? "GLOBAL" : "TENANT");
    n.put("youAreAuthor", p.userId().equals(r.uuid("author_id")));
    return n;
  }

  Db.Row ownedItem(Connection c, Principal p, String type, String itemId, boolean lock) throws Exception {
    return Db.one(c, "SELECT ci.* FROM content_items ci WHERE ci.item_type = ? AND ci.item_id = ? AND " + ownershipClause() + (lock ? " FOR UPDATE" : ""),
        type, itemId, p.tenantId(), isPlatformStaff(c, p)).orElseThrow(() -> ApiException.notFound("Content item"));
  }

  @GetMapping("/api/v1/studio/items/{type}/{id}")
  public Object studioItem(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STUDIO);
    String type = ctx.param("type").toUpperCase();
    return db.tx(c -> {
      var r = ownedItem(c, p, type, ctx.param("id"), false);
      ObjectNode n = itemJson(r, p);
      if (type.equals("LESSON")) Db.one(c, "SELECT title, body FROM lesson_versions WHERE lesson_id = ? AND version = ?", r.str("item_id"), r.integer("latest_version"))
          .ifPresent(v -> { n.put("title", v.str("title")); n.set("body", v.json("body")); });
      if (type.equals("QUESTION")) Db.one(c, "SELECT * FROM question_versions WHERE question_id = ? AND version = ?", r.str("item_id"), r.integer("latest_version"))
          .ifPresent(v -> { n.put("stem", v.str("stem")); n.set("options", v.json("options")); n.set("answerKey", v.json("answer_key")); n.put("solution", v.str("solution")); n.put("passageId", v.str("passage_id")); });
      ArrayNode hist = n.putArray("history");
      for (var e : Db.query(c, """
          SELECT w.version, w.from_state, w.to_state, w.comment, w.at, u.display_name FROM workflow_events w
          LEFT JOIN users u ON u.id = w.actor_id WHERE w.item_type = ? AND w.item_id = ? ORDER BY w.id""", type, r.str("item_id"))) {
        ObjectNode h = hist.addObject();
        h.put("version", e.integer("version")); h.put("from", e.str("from_state")); h.put("to", e.str("to_state"));
        h.put("comment", e.str("comment")); h.put("at", e.instant("at").toString()); h.put("actor", e.str("display_name"));
      }
      return n;
    });
  }

  @PostMapping("/api/v1/studio/lessons")
  public Object createLesson(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    JsonNode b = ctx.body();
    String title = req(b, "title"), subject = req(b, "subject").toUpperCase(), concept = req(b, "conceptCode");
    JsonNode body = b.get("body");
    if (body == null || !body.isObject()) throw ApiException.badRequest("body (object) is required");
    String itemId = "lesson-" + UUID.randomUUID().toString().substring(0, 8);
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM concepts WHERE code = ? AND subject = ?", concept, subject).isEmpty())
        throw ApiException.badRequest("Unknown concept " + concept + " for subject " + subject);
      ContentToolsModule.validateMedia(c, body);
      UUID tenant = isPlatformStaff(c, p) ? null : p.tenantId();
      Db.update(c, """
          INSERT INTO content_items(item_type, item_id, tenant_id, subject, concept_code, latest_version, workflow_state,
            academic_status, author_id, author_label, license, rights_status)
          VALUES ('LESSON',?,?,?,?,1,'DRAFT','NOT_REVIEWED',?,?,?, 'ORIGINAL')""",
          itemId, tenant, subject, concept, p.userId(), p.displayName(), b.path("license").asText("CC BY-NC-SA 4.0 (original)"));
      Db.update(c, "INSERT INTO lesson_versions(lesson_id, version, title, body, content_sha256) VALUES (?,?,?,?::jsonb,?)",
          itemId, 1, title, body, Migrator.sha256(title + Json.write(body)));
      Db.update(c, "INSERT INTO workflow_events(item_type, item_id, version, from_state, to_state, actor_id, comment) VALUES ('LESSON',?,1,'NEW','DRAFT',?,?)",
          itemId, p.userId(), "created");
      ctx.status(201);
      return itemJson(ownedItem(c, p, "LESSON", itemId, false), p);
    });
  }

  @PutMapping("/api/v1/studio/lessons/{id}")
  public Object updateLesson(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    JsonNode b = ctx.body();
    int expected = b.path("expectedRowVersion").asInt(-1);
    String title = req(b, "title");
    JsonNode body = b.get("body");
    if (body == null || !body.isObject()) throw ApiException.badRequest("body (object) is required");
    return db.tx(c -> {
      var r = ownedItem(c, p, "LESSON", ctx.param("id"), true);
      if (!p.userId().equals(r.uuid("author_id"))) throw ApiException.forbidden("Only the author can edit this draft");
      String st = r.str("workflow_state");
      if (!st.equals("DRAFT") && !st.equals("CHANGES_REQUESTED")) throw ApiException.conflict("NOT_EDITABLE", "Only drafts or items with requested changes can be edited");
      if (r.integer("row_version") != expected) throw ApiException.conflict("STALE_VERSION", "Someone else changed this item. Reload and retry.");
      ContentToolsModule.validateMedia(c, body);
      int v = r.integer("latest_version") + 1; // previous versions stay immutable (history/rollback)
      Db.update(c, "INSERT INTO lesson_versions(lesson_id, version, title, body, content_sha256) VALUES (?,?,?,?::jsonb,?)",
          r.str("item_id"), v, title, body, Migrator.sha256(title + Json.write(body)));
      Db.update(c, "UPDATE content_items SET latest_version = ?, row_version = row_version + 1, updated_at = now() WHERE item_type='LESSON' AND item_id = ?", v, r.str("item_id"));
      return itemJson(ownedItem(c, p, "LESSON", r.str("item_id"), false), p);
    });
  }

  @PostMapping("/api/v1/studio/items/{type}/{id}/transition")
  public Object transition(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STUDIO);
    JsonNode b = ctx.body();
    String type = ctx.param("type").toUpperCase(), to = req(b, "to");
    int expected = b.path("expectedRowVersion").asInt(-1);
    String comment = b.path("comment").asText(null);
    return db.tx(c -> {
      var r = ownedItem(c, p, type, ctx.param("id"), true);
      if (r.integer("row_version") != expected) throw ApiException.conflict("STALE_VERSION", "Someone else changed this item. Reload and retry.");
      String from = r.str("workflow_state");
      ContentWorkflow.check(from, to, p.roles(), p.userId().equals(r.uuid("author_id")));
      if (to.equals("PUBLISHED") && !List.of("ORIGINAL", "LICENSED").contains(r.str("rights_status")))
        throw ApiException.conflict("RIGHTS_UNRESOLVED", "Rights for this item are " + r.str("rights_status") + "; an approver must confirm them before publishing");
      if (to.equals("CHANGES_REQUESTED") && (comment == null || comment.isBlank())) throw ApiException.badRequest("Explain the requested changes in comment");
      if (to.equals("PUBLISHED")) {
        Db.update(c, "UPDATE content_items SET workflow_state = 'PUBLISHED', published_version = latest_version, academic_status = 'HUMAN_REVIEWED', row_version = row_version + 1, updated_at = now() WHERE item_type = ? AND item_id = ?", type, r.str("item_id"));
      } else {
        Db.update(c, "UPDATE content_items SET workflow_state = ?, row_version = row_version + 1, updated_at = now() WHERE item_type = ? AND item_id = ?", to, type, r.str("item_id"));
      }
      Db.update(c, "INSERT INTO workflow_events(item_type, item_id, version, from_state, to_state, actor_id, comment) VALUES (?,?,?,?,?,?,?)",
          type, r.str("item_id"), r.integer("latest_version"), from, to, p.userId(), comment);
      Db.audit(c, p.tenantId(), p.userId(), "content.transition", type, r.str("item_id"), Json.obj().put("from", from).put("to", to));
      return itemJson(ownedItem(c, p, type, r.str("item_id"), false), p);
    });
  }

  static String req(JsonNode b, String k) {
    String v = b.path(k).asText("").trim();
    if (v.isEmpty()) throw ApiException.badRequest(k + " is required");
    return v;
  }
}
