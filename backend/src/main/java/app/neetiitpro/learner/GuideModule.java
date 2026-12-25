package app.neetiitpro.learner;

import app.neetiitpro.ai.Guardrails;
import app.neetiitpro.content.ContentModule;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.ApiException;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Http;
import app.neetiitpro.platform.Json;
import app.neetiitpro.practice.PracticeModule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.util.*;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * "Guide me" (27 Dec 2026): a step-by-step, question-led walk through one practice question that needs no AI provider. It is built
 * only from approved material: the skill the question tests and its lesson section, the key idea and formula of that section, the
 * question's own hints, and the traps its wrong options are known to catch (named as beliefs, never linked to an option). Until the
 * student has answered, any step whose text states the answer is left out, exactly as the AI tutor's guardrails do. After an
 * answer, the worked solution is added as the last step. Not available while the question is part of a running test.
 */
@Controller
public final class GuideModule {
  private final Db db; private final IdentityModule id;
  public GuideModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  @GetMapping("/api/v1/practice/questions/{id}/guide")
  public Object guide(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      var q = PracticeModule.visibleQuestion(c, p, ctx.param("id"));
      String qid = q.str("question_id");
      if (PracticeModule.inActiveAttempt(c, p.userId(), qid)) throw ApiException.forbidden("Guided help is unavailable while this question is part of your running test");
      boolean answered = Db.one(c, "SELECT 1 FROM practice_responses WHERE user_id = ? AND question_id = ?", p.userId(), qid).isPresent();
      List<String> forbidden = answered ? List.of() : forbidden(q);
      ArrayNode steps = Json.arr();

      // 1. what the question is really testing
      String[] skills = DiagnosisModule.strings(q.get("skills"));
      Db.Row skill = skills.length == 0 ? null : Db.one(c, "SELECT code, title, learn_lesson_id, learn_section FROM skills WHERE code = ?", skills[0]).orElse(null);
      if (skill != null) {
        ObjectNode s = step(steps, "SKILL", "What is this question testing?", "This question tests: " + skill.str("title") + ". Before you calculate anything, say in one sentence what this idea means.");
        if (skill.str("learn_lesson_id") != null) s.put("lessonId", skill.str("learn_lesson_id")).put("section", skill.str("learn_section"));
        // 2. the key idea (and formula) from that lesson section
        if (skill.str("learn_lesson_id") != null) {
          try {
            Db.Row l = ContentModule.visibleLesson(c, p, skill.str("learn_lesson_id"));
            for (JsonNode sec : l.json("body").path("sections")) {
              if (!sec.path("id").asText().equals(skill.str("learn_section"))) continue;
              String idea = null, latex = null, plain = null;
              for (JsonNode b : sec.path("blocks")) {
                String t = b.path("type").asText();
                if (idea == null && t.equals("p") && !Guardrails.leaks(b.path("text").asText(), forbidden)) idea = b.path("text").asText();
                if (latex == null && t.equals("equation") && !Guardrails.leaks(b.path("latex").asText() + " " + b.path("plain").asText(), forbidden)) { latex = b.path("latex").asText(); plain = b.path("plain").asText(); }
              }
              if (idea != null || latex != null) {
                ObjectNode s2 = step(steps, "IDEA", "Recall the idea: " + sec.path("title").asText(), idea != null ? idea : "Write down the formula below and say what each symbol stands for.");
                if (latex != null) s2.put("latex", latex).put("plain", plain);
                s2.put("lessonId", skill.str("learn_lesson_id")).put("section", skill.str("learn_section"));
              }
            }
          } catch (ApiException gone) { /* lesson not visible to this student: skip the idea step */ }
        }
      }
      // 3. the question's own hints, one step each
      JsonNode hints = q.json("hints");
      if (hints != null) for (int i = 0; i < hints.size(); i++)
        if (!Guardrails.leaks(hints.get(i).asText(), forbidden)) step(steps, "HINT", "Hint " + (i + 1), hints.get(i).asText());
      // 4. the traps this question is built to catch, as beliefs to check yourself against (no option is named)
      Set<String> codes = new LinkedHashSet<>();
      if (q.json("options") != null) for (JsonNode o : q.json("options")) if (o.hasNonNull("misconception")) codes.add(o.get("misconception").asText());
      if (!codes.isEmpty()) {
        List<String> traps = new ArrayList<>();
        for (var r : Db.query(c, "SELECT title FROM misconceptions WHERE code = ANY(?) ORDER BY title", (Object) c.createArrayOf("text", codes.toArray())))
          if (!Guardrails.leaks(r.str("title"), forbidden)) traps.add(r.str("title"));
        if (!traps.isEmpty()) step(steps, "TRAPS", "Check yourself before you choose", "Students often go wrong here by one of these. Make sure your reasoning does not do this:").set("items", Json.M.valueToTree(traps));
      }
      step(steps, "TRY", "Your turn", answered ? "Compare your reasoning with the worked solution below." : "Now answer the question. If you are not sure, use \"I don't know\" and the solution will show you the way.");
      // 5. after an answer, the worked solution
      if (answered && q.str("solution") != null) step(steps, "SOLUTION", "Worked solution", q.str("solution"));
      return Json.obj().put("questionId", qid).put("answered", answered).set("steps", steps);
    });
  }

  static ObjectNode step(ArrayNode steps, String kind, String title, String text) { return steps.addObject().put("kind", kind).put("title", title).put("text", text); }

  /** The correct option texts and the numeric answer: what must not appear before the student has answered. */
  static List<String> forbidden(Db.Row q) {
    List<String> f = new ArrayList<>(); JsonNode key = q.json("answer_key");
    if (q.json("options") != null && key != null && key.has("correct"))
      for (JsonNode o : q.json("options")) for (JsonNode ck : key.get("correct")) if (ck.asText().equals(o.path("id").asText())) f.add(o.path("text").asText());
    if (key != null && key.hasNonNull("value")) f.add(key.get("value").asText());
    return f;
  }
}
