package app.neetiitpro.content;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import app.neetiitpro.seed.SeedLoader;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Phase 2 studio operations: version history, revise/rollback, question authoring, duplicate detection, authorised import,
 * rights queue, learner errata, localization scaffold and prerequisite mapping.
 */
public final class StudioModule {
  private static final Role[] STUDIO = {Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER};
  private static final Set<String> SUBJECTS = Set.of("PHYSICS", "CHEMISTRY", "BIOLOGY", "MATHEMATICS");
  private static final Set<String> COGNITIVE = Set.of("REMEMBER", "UNDERSTAND", "APPLY", "ANALYSE", "EVALUATE", "CREATE");
  private static final double DUPLICATE_THRESHOLD = 0.75;
  private static final int MAX_IMPORT_ROWS = 500;

  private final Db db;
  private final IdentityModule id;
  private final ContentModule content;

  public StudioModule(Db db, IdentityModule id, ContentModule content) { this.db = db; this.id = id; this.content = content; }

  public void register(Http http) {
    http.route("GET", "/api/v1/studio/items/{type}/{id}/versions", this::versions);
    http.route("POST", "/api/v1/studio/items/{type}/{id}/revise", this::revise);
    http.route("POST", "/api/v1/studio/items/{type}/{id}/rollback", this::rollback);
    http.route("GET", "/api/v1/studio/items/{type}/{id}/duplicates", this::duplicates);
    http.route("POST", "/api/v1/studio/questions", this::createQuestion);
    http.route("PUT", "/api/v1/studio/questions/{id}", this::updateQuestion);
    http.route("POST", "/api/v1/studio/import/questions/preview", ctx -> importQuestions(ctx, false));
    http.route("POST", "/api/v1/studio/import/questions/commit", ctx -> importQuestions(ctx, true));
    http.route("GET", "/api/v1/studio/rights", this::rightsQueue);
    http.route("POST", "/api/v1/studio/items/{type}/{id}/rights", this::resolveRights);
    http.route("POST", "/api/v1/feedback", this::submitFeedback);
    http.route("GET", "/api/v1/me/feedback", this::myFeedback);
    http.route("GET", "/api/v1/studio/feedback", this::staffFeedback);
    http.route("POST", "/api/v1/studio/feedback/{fid}/resolve", this::resolveFeedback);
    http.route("GET", "/api/v1/studio/languages", this::languages);
    http.route("GET", "/api/v1/studio/lessons/{id}/translations", this::translations);
    http.route("PUT", "/api/v1/studio/lessons/{id}/translations/{lang}", this::saveTranslation);
    http.route("POST", "/api/v1/studio/lessons/{id}/translations/{lang}/transition", this::transitionTranslation);
    http.route("GET", "/api/v1/glossary", this::glossary);
    http.route("POST", "/api/v1/studio/glossary", this::proposeTerm);
    http.route("POST", "/api/v1/studio/glossary/{gid}/approve", this::approveTerm);
    http.route("GET", "/api/v1/curriculum/concepts", this::concepts);
    http.route("POST", "/api/v1/studio/concepts/{code}/prerequisites", this::addPrerequisite);
    http.route("DELETE", "/api/v1/studio/concepts/{code}/prerequisites", this::removePrerequisite);
    http.route("GET", "/api/v1/studio/dashboard", this::dashboard);
  }

  // ------------------------------------------------------------------ versions, revise, rollback
  private static String itemType(Http.Ctx ctx) {
    String t = ctx.param("type").toUpperCase();
    if (!t.equals("LESSON") && !t.equals("QUESTION")) throw ApiException.badRequest("type must be lesson or question");
    return t;
  }

  private Set<Integer> everPublished(Connection c, String type, String itemId) throws Exception {
    Set<Integer> s = new TreeSet<>();
    for (var r : Db.query(c, "SELECT DISTINCT version FROM workflow_events WHERE item_type = ? AND item_id = ? AND to_state = 'PUBLISHED'", type, itemId)) s.add(r.integer("version"));
    return s;
  }

  private Object versions(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STUDIO);
    String type = itemType(ctx);
    return db.tx(c -> {
      var item = content.ownedItem(c, p, type, ctx.param("id"), false);
      Set<Integer> pub = everPublished(c, type, item.str("item_id"));
      String sql = type.equals("LESSON")
          ? "SELECT version, title AS label, content_sha256, created_at FROM lesson_versions WHERE lesson_id = ? ORDER BY version"
          : "SELECT version, left(stem, 120) AS label, content_sha256, created_at FROM question_versions WHERE question_id = ? ORDER BY version";
      ArrayNode arr = Json.arr();
      for (var v : Db.query(c, sql, item.str("item_id"))) {
        ObjectNode n = arr.addObject();
        int ver = v.integer("version");
        n.put("version", ver); n.put("label", v.str("label")); n.put("sha256", v.str("content_sha256")); n.put("createdAt", v.instant("created_at").toString());
        n.put("current", Objects.equals(ver, item.integer("published_version")));
        n.put("everPublishedByWorkflow", pub.contains(ver));
      }
      return Json.obj().set("versions", arr);
    });
  }

  /** Starts a new draft from a published (or demo-published) item. Learners keep seeing the published version meanwhile. */
  private Object revise(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    String type = itemType(ctx);
    int expected = ctx.body().path("expectedRowVersion").asInt(-1);
    int from = ctx.body().path("fromVersion").asInt(-1);
    return db.tx(c -> {
      var r = content.ownedItem(c, p, type, ctx.param("id"), true);
      String st = r.str("workflow_state");
      if (!st.equals("PUBLISHED") && !st.equals("PUBLISHED_DEMO")) throw ApiException.conflict("NOT_PUBLISHED", "Only published items can be revised; edit drafts directly");
      if (r.integer("row_version") != expected) throw ApiException.conflict("STALE_VERSION", "Someone else changed this item. Reload and retry.");
      int base = from > 0 ? from : r.integer("published_version");
      int v = r.integer("latest_version") + 1;
      int copied = type.equals("LESSON")
          ? Db.update(c, "INSERT INTO lesson_versions(lesson_id, version, language, title, body, content_sha256) SELECT lesson_id, ?, language, title, body, content_sha256 FROM lesson_versions WHERE lesson_id = ? AND version = ?", v, r.str("item_id"), base)
          : Db.update(c, "INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256, passage_id) SELECT question_id, ?, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256, passage_id FROM question_versions WHERE question_id = ? AND version = ?", v, r.str("item_id"), base);
      if (copied != 1) throw ApiException.badRequest("Version " + base + " does not exist");
      Db.update(c, "UPDATE content_items SET latest_version = ?, workflow_state = 'DRAFT', author_id = ?, author_label = ?, row_version = row_version + 1, updated_at = now() WHERE item_type = ? AND item_id = ?",
          v, p.userId(), p.displayName(), type, r.str("item_id"));
      Db.update(c, "INSERT INTO workflow_events(item_type, item_id, version, from_state, to_state, actor_id, comment) VALUES (?,?,?,?,'DRAFT',?,?)",
          type, r.str("item_id"), v, st, p.userId(), "revision started from v" + base);
      Db.audit(c, p.tenantId(), p.userId(), "content.revise", type, r.str("item_id"), Json.obj().put("newVersion", v).put("base", base));
      return ContentModule.itemJson(content.ownedItem(c, p, type, r.str("item_id"), false), p);
    });
  }

  /** Points learners back at an earlier workflow-published version. Existing attempts stay pinned to what they started with. */
  private Object rollback(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER);
    String type = itemType(ctx);
    int to = ctx.body().path("toVersion").asInt(-1), expected = ctx.body().path("expectedRowVersion").asInt(-1);
    String reason = ctx.body().path("reason").asText("").trim();
    if (reason.length() < 10) throw ApiException.badRequest("Give a reason of at least 10 characters; it is recorded in the audit trail");
    return db.tx(c -> {
      var r = content.ownedItem(c, p, type, ctx.param("id"), true);
      if (r.integer("published_version") == null || r.str("workflow_state").equals("RETIRED")) throw ApiException.conflict("NOT_PUBLISHED", "Nothing is published for this item");
      if (r.integer("row_version") != expected) throw ApiException.conflict("STALE_VERSION", "Someone else changed this item. Reload and retry.");
      if (to == r.integer("published_version")) throw ApiException.conflict("ALREADY_CURRENT", "That version is already the published one");
      if (!everPublished(c, type, r.str("item_id")).contains(to)) throw ApiException.conflict("NEVER_PUBLISHED", "Only versions that went through review and publishing can be restored");
      int from = r.integer("published_version");
      Db.update(c, "UPDATE content_items SET published_version = ?, row_version = row_version + 1, updated_at = now() WHERE item_type = ? AND item_id = ?", to, type, r.str("item_id"));
      Db.update(c, "INSERT INTO workflow_events(item_type, item_id, version, from_state, to_state, actor_id, comment) VALUES (?,?,?,?,?,?,?)",
          type, r.str("item_id"), to, r.str("workflow_state"), r.str("workflow_state"), p.userId(), "ROLLBACK v" + from + " -> v" + to + ": " + reason);
      Db.audit(c, p.tenantId(), p.userId(), "content.rollback", type, r.str("item_id"), Json.obj().put("from", from).put("to", to).put("reason", reason));
      return ContentModule.itemJson(content.ownedItem(c, p, type, r.str("item_id"), false), p);
    });
  }

  // ------------------------------------------------------------------ question authoring
  public static List<String> problems(Connection c, JsonNode q) throws Exception {
    List<String> e = new ArrayList<>();
    String qtype = q.path("qtype").asText("");
    if (!List.of("SINGLE", "MULTI", "NUMERIC").contains(qtype)) e.add("qtype must be SINGLE, MULTI or NUMERIC");
    int stemLen = q.path("stem").asText("").trim().length();
    if (stemLen < 15 || stemLen > 4000) e.add("stem must be 15-4000 characters");
    if (q.path("solution").asText("").trim().length() < 15) e.add("solution must be at least 15 characters");
    int d = q.path("difficulty").asInt(0); if (d < 1 || d > 5) e.add("difficulty must be 1-5");
    int t = q.path("expectedTimeSec").asInt(0); if (t < 10 || t > 900) e.add("expectedTimeSec must be 10-900");
    if (!COGNITIVE.contains(q.path("cognitiveLevel").asText(""))) e.add("cognitiveLevel must be one of " + COGNITIVE);
    String subject = q.path("subject").asText("").toUpperCase();
    if (!SUBJECTS.contains(subject)) e.add("subject must be PHYSICS, CHEMISTRY, BIOLOGY or MATHEMATICS");
    else if (Db.one(c, "SELECT 1 FROM concepts WHERE code = ? AND subject = ?", q.path("conceptCode").asText(""), subject).isEmpty()) e.add("unknown conceptCode for " + subject);
    JsonNode hints = q.get("hints");
    if (hints == null || !hints.isArray() || hints.size() > 3) e.add("hints must be an array of at most 3 strings");
    else hints.forEach(h -> { if (!h.isTextual() || h.asText().isBlank()) e.add("hints must be non-empty strings"); });
    if (!qtype.equals("NUMERIC") && qtype.length() > 0) {
      JsonNode o = q.get("options");
      if (o == null || !o.isArray() || o.size() < 2 || o.size() > 6) e.add("options must have 2-6 entries");
      else { Set<String> seen = new HashSet<>(); o.forEach(x -> { if (!seen.add(x.path("id").asText("")) || x.path("id").asText("").isBlank() || x.path("text").asText("").isBlank()) e.add("each option needs a unique id and text"); }); }
    }
    if (e.isEmpty()) {
      try { ObjectNode copy = q.deepCopy(); copy.put("id", "candidate"); SeedLoader.ScoringValidation.check(copy); }
      catch (RuntimeException ex) { e.add("answer key problem: " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage())); }
    }
    return e;
  }

  private ObjectNode questionDoc(JsonNode b) {
    ObjectNode q = Json.obj();
    for (String k : List.of("qtype", "stem", "solution", "difficulty", "expectedTimeSec", "cognitiveLevel", "subject", "conceptCode", "hints", "options", "answerKey", "passageId"))
      if (b.has(k)) q.set(k, b.get(k));
    if (!q.has("hints")) q.putArray("hints");
    return q;
  }

  private void insertQuestionVersion(Connection c, String qid, int version, ObjectNode q) throws Exception {
    Db.update(c, "INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256, passage_id) VALUES (?,?,?,?,?::jsonb,?::jsonb,?::jsonb,?,?,?,?,?,?)",
        qid, version, q.get("qtype").asText(), q.get("stem").asText().trim(), q.has("options") && !q.get("options").isNull() ? q.get("options") : null, q.get("answerKey"), q.get("hints"),
        q.get("solution").asText().trim(), q.get("difficulty").asInt(), q.get("expectedTimeSec").asInt(), q.get("cognitiveLevel").asText(), Migrator.sha256(Json.write(q)),
        q.hasNonNull("passageId") ? q.get("passageId").asText() : null);
  }

  private String createQuestionRow(Connection c, Principal p, ObjectNode q, String rights, String license, String sourceNote) throws Exception {
    String qid = "q-" + UUID.randomUUID().toString().substring(0, 8);
    UUID tenant = content.isPlatformStaff(c, p) ? null : p.tenantId();
    Db.update(c, "INSERT INTO content_items(item_type, item_id, tenant_id, subject, concept_code, latest_version, workflow_state, academic_status, author_id, author_label, license, rights_status, source_note) VALUES ('QUESTION',?,?,?,?,1,'DRAFT','NOT_REVIEWED',?,?,?,?,?)",
        qid, tenant, q.get("subject").asText().toUpperCase(), q.get("conceptCode").asText(), p.userId(), p.displayName(), license, rights, sourceNote);
    insertQuestionVersion(c, qid, 1, q);
    Db.update(c, "INSERT INTO workflow_events(item_type, item_id, version, from_state, to_state, actor_id, comment) VALUES ('QUESTION',?,1,'NEW','DRAFT',?,?)", qid, p.userId(), "created");
    return qid;
  }

  private Object createQuestion(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    ObjectNode q = questionDoc(ctx.body());
    String source = ctx.body().path("sourceNote").asText("").trim();
    boolean thirdParty = ctx.body().path("thirdParty").asBoolean(false);
    if (thirdParty && source.length() < 10) throw ApiException.badRequest("Describe the source and your permission in sourceNote");
    return db.tx(c -> {
      List<String> errs = problems(c, q);
      if (!errs.isEmpty()) throw new ApiException(400, "INVALID_QUESTION", String.join("; ", errs));
      if (q.hasNonNull("passageId") && !PassageModule.usableBy(c, p, q.get("passageId").asText(), q.get("subject").asText().toUpperCase(), content))
        throw new ApiException(400, "INVALID_QUESTION", "passageId: no passage of this subject that you may use");
      String qid = createQuestionRow(c, p, q, thirdParty ? "ATTESTED_PENDING_REVIEW" : "ORIGINAL",
          ctx.body().path("license").asText(thirdParty ? "Third-party (pending rights review)" : "CC BY-NC-SA 4.0 (original)"), thirdParty ? source : null);
      if (ctx.body().path("aiDraft").asBoolean(false)) // AI-02: started from an AI draft; recorded so reviewers and launch gates can see it
        Db.update(c, "UPDATE content_items SET provenance = 'AI_DRAFT' WHERE item_type = 'QUESTION' AND item_id = ?", qid);
      ObjectNode out = ContentModule.itemJson(content.ownedItem(c, p, "QUESTION", qid, false), p);
      out.set("duplicateWarnings", findDuplicates(c, p, q.get("stem").asText(), qid));
      ctx.status(201);
      return out;
    });
  }

  private Object updateQuestion(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    ObjectNode q = questionDoc(ctx.body());
    int expected = ctx.body().path("expectedRowVersion").asInt(-1);
    return db.tx(c -> {
      var r = content.ownedItem(c, p, "QUESTION", ctx.param("id"), true);
      if (!p.userId().equals(r.uuid("author_id"))) throw ApiException.forbidden("Only the author can edit this draft");
      String st = r.str("workflow_state");
      if (!st.equals("DRAFT") && !st.equals("CHANGES_REQUESTED")) throw ApiException.conflict("NOT_EDITABLE", "Only drafts or items with requested changes can be edited");
      if (r.integer("row_version") != expected) throw ApiException.conflict("STALE_VERSION", "Someone else changed this item. Reload and retry.");
      List<String> errs = problems(c, q);
      if (!errs.isEmpty()) throw new ApiException(400, "INVALID_QUESTION", String.join("; ", errs));
      if (q.hasNonNull("passageId") && !PassageModule.usableBy(c, p, q.get("passageId").asText(), q.get("subject").asText().toUpperCase(), content))
        throw new ApiException(400, "INVALID_QUESTION", "passageId: no passage of this subject that you may use");
      int v = r.integer("latest_version") + 1;
      insertQuestionVersion(c, r.str("item_id"), v, q);
      Db.update(c, "UPDATE content_items SET latest_version = ?, subject = ?, concept_code = ?, row_version = row_version + 1, updated_at = now() WHERE item_type = 'QUESTION' AND item_id = ?",
          v, q.get("subject").asText().toUpperCase(), q.get("conceptCode").asText(), r.str("item_id"));
      return ContentModule.itemJson(content.ownedItem(c, p, "QUESTION", r.str("item_id"), false), p);
    });
  }

  // ------------------------------------------------------------------ duplicate detection (token Jaccard on stems)
  static Set<String> tokens(String s) {
    Set<String> t = new HashSet<>();
    for (String w : s.toLowerCase().split("[^\\p{L}\\p{N}]+")) if (w.length() > 1) t.add(w);
    return t;
  }

  static double jaccard(Set<String> a, Set<String> b) {
    if (a.isEmpty() || b.isEmpty()) return 0;
    int inter = 0; for (String x : a) if (b.contains(x)) inter++;
    return (double) inter / (a.size() + b.size() - inter);
  }

  /** Scans the latest version of every question visible to this staff member's scope. Linear scan: adequate for thousands, index later. */
  private ArrayNode findDuplicates(Connection c, Principal p, String stem, String excludeId) throws Exception {
    Set<String> mine = tokens(stem);
    ArrayNode out = Json.arr();
    List<ObjectNode> hits = new ArrayList<>();
    for (var r : Db.query(c, "SELECT ci.item_id, qv.stem FROM content_items ci JOIN question_versions qv ON qv.question_id = ci.item_id AND qv.version = ci.latest_version WHERE ci.item_type = 'QUESTION' AND (ci.tenant_id IS NULL OR ci.tenant_id = ?)", p.tenantId())) {
      if (r.str("item_id").equals(excludeId)) continue;
      double sim = jaccard(mine, tokens(r.str("stem")));
      if (sim >= DUPLICATE_THRESHOLD) { ObjectNode n = Json.obj(); n.put("id", r.str("item_id")); n.put("similarity", Math.round(sim * 100) / 100.0); n.put("stem", r.str("stem")); hits.add(n); }
    }
    hits.sort((a, b) -> Double.compare(b.get("similarity").asDouble(), a.get("similarity").asDouble()));
    hits.stream().limit(5).forEach(out::add);
    return out;
  }

  private Object duplicates(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STUDIO);
    if (!ctx.param("type").equalsIgnoreCase("question")) throw ApiException.badRequest("Duplicate detection applies to questions");
    return db.tx(c -> {
      var r = content.ownedItem(c, p, "QUESTION", ctx.param("id"), false);
      var v = Db.one(c, "SELECT stem FROM question_versions WHERE question_id = ? AND version = ?", r.str("item_id"), r.integer("latest_version")).get();
      return Json.obj().set("duplicates", findDuplicates(c, p, v.str("stem"), r.str("item_id")));
    });
  }

  // ------------------------------------------------------------------ authorised import (JSON or CSV) with preview
  static List<List<String>> parseCsv(String s) {
    List<List<String>> rows = new ArrayList<>(); List<String> row = new ArrayList<>(); StringBuilder f = new StringBuilder(); boolean q = false;
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (q) { if (ch == '"') { if (i + 1 < s.length() && s.charAt(i + 1) == '"') { f.append('"'); i++; } else q = false; } else f.append(ch); }
      else if (ch == '"') q = true;
      else if (ch == ',') { row.add(f.toString()); f.setLength(0); }
      else if (ch == '\n' || ch == '\r') { if (ch == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') i++; row.add(f.toString()); f.setLength(0); if (!(row.size() == 1 && row.get(0).isBlank())) rows.add(row); row = new ArrayList<>(); }
      else f.append(ch);
    }
    if (f.length() > 0 || !row.isEmpty()) { row.add(f.toString()); rows.add(row); }
    return rows;
  }

  private static String norm(String h) { return h.toLowerCase().replaceAll("[^a-z0-9]", ""); }

  private List<JsonNode> rowsFromRequest(String format, String content) {
    if (content == null || content.isBlank()) throw ApiException.badRequest("content is required");
    if (content.length() > 1_000_000) throw ApiException.badRequest("Import is limited to 1 MB per request");
    List<JsonNode> out = new ArrayList<>();
    if (format.equals("json")) {
      JsonNode n; try { n = Json.parse(content); } catch (RuntimeException e) { throw ApiException.badRequest("Not valid JSON: " + e.getMessage()); }
      if (!n.isArray()) throw ApiException.badRequest("JSON import must be an array of question objects");
      n.forEach(out::add);
    } else if (format.equals("csv")) {
      List<List<String>> t = parseCsv(content);
      if (t.size() < 2) throw ApiException.badRequest("CSV needs a header row and at least one question");
      List<String> head = t.get(0).stream().map(StudioModule::norm).toList();
      for (int r = 1; r < t.size(); r++) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < head.size() && i < t.get(r).size(); i++) m.put(head.get(i), t.get(r).get(i).trim());
        out.add(csvRow(m));
      }
    } else throw ApiException.badRequest("format must be json or csv");
    if (out.size() > MAX_IMPORT_ROWS) throw ApiException.badRequest("At most " + MAX_IMPORT_ROWS + " questions per import");
    return out;
  }

  private static ObjectNode csvRow(Map<String, String> m) {
    ObjectNode q = Json.obj();
    q.put("subject", m.getOrDefault("subject", "")); q.put("conceptCode", m.getOrDefault("conceptcode", "")); q.put("qtype", m.getOrDefault("qtype", "").toUpperCase());
    q.put("stem", m.getOrDefault("stem", "")); q.put("solution", m.getOrDefault("solution", ""));
    q.put("difficulty", intOr(m.get("difficulty"))); q.put("expectedTimeSec", intOr(m.get("expectedtimesec"))); q.put("cognitiveLevel", m.getOrDefault("cognitivelevel", "").toUpperCase());
    ArrayNode hints = q.putArray("hints");
    for (int i = 1; i <= 3; i++) { String h = m.get("hint" + i); if (h != null && !h.isBlank()) hints.add(h); }
    ObjectNode key = Json.obj();
    if (q.get("qtype").asText().equals("NUMERIC")) {
      key.put("value", m.getOrDefault("value", m.getOrDefault("correct", "")));
      if (m.containsKey("abstol") && !m.get("abstol").isBlank()) key.put("absTol", m.get("abstol"));
      if (m.containsKey("reltol") && !m.get("reltol").isBlank()) key.put("relTol", m.get("reltol"));
    } else {
      ArrayNode opts = q.putArray("options");
      for (char ch = 'a'; ch <= 'f'; ch++) {
        String t = m.get("option" + ch); if (t == null || t.isBlank()) continue;
        ObjectNode o = opts.addObject(); o.put("id", String.valueOf(Character.toUpperCase(ch))); o.put("text", t);
        String w = m.get("whywrong" + ch); if (w != null && !w.isBlank()) o.put("whyWrong", w);
      }
      ArrayNode correct = key.putArray("correct");
      for (String x : m.getOrDefault("correct", "").split("[;|]")) if (!x.isBlank()) correct.add(x.trim().toUpperCase());
      // options marked correct need no distractor explanation
      opts.forEach(o -> { if (correctContains(correct, o.get("id").asText())) ((ObjectNode) o).remove("whyWrong"); });
    }
    q.set("answerKey", key);
    return q;
  }

  private static boolean correctContains(ArrayNode a, String id) { for (JsonNode n : a) if (n.asText().equals(id)) return true; return false; }
  private static int intOr(String s) { try { return Integer.parseInt(s == null ? "" : s.trim()); } catch (NumberFormatException e) { return 0; } }

  private Object importQuestions(Http.Ctx ctx, boolean commit) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    JsonNode b = ctx.body();
    List<JsonNode> rows = rowsFromRequest(b.path("format").asText("").toLowerCase(), b.path("content").asText(null));
    JsonNode att = b.path("attestation");
    if (commit && !(att.path("authorised").asBoolean(false) && att.path("source").asText("").trim().length() >= 5 && att.path("licenseText").asText("").trim().length() >= 5))
      throw ApiException.badRequest("Importing needs attestation: authorised=true plus source and licenseText describing your right to use this material");
    return db.tx(c -> {
      ArrayNode report = Json.arr(); ArrayNode created = Json.arr(); int ok = 0, err = 0, dup = 0;
      List<Set<String>> batch = new ArrayList<>(); List<Integer> batchRow = new ArrayList<>();
      for (int i = 0; i < rows.size(); i++) {
        ObjectNode q = questionDoc(rows.get(i)); int rowNo = i + 1;
        ObjectNode r = report.addObject(); r.put("row", rowNo); r.put("stem", abbreviate(q.path("stem").asText("")));
        List<String> errs = rows.get(i).isObject() ? problems(c, q) : List.of("row is not an object");
        ArrayNode ea = r.putArray("errors"); errs.forEach(ea::add);
        ArrayNode dups = findDuplicates(c, p, q.path("stem").asText(""), "");
        Set<String> tk = tokens(q.path("stem").asText(""));
        for (int j = 0; j < batch.size(); j++) if (jaccard(tk, batch.get(j)) >= DUPLICATE_THRESHOLD) { ObjectNode n = dups.addObject(); n.put("id", "row " + batchRow.get(j)); n.put("similarity", Math.round(jaccard(tk, batch.get(j)) * 100) / 100.0); }
        r.set("duplicates", dups);
        if (!errs.isEmpty()) { r.put("status", "ERROR"); err++; continue; }
        boolean isDup = dups.size() > 0;
        if (isDup) dup++; else ok++;
        r.put("status", isDup ? "DUPLICATE_WARNING" : "OK");
        batch.add(tk); batchRow.add(rowNo);
        if (commit && (!isDup || b.path("allowDuplicates").asBoolean(false))) {
          String qid = createQuestionRow(c, p, q, "ATTESTED_PENDING_REVIEW", att.path("licenseText").asText().trim(), att.path("source").asText().trim());
          created.add(qid); r.put("createdId", qid);
        } else if (commit) r.put("skippedReason", "possible duplicate; set allowDuplicates to import anyway");
      }
      if (commit) Db.audit(c, p.tenantId(), p.userId(), "content.import", "QUESTION", "batch", Json.obj().put("rows", rows.size()).put("created", created.size()).put("errors", err));
      ObjectNode out = Json.obj(); out.set("rows", report);
      out.set("summary", Json.obj().put("total", rows.size()).put("ok", ok).put("errors", err).put("duplicateWarnings", dup).put("created", created.size()));
      out.put("committed", commit);
      out.put("note", commit ? "Imported items are drafts with rights status ATTESTED_PENDING_REVIEW; an approver must confirm rights before they can be published." : "Preview only: nothing was saved.");
      return out;
    });
  }

  private static String abbreviate(String s) { return s.length() > 90 ? s.substring(0, 90) + "…" : s; }

  // ------------------------------------------------------------------ rights register and queue
  private Object rightsQueue(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STUDIO);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT ci.* FROM content_items ci WHERE " + ContentModule.ownershipClause() + " AND ci.rights_status NOT IN ('ORIGINAL','LICENSED') ORDER BY ci.updated_at DESC LIMIT 200", p.tenantId(), content.isPlatformStaff(c, p))) {
        ObjectNode n = ContentModule.itemJson(r, p); n.put("sourceNote", r.str("source_note")); n.put("rightsNote", r.str("rights_note")); n.put("licenseText", r.str("license")); arr.add(n);
      }
      return Json.obj().set("items", arr);
    });
  }

  private Object resolveRights(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER);
    String type = itemType(ctx), status = ctx.body().path("status").asText("");
    String note = ctx.body().path("note").asText("").trim();
    if (!List.of("ORIGINAL", "LICENSED", "REJECTED", "UNRESOLVED").contains(status)) throw ApiException.badRequest("status must be ORIGINAL, LICENSED, REJECTED or UNRESOLVED");
    if (note.length() < 10) throw ApiException.badRequest("Record how rights were verified (at least 10 characters)");
    return db.tx(c -> {
      var r = content.ownedItem(c, p, type, ctx.param("id"), true);
      if (p.userId().equals(r.uuid("author_id"))) throw ApiException.forbidden("Rights for your own submission must be confirmed by a different approver");
      Db.update(c, "UPDATE content_items SET rights_status = ?, rights_note = ?, row_version = row_version + 1, updated_at = now() WHERE item_type = ? AND item_id = ?", status, note, type, r.str("item_id"));
      Db.audit(c, p.tenantId(), p.userId(), "content.rights", type, r.str("item_id"), Json.obj().put("from", r.str("rights_status")).put("to", status).put("note", note));
      return ContentModule.itemJson(content.ownedItem(c, p, type, r.str("item_id"), false), p);
    });
  }

  // ------------------------------------------------------------------ learner errata / feedback
  private Object submitFeedback(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx);
    JsonNode b = ctx.body();
    String type = b.path("itemType").asText("").toUpperCase(), itemId = b.path("itemId").asText(""), cat = b.path("category").asText("");
    String msg = b.path("message").asText("").trim();
    if (!type.equals("LESSON") && !type.equals("QUESTION")) throw ApiException.badRequest("itemType must be LESSON or QUESTION");
    if (msg.length() < 10 || msg.length() > 2000) throw ApiException.badRequest("Describe the problem in 10-2000 characters");
    return db.tx(c -> {
      var item = Db.one(c, "SELECT ci.item_id, ci.published_version FROM content_items ci WHERE ci.item_type = ? AND ci.item_id = ? AND" + ContentModule.VISIBLE,
          type, itemId, p.tenantId(), p.demoContentEnabled()).orElseThrow(() -> ApiException.notFound("Content item"));
      long today = Db.one(c, "SELECT count(*) AS n FROM content_feedback WHERE user_id = ? AND created_at > now() - interval '1 day'", p.userId()).get().integer("n");
      if (today >= 20) throw new ApiException(429, "TOO_MANY_REPORTS", "You have sent many reports today. Please try again tomorrow.");
      try {
        Db.update(c, "INSERT INTO content_feedback(tenant_id, user_id, item_type, item_id, item_version, category, message) VALUES (?,?,?,?,?,?,?)",
            p.tenantId(), p.userId(), type, itemId, item.integer("published_version"), cat, msg);
      } catch (java.sql.SQLException e) { throw ApiException.badRequest("Invalid category"); }
      ctx.status(201);
      return Json.obj().put("ok", true).put("message", "Thank you. A content reviewer will look at this. You can follow its status under your reports.");
    });
  }

  private Object myFeedback(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM content_feedback WHERE user_id = ? ORDER BY created_at DESC LIMIT 50", p.userId())) {
        ObjectNode n = arr.addObject(); n.put("id", ((Number) r.get("id")).longValue()); n.put("itemType", r.str("item_type")); n.put("itemId", r.str("item_id"));
        n.put("category", r.str("category")); n.put("message", r.str("message")); n.put("status", r.str("status")); n.put("resolutionNote", r.str("resolution_note"));
        n.put("createdAt", r.instant("created_at").toString());
      }
      return Json.obj().set("reports", arr);
    });
  }

  private Object staffFeedback(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STUDIO);
    String status = ctx.query("status");
    return db.tx(c -> {
      List<Object> params = new ArrayList<>(List.of(p.tenantId(), content.isPlatformStaff(c, p)));
      String sql = "SELECT f.*, ci.workflow_state FROM content_feedback f JOIN content_items ci ON ci.item_type = f.item_type AND ci.item_id = f.item_id WHERE " + ContentModule.ownershipClause();
      if (status != null) { sql += " AND f.status = ?"; params.add(status); }
      ArrayNode arr = Json.arr();
      // Reporter identity is deliberately not exposed to content staff.
      for (var r : Db.query(c, sql + " ORDER BY f.created_at DESC LIMIT 200", params.toArray())) {
        ObjectNode n = arr.addObject(); n.put("id", ((Number) r.get("id")).longValue()); n.put("itemType", r.str("item_type")); n.put("itemId", r.str("item_id")); n.put("itemVersion", r.integer("item_version"));
        n.put("category", r.str("category")); n.put("message", r.str("message")); n.put("status", r.str("status")); n.put("resolutionNote", r.str("resolution_note")); n.put("createdAt", r.instant("created_at").toString());
      }
      return Json.obj().set("reports", arr);
    });
  }

  private Object resolveFeedback(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STUDIO);
    String status = ctx.body().path("status").asText(""), note = ctx.body().path("note").asText("").trim();
    if (!List.of("ACKNOWLEDGED", "FIXED", "DISMISSED").contains(status)) throw ApiException.badRequest("status must be ACKNOWLEDGED, FIXED or DISMISSED");
    if (!status.equals("ACKNOWLEDGED") && note.length() < 5) throw ApiException.badRequest("Explain the outcome so the reporter understands it");
    long fid; try { fid = Long.parseLong(ctx.param("fid")); } catch (NumberFormatException e) { throw ApiException.notFound("Report"); }
    return db.tx(c -> {
      var f = Db.one(c, "SELECT f.* FROM content_feedback f JOIN content_items ci ON ci.item_type = f.item_type AND ci.item_id = f.item_id WHERE f.id = ? AND " + ContentModule.ownershipClause(),
          fid, p.tenantId(), content.isPlatformStaff(c, p)).orElseThrow(() -> ApiException.notFound("Report"));
      Db.update(c, "UPDATE content_feedback SET status = ?, resolution_note = ?, resolved_by = ?, resolved_at = now() WHERE id = ?", status, note.isEmpty() ? null : note, p.userId(), fid);
      Db.audit(c, p.tenantId(), p.userId(), "feedback.resolve", f.str("item_type"), f.str("item_id"), Json.obj().put("report", fid).put("status", status));
      return Json.obj().put("ok", true);
    });
  }

  // ------------------------------------------------------------------ localization scaffold
  private Object languages(Http.Ctx ctx) {
    id.require(ctx).require(STUDIO);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM languages ORDER BY code")) arr.addObject().put("code", r.str("code")).put("name", r.str("name")).put("nativeName", r.str("native_name")).put("enabled", r.bool("enabled"));
      return Json.obj().set("languages", arr);
    });
  }

  private Object translations(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STUDIO);
    return db.tx(c -> {
      var item = content.ownedItem(c, p, "LESSON", ctx.param("id"), false);
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT language, source_version, title, origin, status, updated_at FROM lesson_translations WHERE lesson_id = ? ORDER BY language", item.str("item_id"))) {
        ObjectNode n = arr.addObject(); n.put("language", r.str("language")); n.put("sourceVersion", r.integer("source_version")); n.put("title", r.str("title"));
        n.put("origin", r.str("origin")); n.put("status", r.str("status")); n.put("stale", !Objects.equals(r.integer("source_version"), item.integer("published_version")));
      }
      return Json.obj().set("translations", arr);
    });
  }

  /** A translation must mirror the English structure exactly so it can never change what is taught, scored or shown as a figure. */
  static void checkParity(JsonNode en, JsonNode tr) {
    JsonNode es = en.path("sections"), ts = tr.path("sections");
    if (!ts.isArray() || es.size() != ts.size()) throw ApiException.badRequest("Translation must have the same number of sections as the English lesson");
    for (int i = 0; i < es.size(); i++) {
      if (!es.get(i).path("id").asText().equals(ts.get(i).path("id").asText())) throw ApiException.badRequest("Section " + (i + 1) + " must keep the id " + es.get(i).path("id").asText());
      JsonNode eb = es.get(i).path("blocks"), tb = ts.get(i).path("blocks");
      if (eb.size() != tb.size()) throw ApiException.badRequest("Section " + es.get(i).path("id").asText() + " must have the same number of blocks");
      for (int j = 0; j < eb.size(); j++) {
        if (!eb.get(j).path("type").asText().equals(tb.get(j).path("type").asText())) throw ApiException.badRequest("Block types must match (section " + es.get(i).path("id").asText() + ", block " + (j + 1) + ")");
        if (eb.get(j).path("type").asText().equals("figure") && !eb.get(j).path("figureId").asText().equals(tb.get(j).path("figureId").asText())) throw ApiException.badRequest("Figure references cannot be changed in a translation");
      }
    }
    JsonNode er = en.path("recallCheck"), tr2 = tr.path("recallCheck");
    if (!er.isMissingNode() && !er.isNull()) {
      if (tr2.isMissingNode() || !tr2.path("options").isArray() || tr2.path("options").size() != er.path("options").size()) throw ApiException.badRequest("recallCheck options must match the English lesson");
      for (int i = 0; i < er.path("options").size(); i++) if (!er.path("options").get(i).path("id").asText().equals(tr2.path("options").get(i).path("id").asText())) throw ApiException.badRequest("recallCheck option ids must not change");
      if (!er.path("correct").asText().equals(tr2.path("correct").asText())) throw ApiException.badRequest("The recall answer key cannot be changed by a translation");
    }
    if (en.path("flashcards").size() != tr.path("flashcards").size() || en.path("objectives").size() != tr.path("objectives").size()) throw ApiException.badRequest("Objectives and flashcards must match the English counts");
  }

  private Object saveTranslation(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    String lang = ctx.param("lang");
    JsonNode b = ctx.body();
    String origin = b.path("origin").asText("");
    if (!origin.equals("HUMAN") && !origin.equals("MACHINE_ASSISTED")) throw ApiException.badRequest("origin must be HUMAN or MACHINE_ASSISTED (be honest about machine help)");
    String title = ContentModule.req(b, "title");
    JsonNode body = b.get("body");
    if (body == null || !body.isObject()) throw ApiException.badRequest("body (object) is required");
    return db.tx(c -> {
      if (lang.equals("en") || Db.one(c, "SELECT 1 FROM languages WHERE code = ? AND enabled", lang).isEmpty()) throw ApiException.badRequest("Unknown or non-translatable language " + lang);
      var item = content.ownedItem(c, p, "LESSON", ctx.param("id"), true);
      if (item.integer("published_version") == null) throw ApiException.conflict("NOT_PUBLISHED", "Publish the English lesson first; translations follow the published version");
      var en = Db.one(c, "SELECT body FROM lesson_versions WHERE lesson_id = ? AND version = ?", item.str("item_id"), item.integer("published_version")).get().json("body");
      checkParity(en, body);
      Db.update(c, "INSERT INTO lesson_translations(lesson_id, language, source_version, title, body, origin, status, translator_id) VALUES (?,?,?,?,?::jsonb,?,'DRAFT',?) ON CONFLICT (lesson_id, language) DO UPDATE SET source_version = EXCLUDED.source_version, title = EXCLUDED.title, body = EXCLUDED.body, origin = EXCLUDED.origin, status = 'DRAFT', translator_id = EXCLUDED.translator_id, reviewer_id = NULL, updated_at = now()",
          item.str("item_id"), lang, item.integer("published_version"), title, body, origin, p.userId());
      return Json.obj().put("ok", true).put("status", "DRAFT").put("sourceVersion", item.integer("published_version"));
    });
  }

  private Object transitionTranslation(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STUDIO);
    String to = ctx.body().path("to").asText(""), lang = ctx.param("lang");
    return db.tx(c -> {
      var item = content.ownedItem(c, p, "LESSON", ctx.param("id"), false);
      var t = Db.one(c, "SELECT * FROM lesson_translations WHERE lesson_id = ? AND language = ? FOR UPDATE", item.str("item_id"), lang).orElseThrow(() -> ApiException.notFound("Translation"));
      String from = t.str("status");
      boolean isTranslator = p.userId().equals(t.uuid("translator_id"));
      if (to.equals("IN_REVIEW") && from.equals("DRAFT")) { if (!isTranslator) throw ApiException.forbidden("Only the translator can submit it for review"); }
      else if (to.equals("APPROVED") && from.equals("IN_REVIEW")) {
        p.require(Role.CONTENT_REVIEWER);
        if (isTranslator) throw ApiException.forbidden("Translators cannot approve their own translation");
        if (!Objects.equals(t.integer("source_version"), item.integer("published_version"))) throw ApiException.conflict("STALE_TRANSLATION", "The English lesson changed after this translation was written; update the translation first");
      } else throw ApiException.conflict("ILLEGAL_TRANSITION", "Cannot move a translation from " + from + " to " + to);
      Db.update(c, "UPDATE lesson_translations SET status = ?, reviewer_id = ?, updated_at = now() WHERE lesson_id = ? AND language = ?", to, to.equals("APPROVED") ? p.userId() : null, item.str("item_id"), lang);
      Db.audit(c, p.tenantId(), p.userId(), "translation." + to.toLowerCase(), "LESSON", item.str("item_id"), Json.obj().put("language", lang));
      return Json.obj().put("ok", true).put("status", to);
    });
  }

  private Object glossary(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    String lang = ctx.query("lang");
    boolean staff = Arrays.stream(STUDIO).anyMatch(p::has);
    return db.tx(c -> {
      List<Object> params = new ArrayList<>(); String sql = "SELECT * FROM glossary_terms WHERE true";
      if (lang != null) { sql += " AND language = ?"; params.add(lang); }
      if (!staff) sql += " AND status = 'APPROVED'";
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, sql + " ORDER BY term_en, language", params.toArray()))
        arr.addObject().put("id", ((Number) r.get("id")).longValue()).put("termEn", r.str("term_en")).put("language", r.str("language")).put("termLocal", r.str("term_local")).put("note", r.str("note")).put("status", r.str("status"));
      return Json.obj().set("terms", arr);
    });
  }

  private Object proposeTerm(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    JsonNode b = ctx.body();
    String en = ContentModule.req(b, "termEn"), lang = ContentModule.req(b, "language"), local = ContentModule.req(b, "termLocal");
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM languages WHERE code = ? AND code <> 'en'", lang).isEmpty()) throw ApiException.badRequest("Unknown language " + lang);
      if (Db.one(c, "SELECT 1 FROM glossary_terms WHERE term_en = ? AND language = ?", en, lang).isPresent()) throw ApiException.conflict("DUPLICATE_TERM", "That term already exists for this language");
      Db.update(c, "INSERT INTO glossary_terms(term_en, language, term_local, note, created_by) VALUES (?,?,?,?,?)", en, lang, local, b.path("note").asText(null), p.userId());
      ctx.status(201);
      return Json.obj().put("ok", true);
    });
  }

  private Object approveTerm(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_REVIEWER);
    long gid; try { gid = Long.parseLong(ctx.param("gid")); } catch (NumberFormatException e) { throw ApiException.notFound("Term"); }
    return db.tx(c -> {
      var t = Db.one(c, "SELECT * FROM glossary_terms WHERE id = ? FOR UPDATE", gid).orElseThrow(() -> ApiException.notFound("Term"));
      if (p.userId().equals(t.uuid("created_by"))) throw ApiException.forbidden("A different reviewer must approve your term");
      Db.update(c, "UPDATE glossary_terms SET status = 'APPROVED', approved_by = ? WHERE id = ?", p.userId(), gid);
      return Json.obj().put("ok", true);
    });
  }

  // ------------------------------------------------------------------ concepts and prerequisite mapping
  private Object concepts(Http.Ctx ctx) {
    id.require(ctx);
    return db.tx(c -> {
      Map<String, List<String>> req = new HashMap<>();
      for (var r : Db.query(c, "SELECT concept_code, prerequisite_code FROM concept_prerequisites")) req.computeIfAbsent(r.str("concept_code"), k -> new ArrayList<>()).add(r.str("prerequisite_code"));
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT code, subject, title FROM concepts ORDER BY subject, code")) {
        ObjectNode n = arr.addObject(); n.put("code", r.str("code")); n.put("subject", r.str("subject")); n.put("title", r.str("title"));
        ArrayNode rq = n.putArray("requires"); req.getOrDefault(r.str("code"), List.of()).stream().sorted().forEach(rq::add);
      }
      return Json.obj().set("concepts", arr);
    });
  }

  private Object addPrerequisite(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER);
    String code = ctx.param("code"), requires = ctx.body().path("requires").asText("");
    if (code.equals(requires)) throw ApiException.badRequest("A concept cannot require itself");
    return db.tx(c -> {
      for (String x : List.of(code, requires)) if (Db.one(c, "SELECT 1 FROM concepts WHERE code = ?", x).isEmpty()) throw ApiException.notFound("Concept " + x);
      // adding code -> requires creates a cycle iff `requires` can already reach `code` through prerequisites
      Deque<String> stack = new ArrayDeque<>(List.of(requires)); Set<String> seen = new HashSet<>();
      while (!stack.isEmpty()) {
        String cur = stack.pop();
        if (cur.equals(code)) throw ApiException.conflict("PREREQUISITE_CYCLE", requires + " already depends on " + code + "; this would create a cycle");
        if (!seen.add(cur)) continue;
        for (var r : Db.query(c, "SELECT prerequisite_code FROM concept_prerequisites WHERE concept_code = ?", cur)) stack.push(r.str("prerequisite_code"));
      }
      Db.update(c, "INSERT INTO concept_prerequisites(concept_code, prerequisite_code) VALUES (?,?) ON CONFLICT DO NOTHING", code, requires);
      Db.audit(c, p.tenantId(), p.userId(), "curriculum.prerequisite_add", "CONCEPT", code, Json.obj().put("requires", requires));
      ctx.status(201);
      return Json.obj().put("ok", true);
    });
  }

  private Object removePrerequisite(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER);
    String code = ctx.param("code"), requires = ctx.query("requires");
    if (requires == null) throw ApiException.badRequest("requires query parameter is needed");
    return db.tx(c -> {
      int n = Db.update(c, "DELETE FROM concept_prerequisites WHERE concept_code = ? AND prerequisite_code = ?", code, requires);
      if (n == 0) throw ApiException.notFound("Prerequisite");
      Db.audit(c, p.tenantId(), p.userId(), "curriculum.prerequisite_remove", "CONCEPT", code, Json.obj().put("requires", requires));
      return Json.obj().put("ok", true);
    });
  }

  // ------------------------------------------------------------------ dashboard
  private Object dashboard(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STUDIO);
    return db.tx(c -> {
      boolean platform = content.isPlatformStaff(c, p);
      Object[] sc = {p.tenantId(), platform};
      ObjectNode out = Json.obj();
      ObjectNode byState = out.putObject("itemsByState");
      for (var r : Db.query(c, "SELECT ci.item_type, ci.workflow_state, count(*) AS n FROM content_items ci WHERE " + ContentModule.ownershipClause() + " GROUP BY 1, 2 ORDER BY 1, 2", sc))
        byState.put(r.str("item_type") + ":" + r.str("workflow_state"), r.integer("n"));
      ObjectNode byAcad = out.putObject("itemsByAcademicStatus");
      for (var r : Db.query(c, "SELECT ci.academic_status, count(*) AS n FROM content_items ci WHERE " + ContentModule.ownershipClause() + " GROUP BY 1", sc)) byAcad.put(r.str("academic_status"), r.integer("n"));
      out.put("awaitingReview", Db.one(c, "SELECT count(*) AS n FROM content_items ci WHERE " + ContentModule.ownershipClause() + " AND ci.workflow_state = 'IN_REVIEW'", sc).get().integer("n"));
      out.put("openFeedback", Db.one(c, "SELECT count(*) AS n FROM content_feedback f JOIN content_items ci ON ci.item_type = f.item_type AND ci.item_id = f.item_id WHERE " + ContentModule.ownershipClause() + " AND f.status = 'OPEN'", sc).get().integer("n"));
      out.put("unresolvedRights", Db.one(c, "SELECT count(*) AS n FROM content_items ci WHERE " + ContentModule.ownershipClause() + " AND ci.rights_status NOT IN ('ORIGINAL','LICENSED')", sc).get().integer("n"));
      int publishedLessons = Db.one(c, "SELECT count(*) AS n FROM content_items ci WHERE ci.item_type = 'LESSON' AND ci.published_version IS NOT NULL AND ci.workflow_state <> 'RETIRED' AND " + ContentModule.ownershipClause(), sc).get().integer("n");
      out.put("publishedLessons", publishedLessons);
      ArrayNode langs = out.putArray("languageCoverage");
      for (var l : Db.query(c, "SELECT code, name FROM languages WHERE enabled ORDER BY code")) {
        ObjectNode n = langs.addObject(); n.put("language", l.str("code")); n.put("name", l.str("name"));
        if (l.str("code").equals("en")) { n.put("approvedCurrent", publishedLessons); n.put("humanTranslated", publishedLessons); n.put("machineAssistedReviewed", 0); n.put("inProgress", 0); n.put("stale", 0); n.put("lessonsTotal", publishedLessons); continue; }
        var t = Db.one(c, """
            SELECT count(*) FILTER (WHERE t.status = 'APPROVED' AND t.source_version = ci.published_version AND t.origin = 'HUMAN') AS human,
                   count(*) FILTER (WHERE t.status = 'APPROVED' AND t.source_version = ci.published_version AND t.origin = 'MACHINE_ASSISTED') AS machine,
                   count(*) FILTER (WHERE t.status IN ('DRAFT','IN_REVIEW')) AS inprog,
                   count(*) FILTER (WHERE t.status = 'APPROVED' AND t.source_version <> ci.published_version) AS stale
            FROM lesson_translations t JOIN content_items ci ON ci.item_type = 'LESSON' AND ci.item_id = t.lesson_id
            WHERE t.language = ? AND ci.published_version IS NOT NULL AND ci.workflow_state <> 'RETIRED' AND\s""" + ContentModule.ownershipClause(), l.str("code"), p.tenantId(), platform).get();
        n.put("approvedCurrent", t.integer("human") + t.integer("machine")); n.put("humanTranslated", t.integer("human")); n.put("machineAssistedReviewed", t.integer("machine"));
        n.put("inProgress", t.integer("inprog")); n.put("stale", t.integer("stale")); n.put("lessonsTotal", publishedLessons);
      }
      out.put("note", "A language counts as covered for a lesson only when a human reviewer approved a translation of the current English version. Machine-assisted drafts are listed separately and are never counted as complete on their own.");
      return out;
    });
  }
}
