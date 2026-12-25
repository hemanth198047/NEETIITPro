package app.neetiitpro.learner;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.ApiException;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Http;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Growth (27 Dec 2026): how far the student has come, measured only from her own answers. It compares the skill picture now with
 * the picture four weeks ago (latest answer per question before each moment), counts mistakes fixed, and gives an eight-week trend.
 * Nothing is estimated: weeks with no answers show zero, and the message says so when there is too little to judge.
 * Parents see it only when the student shares progress; practice minutes only when she also shares study time.
 */
@Controller
public final class GrowthModule {
  private final Db db; private final IdentityModule id;
  public GrowthModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  @GetMapping("/api/v1/me/growth")
  public Object mine(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> growth(c, p.userId(), true, Instant.now()));
  }

  @GetMapping("/api/v1/parent/children/{studentId}/growth")
  public Object child(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.PARENT);
    UUID sid = IdentityModule.parseUuid(ctx.param("studentId"));
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM parent_links WHERE parent_id = ? AND student_id = ? AND status = 'APPROVED' AND tenant_id = ?", p.userId(), sid, p.tenantId()).isEmpty())
        throw ApiException.notFound("Child");
      if (!app.neetiitpro.classroom.TeachingExtrasModule.shares(c, sid, "progress"))
        return Json.obj().put("notShared", true).put("note", "Your child has chosen not to share learning progress.");
      return growth(c, sid, app.neetiitpro.classroom.TeachingExtrasModule.shares(c, sid, "study_time"), Instant.now());
    });
  }

  record Picture(Map<String, int[]> skills, Set<String> misconceptions, int answered) {}

  /** Latest answer per skill-tagged question before `before`: per-skill {answered, correct} and the misconceptions still shown. */
  static Picture picture(Connection c, UUID user, Instant before) throws Exception {
    Map<String, int[]> skill = new LinkedHashMap<>(); Set<String> misc = new HashSet<>(); int n = 0;
    for (var r : Db.query(c, """
        SELECT DISTINCT ON (pr.question_id) pr.answer, pr.is_correct, qv.skills, qv.options
        FROM practice_responses pr JOIN question_versions qv ON qv.question_id = pr.question_id AND qv.version = pr.question_version
        WHERE pr.user_id = ? AND pr.created_at < ? AND cardinality(qv.skills) > 0
        ORDER BY pr.question_id, pr.created_at DESC""", user, Timestamp.from(before))) {
      boolean ok = Boolean.TRUE.equals(r.get("is_correct")); n++;
      for (String s : DiagnosisModule.strings(r.get("skills"))) { int[] a = skill.computeIfAbsent(s, k -> new int[2]); a[0]++; if (ok) a[1]++; }
      JsonNode ans = r.json("answer"), opts = r.json("options");
      if (!ok && ans != null && ans.has("selected") && opts != null) {
        Set<String> sel = new HashSet<>(); ans.get("selected").forEach(x -> sel.add(x.asText()));
        for (JsonNode o : opts) if (sel.contains(o.path("id").asText()) && o.hasNonNull("misconception")) misc.add(o.get("misconception").asText());
      }
    }
    return new Picture(skill, misc, n);
  }

  static String status(int[] a) { return a[0] < 2 ? "TOO_FEW" : a[1] * 100 >= 80 * a[0] ? "STRONG" : a[1] * 100 >= 50 * a[0] ? "SHAKY" : "WEAK"; }

  static ObjectNode counts(Picture p) {
    ObjectNode o = Json.obj().put("strong", 0).put("shaky", 0).put("weak", 0).put("tooFew", 0);
    for (int[] a : p.skills().values()) {
      String k = switch (status(a)) { case "STRONG" -> "strong"; case "SHAKY" -> "shaky"; case "WEAK" -> "weak"; default -> "tooFew"; };
      o.put(k, o.get(k).asInt() + 1);
    }
    return o.put("misconceptions", p.misconceptions().size()).put("answered", p.answered());
  }

  static ObjectNode growth(Connection c, UUID user, boolean minutes, Instant now) throws Exception {
    Instant then = now.minus(28, ChronoUnit.DAYS);
    Picture a = picture(c, user, then), b = picture(c, user, now.plusSeconds(1));
    ObjectNode out = Json.obj();
    out.set("then", counts(a)); out.set("now", counts(b));
    out.put("comparedWith", then.toString());

    // skills that became strong, and misconceptions no longer shown, in the last four weeks
    List<String> gained = new ArrayList<>();
    for (var e : b.skills().entrySet()) if (status(e.getValue()).equals("STRONG") && !status(a.skills().getOrDefault(e.getKey(), new int[2])).equals("STRONG")) gained.add(e.getKey());
    List<String> cleared = new ArrayList<>(); for (String m : a.misconceptions()) if (!b.misconceptions().contains(m)) cleared.add(m);
    ArrayNode g = out.putArray("skillsGained"), cl = out.putArray("misconceptionsCleared");
    if (!gained.isEmpty()) for (var r : Db.query(c, "SELECT s.code, s.title, k.title AS chapter FROM skills s JOIN concepts k ON k.code = s.concept_code WHERE s.code = ANY(?) ORDER BY k.title, s.ordinal",
        (Object) c.createArrayOf("text", gained.toArray()))) g.addObject().put("code", r.str("code")).put("title", r.str("title")).put("chapter", r.str("chapter"));
    if (!cleared.isEmpty()) for (var r : Db.query(c, "SELECT code, title FROM misconceptions WHERE code = ANY(?) ORDER BY title", (Object) c.createArrayOf("text", cleared.toArray())))
      cl.addObject().put("code", r.str("code")).put("title", r.str("title"));

    // per chapter: strong skills now and four weeks ago, out of the skills she has answered
    Map<String, int[]> chap = new TreeMap<>();
    Map<String, String> chapterOf = new HashMap<>(), chapterTitle = new HashMap<>();
    if (!b.skills().isEmpty()) for (var r : Db.query(c, "SELECT s.code, s.concept_code, k.title FROM skills s JOIN concepts k ON k.code = s.concept_code WHERE s.code = ANY(?)",
        (Object) c.createArrayOf("text", b.skills().keySet().toArray()))) { chapterOf.put(r.str("code"), r.str("concept_code")); chapterTitle.put(r.str("concept_code"), r.str("title")); }
    for (var e : b.skills().entrySet()) {
      String ch = chapterOf.get(e.getKey()); if (ch == null) continue;
      int[] x = chap.computeIfAbsent(ch, k -> new int[3]); x[0]++;
      if (status(e.getValue()).equals("STRONG")) x[1]++;
      if (status(a.skills().getOrDefault(e.getKey(), new int[2])).equals("STRONG")) x[2]++;
    }
    ArrayNode chapters = out.putArray("chapters");
    chap.forEach((k, x) -> chapters.addObject().put("concept", k).put("title", chapterTitle.get(k)).put("skills", x[0]).put("strongNow", x[1]).put("strongThen", x[2]));

    // eight weeks, oldest first, Monday to Sunday in India time
    ZoneId zone = ZoneId.of("Asia/Kolkata");
    LocalDate monday = LocalDate.ofInstant(now, zone).with(DayOfWeek.MONDAY);
    ArrayNode weeks = out.putArray("weeks");
    int fixedThisWeek = 0, answeredThisWeek = 0;
    for (int w = 7; w >= 0; w--) {
      Instant from = monday.minusWeeks(w).atStartOfDay(zone).toInstant(), to = monday.minusWeeks(w - 1).atStartOfDay(zone).toInstant();
      var r = Db.one(c, "SELECT count(*) AS n, count(*) FILTER (WHERE is_correct) AS ok, coalesce(sum(time_ms), 0) AS ms FROM practice_responses WHERE user_id = ? AND created_at >= ? AND created_at < ?",
          user, Timestamp.from(from), Timestamp.from(to)).orElseThrow();
      int fixed = Db.one(c, "SELECT count(*) AS n FROM error_notebook WHERE user_id = ? AND resolved_at >= ? AND resolved_at < ?", user, Timestamp.from(from), Timestamp.from(to)).orElseThrow().integer("n");
      int n = r.integer("n"), ok = r.integer("ok");
      ObjectNode wk = weeks.addObject().put("weekStart", monday.minusWeeks(w).toString()).put("answered", n).put("correct", ok).put("mistakesFixed", fixed);
      if (n > 0) wk.put("accuracy", Math.round(100.0 * ok / n));
      if (minutes) wk.put("minutes", Math.round(((Number) r.get("ms")).longValue() / 60000.0));
      if (w == 0) { fixedThisWeek = fixed; answeredThisWeek = n; }
    }

    // one honest sentence, built only from the numbers above
    int strongGain = b.skills().isEmpty() ? 0 : (int) gained.size();
    String msg;
    if (b.answered() < 10) msg = "Too few answers yet to show growth. Each chapter's Find my gaps check is a good start.";
    else if (strongGain > 0 || !cleared.isEmpty())
      msg = (strongGain > 0 ? strongGain + (strongGain == 1 ? " skill" : " skills") + " became strong" : "")
          + (strongGain > 0 && !cleared.isEmpty() ? " and " : "")
          + (!cleared.isEmpty() ? cleared.size() + (cleared.size() == 1 ? " misconception was" : " misconceptions were") + " fixed" : "")
          + " in the last four weeks.";
    else if (answeredThisWeek == 0) msg = "No practice yet this week. Ten questions on one weak skill is enough to start.";
    else msg = "No skill has crossed into strong in the last four weeks yet. Keep going on the fix-first list: growth shows up once 4 in 5 answers on a skill are right.";
    out.put("message", msg).put("fixedThisWeek", fixedThisWeek);
    return out;
  }
}
