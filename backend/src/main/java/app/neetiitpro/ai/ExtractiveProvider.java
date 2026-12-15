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
      default -> sb.append("INSUFFICIENT_EVIDENCE");
    }
    return new Result(sb.toString(), 0, 0, model());
  }
}
