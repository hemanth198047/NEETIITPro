package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** [ASM-05] deeper scorecards: timing, confidence calibration and error causes, visible to the student and the class teacher only. */
class ScorecardIT {
  static final String TEACHER = "teacher@demo.neetiitpro.local", PARENT = "parent@demo.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }

  @Test void scorecardShowsTimingCalibrationAndCausesToTheRightPeople() throws Exception {
    String tag = UUID.randomUUID().toString().substring(0, 6);
    String cid = ClassroomIT.newClass(TEACHER, "Scorecard class " + tag), s = PlanningIT.newStudent("card"), outsider = PlanningIT.newStudent("card-out");
    ClassroomIT.roster(TEACHER, cid, s);
    String tid = AssignmentIT.createTest("Scorecard test " + tag, 600, 2, 2);
    var asg = call("POST", "/api/v1/teacher/assignments", TEACHER, o().put("testId", tid).put("classId", cid).put("opensAt", Instant.now().minusSeconds(60).toString())
        .put("closesAt", Instant.now().plusSeconds(900).toString()).put("solutionRelease", "AFTER_SUBMIT"));
    assertEquals(201, asg.status(), asg.body().toString());
    var start = call("POST", "/api/v1/tests/" + tid + "/attempts", s, null);
    assertEquals(201, start.status(), start.body().toString());
    String aid = start.body().get("attemptId").asText();
    var view = call("GET", "/api/v1/attempts/" + aid, s, null).body();
    JsonNode items = view.get("items"); assertTrue(items.size() >= 3, view.toString());

    var early = call("GET", "/api/v1/attempts/" + aid + "/scorecard", s, null).body();
    assertFalse(early.get("available").asBoolean(), "nothing before submitting");

    JsonNode q0 = items.get(0).get("question"), q1 = items.get(1).get("question");
    assertEquals(400, call("PUT", "/api/v1/attempts/" + aid + "/responses/" + q0.get("id").asText(), s, answerFor(q0, 1).put("confidence", "SURE")).status());
    assertEquals(200, call("PUT", "/api/v1/attempts/" + aid + "/responses/" + q0.get("id").asText(), s, answerFor(q0, 2).put("confidence", "HIGH")).status());
    assertEquals(200, call("PUT", "/api/v1/attempts/" + aid + "/responses/" + q1.get("id").asText(), s, answerFor(q1, 3).put("confidence", "LOW")).status());
    assertEquals("HIGH", call("GET", "/api/v1/attempts/" + aid, s, null).body().at("/items/0/confidence").asText(), "the confidence is echoed back");
    assertEquals(200, call("POST", "/api/v1/attempts/" + aid + "/submit", s, null).status());

    var card = call("GET", "/api/v1/attempts/" + aid + "/scorecard", s, null);
    assertEquals(200, card.status(), card.body().toString());
    JsonNode c = card.body();
    assertTrue(c.get("available").asBoolean()); assertTrue(c.get("perQuestionReleased").asBoolean());
    assertEquals(items.size(), c.at("/timing/items").size());
    assertTrue(c.at("/timing/note").asText().contains("Estimated"));
    assertEquals(items.size() - 2, c.at("/timing/untrackedQuestions").asInt(), "only saved answers carry time");
    int answered = 0; for (JsonNode l : c.at("/calibration/levels")) { answered += l.get("answered").asInt(); assertEquals("TOO_FEW", l.get("verdict").asText()); }
    assertEquals(2, answered);
    JsonNode lost = c.at("/errorCauses/items"); assertTrue(lost.size() >= items.size() - 2, "unanswered questions are listed as lost");
    String lostQ = null; for (JsonNode l : lost) if (l.get("outcome").asText().equals("UNANSWERED")) lostQ = l.get("questionId").asText();
    assertNotNull(lostQ);

    assertEquals(400, call("PUT", "/api/v1/attempts/" + aid + "/error-causes/" + lostQ, s, o().put("cause", "BAD_LUCK")).status());
    assertEquals(404, call("PUT", "/api/v1/attempts/" + aid + "/error-causes/q-not-in-test", s, o().put("cause", "OTHER")).status());
    assertEquals(200, call("PUT", "/api/v1/attempts/" + aid + "/error-causes/" + lostQ, s, o().put("cause", "TIME_PRESSURE").put("note", "Spent too long on the first two")).status());
    var tagged = call("GET", "/api/v1/attempts/" + aid + "/scorecard", s, null).body();
    assertEquals(1, tagged.at("/errorCauses/summary/TIME_PRESSURE").asInt());

    var teacher = call("GET", "/api/v1/attempts/" + aid + "/scorecard", TEACHER, null);
    assertEquals(200, teacher.status(), "the class teacher may read it");
    assertEquals(403, call("PUT", "/api/v1/attempts/" + aid + "/error-causes/" + lostQ, TEACHER, o().put("cause", "OTHER")).status(), "causes are the student's own");
    assertEquals(404, call("GET", "/api/v1/attempts/" + aid + "/scorecard", outsider, null).status());
    assertEquals(403, call("GET", "/api/v1/attempts/" + aid + "/scorecard", PARENT, null).status(), "parents never see individual answers");
    assertEquals(200, call("DELETE", "/api/v1/attempts/" + aid + "/error-causes/" + lostQ, s, null).status());

    var cal = call("GET", "/api/v1/me/calibration", s, null).body();
    assertEquals(3, cal.get("levels").size()); assertTrue(cal.toString().contains("fromTests"));
  }

  static ObjectNode answerFor(JsonNode q, long seq) {
    ObjectNode b = o().put("clientSeq", seq).put("clientEventId", UUID.randomUUID().toString());
    if (q.get("qtype").asText().equals("NUMERIC")) b.set("answer", o().put("value", "1"));
    else b.set("answer", o().set("selected", Json.arr().add(q.get("options").get(0).get("id").asText())));
    return b;
  }
}
