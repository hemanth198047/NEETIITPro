package app.neetiitpro.ai;

import java.util.List;

/**
 * Development and fallback adapter. It is NOT a language model: it assembles a hint-first reply from the approved evidence with fixed templates.
 * It lets every AI feature (limits, metering, citations, guardrails, UI) be exercised and evaluated without any external service.
 */
public final class ExtractiveProvider implements AiProvider {
  @Override public String name() { return "dev-extractive"; }
  @Override public boolean real() { return false; }
  @Override public String model() { return "rule-based"; }

  @Override public Result complete(Request r) {
    StringBuilder sb = new StringBuilder();
    List<Evidence> ev = r.evidence();
    switch (r.feature()) {
      case "TUTOR" -> {
        if (ev.isEmpty()) { sb.append("INSUFFICIENT_EVIDENCE"); break; }
        if (r.level() <= 1) sb.append("Let's work it out step by step. Which idea from your lesson applies here? Re-read this part and tell me what stays the same and what changes: ").append(ev.get(0).text()).append(" [").append(ev.get(0).id()).append("]");
        else {
          sb.append("Here is the next nudge (not the answer):");
          for (Evidence e : ev) sb.append(' ').append(e.text()).append(" [").append(e.id()).append("]");
        }
        if (r.answerAllowed()) sb.append(" You have worked on this question, so here is the full approved solution: see the evidence above.");
      }
      case "DOUBT_ASSIST" -> {
        if (ev.isEmpty()) { sb.append("INSUFFICIENT_EVIDENCE"); break; }
        sb.append("Draft for the teacher to review. Related approved material the student can be pointed to:");
        for (Evidence e : ev) sb.append(' ').append(e.source()).append(" [").append(e.id()).append("]");
      }
      case "PLAN_EXPLAIN" -> {
        if (ev.isEmpty()) { sb.append("INSUFFICIENT_EVIDENCE"); break; }
        sb.append("This is in your plan because: ").append(ev.get(0).text()).append(" [").append(ev.get(0).id()).append("]");
      }
      case "LANGUAGE_HELP" -> { // not a model: restates the approved text with its citation and says it did not translate
        if (ev.isEmpty()) { sb.append("INSUFFICIENT_EVIDENCE"); break; }
        sb.append("In short (the development helper cannot translate or simplify): ").append(ev.get(0).text()).append(" [").append(ev.get(0).id()).append("]");
      }
      case "TRANSLATE_DRAFT" -> sb.append(r.studentMessage()); // not a translator: returns the strings unchanged, so the pipeline can be exercised honestly
      case "QUESTION_DRAFT" -> {
        if (ev.isEmpty()) { sb.append("INSUFFICIENT_EVIDENCE"); break; }
        String fact = ev.get(0).text().split("(?<=[.!?])\\s+")[0].trim();
        var o = app.neetiitpro.platform.Json.obj().put("stem", "According to the lesson, which of these statements is correct? (Template draft: rewrite it as a real question.)");
        var opts = o.putArray("options");
        opts.addObject().put("id", "A").put("text", fact);
        for (String id : new String[] {"B", "C", "D"}) opts.addObject().put("id", id).put("text", "Placeholder statement " + id + ": replace with a plausible wrong statement.").put("whyWrong", "Placeholder: explain why this is wrong.");
        o.putObject("answerKey").putArray("correct").add("A");
        o.put("solution", "The lesson states: " + fact);
        o.putArray("hints").add("Re-read the lesson section this statement comes from.");
        sb.append(app.neetiitpro.platform.Json.write(o));
      }
      default -> sb.append("INSUFFICIENT_EVIDENCE");
    }
    return new Result(sb.toString(), 0, 0, model());
  }
}
