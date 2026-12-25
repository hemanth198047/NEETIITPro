package app.neetiitpro.seed;

import app.neetiitpro.identity.PasswordHasher;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.*;
import java.sql.Connection;
import java.util.*;

/**
 * Idempotent loader for content/seed. Versions are immutable: if a seeded version's content hash differs from
 * what is stored, loading fails and asks for a version bump instead of silently rewriting published content.
 */
public final class SeedLoader {
  public static final String DEV_PASSWORD = "NEETIITPro#Dev2026"; // documented, dev-only; never seeded when SEED_DEMO_USERS=false
  public static final UUID PLATFORM_TENANT = UUID.fromString("00000000-0000-0000-0000-00000000a001");
  public static final UUID DEMO_TENANT = UUID.fromString("00000000-0000-0000-0000-00000000a002");
  public static final UUID NORTH_TENANT = UUID.fromString("00000000-0000-0000-0000-00000000a003");
  private static final String DEMO_AUTHOR = "NEETIITPro demo content (agent-authored; academic review pending)";
  private static final String DEMO_LICENSE = "Original demo content; intended licence CC BY-NC-SA 4.0 (pending legal confirmation)";
  private static final String AI_DRAFT_AUTHOR = "NEETIITPro learning content (AI-drafted with Claude; teacher review pending)";

  private SeedLoader() {}

  public static void load(Db db, Config cfg) throws Exception {
    Path dir = cfg.seedDir().toAbsolutePath().normalize();
    if (!Files.isDirectory(dir)) throw new IllegalStateException("Seed directory not found: " + dir);
    db.tx(c -> {
      tenants(c, cfg.seedDemoUsers());
      if (cfg.seedDemoUsers()) users(c);
      for (JsonNode s : read(dir.resolve("sources.json"))) sources(c, s);
      for (JsonNode p : read(dir.resolve("exam_profiles.json"))) profile(c, p);
      JsonNode concepts = read(dir.resolve("concepts.json"));
      for (JsonNode k : concepts.get("concepts"))
        Db.update(c, "INSERT INTO concepts(code, subject, title) VALUES (?,?,?) ON CONFLICT (code) DO UPDATE SET title = EXCLUDED.title",
            k.get("code").asText(), k.get("subject").asText(), k.get("title").asText());
      for (JsonNode k : concepts.get("prerequisites"))
        Db.update(c, "INSERT INTO concept_prerequisites VALUES (?,?) ON CONFLICT DO NOTHING", k.get("concept").asText(), k.get("requires").asText());
      try (var files = Files.list(dir.resolve("syllabus"))) {
        for (Path f : files.filter(x -> x.toString().endsWith(".json")).sorted().toList()) syllabus(c, read(f));
      }
      catalogue(c, dir);
      for (JsonNode f : read(dir.resolve("figures/figures.json"))) figure(c, dir.resolve("figures"), f);
      try (var files = Files.list(dir.resolve("packages"))) {
        for (Path f : files.filter(x -> x.toString().endsWith(".json")).sorted().toList()) pkg(c, read(f));
      }
      for (JsonNode t : read(dir.resolve("tests.json"))) test(c, t);
      return null;
    });
    Log.info("seed.loaded", "dir", dir, "demoUsers", cfg.seedDemoUsers());
  }

  static JsonNode read(Path p) throws Exception { return Json.M.readTree(Files.readString(p)); }

  /** The platform content team always exists; the two demo institutes only where demo users are seeded (never in production). */
  private static void tenants(Connection c, boolean demo) throws Exception {
    Object[][] t = {{PLATFORM_TENANT, "neetiitpro-platform", "NEETIITPro Platform Content Team", false},
        {DEMO_TENANT, "demo-academy", "Demo Academy (development)", true},
        {NORTH_TENANT, "north-campus", "North Campus (isolation test tenant)", true}};
    for (Object[] r : t) if (demo || r[0].equals(PLATFORM_TENANT)) Db.update(c, "INSERT INTO tenants(id, slug, name, demo_content_enabled) VALUES (?,?,?,?) ON CONFLICT (id) DO NOTHING", r);
  }

  private static void users(Connection c) throws Exception {
    Object[][] u = {
        {"a0000000-0000-0000-0000-000000000001", PLATFORM_TENANT, "author@neetiitpro.local", "Asha (Content Author)", "CONTENT_AUTHOR"},
        {"a0000000-0000-0000-0000-000000000002", PLATFORM_TENANT, "reviewer@neetiitpro.local", "Dr. Rao (Subject Reviewer)", "CONTENT_REVIEWER"},
        {"a0000000-0000-0000-0000-000000000003", PLATFORM_TENANT, "approver@neetiitpro.local", "Meera (Approver)", "CONTENT_APPROVER"},
        {"a0000000-0000-0000-0000-000000000004", PLATFORM_TENANT, "platform.admin@neetiitpro.local", "Platform Admin", "PLATFORM_ADMIN"},
        {"b0000000-0000-0000-0000-000000000001", DEMO_TENANT, "student@demo.neetiitpro.local", "Manasa Manogna", "STUDENT"},
        {"b0000000-0000-0000-0000-000000000002", DEMO_TENANT, "student2@demo.neetiitpro.local", "Arjun Reddy", "STUDENT"},
        {"b0000000-0000-0000-0000-000000000003", DEMO_TENANT, "parent@demo.neetiitpro.local", "Sunita Sharma", "PARENT"},
        {"b0000000-0000-0000-0000-000000000004", DEMO_TENANT, "teacher@demo.neetiitpro.local", "Mr. Iyer (Teacher)", "TEACHER"},
        {"b0000000-0000-0000-0000-000000000005", DEMO_TENANT, "admin@demo.neetiitpro.local", "Demo Academy Admin", "INSTITUTE_ADMIN"},
        {"c0000000-0000-0000-0000-000000000001", NORTH_TENANT, "student@north.neetiitpro.local", "Kavya Nair", "STUDENT"},
        {"c0000000-0000-0000-0000-000000000002", NORTH_TENANT, "parent@north.neetiitpro.local", "Ravi Nair", "PARENT"}};
    String hash = null;
    for (Object[] r : u) {
      UUID uid = UUID.fromString((String) r[0]);
      if (Db.one(c, "SELECT 1 FROM users WHERE id = ?", uid).isPresent()) continue;
      if (hash == null) hash = PasswordHasher.hash(DEV_PASSWORD);
      Db.update(c, "INSERT INTO users(id, tenant_id, email, display_name, password_hash) VALUES (?,?,?,?,?)", uid, r[1], r[2], r[3], hash);
      Db.update(c, "INSERT INTO user_roles(user_id, role) VALUES (?,?)", uid, r[4]);
      if (r[4].equals("STUDENT"))
        Db.update(c, "INSERT INTO student_profiles(user_id, exam_track, target_year, class_level, weekly_study_hours) VALUES (?, 'NEET_AND_JEE', 2027, 'CLASS_12', 20)", uid);
    }
  }

  /** Adds or updates one source from sources.json (public for SeedSourcesIT). */
  public static void sources(Connection c, JsonNode s) throws Exception {
    Db.update(c, """
        INSERT INTO sources(id, title, url, publisher, exam_code, edition_year, retrieved_on, sha256, retrieval_status, verification_status, extraction_notes)
        VALUES (?,?,?,?,?,?,?::date,?,?,?,?) ON CONFLICT (id) DO UPDATE SET
          title = EXCLUDED.title, url = EXCLUDED.url, publisher = EXCLUDED.publisher, exam_code = EXCLUDED.exam_code, edition_year = EXCLUDED.edition_year,
          retrieved_on = EXCLUDED.retrieved_on, retrieval_status = EXCLUDED.retrieval_status, extraction_notes = EXCLUDED.extraction_notes,
          -- keep what the source monitor and reviewers learned (fingerprint, verification) unless the seed moved the source to a new address
          sha256 = CASE WHEN sources.url IS DISTINCT FROM EXCLUDED.url THEN EXCLUDED.sha256 ELSE COALESCE(EXCLUDED.sha256, sources.sha256) END,
          verification_status = CASE WHEN sources.url IS DISTINCT FROM EXCLUDED.url OR sources.human_reviewer IS NULL THEN EXCLUDED.verification_status ELSE sources.verification_status END,
          human_reviewer = CASE WHEN sources.url IS DISTINCT FROM EXCLUDED.url THEN NULL ELSE sources.human_reviewer END,
          human_reviewed_on = CASE WHEN sources.url IS DISTINCT FROM EXCLUDED.url THEN NULL ELSE sources.human_reviewed_on END""",
        s.get("id").asText(), s.get("title").asText(), text(s, "url"), s.get("publisher").asText(), text(s, "examCode"),
        s.hasNonNull("editionYear") ? s.get("editionYear").asInt() : null, text(s, "retrievedOn"), text(s, "sha256"),
        s.get("retrievalStatus").asText(), s.get("verificationStatus").asText(), text(s, "extractionNotes"));
  }

  private static void profile(Connection c, JsonNode p) throws Exception {
    String sha = Migrator.sha256(Json.write(p.get("rules")));
    var existing = Db.one(c, "SELECT rules_sha256, status FROM exam_profiles WHERE id = ?", p.get("id").asText());
    List<String> src0 = new ArrayList<>();
    p.get("sourceIds").forEach(x -> src0.add(x.asText()));
    if (existing.isPresent()) {
      if (existing.get().str("rules_sha256").equals(sha)) return;
      // Drafts may be corrected until a named human verifies them; verified snapshots are immutable (attempts pin their own copy).
      if (!existing.get().str("status").equals("DRAFT"))
        throw new IllegalStateException("Exam profile " + p.get("id").asText() + " is VERIFIED; create a new profile version instead of editing it.");
      Db.update(c, "UPDATE exam_profiles SET label = ?, rules = ?::jsonb, rules_sha256 = ?, source_ids = ? WHERE id = ? AND status = 'DRAFT'",
          p.get("label").asText(), p.get("rules"), sha, src0.toArray(new String[0]), p.get("id").asText());
      Log.info("seed.draft_profile_updated", "id", p.get("id").asText());
      return;
    }
    List<String> src = new ArrayList<>();
    p.get("sourceIds").forEach(x -> src.add(x.asText()));
    Db.update(c, "INSERT INTO exam_profiles(id, exam_code, edition_year, status, label, rules, rules_sha256, source_ids) VALUES (?,?,?,?,?,?::jsonb,?,?)",
        p.get("id").asText(), p.get("examCode").asText(), p.get("editionYear").asInt(), p.get("status").asText(), p.get("label").asText(),
        p.get("rules"), sha, src.toArray(new String[0]));
  }

  private static void syllabus(Connection c, JsonNode s) throws Exception {
    String profile = s.get("profileId").asText();
    for (JsonNode n : s.get("nodes")) {
      Db.update(c, """
          INSERT INTO syllabus_nodes(id, exam_profile_id, parent_id, level, subject, title, ordinal, verification, source_id)
          VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT (id) DO UPDATE SET title = EXCLUDED.title, verification = EXCLUDED.verification, source_id = EXCLUDED.source_id
          WHERE syllabus_nodes.verification <> 'VERIFIED'""",
          n.get("id").asText(), profile, text(n, "parentId"), n.get("level").asText(), n.get("subject").asText(), n.get("title").asText(),
          n.get("ordinal").asInt(), n.get("verification").asText(), text(n, "sourceId"));
      if (n.has("concepts")) for (JsonNode k : n.get("concepts"))
        Db.update(c, "INSERT INTO syllabus_concept_map VALUES (?,?) ON CONFLICT DO NOTHING", n.get("id").asText(), k.asText());
    }
  }

  private static void figure(Connection c, Path dir, JsonNode f) throws Exception {
    String svg = Files.readString(dir.resolve(f.get("file").asText()));
    Db.update(c, """
        INSERT INTO figures(figure_id, title, svg, alt_text, caption, units_note, attribution, license, generator) VALUES (?,?,?,?,?,?,?,?,?)
        ON CONFLICT (figure_id) DO UPDATE SET svg = EXCLUDED.svg, alt_text = EXCLUDED.alt_text, caption = EXCLUDED.caption""",
        f.get("id").asText(), f.get("title").asText(), svg, f.get("altText").asText(), f.get("caption").asText(), text(f, "unitsNote"),
        f.get("attribution").asText(), f.get("license").asText(), f.get("generator").asText());
  }

  private static void pkg(Connection c, JsonNode p) throws Exception {
    JsonNode l = p.get("lesson");
    String lid = l.get("id").asText();
    int lv = l.get("version").asInt();
    String lsha = Migrator.sha256(l.get("title").asText() + Json.write(l.get("body")));
    item(c, "LESSON", lid, l.get("subject").asText(), l.get("conceptCode").asText(), lv, l.path("provenance").asText("DEMO"));
    var ex = Db.one(c, "SELECT content_sha256 FROM lesson_versions WHERE lesson_id = ? AND version = ?", lid, lv);
    if (ex.isEmpty()) Db.update(c, "INSERT INTO lesson_versions(lesson_id, version, title, body, content_sha256) VALUES (?,?,?,?::jsonb,?)", lid, lv, l.get("title").asText(), l.get("body"), lsha);
    else if (!ex.get().str("content_sha256").equals(lsha)) throw new IllegalStateException("Seed lesson " + lid + " v" + lv + " changed; bump its version.");
    for (JsonNode q : p.get("questions")) {
      String qid = q.get("id").asText();
      int qv = q.get("version").asInt();
      String qsha = Migrator.sha256(Json.write(q));
      item(c, "QUESTION", qid, l.get("subject").asText(), q.path("conceptCode").asText(l.get("conceptCode").asText()), qv, q.path("provenance").asText(l.path("provenance").asText("DEMO")));
      var qe = Db.one(c, "SELECT content_sha256 FROM question_versions WHERE question_id = ? AND version = ?", qid, qv);
      if (qe.isPresent()) {
        if (!qe.get().str("content_sha256").equals(qsha)) throw new IllegalStateException("Seed question " + qid + " v" + qv + " changed; bump its version.");
        continue;
      }
      ScoringValidation.check(q); // keys must be well-formed before they can be stored
      Db.update(c, """
          INSERT INTO question_versions(question_id, version, qtype, stem, options, answer_key, hints, solution, difficulty, expected_time_sec, cognitive_level, content_sha256, skills, diagnostic)
          VALUES (?,?,?,?,?::jsonb,?::jsonb,?::jsonb,?,?,?,?,?,?,?)""",
          qid, qv, q.get("qtype").asText(), q.get("stem").asText(), q.has("options") ? q.get("options") : null, q.get("answerKey"),
          q.get("hints"), q.get("solution").asText(), q.get("difficulty").asInt(), q.get("expectedTimeSec").asInt(), q.get("cognitiveLevel").asText(), qsha,
          c.createArrayOf("text", strings(q.get("skills"))), q.path("diagnostic").asBoolean(false));
    }
  }

  /** provenance DEMO: hand-written demo content; AI_DRAFT: chapter notes drafted with AI help (update 11), both awaiting teacher review. */
  private static void item(Connection c, String type, String id, String subject, String concept, int version, String provenance) throws Exception {
    Db.update(c, """
        INSERT INTO content_items(item_type, item_id, tenant_id, subject, concept_code, latest_version, published_version, workflow_state,
          academic_status, author_id, author_label, license, rights_status, provenance)
        VALUES (?,?,NULL,?,?,?,?,'PUBLISHED_DEMO','DEMO_REVIEW_PENDING',NULL,?,?,'ORIGINAL',?)
        ON CONFLICT (item_type, item_id) DO UPDATE SET author_label = EXCLUDED.author_label
          WHERE content_items.provenance = 'AI_DRAFT' AND content_items.author_label IS DISTINCT FROM EXCLUDED.author_label""", type, id, subject, concept, version, version,
        "AI_DRAFT".equals(provenance) ? AI_DRAFT_AUTHOR : DEMO_AUTHOR, DEMO_LICENSE, provenance);
    if (Db.update(c, "UPDATE content_items SET latest_version = ? WHERE item_type = ? AND item_id = ? AND latest_version < ?", version, type, id, version) > 0)
      Log.info("seed.version_added", "type", type, "id", id, "version", version);
  }

  private static void test(Connection c, JsonNode t) throws Exception {
    app.neetiitpro.assessment.ScoringEngine.Scheme.fromJson(t.get("scheme"));
    Db.update(c, """
        INSERT INTO tests(id, tenant_id, title, label, exam_profile_id, scheme, duration_sec, question_ids, solution_release, demo)
        VALUES (?,NULL,?,?,?,?::jsonb,?,?::jsonb,?,?) ON CONFLICT (id) DO NOTHING""",
        t.get("id").asText(), t.get("title").asText(), t.get("label").asText(), text(t, "examProfileId"), t.get("scheme"),
        t.get("durationSec").asInt(), t.get("questionIds"), t.get("solutionRelease").asText(), t.path("demo").asBoolean(true));
  }

  private static String[] strings(JsonNode a) {
    if (a == null || !a.isArray()) return new String[0];
    String[] out = new String[a.size()]; for (int i = 0; i < out.length; i++) out[i] = a.get(i).asText(); return out;
  }

  /** skills.json and misconceptions.json (generated from content/authoring/catalogue-*.txt). */
  private static void catalogue(Connection c, Path dir) throws Exception {
    Path sk = dir.resolve("skills.json"), mc = dir.resolve("misconceptions.json");
    if (Files.exists(sk)) for (JsonNode s : read(sk)) Db.update(c, """
        INSERT INTO skills(code, concept_code, title, learn_lesson_id, learn_section, ordinal) VALUES (?,?,?,?,?,?)
        ON CONFLICT (code) DO UPDATE SET concept_code = EXCLUDED.concept_code, title = EXCLUDED.title, learn_lesson_id = EXCLUDED.learn_lesson_id,
          learn_section = EXCLUDED.learn_section, ordinal = EXCLUDED.ordinal""",
        s.get("code").asText(), s.get("concept").asText(), s.get("title").asText(), text(s, "lesson"), text(s, "section"), s.path("ordinal").asInt(0));
    if (Files.exists(mc)) for (JsonNode m : read(mc)) Db.update(c, """
        INSERT INTO misconceptions(code, concept_code, skill_code, title, fix, learn_lesson_id, learn_section) VALUES (?,?,?,?,?,?,?)
        ON CONFLICT (code) DO UPDATE SET concept_code = EXCLUDED.concept_code, skill_code = EXCLUDED.skill_code, title = EXCLUDED.title,
          fix = EXCLUDED.fix, learn_lesson_id = EXCLUDED.learn_lesson_id, learn_section = EXCLUDED.learn_section""",
        m.get("code").asText(), m.get("concept").asText(), text(m, "skill"), m.get("title").asText(), m.get("fix").asText(), text(m, "lesson"), text(m, "section"));
  }

  private static String text(JsonNode n, String k) { return n.hasNonNull(k) ? n.get(k).asText() : null; }

  /** Structural checks on seeded keys (not a substitute for academic review). */
  public static final class ScoringValidation {
    public static void check(JsonNode q) {
      String t = q.get("qtype").asText();
      var key = app.neetiitpro.assessment.ScoringEngine.Key.fromJson(t, q.get("answerKey"));
      if (!t.equals("NUMERIC")) {
        Set<String> ids = new HashSet<>();
        q.get("options").forEach(o -> ids.add(o.get("id").asText()));
        if (!ids.containsAll(key.correctOptions())) throw new IllegalStateException("Question " + q.get("id").asText() + " key references unknown option");
        q.get("options").forEach(o -> {
          boolean correct = key.correctOptions().contains(o.get("id").asText());
          if (!correct && !o.hasNonNull("whyWrong")) throw new IllegalStateException("Question " + q.get("id").asText() + " option " + o.get("id").asText() + " lacks a distractor explanation");
        });
      }
      if (q.get("hints").size() < 1) throw new IllegalStateException("Question " + q.get("id").asText() + " needs at least one hint");
    }
  }
}
