package app.neetiitpro.learner;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import app.neetiitpro.content.ContentModule;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.planning.PlanningModule;
import app.neetiitpro.platform.*;
import app.neetiitpro.practice.PracticeModule;
import app.neetiitpro.progress.ProgressModule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.time.*;
import java.util.*;

/**
 * Learner study tools: bookmarks and collections, highlights, private notes, formula notebook, search [LRN-05];
 * spaced flashcards [LRN-06]; daily practice set, alternate solution methods, previous-year labels [LRN-09];
 * study timer, milestones and an opt-in anonymised effort board [LRN-10].
 * Everything here is private to the learner except the board, which shows only aliases and only when enough people opted in.
 */
@Controller
public final class StudyToolsModule {
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  public static final String FLASHCARD_RULES = "flashcards-sm2-v1";
  static final int NEW_CARDS_PER_DAY = 10, DAILY_SET_SIZE = 5, BOARD_MIN_PARTICIPANTS = 5;
  private final Db db; private final IdentityModule id;
  public StudyToolsModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  private Principal student(Http.Ctx ctx) { return id.require(ctx).require(Role.STUDENT); }
  static String text(JsonNode b, String k, int min, int max) {
    String v = b.path(k).asText("").trim();
    if (v.length() < min || v.length() > max) throw ApiException.badRequest(k + ": " + min + "-" + max + " characters");
    return v;
  }
  /** Throws 404 unless the learner may see this lesson or question. */
  static String checkItem(Connection c, Principal p, String type, String iid) throws Exception {
    if (type.equals("LESSON")) return ContentModule.visibleLesson(c, p, iid).str("title");
    if (type.equals("QUESTION")) { String s = PracticeModule.visibleQuestion(c, p, iid).str("stem"); return s.length() > 90 ? s.substring(0, 87) + "..." : s; }
    throw ApiException.badRequest("itemType must be LESSON or QUESTION");
  }

  // ------------------------------------------------------------------ bookmarks and collections
  @GetMapping("/api/v1/me/bookmarks")
  public Object bookmarks(Http.Ctx ctx) {
    Principal p = student(ctx); String coll = ctx.query("collection");
    return db.tx(c -> {
      ArrayNode arr = Json.arr(); Map<String, Integer> colls = new TreeMap<>();
      for (var r : Db.query(c, "SELECT * FROM bookmarks WHERE user_id = ? ORDER BY created_at DESC", p.userId())) {
        if (r.str("collection") != null) colls.merge(r.str("collection"), 1, Integer::sum);
        if (coll != null && !coll.equals(r.str("collection"))) continue;
        String title; try { title = checkItem(c, p, r.str("item_type"), r.str("item_id")); } catch (ApiException gone) { title = null; } // retired since: kept but labelled
        arr.addObject().put("itemType", r.str("item_type")).put("itemId", r.str("item_id")).put("collection", r.str("collection")).put("title", title).put("available", title != null).put("at", r.instant("created_at").toString());
      }
      ObjectNode out = Json.obj(); out.set("bookmarks", arr); ArrayNode ca = out.putArray("collections"); colls.forEach((k, v) -> ca.addObject().put("name", k).put("count", v)); return out;
    });
  }
  @PutMapping("/api/v1/me/bookmarks")
  public Object putBookmark(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); JsonNode b = ctx.body(); String type = b.path("itemType").asText(""), iid = b.path("itemId").asText("");
    String coll = b.hasNonNull("collection") && !b.get("collection").asText().isBlank() ? text(b, "collection", 1, 60) : null;
    return db.tx(c -> {
      checkItem(c, p, type, iid);
      if (Db.one(c, "SELECT count(*) AS n FROM bookmarks WHERE user_id = ?", p.userId()).get().integer("n") >= 2000) throw ApiException.conflict("LIMIT", "At most 2000 bookmarks");
      Db.update(c, "INSERT INTO bookmarks(user_id, item_type, item_id, collection) VALUES (?,?,?,?) ON CONFLICT (user_id, item_type, item_id) DO UPDATE SET collection = EXCLUDED.collection", p.userId(), type, iid, coll);
      return Json.obj().put("saved", true);
    });
  }
  @DeleteMapping("/api/v1/me/bookmarks/{type}/{iid}")
  public Object deleteBookmark(Http.Ctx ctx) {
    Principal p = student(ctx);
    return db.tx(c -> Json.obj().put("deleted", Db.update(c, "DELETE FROM bookmarks WHERE user_id = ? AND item_type = ? AND item_id = ?", p.userId(), ctx.param("type"), ctx.param("iid")) == 1));
  }

  // ------------------------------------------------------------------ highlights
  @GetMapping("/api/v1/me/highlights")
  public Object highlights(Http.Ctx ctx) {
    Principal p = student(ctx); String lid = ctx.query("lessonId");
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM highlights WHERE user_id = ? AND (?::text IS NULL OR lesson_id = ?::text) ORDER BY created_at DESC LIMIT 500", p.userId(), lid, lid))
        arr.addObject().put("id", ((Number) r.get("id")).longValue()).put("lessonId", r.str("lesson_id")).put("lessonVersion", r.integer("lesson_version")).put("sectionId", r.str("section_id")).put("excerpt", r.str("excerpt")).put("colour", r.str("colour"));
      ObjectNode out = Json.obj(); out.set("highlights", arr); return out;
    });
  }
  @PostMapping("/api/v1/me/highlights")
  public Object addHighlight(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); JsonNode b = ctx.body(); String lid = b.path("lessonId").asText(""), sid = b.path("sectionId").asText(""), excerpt = text(b, "excerpt", 1, 500), colour = b.path("colour").asText("YELLOW");
    if (!colour.matches("YELLOW|GREEN|BLUE|PINK")) throw ApiException.badRequest("colour must be YELLOW, GREEN, BLUE or PINK");
    return db.tx(c -> {
      var l = ContentModule.visibleLesson(c, p, lid); boolean found = false;
      for (JsonNode s : l.json("body").path("sections")) if (s.path("id").asText().equals(sid)) found = true;
      if (!found) throw ApiException.badRequest("No such section in this lesson");
      var r = Db.one(c, "INSERT INTO highlights(user_id, lesson_id, lesson_version, section_id, excerpt, colour) VALUES (?,?,?,?,?,?) RETURNING id", p.userId(), lid, l.integer("published_version"), sid, excerpt, colour).orElseThrow();
      ctx.status(201); return Json.obj().put("id", ((Number) r.get("id")).longValue());
    });
  }
  @DeleteMapping("/api/v1/me/highlights/{hid}")
  public Object deleteHighlight(Http.Ctx ctx) {
    Principal p = student(ctx); long hid = parseLong(ctx.param("hid"));
    return db.tx(c -> Json.obj().put("deleted", Db.update(c, "DELETE FROM highlights WHERE id = ? AND user_id = ?", hid, p.userId()) == 1));
  }
  static long parseLong(String s) { try { return Long.parseLong(s); } catch (NumberFormatException e) { throw ApiException.notFound("Item"); } }

  // ------------------------------------------------------------------ private notes
  @GetMapping("/api/v1/me/notes")
  public Object notes(Http.Ctx ctx) {
    Principal p = student(ctx); String type = ctx.query("itemType"), iid = ctx.query("itemId");
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM private_notes WHERE user_id = ? AND (?::text IS NULL OR item_type = ?::text) AND (?::text IS NULL OR item_id = ?::text) ORDER BY updated_at DESC LIMIT 500", p.userId(), type, type, iid, iid))
        arr.addObject().put("id", ((Number) r.get("id")).longValue()).put("itemType", r.str("item_type")).put("itemId", r.str("item_id")).put("body", r.str("body")).put("updatedAt", r.instant("updated_at").toString());
      ObjectNode out = Json.obj(); out.set("notes", arr); return out;
    });
  }
  @PostMapping("/api/v1/me/notes")
  public Object addNote(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); JsonNode b = ctx.body(); String type = b.path("itemType").asText("GENERAL"), iid = b.path("itemId").asText(null), body = text(b, "body", 1, 5000);
    if (!type.matches("LESSON|QUESTION|GENERAL")) throw ApiException.badRequest("itemType must be LESSON, QUESTION or GENERAL");
    return db.tx(c -> {
      if (!type.equals("GENERAL")) { if (iid == null) throw ApiException.badRequest("itemId is required"); checkItem(c, p, type, iid); }
      var r = Db.one(c, "INSERT INTO private_notes(user_id, item_type, item_id, body) VALUES (?,?,?,?) RETURNING id", p.userId(), type, type.equals("GENERAL") ? null : iid, body).orElseThrow();
      ctx.status(201); return Json.obj().put("id", ((Number) r.get("id")).longValue());
    });
  }
  @PutMapping("/api/v1/me/notes/{nid}")
  public Object editNote(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); String body = text(ctx.body(), "body", 1, 5000); long nid = parseLong(ctx.param("nid"));
    return db.tx(c -> { if (Db.update(c, "UPDATE private_notes SET body = ?, updated_at = now() WHERE id = ? AND user_id = ?", body, nid, p.userId()) == 0) throw ApiException.notFound("Note"); return Json.obj().put("saved", true); });
  }
  @DeleteMapping("/api/v1/me/notes/{nid}")
  public Object deleteNote(Http.Ctx ctx) {
    Principal p = student(ctx); long nid = parseLong(ctx.param("nid"));
    return db.tx(c -> Json.obj().put("deleted", Db.update(c, "DELETE FROM private_notes WHERE id = ? AND user_id = ?", nid, p.userId()) == 1));
  }

  // ------------------------------------------------------------------ formula notebook
  @GetMapping("/api/v1/me/formulas")
  public Object formulas(Http.Ctx ctx) {
    Principal p = student(ctx); String subject = ctx.query("subject");
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM formula_notebook WHERE user_id = ? AND (?::text IS NULL OR subject = ?::text) ORDER BY subject, title", p.userId(), subject, subject))
        arr.addObject().put("id", ((Number) r.get("id")).longValue()).put("subject", r.str("subject")).put("title", r.str("title")).put("latex", r.str("latex")).put("note", r.str("note")).put("sourceLessonId", r.str("source_lesson_id"));
      ObjectNode out = Json.obj(); out.set("formulas", arr); return out;
    });
  }
  @PostMapping("/api/v1/me/formulas")
  public Object addFormula(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); JsonNode b = ctx.body(); String subject = b.path("subject").asText("");
    if (!subject.matches("PHYSICS|CHEMISTRY|BIOLOGY|MATHEMATICS")) throw ApiException.badRequest("subject must be PHYSICS, CHEMISTRY, BIOLOGY or MATHEMATICS");
    String title = text(b, "title", 1, 120), latex = text(b, "latex", 1, 1000), note = b.hasNonNull("note") ? text(b, "note", 0, 1000) : null;
    return db.tx(c -> {
      var r = Db.one(c, "INSERT INTO formula_notebook(user_id, subject, title, latex, note) VALUES (?,?,?,?,?) RETURNING id", p.userId(), subject, title, latex, note == null || note.isEmpty() ? null : note).orElseThrow();
      ctx.status(201); return Json.obj().put("id", ((Number) r.get("id")).longValue());
    });
  }
  /** Copies every equation block of a lesson into the notebook (skipping ones already copied from that lesson). */
  @PostMapping("/api/v1/me/formulas/from-lesson")
  public Object formulasFromLesson(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); String lid = ctx.body().path("lessonId").asText("");
    return db.tx(c -> {
      var l = ContentModule.visibleLesson(c, p, lid); int added = 0, n = 0;
      for (JsonNode s : l.json("body").path("sections")) for (JsonNode blk : s.path("blocks")) {
        if (!"equation".equals(blk.path("type").asText()) || blk.path("latex").asText("").isBlank()) continue;
        n++; String title = l.str("title") + " (" + s.path("title").asText("equation") + ")";
        if (title.length() > 120) title = title.substring(0, 120);
        if (Db.one(c, "SELECT 1 FROM formula_notebook WHERE user_id = ? AND source_lesson_id = ? AND latex = ?", p.userId(), lid, blk.get("latex").asText()).isPresent()) continue;
        Db.update(c, "INSERT INTO formula_notebook(user_id, subject, title, latex, note, source_lesson_id) VALUES (?,?,?,?,?,?)", p.userId(), l.str("subject"), title, blk.get("latex").asText(), blk.path("plain").asText(null), lid);
        added++;
      }
      return Json.obj().put("equationsInLesson", n).put("added", added);
    });
  }
  @DeleteMapping("/api/v1/me/formulas/{fid}")
  public Object deleteFormula(Http.Ctx ctx) {
    Principal p = student(ctx); long fid = parseLong(ctx.param("fid"));
    return db.tx(c -> Json.obj().put("deleted", Db.update(c, "DELETE FROM formula_notebook WHERE id = ? AND user_id = ?", fid, p.userId()) == 1));
  }

  // ------------------------------------------------------------------ search
  static String likePattern(String q) { return "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"; }
  /** Searches visible lessons and questions and the learner's own notes and formulas. Plain substring match; no ranking model. */
  @GetMapping("/api/v1/me/search")
  public Object search(Http.Ctx ctx) {
    Principal p = student(ctx); String q = ctx.query("q") == null ? "" : ctx.query("q").trim();
    if (q.length() < 2 || q.length() > 100) throw ApiException.badRequest("q: 2-100 characters");
    String like = likePattern(q);
    return db.tx(c -> {
      ObjectNode out = Json.obj().put("query", q);
      ArrayNode ls = out.putArray("lessons");
      for (var r : Db.query(c, "SELECT ci.item_id, lv.title, ci.subject FROM content_items ci JOIN lesson_versions lv ON lv.lesson_id = ci.item_id AND lv.version = ci.published_version WHERE ci.item_type = 'LESSON' AND" + ContentModule.VISIBLE
          + " AND (lv.title ILIKE ? OR lv.body::text ILIKE ?) ORDER BY (lv.title ILIKE ?) DESC, lv.title LIMIT 20", p.tenantId(), p.demoContentEnabled(), like, like, like))
        ls.addObject().put("id", r.str("item_id")).put("title", r.str("title")).put("subject", r.str("subject"));
      ArrayNode qs = out.putArray("questions");
      for (var r : Db.query(c, "SELECT qv.question_id, qv.stem, ci.subject " + PracticeModule.VISIBLE_QUESTIONS + " AND qv.stem ILIKE ? LIMIT 20", p.tenantId(), p.demoContentEnabled(), like)) {
        String s = r.str("stem"); qs.addObject().put("id", r.str("question_id")).put("excerpt", s.length() > 120 ? s.substring(0, 117) + "..." : s).put("subject", r.str("subject"));
      }
      ArrayNode ns = out.putArray("notes");
      for (var r : Db.query(c, "SELECT id, item_type, item_id, body FROM private_notes WHERE user_id = ? AND body ILIKE ? ORDER BY updated_at DESC LIMIT 20", p.userId(), like)) {
        String s = r.str("body"); ns.addObject().put("id", ((Number) r.get("id")).longValue()).put("itemType", r.str("item_type")).put("itemId", r.str("item_id")).put("excerpt", s.length() > 120 ? s.substring(0, 117) + "..." : s);
      }
      ArrayNode fs = out.putArray("formulas");
      for (var r : Db.query(c, "SELECT id, title, latex FROM formula_notebook WHERE user_id = ? AND (title ILIKE ? OR latex ILIKE ? OR note ILIKE ?) LIMIT 20", p.userId(), like, like, like))
        fs.addObject().put("id", ((Number) r.get("id")).longValue()).put("title", r.str("title")).put("latex", r.str("latex"));
      return out;
    });
  }

  // ------------------------------------------------------------------ flashcards (SM-2 style)
  /** One review step. grade 0-5; below 3 restarts the card. Returns {ease, interval, repetitions}. Pure function, unit-tested. */
  public static double[] sm2(double ease, int interval, int reps, int grade) {
    if (grade < 3) return new double[] {Math.max(1.3, ease - 0.2), 1, 0};
    double e = Math.max(1.3, ease + (0.1 - (5 - grade) * (0.08 + (5 - grade) * 0.02)));
    int next = reps == 0 ? 1 : reps == 1 ? 6 : (int) Math.round(interval * e);
    return new double[] {e, Math.min(next, 365), reps + 1};
  }
  @GetMapping("/api/v1/me/flashcards/due")
  public Object dueCards(Http.Ctx ctx) {
    Principal p = student(ctx); LocalDate today = LocalDate.now(IST);
    String subject = ctx.query("subject"); // optional: one subject's revision only (e.g. daily NCERT biology revision)
    if (subject != null && !subject.isBlank() && !subject.matches("PHYSICS|CHEMISTRY|BIOLOGY|MATHEMATICS")) throw ApiException.badRequest("subject must be PHYSICS, CHEMISTRY, BIOLOGY or MATHEMATICS");
    return db.tx(c -> {
      ArrayNode due = Json.arr(); int newCount = 0; Map<String, Integer> bySubject = new TreeMap<>();
      Set<String> known = new HashSet<>();
      for (var r : Db.query(c, "SELECT * FROM flashcard_reviews WHERE user_id = ?", p.userId())) known.add(r.str("lesson_id") + "#" + r.integer("card_index"));
      // read lessons, newest first; reviewed cards that are due, then up to NEW_CARDS_PER_DAY never-seen cards
      for (var lp : Db.query(c, "SELECT lesson_id FROM lesson_progress WHERE user_id = ? AND status IN ('READ','RECALL_CHECKED') ORDER BY updated_at DESC LIMIT 200", p.userId())) {
        Db.Row l; try { l = ContentModule.visibleLesson(c, p, lp.str("lesson_id")); } catch (ApiException gone) { continue; }
        boolean wanted = subject == null || subject.isBlank() || subject.equals(l.str("subject"));
        JsonNode cards = l.json("body").path("flashcards");
        for (int i = 0; i < cards.size(); i++) {
          String k = l.str("item_id") + "#" + i;
          if (known.contains(k)) {
            var rv = Db.one(c, "SELECT due_on FROM flashcard_reviews WHERE user_id = ? AND lesson_id = ? AND card_index = ?", p.userId(), l.str("item_id"), i).orElseThrow();
            LocalDate d = ((java.sql.Date) rv.get("due_on")).toLocalDate(); if (d.isAfter(today)) continue;
            bySubject.merge(l.str("subject"), 1, Integer::sum); // reviews due, per subject, whatever the filter
            if (!wanted) continue;
          } else if (!wanted || newCount >= NEW_CARDS_PER_DAY) continue; else newCount++;
          due.addObject().put("lessonId", l.str("item_id")).put("lessonTitle", l.str("title")).put("cardIndex", i).put("front", cards.get(i).path("front").asText()).put("back", cards.get(i).path("back").asText()).put("isNew", !known.contains(k));
        }
      }
      ObjectNode out = Json.obj().put("rules", FLASHCARD_RULES).put("note", "Cards come from lessons you have read. Rate each card honestly; the schedule adapts. Self-ratings never count as evidence of mastery.");
      out.set("cards", due); ObjectNode counts = out.putObject("dueBySubject"); bySubject.forEach(counts::put); return out;
    });
  }
  @PostMapping("/api/v1/me/flashcards/review")
  public Object reviewCard(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); JsonNode b = ctx.body(); String lid = b.path("lessonId").asText(""); int idx = b.path("cardIndex").asInt(-1), grade = b.path("grade").asInt(-1);
    if (grade < 0 || grade > 5) throw ApiException.badRequest("grade must be 0-5");
    return db.tx(c -> {
      var l = ContentModule.visibleLesson(c, p, lid);
      if (idx < 0 || idx >= l.json("body").path("flashcards").size()) throw ApiException.notFound("Card");
      var cur = Db.one(c, "SELECT * FROM flashcard_reviews WHERE user_id = ? AND lesson_id = ? AND card_index = ? FOR UPDATE", p.userId(), lid, idx);
      double ease = cur.map((r) -> ((Number) r.get("ease")).doubleValue()).orElse(2.5); int iv = cur.map((r) -> r.integer("interval_days")).orElse(0), reps = cur.map((r) -> r.integer("repetitions")).orElse(0);
      double[] nx = sm2(ease, iv, reps, grade); LocalDate due = LocalDate.now(IST).plusDays((long) nx[1]);
      Db.update(c, """
          INSERT INTO flashcard_reviews(user_id, lesson_id, card_index, ease, interval_days, repetitions, due_on, last_grade, reviews) VALUES (?,?,?,?,?,?,?,?,1)
          ON CONFLICT (user_id, lesson_id, card_index) DO UPDATE SET ease = EXCLUDED.ease, interval_days = EXCLUDED.interval_days, repetitions = EXCLUDED.repetitions,
            due_on = EXCLUDED.due_on, last_grade = EXCLUDED.last_grade, reviews = flashcard_reviews.reviews + 1, updated_at = now()""",
          p.userId(), lid, idx, BigDecimal.valueOf(nx[0]).setScale(2, RoundingMode.HALF_UP), (int) nx[1], (int) nx[2], java.sql.Date.valueOf(due), grade);
      return Json.obj().put("nextDue", due.toString()).put("intervalDays", (int) nx[1]);
    });
  }

  // ------------------------------------------------------------------ daily practice set
  @GetMapping("/api/v1/me/daily-practice")
  public Object daily(Http.Ctx ctx) {
    Principal p = student(ctx); LocalDate today = LocalDate.now(IST); String lang = ctx.query("lang");
    return db.tx(c -> {
      var set = Db.one(c, "SELECT * FROM daily_sets WHERE user_id = ? AND set_date = ?", p.userId(), java.sql.Date.valueOf(today));
      JsonNode ids, reasons;
      if (set.isPresent()) { ids = set.get().json("question_ids"); reasons = set.get().json("reasons"); }
      else { ObjectNode drawn = drawDailySet(c, p, today); ids = drawn.get("ids"); reasons = drawn.get("reasons");
        Db.update(c, "INSERT INTO daily_sets(user_id, set_date, question_ids, reasons) VALUES (?,?,?::jsonb,?::jsonb) ON CONFLICT DO NOTHING", p.userId(), java.sql.Date.valueOf(today), ids, reasons); }
      ArrayNode items = Json.arr(); int done = 0;
      for (int i = 0; i < ids.size(); i++) {
        String qid = ids.get(i).asText(); Db.Row q; try { q = PracticeModule.visibleQuestion(c, p, qid); } catch (ApiException gone) { continue; }
        boolean answered = Db.one(c, "SELECT 1 FROM practice_responses WHERE user_id = ? AND question_id = ? AND created_at >= ?", p.userId(), qid, today.atStartOfDay(IST).toInstant()).isPresent();
        if (answered) done++;
        ObjectNode it = items.addObject().put("reason", reasons.get(i).asText()).put("answeredToday", answered);
        it.set("question", PracticeModule.localize(c, PracticeModule.clientQuestion(q), lang));
      }
      ObjectNode out = Json.obj().put("date", today.toString()).put("done", done).put("total", items.size())
          .put("rules", "daily-set-v1: revision-due topics first, then topics under 60% accuracy in the last 30 days, then questions you have not seen; fixed for the day.");
      out.set("items", items); return out;
    });
  }
  static ObjectNode drawDailySet(Connection c, Principal p, LocalDate day) throws Exception {
    Instant now = Instant.now();
    List<String> due = new ArrayList<>(); for (var d : PlanningModule.dueList(ProgressModule.evidence(c, p.userId()), now)) if (!d.dueAt().isAfter(now)) due.add(d.concept());
    List<String> weak = new ArrayList<>();
    for (var r : Db.query(c, """
        SELECT ci.concept_code, count(*) AS n, count(*) FILTER (WHERE pr.is_correct) AS ok FROM practice_responses pr
        JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = pr.question_id
        WHERE pr.user_id = ? AND pr.created_at > now() - interval '30 days' GROUP BY ci.concept_code HAVING count(*) >= 3 ORDER BY count(*) FILTER (WHERE pr.is_correct)::float / count(*)""", p.userId()))
      if (((Number) r.get("ok")).doubleValue() / ((Number) r.get("n")).doubleValue() < 0.6) weak.add(r.str("concept_code"));
    List<Db.Row> pool = Db.query(c, "SELECT qv.question_id, ci.concept_code, (SELECT bool_or(pr.is_correct) FROM practice_responses pr WHERE pr.user_id = ? AND pr.question_id = qv.question_id) AS ok, (SELECT count(*) FROM practice_responses pr WHERE pr.user_id = ? AND pr.question_id = qv.question_id) AS seen "
        + PracticeModule.VISIBLE_QUESTIONS, p.userId(), p.userId(), p.tenantId(), p.demoContentEnabled());
    // stable per learner and day, but different between days
    long seed = (p.userId().toString() + day).hashCode(); List<Db.Row> shuffled = new ArrayList<>(pool); Collections.shuffle(shuffled, new Random(seed));
    LinkedHashMap<String, String> pick = new LinkedHashMap<>();
    java.util.function.BiConsumer<List<String>, String> fromConcepts = (concepts, why) -> {
      for (String concept : concepts) { if (pick.size() >= DAILY_SET_SIZE) return;
        shuffled.stream().filter((q) -> concept.equals(q.str("concept_code")) && !Boolean.TRUE.equals(q.get("ok")) && !pick.containsKey(q.str("question_id"))).findFirst()
            .ifPresent((q) -> pick.put(q.str("question_id"), why + ": " + concept)); }
    };
    fromConcepts.accept(due, "Revision due"); fromConcepts.accept(weak, "Needs work");
    for (var q : shuffled) { if (pick.size() >= DAILY_SET_SIZE) break; if (((Number) q.get("seen")).longValue() == 0 && !pick.containsKey(q.str("question_id"))) pick.put(q.str("question_id"), "New question"); }
    for (var q : shuffled) { if (pick.size() >= DAILY_SET_SIZE) break; if (!Boolean.TRUE.equals(q.get("ok")) && !pick.containsKey(q.str("question_id"))) pick.put(q.str("question_id"), "Not yet answered correctly"); }
    ArrayNode ids = Json.arr(), reasons = Json.arr(); pick.forEach((k, v) -> { ids.add(k); reasons.add(v); });
    ObjectNode o = Json.obj(); o.set("ids", ids); o.set("reasons", reasons); return o;
  }

  // ------------------------------------------------------------------ alternate solution methods
  @PostMapping("/api/v1/studio/questions/{qid}/alt-solutions")
  public Object addAlt(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR); JsonNode b = ctx.body(); String qid = ctx.param("qid");
    String title = text(b, "methodTitle", 3, 120), body = text(b, "body", 10, 8000);
    return db.tx(c -> {
      var ci = Db.one(c, "SELECT published_version FROM content_items WHERE item_type = 'QUESTION' AND item_id = ? AND tenant_id IS NULL AND published_version IS NOT NULL", qid).orElseThrow(() -> ApiException.notFound("Published question"));
      var r = Db.one(c, "INSERT INTO question_alt_solutions(question_id, question_version, method_title, body, author_id) VALUES (?,?,?,?,?) RETURNING id", qid, ci.integer("published_version"), title, body, p.userId()).orElseThrow();
      Db.audit(c, null, p.userId(), "content.alt_solution_drafted", "QUESTION", qid, null);
      ctx.status(201); return Json.obj().put("id", ((Number) r.get("id")).longValue()).put("status", "DRAFT");
    });
  }
  @PostMapping("/api/v1/studio/alt-solutions/{aid}/approve")
  public Object approveAlt(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER); long aid = parseLong(ctx.param("aid"));
    return db.tx(c -> {
      var a = Db.one(c, "SELECT * FROM question_alt_solutions WHERE id = ? FOR UPDATE", aid).orElseThrow(() -> ApiException.notFound("Alternate solution"));
      if (a.uuid("author_id").equals(p.userId())) throw ApiException.forbidden("A different person must review it");
      Db.update(c, "UPDATE question_alt_solutions SET status = 'APPROVED', reviewer_id = ? WHERE id = ?", p.userId(), aid);
      Db.audit(c, null, p.userId(), "content.alt_solution_approved", "QUESTION", a.str("question_id"), null);
      return Json.obj().put("status", "APPROVED");
    });
  }
  @GetMapping("/api/v1/studio/questions/{qid}/alt-solutions")
  public Object staffAlts(Http.Ctx ctx) {
    id.require(ctx).require(Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER);
    return db.tx(c -> alts(c, ctx.param("qid"), false));
  }
  /** Only after the learner has answered the question (so the methods do not give the answer away), and only reviewed ones for the current version. */
  @GetMapping("/api/v1/practice/questions/{qid}/alt-solutions")
  public Object learnerAlts(Http.Ctx ctx) {
    Principal p = student(ctx); String qid = ctx.param("qid");
    return db.tx(c -> {
      var q = PracticeModule.visibleQuestion(c, p, qid);
      if (Db.one(c, "SELECT 1 FROM practice_responses WHERE user_id = ? AND question_id = ?", p.userId(), qid).isEmpty()) throw ApiException.forbidden("Answer the question first");
      ObjectNode out = alts(c, qid, true); ArrayNode keep = Json.arr();
      for (JsonNode a : out.get("methods")) if (a.get("questionVersion").asInt() == q.integer("version")) keep.add(a);
      out.set("methods", keep); return out;
    });
  }
  static ObjectNode alts(Connection c, String qid, boolean approvedOnly) throws Exception {
    ArrayNode arr = Json.arr();
    for (var r : Db.query(c, "SELECT a.*, u.display_name AS author, v.display_name AS reviewer FROM question_alt_solutions a JOIN users u ON u.id = a.author_id LEFT JOIN users v ON v.id = a.reviewer_id WHERE a.question_id = ? AND (NOT ? OR a.status = 'APPROVED') ORDER BY a.id", qid, approvedOnly))
      arr.addObject().put("id", ((Number) r.get("id")).longValue()).put("questionVersion", r.integer("question_version")).put("methodTitle", r.str("method_title")).put("body", r.str("body")).put("status", r.str("status")).put("author", r.str("author")).put("reviewer", r.str("reviewer"));
    ObjectNode o = Json.obj(); o.set("methods", arr); return o;
  }

  // ------------------------------------------------------------------ previous-year questions
  @PutMapping("/api/v1/studio/questions/{qid}/pyq")
  public Object setPyq(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER); JsonNode b = ctx.body(); String qid = ctx.param("qid");
    String exam = b.path("examCode").asText(""); int year = b.path("year").asInt(0); String ref = text(b, "rightsReference", 5, 300), paper = b.path("paper").asText(null);
    if (!exam.matches("NEET_UG|JEE_MAIN_P1|JEE_ADVANCED")) throw ApiException.badRequest("examCode must be NEET_UG, JEE_MAIN_P1 or JEE_ADVANCED");
    if (year < 1990 || year > LocalDate.now(IST).getYear()) throw ApiException.badRequest("year is out of range");
    return db.tx(c -> {
      var ci = Db.one(c, "SELECT rights_status FROM content_items WHERE item_type = 'QUESTION' AND item_id = ? AND tenant_id IS NULL", qid).orElseThrow(() -> ApiException.notFound("Question"));
      if (!ci.str("rights_status").equals("LICENSED")) throw ApiException.conflict("RIGHTS_FIRST", "Previous-year questions need a recorded licence in the rights register first");
      Db.update(c, "INSERT INTO question_pyq(question_id, exam_code, exam_year, paper, rights_reference, recorded_by) VALUES (?,?,?,?,?,?) ON CONFLICT (question_id) DO UPDATE SET exam_code = EXCLUDED.exam_code, exam_year = EXCLUDED.exam_year, paper = EXCLUDED.paper, rights_reference = EXCLUDED.rights_reference, recorded_by = EXCLUDED.recorded_by, recorded_at = now()",
          qid, exam, year, paper, ref, p.userId());
      Db.audit(c, null, p.userId(), "content.pyq_recorded", "QUESTION", qid, Json.obj().put("exam", exam).put("year", year));
      return Json.obj().put("label", pyqLabel(exam, year, paper));
    });
  }
  static String pyqLabel(String exam, int year, String paper) { return Map.of("NEET_UG", "NEET-UG", "JEE_MAIN_P1", "JEE Main", "JEE_ADVANCED", "JEE Advanced").get(exam) + " " + year + (paper == null || paper.isBlank() ? "" : " (" + paper + ")"); }
  /** Label for a question if it is a licensed previous-year question, else null. */
  public static String pyqLabel(Connection c, String qid) throws Exception {
    return Db.one(c, "SELECT y.* FROM question_pyq y JOIN content_items ci ON ci.item_type = 'QUESTION' AND ci.item_id = y.question_id AND ci.rights_status = 'LICENSED' WHERE y.question_id = ?", qid)
        .map((r) -> pyqLabel(r.str("exam_code"), r.integer("exam_year"), r.str("paper"))).orElse(null);
  }
  @GetMapping("/api/v1/me/pyq")
  public Object pyqList(Http.Ctx ctx) {
    Principal p = student(ctx); String exam = ctx.query("exam");
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT qv.question_id, qv.stem, ci.subject, y.exam_code, y.exam_year, y.paper " + PracticeModule.VISIBLE_QUESTIONS.replaceFirst("(?i)WHERE", "JOIN question_pyq y ON y.question_id = qv.question_id WHERE ci.rights_status = 'LICENSED' AND")
          + " AND (?::text IS NULL OR y.exam_code = ?::text) ORDER BY y.exam_year DESC LIMIT 200", p.tenantId(), p.demoContentEnabled(), exam, exam))
        arr.addObject().put("questionId", r.str("question_id")).put("label", pyqLabel(r.str("exam_code"), r.integer("exam_year"), r.str("paper"))).put("subject", r.str("subject"));
      ObjectNode out = Json.obj(); out.set("questions", arr); return out.put("note", "Only previous-year questions whose use is licensed are listed.");
    });
  }

  // ------------------------------------------------------------------ study timer
  @PostMapping("/api/v1/me/study-sessions")
  public Object startSession(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); JsonNode b = ctx.body(); String mode = b.path("mode").asText("FOCUS"); int mins = b.path("plannedMinutes").asInt(25);
    if (!mode.matches("FOCUS|POMODORO")) throw ApiException.badRequest("mode must be FOCUS or POMODORO");
    if (mins < 5 || mins > 180) throw ApiException.badRequest("plannedMinutes: 5-180");
    String topic = b.hasNonNull("topic") ? text(b, "topic", 0, 120) : null;
    return db.tx(c -> {
      Flags.require(c, "study_timer.enabled", p.tenantId());
      Db.update(c, "UPDATE study_sessions SET ended_at = now(), focus_minutes = LEAST(planned_minutes, GREATEST(0, (extract(epoch FROM now() - started_at) / 60)::int)) WHERE user_id = ? AND ended_at IS NULL", p.userId()); // one running session at a time
      UUID sid = UUID.randomUUID();
      Db.update(c, "INSERT INTO study_sessions(id, user_id, tenant_id, mode, planned_minutes, topic) VALUES (?,?,?,?,?,?)", sid, p.userId(), p.tenantId(), mode, mins, topic == null || topic.isEmpty() ? null : topic);
      ctx.status(201); return Json.obj().put("id", sid.toString()).put("plannedMinutes", mins).put("mode", mode);
    });
  }
  /** The learner reports how many minutes they actually focused; it cannot exceed the time that really passed. */
  @PostMapping("/api/v1/me/study-sessions/{sid}/end")
  public Object endSession(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); JsonNode b = ctx.body(); UUID sid = IdentityModule.parseUuid(ctx.param("sid")); int focus = b.path("focusMinutes").asInt(-1), intr = b.path("interruptions").asInt(0);
    if (focus < 0 || intr < 0 || intr > 100) throw ApiException.badRequest("focusMinutes >= 0 and interruptions 0-100 are required");
    return db.tx(c -> {
      var s = Db.one(c, "SELECT * FROM study_sessions WHERE id = ? AND user_id = ? FOR UPDATE", sid, p.userId()).orElseThrow(() -> ApiException.notFound("Session"));
      if (s.get("ended_at") != null) throw ApiException.conflict("ALREADY_ENDED", "This session has ended");
      long elapsed = Math.max(0, Duration.between(s.instant("started_at"), Instant.now()).toMinutes() + 1);
      int f = (int) Math.min(focus, Math.min(elapsed, 600));
      Db.update(c, "UPDATE study_sessions SET ended_at = now(), focus_minutes = ?, interruptions = ? WHERE id = ?", f, intr, sid);
      return Json.obj().put("focusMinutes", f).put("capped", f < focus);
    });
  }
  @GetMapping("/api/v1/me/study-sessions")
  public Object sessions(Http.Ctx ctx) {
    Principal p = student(ctx);
    return db.tx(c -> {
      LocalDate weekStart = LocalDate.now(IST).with(DayOfWeek.MONDAY);
      var w = Db.one(c, "SELECT coalesce(sum(focus_minutes), 0) AS m, count(*) AS n FROM study_sessions WHERE user_id = ? AND started_at >= ? AND ended_at IS NOT NULL", p.userId(), weekStart.atStartOfDay(IST).toInstant()).orElseThrow();
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM study_sessions WHERE user_id = ? ORDER BY started_at DESC LIMIT 20", p.userId()))
        arr.addObject().put("id", r.str("id")).put("mode", r.str("mode")).put("plannedMinutes", r.integer("planned_minutes")).put("focusMinutes", r.integer("focus_minutes")).put("interruptions", r.integer("interruptions"))
            .put("topic", r.str("topic")).put("startedAt", r.instant("started_at").toString()).put("running", r.get("ended_at") == null);
      ObjectNode out = Json.obj().put("weekFocusMinutes", ((Number) w.get("m")).intValue()).put("weekSessions", ((Number) w.get("n")).intValue());
      out.set("sessions", arr); return out;
    });
  }

  // ------------------------------------------------------------------ milestones (effort and coverage only; never rank)
  @GetMapping("/api/v1/me/milestones")
  public Object milestones(Http.Ctx ctx) {
    Principal p = student(ctx);
    return db.tx(c -> {
      long lessons = LaunchCount.n(c, "SELECT count(*) AS n FROM lesson_progress WHERE user_id = ? AND status IN ('READ','RECALL_CHECKED')", p.userId());
      long correct = LaunchCount.n(c, "SELECT count(DISTINCT question_id) AS n FROM practice_responses WHERE user_id = ? AND is_correct", p.userId());
      long minutes = LaunchCount.n(c, "SELECT coalesce(sum(focus_minutes), 0) AS n FROM study_sessions WHERE user_id = ?", p.userId());
      long cards = LaunchCount.n(c, "SELECT coalesce(sum(reviews), 0) AS n FROM flashcard_reviews WHERE user_id = ?", p.userId());
      long tests = LaunchCount.n(c, "SELECT count(*) AS n FROM test_attempts WHERE user_id = ? AND status <> 'IN_PROGRESS'", p.userId());
      ArrayNode arr = Json.arr();
      for (Object[] m : new Object[][] {{"lessons", "Lessons read", lessons, new long[] {1, 10, 50}}, {"correct", "Different questions answered correctly", correct, new long[] {10, 100, 500}},
          {"minutes", "Minutes of focused study", minutes, new long[] {60, 600, 3000}}, {"cards", "Flashcard reviews", cards, new long[] {50, 500}}, {"tests", "Tests completed", tests, new long[] {1, 5, 20}}})
        for (long goal : (long[]) m[3]) arr.addObject().put("key", m[0] + "-" + goal).put("label", m[1] + ": " + goal).put("progress", Math.min((long) m[2], goal)).put("goal", goal).put("achieved", (long) m[2] >= goal);
      ObjectNode out = Json.obj(); out.set("milestones", arr); return out.put("note", "Milestones count your own effort. They are not a score or a prediction.");
    });
  }

  // ------------------------------------------------------------------ opt-in anonymised effort board
  @PutMapping("/api/v1/me/leaderboard")
  public Object putOptIn(Http.Ctx ctx) throws Exception {
    Principal p = student(ctx); JsonNode b = ctx.body();
    return db.tx(c -> {
      Flags.require(c, "leaderboard.enabled", p.tenantId());
      if (!b.path("optIn").asBoolean(false)) { Db.update(c, "DELETE FROM leaderboard_optin WHERE user_id = ?", p.userId()); return Json.obj().put("optedIn", false); }
      String alias = b.path("alias").asText("").trim();
      if (!alias.matches("[A-Za-z0-9 _-]{3,24}")) throw ApiException.badRequest("alias: 3-24 letters, digits, spaces, - or _");
      var me = Db.one(c, "SELECT display_name, email FROM users WHERE id = ?", p.userId()).orElseThrow();
      String lower = alias.toLowerCase(Locale.ROOT);
      for (String part : (me.str("display_name") + " " + me.str("email").split("@")[0]).toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
        if (part.length() >= 3 && lower.contains(part)) throw ApiException.badRequest("Choose an alias that does not contain your name");
      if (Db.one(c, "SELECT 1 FROM leaderboard_optin WHERE tenant_id = ? AND lower(alias) = ? AND user_id <> ?", p.tenantId(), lower, p.userId()).isPresent()) throw ApiException.conflict("ALIAS_TAKEN", "That alias is taken");
      Db.update(c, "INSERT INTO leaderboard_optin(user_id, tenant_id, alias) VALUES (?,?,?) ON CONFLICT (user_id) DO UPDATE SET alias = EXCLUDED.alias", p.userId(), p.tenantId(), alias);
      return Json.obj().put("optedIn", true).put("alias", alias);
    });
  }
  /** Weekly effort (practice questions attempted and focused minutes) among opted-in learners of one institute; hidden below 5 participants. */
  @GetMapping("/api/v1/leaderboard")
  public Object board(Http.Ctx ctx) {
    Principal p = student(ctx);
    return db.tx(c -> {
      Flags.require(c, "leaderboard.enabled", p.tenantId());
      var mine = Db.one(c, "SELECT alias FROM leaderboard_optin WHERE user_id = ?", p.userId());
      ObjectNode out = Json.obj().put("optedIn", mine.isPresent()).put("myAlias", mine.map((r) -> r.str("alias")).orElse(null))
          .put("note", "Weekly effort only (questions attempted and focused minutes), never marks or ranks. Only people who chose to join appear, by alias.");
      if (mine.isEmpty()) { out.putArray("rows"); return out.put("hidden", "Join with an alias to see the board."); }
      Instant week = LocalDate.now(IST).with(DayOfWeek.MONDAY).atStartOfDay(IST).toInstant();
      List<Db.Row> rows = Db.query(c, """
          SELECT o.alias, (SELECT count(*) FROM practice_responses pr WHERE pr.user_id = o.user_id AND pr.created_at >= ?) AS attempted,
            (SELECT coalesce(sum(focus_minutes), 0) FROM study_sessions s WHERE s.user_id = o.user_id AND s.started_at >= ?) AS minutes
          FROM leaderboard_optin o WHERE o.tenant_id = ? ORDER BY 2 DESC, 3 DESC, o.alias""", week, week, p.tenantId());
      ArrayNode arr = out.putArray("rows");
      if (rows.size() < BOARD_MIN_PARTICIPANTS) return out.put("hidden", "The board appears once at least " + BOARD_MIN_PARTICIPANTS + " people have joined (" + rows.size() + " so far).");
      for (var r : rows) arr.addObject().put("alias", r.str("alias")).put("questionsAttempted", ((Number) r.get("attempted")).longValue()).put("focusMinutes", ((Number) r.get("minutes")).longValue());
      return out;
    });
  }

  static final class LaunchCount { static long n(Connection c, String sql, Object... a) throws Exception { return ((Number) Db.one(c, sql, a).orElseThrow().get("n")).longValue(); } }
}
