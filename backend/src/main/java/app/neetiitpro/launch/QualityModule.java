package app.neetiitpro.launch;

import app.neetiitpro.assessment.ScoringEngine;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Connection;
import java.util.*;

/**
 * Phase 9 quality workflow: blind answer-key checks, question translations (structure-locked, second-person review),
 * random sample audits, pilot clarity answers and the gap report, and provenance labels.
 * Every passing state needs a person other than the author; the server enforces it.
 */
public final class QualityModule {
  static final Set<String> LANGS = Set.of("hi", "te");
  private final Db db; private final IdentityModule id;
  public QualityModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) {
    http.route("GET", "/api/v1/studio/key-checks", this::keyQueue);
    http.route("GET", "/api/v1/studio/questions/{qid}/key-check", this::keyTask);
    http.route("POST", "/api/v1/studio/questions/{qid}/key-check", this::keyCheck);
    http.route("GET", "/api/v1/studio/questions/{qid}/translations", this::qTranslations);
    http.route("PUT", "/api/v1/studio/questions/{qid}/translations/{lang}", this::saveQTranslation);
    http.route("POST", "/api/v1/studio/questions/{qid}/translations/{lang}/approve", this::approveQTranslation);
    http.route("POST", "/api/v1/studio/audits", this::createAudit);
    http.route("GET", "/api/v1/studio/audits", this::listAudits);
    http.route("GET", "/api/v1/studio/audits/{bid}", this::getAudit);
    http.route("PUT", "/api/v1/studio/audits/{bid}/items/{type}/{iid}", this::auditItem);
    http.route("POST", "/api/v1/studio/audits/{bid}/close", this::closeAudit);
    http.route("POST", "/api/v1/clarity", this::clarity);
    http.route("GET", "/api/v1/studio/pilot-report", this::pilotReport);
    http.route("PUT", "/api/v1/studio/items/{type}/{iid}/provenance", this::provenance);
  }

  private Principal reviewer(Http.Ctx ctx) { return id.require(ctx).require(Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER); }
  static Db.Row question(Connection c, String qid) throws Exception {
    return Db.one(c, "SELECT * FROM content_items WHERE item_type = 'QUESTION' AND item_id = ? AND tenant_id IS NULL", qid).orElseThrow(() -> ApiException.notFound("Question"));
  }
  static int checkedVersion(Db.Row ci) { return ci.integer("published_version") != null ? ci.integer("published_version") : ci.integer("latest_version"); }

  // ------------------------------------------------------------------ blind key checks
  private Object keyQueue(Http.Ctx ctx) {
    reviewer(ctx); String subject = ctx.query("subject");
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, """
          SELECT ci.item_id, ci.subject, ci.concept_code, coalesce(ci.published_version, ci.latest_version) AS v,
            (SELECT k.matches FROM key_verifications k WHERE k.question_id = ci.item_id AND k.version = coalesce(ci.published_version, ci.latest_version) ORDER BY k.at DESC LIMIT 1) AS last
          FROM content_items ci WHERE ci.item_type = 'QUESTION' AND ci.tenant_id IS NULL AND ci.provenance <> 'DEMO' AND ci.workflow_state IN ('IN_REVIEW','APPROVED','PUBLISHED')
            AND (?::text IS NULL OR ci.subject = ?::text) ORDER BY ci.subject, ci.item_id LIMIT 500""", subject, subject)) {
        Object last = r.get("last"); if (Boolean.TRUE.equals(last)) continue;
        arr.addObject().put("questionId", r.str("item_id")).put("subject", r.str("subject")).put("concept", r.str("concept_code")).put("version", r.integer("v"))
            .put("state", last == null ? "NOT_CHECKED" : "MISMATCH_TO_RESOLVE");
      }
      ObjectNode out = Json.obj(); out.set("questions", arr); return out;
    });
  }

  /** The question WITHOUT key, hints, solution or option explanations: the checker must solve it independently. */
  private Object keyTask(Http.Ctx ctx) {
    Principal p = reviewer(ctx); String qid = ctx.param("qid");
    return db.tx(c -> {
      var ci = question(c, qid); if (p.userId().equals(ci.uuid("author_id"))) throw ApiException.forbidden("The author cannot check their own key");
      int v = checkedVersion(ci); var q = Db.one(c, "SELECT qtype, stem, options FROM question_versions WHERE question_id = ? AND version = ?", qid, v).orElseThrow();
      ArrayNode opts = Json.arr(); JsonNode o = q.json("options"); if (o != null) for (JsonNode x : o) opts.addObject().put("id", x.path("id").asText()).put("text", x.path("text").asText());
      ObjectNode out = Json.obj().put("questionId", qid).put("version", v).put("qtype", q.str("qtype")).put("stem", q.str("stem"));
      out.set("options", opts); return out.put("note", "Solve it yourself. The key, hints and solution are hidden until you submit.");
    });
  }

  private Object keyCheck(Http.Ctx ctx) throws Exception {
    Principal p = reviewer(ctx); String qid = ctx.param("qid"); JsonNode b = ctx.body(); JsonNode ans = b.path("answer");
    return db.tx(c -> {
      var ci = question(c, qid); if (p.userId().equals(ci.uuid("author_id"))) throw ApiException.forbidden("The author cannot check their own key");
      int v = b.has("version") ? b.get("version").asInt() : checkedVersion(ci);
      if (v != checkedVersion(ci)) throw ApiException.conflict("STALE_VERSION", "The question changed; reload it");
      var q = Db.one(c, "SELECT qtype, options, answer_key FROM question_versions WHERE question_id = ? AND version = ?", qid, v).orElseThrow();
      Set<String> ids = new HashSet<>(); JsonNode o = q.json("options"); if (o != null) for (JsonNode x : o) ids.add(x.path("id").asText());
      try { ScoringEngine.validateShape(q.str("qtype"), ids, ans); } catch (RuntimeException e) { throw ApiException.badRequest("answer: " + e.getMessage()); }
      if (ScoringEngine.isUnanswered(q.str("qtype"), ans)) throw ApiException.badRequest("Give your own answer");
      boolean match = matches(ScoringEngine.Key.fromJson(q.str("qtype"), q.json("answer_key")), ans);
      Db.update(c, "INSERT INTO key_verifications(question_id, version, verifier_id, submitted, matches, note) VALUES (?,?,?,?::jsonb,?,?)", qid, v, p.userId(), ans, match, b.path("note").asText(null));
      Db.audit(c, null, p.userId(), "content.key_checked", "QUESTION", qid + "@" + v, Json.obj().put("matches", match));
      ObjectNode out = Json.obj().put("matches", match);
      if (match) return out.put("note", "Your answer agrees with the key. Recorded.");
      out.set("key", q.json("answer_key"));
      return out.put("note", "Your answer disagrees with the key. The question does not count until the author and reviewer resolve it and a new check agrees.");
    });
  }

  static boolean matches(ScoringEngine.Key k, JsonNode ans) {
    if (k.qtype().equals("NUMERIC")) {
      try { BigDecimal v = new BigDecimal(ans.get("value").asText().trim()); BigDecimal tol = k.absTol().max(k.relTol().multiply(k.value().abs())); return v.subtract(k.value()).abs().compareTo(tol) <= 0; }
      catch (RuntimeException e) { return false; }
    }
    Set<String> sel = new TreeSet<>(); ans.path("selected").forEach((x) -> sel.add(x.asText())); return sel.equals(k.correctOptions());
  }

  // ------------------------------------------------------------------ question translations
  private Object qTranslations(Http.Ctx ctx) {
    id.require(ctx).require(Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER); String qid = ctx.param("qid");
    return db.tx(c -> {
      var ci = question(c, qid); ArrayNode arr = Json.arr();
      for (var t : Db.query(c, "SELECT t.*, a.display_name AS tr, r.display_name AS rv FROM question_translations t JOIN users a ON a.id = t.translator_id LEFT JOIN users r ON r.id = t.reviewer_id WHERE question_id = ? ORDER BY language", qid))
        arr.addObject().put("language", t.str("language")).put("status", t.str("status")).put("current", Objects.equals(t.integer("source_version"), ci.integer("published_version")))
            .put("stem", t.str("stem")).put("solution", t.str("solution")).put("translator", t.str("tr")).put("reviewer", t.str("rv")).set("options", t.json("options"));
      ObjectNode out = Json.obj().put("publishedVersion", ci.integer("published_version")); out.set("translations", arr);
      // the English being translated (translators need every field; option ids and the number of hints must be kept)
      Db.one(c, "SELECT stem, options, hints, solution FROM question_versions WHERE question_id = ? AND version = ?", qid, ci.integer("published_version")).ifPresent((v) -> {
        ObjectNode en = out.putObject("english").put("stem", v.str("stem")).put("solution", v.str("solution")).put("hintCount", v.json("hints") == null ? 0 : v.json("hints").size());
        ArrayNode o = en.putArray("options"); if (v.json("options") != null) v.json("options").forEach((x) -> o.addObject().put("id", x.path("id").asText()).put("text", x.path("text").asText()));
        en.set("hints", v.json("hints") == null ? Json.arr() : v.json("hints"));
      });
      return out;
    });
  }

  /** Saves a draft translation of the PUBLISHED version. Option ids and the number of hints must match the English exactly. */
  private Object saveQTranslation(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR); String qid = ctx.param("qid"), lang = ctx.param("lang"); JsonNode b = ctx.body();
    if (!LANGS.contains(lang)) throw ApiException.badRequest("language must be hi or te");
    String stem = b.path("stem").asText("").trim(), sol = b.path("solution").asText("").trim();
    if (stem.isEmpty() || sol.isEmpty()) throw ApiException.badRequest("stem and solution are required");
    return db.tx(c -> {
      var ci = question(c, qid); Integer pv = ci.integer("published_version"); if (pv == null) throw ApiException.conflict("NOT_PUBLISHED", "Only a published question can be translated");
      var en = Db.one(c, "SELECT options, hints FROM question_versions WHERE question_id = ? AND version = ?", qid, pv).orElseThrow();
      List<String> enIds = new ArrayList<>(), trIds = new ArrayList<>(); JsonNode eo = en.json("options"); if (eo != null) for (JsonNode x : eo) enIds.add(x.path("id").asText());
      ArrayNode opts = Json.arr();
      for (JsonNode x : b.path("options")) { if (x.path("text").asText("").isBlank()) throw ApiException.badRequest("every option needs text"); trIds.add(x.path("id").asText()); opts.addObject().put("id", x.path("id").asText()).put("text", x.path("text").asText().trim()).put("whyWrong", x.path("whyWrong").asText("").trim()); }
      if (!enIds.equals(trIds)) throw new ApiException(400, "STRUCTURE_MISMATCH", "Options must have the same ids in the same order as the English version " + enIds);
      int enHints = en.json("hints") == null ? 0 : en.json("hints").size();
      if (b.path("hints").size() != enHints) throw new ApiException(400, "STRUCTURE_MISMATCH", "Give exactly " + enHints + " hint(s), like the English version");
      var cur = Db.one(c, "SELECT status FROM question_translations WHERE question_id = ? AND language = ?", qid, lang);
      Db.update(c, """
          INSERT INTO question_translations(question_id, language, source_version, stem, options, hints, solution, status, translator_id, reviewer_id, updated_at)
          VALUES (?,?,?,?,?::jsonb,?::jsonb,?,'DRAFT',?,NULL,now())
          ON CONFLICT (question_id, language) DO UPDATE SET source_version = EXCLUDED.source_version, stem = EXCLUDED.stem, options = EXCLUDED.options, hints = EXCLUDED.hints,
            solution = EXCLUDED.solution, status = 'DRAFT', translator_id = EXCLUDED.translator_id, reviewer_id = NULL, updated_at = now()""",
          qid, lang, pv, stem, eo == null ? null : opts, b.path("hints").isArray() ? b.get("hints") : Json.arr(), sol, p.userId());
      Db.audit(c, null, p.userId(), "content.question_translation_saved", "QUESTION", qid + ":" + lang, null);
      return Json.obj().put("status", "DRAFT").put("sourceVersion", pv).put("replacedApproved", cur.isPresent() && cur.get().str("status").equals("APPROVED"));
    });
  }

  private Object approveQTranslation(Http.Ctx ctx) {
    Principal p = reviewer(ctx); String qid = ctx.param("qid"), lang = ctx.param("lang");
    return db.tx(c -> {
      var ci = question(c, qid);
      var t = Db.one(c, "SELECT * FROM question_translations WHERE question_id = ? AND language = ? FOR UPDATE", qid, lang).orElseThrow(() -> ApiException.notFound("Translation"));
      if (t.uuid("translator_id").equals(p.userId())) throw ApiException.forbidden("A different person must review a translation");
      if (!Objects.equals(t.integer("source_version"), ci.integer("published_version"))) throw ApiException.conflict("STALE_TRANSLATION", "The English question changed after this translation; translate the new version");
      Db.update(c, "UPDATE question_translations SET status = 'APPROVED', reviewer_id = ?, updated_at = now() WHERE question_id = ? AND language = ?", p.userId(), qid, lang);
      Db.audit(c, null, p.userId(), "content.question_translation_approved", "QUESTION", qid + ":" + lang, null);
      return Json.obj().put("status", "APPROVED");
    });
  }

  // ------------------------------------------------------------------ sample audits
  private Object createAudit(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER, Role.PLATFORM_ADMIN); String subject = ctx.body().path("subject").asText("");
    if (!subject.matches("PHYSICS|CHEMISTRY|BIOLOGY|MATHEMATICS")) throw ApiException.badRequest("subject must be PHYSICS, CHEMISTRY, BIOLOGY or MATHEMATICS");
    return db.tx(c -> {
      var g = LaunchModule.gates(c);
      List<Db.Row> pop = Db.query(c, "SELECT item_type, item_id, published_version FROM content_items WHERE tenant_id IS NULL AND subject = ? AND workflow_state = 'PUBLISHED' AND provenance <> 'DEMO' AND item_type IN ('LESSON','QUESTION') ORDER BY item_type, item_id", subject);
      if (pop.isEmpty()) throw ApiException.conflict("NOTHING_TO_AUDIT", "No published (non-demo) " + subject.toLowerCase(Locale.ROOT) + " items yet");
      int n = Math.max(1, (int) Math.ceil(pop.size() * g.auditPercent() / 100.0)); long seed = new SecureRandom().nextLong();
      List<Db.Row> shuffled = new ArrayList<>(pop); Collections.shuffle(shuffled, new Random(seed)); // recorded seed: the sample can be re-derived and checked
      UUID bid = UUID.randomUUID();
      Db.update(c, "INSERT INTO audit_batches(id, subject, created_by, population, sample_size, seed) VALUES (?,?,?,?,?,?)", bid, subject, p.userId(), pop.size(), n, seed);
      for (var r : shuffled.subList(0, n)) Db.update(c, "INSERT INTO audit_items(batch_id, item_type, item_id, version) VALUES (?,?,?,?)", bid, r.str("item_type"), r.str("item_id"), r.integer("published_version"));
      Db.audit(c, null, p.userId(), "content.audit_created", "AUDIT", bid.toString(), Json.obj().put("subject", subject).put("sample", n).put("population", pop.size()));
      ctx.status(201); return audit(c, bid);
    });
  }

  private Object listAudits(Http.Ctx ctx) {
    reviewer(ctx);
    return db.tx(c -> { ArrayNode arr = Json.arr(); for (var r : Db.query(c, "SELECT id FROM audit_batches ORDER BY created_at DESC LIMIT 50")) arr.add(audit(c, r.uuid("id"))); ObjectNode o = Json.obj(); o.set("audits", arr); return o; });
  }
  private Object getAudit(Http.Ctx ctx) { reviewer(ctx); UUID bid = IdentityModule.parseUuid(ctx.param("bid")); return db.tx(c -> audit(c, bid)); }

  static ObjectNode audit(Connection c, UUID bid) throws Exception {
    var b = Db.one(c, "SELECT * FROM audit_batches WHERE id = ?", bid).orElseThrow(() -> ApiException.notFound("Audit"));
    ObjectNode out = Json.obj().put("id", bid.toString()).put("subject", b.str("subject")).put("status", b.str("status")).put("population", b.integer("population")).put("sampleSize", b.integer("sample_size")).put("seed", ((Number) b.get("seed")).longValue());
    ArrayNode items = out.putArray("items");
    for (var r : Db.query(c, "SELECT a.*, u.display_name FROM audit_items a LEFT JOIN users u ON u.id = a.auditor_id WHERE batch_id = ? ORDER BY item_type, item_id", bid))
      items.addObject().put("itemType", r.str("item_type")).put("itemId", r.str("item_id")).put("version", r.integer("version")).put("outcome", r.str("outcome")).put("note", r.str("note")).put("auditor", r.str("display_name"));
    return out;
  }

  private Object auditItem(Http.Ctx ctx) throws Exception {
    Principal p = reviewer(ctx); UUID bid = IdentityModule.parseUuid(ctx.param("bid")); String type = ctx.param("type"), iid = ctx.param("iid"); JsonNode b = ctx.body();
    String outcome = b.path("outcome").asText(""), note = b.path("note").asText("").trim();
    if (!outcome.matches("OK|MINOR|SUBSTANTIVE")) throw ApiException.badRequest("outcome must be OK, MINOR or SUBSTANTIVE");
    if (!outcome.equals("OK") && note.length() < 5) throw ApiException.badRequest("Describe the problem (5+ characters)");
    return db.tx(c -> {
      var batch = Db.one(c, "SELECT status FROM audit_batches WHERE id = ?", bid).orElseThrow(() -> ApiException.notFound("Audit"));
      if (!batch.str("status").equals("OPEN")) throw ApiException.conflict("AUDIT_CLOSED", "This audit is closed");
      var ci = Db.one(c, "SELECT author_id FROM content_items WHERE item_type = ? AND item_id = ? AND tenant_id IS NULL", type, iid).orElseThrow(() -> ApiException.notFound("Item"));
      if (p.userId().equals(ci.uuid("author_id"))) throw ApiException.forbidden("Authors do not audit their own items");
      if (Db.update(c, "UPDATE audit_items SET outcome = ?, note = ?, auditor_id = ?, audited_at = now() WHERE batch_id = ? AND item_type = ? AND item_id = ?", outcome, note.isEmpty() ? null : note, p.userId(), bid, type, iid) == 0)
        throw ApiException.notFound("Item in this audit");
      return audit(c, bid);
    });
  }

  /** Closes the batch: HELD when substantive findings exceed the agreed rate, PASSED otherwise. Every item must be audited first. */
  private Object closeAudit(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER, Role.PLATFORM_ADMIN); UUID bid = IdentityModule.parseUuid(ctx.param("bid"));
    return db.tx(c -> {
      var b = Db.one(c, "SELECT * FROM audit_batches WHERE id = ? FOR UPDATE", bid).orElseThrow(() -> ApiException.notFound("Audit"));
      if (!b.str("status").equals("OPEN")) throw ApiException.conflict("AUDIT_CLOSED", "Already closed");
      long open = LaunchModule.count(c, "SELECT count(*) AS n FROM audit_items WHERE batch_id = ? AND outcome IS NULL", bid);
      if (open > 0) throw ApiException.conflict("AUDIT_INCOMPLETE", open + " sampled item(s) not audited yet");
      long subst = LaunchModule.count(c, "SELECT count(*) AS n FROM audit_items WHERE batch_id = ? AND outcome = 'SUBSTANTIVE'", bid);
      double rate = subst * 100.0 / b.integer("sample_size"); boolean held = rate > LaunchModule.gates(c).auditMaxPer100();
      Db.update(c, "UPDATE audit_batches SET status = ?, closed_at = now() WHERE id = ?", held ? "HELD" : "PASSED", bid);
      Db.audit(c, null, p.userId(), "content.audit_closed", "AUDIT", bid.toString(), Json.obj().put("substantive", subst).put("held", held));
      return audit(c, bid).put("substantivePer100", Math.round(rate * 10) / 10.0)
          .put("note", held ? "HELD: substantive errors exceed the agreed rate. Re-review every item by the affected authors before release." : "PASSED.");
    });
  }

  // ------------------------------------------------------------------ pilot clarity
  private Object clarity(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.STUDENT); JsonNode b = ctx.body(); String type = b.path("itemType").asText(""), iid = b.path("itemId").asText("");
    if (!type.matches("LESSON|QUESTION")) throw ApiException.badRequest("itemType must be LESSON or QUESTION");
    if (!b.path("clear").isBoolean()) throw ApiException.badRequest("clear must be true or false");
    String note = b.path("note").asText("").trim(); if (note.length() > 500) throw ApiException.badRequest("note: at most 500 characters");
    return db.tx(c -> {
      var ci = Db.one(c, "SELECT published_version FROM content_items WHERE item_type = ? AND item_id = ? AND published_version IS NOT NULL AND (tenant_id IS NULL OR tenant_id = ?)", type, iid, p.tenantId()).orElseThrow(() -> ApiException.notFound("Item"));
      Db.update(c, """
          INSERT INTO item_clarity(user_id, item_type, item_id, version, clear, note) VALUES (?,?,?,?,?,?)
          ON CONFLICT (user_id, item_type, item_id) DO UPDATE SET version = EXCLUDED.version, clear = EXCLUDED.clear, note = EXCLUDED.note, at = now()""",
          p.userId(), type, iid, ci.integer("published_version"), b.get("clear").asBoolean(), note.isEmpty() ? null : note);
      return Json.obj().put("recorded", true);
    });
  }

  /** The measured-gap list for the subject teams: items learners found unclear, worst first. Learner names are never shown. */
  private Object pilotReport(Http.Ctx ctx) {
    reviewer(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, """
          SELECT k.item_type, k.item_id, count(*) AS learners, count(*) FILTER (WHERE NOT k.clear) AS unclear,
            (array_agg(k.note ORDER BY k.at DESC) FILTER (WHERE NOT k.clear AND k.note IS NOT NULL))[1:5] AS notes
          FROM item_clarity k GROUP BY k.item_type, k.item_id ORDER BY count(*) FILTER (WHERE NOT k.clear)::float / count(*) DESC, count(*) DESC LIMIT 200""")) {
        long n = ((Number) r.get("learners")).longValue(), u = ((Number) r.get("unclear")).longValue();
        ObjectNode o = arr.addObject().put("itemType", r.str("item_type")).put("itemId", r.str("item_id")).put("learners", n).put("unclearPercent", n == 0 ? 0 : u * 100 / n);
        ArrayNode notes = o.putArray("notes"); Object na = r.get("notes"); if (na != null) for (Object x : (Object[]) ((java.sql.Array) na).getArray()) if (x != null) notes.add(x.toString());
      }
      ObjectNode out = Json.obj(); out.set("items", arr); return out.put("note", "Answers from learners on the current published versions; names are not shown.");
    });
  }

  // ------------------------------------------------------------------ provenance
  private Object provenance(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR, Role.CONTENT_APPROVER); String type = ctx.param("type"), iid = ctx.param("iid"), to = ctx.body().path("provenance").asText("");
    if (!to.matches("EDUCATOR_ORIGINAL|LICENSED|AI_DRAFT")) throw ApiException.badRequest("provenance must be EDUCATOR_ORIGINAL, LICENSED or AI_DRAFT");
    return db.tx(c -> {
      var ci = Db.one(c, "SELECT provenance, author_id, rights_status FROM content_items WHERE item_type = ? AND item_id = ? AND tenant_id IS NULL FOR UPDATE", type, iid).orElseThrow(() -> ApiException.notFound("Item"));
      String from = ci.str("provenance");
      if (from.equals("DEMO")) throw ApiException.conflict("DEMO_CONTENT", "Demo content keeps its label; write a new item instead");
      if (from.equals("AI_DRAFT") && !to.equals("AI_DRAFT")) throw ApiException.conflict("LABEL_IS_PERMANENT", "An AI-drafted item stays labelled as AI-drafted, even after review");
      if (to.equals("LICENSED") && !ci.str("rights_status").equals("LICENSED")) throw ApiException.conflict("RIGHTS_FIRST", "Record the licence in the rights register first");
      if (!p.has(Role.CONTENT_APPROVER) && !p.userId().equals(ci.uuid("author_id"))) throw ApiException.forbidden("Only the author or an approver sets provenance");
      Db.update(c, "UPDATE content_items SET provenance = ?, updated_at = now() WHERE item_type = ? AND item_id = ? AND tenant_id IS NULL", to, type, iid);
      Db.audit(c, null, p.userId(), "content.provenance_set", type, iid, Json.obj().put("from", from).put("to", to));
      return Json.obj().put("provenance", to);
    });
  }
}
