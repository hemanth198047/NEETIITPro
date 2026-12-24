package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

/** Phase 9: syllabus maps are imported with the official document's hash, checked by someone else, and signed off. */
class SyllabusIT {
  static final String PLATFORM = "platform.admin@neetiitpro.local", APPROVER = "approver@neetiitpro.local", REVIEWER = "reviewer@neetiitpro.local", PID = "JEE_ADVANCED-2027";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static ObjectNode map(String sha) {
    ObjectNode b = o().put("examCode", "JEE_ADVANCED").put("year", 2027);
    b.putObject("source").put("title", "JEE (Advanced) 2027 Syllabus").put("url", "https://jeeadv.ac.in/syllabus.pdf").put("publisher", "IIT (organising institute)").put("sha256", sha).put("retrievedOn", "2026-10-05");
    var n = b.putArray("nodes");
    n.addObject().put("id", "PHY").put("level", "SUBJECT").put("subject", "PHYSICS").put("title", "Physics");
    n.addObject().put("id", "PHY.MECH").put("parentId", "PHY").put("level", "UNIT").put("subject", "PHYSICS").put("title", "Mechanics");
    n.addObject().put("id", "PHY.MECH.PROJ").put("parentId", "PHY.MECH").put("level", "TOPIC").put("subject", "PHYSICS").put("title", "Projectile motion");
    n.addObject().put("id", "PHY.MECH.FRIC").put("parentId", "PHY.MECH").put("level", "TOPIC").put("subject", "PHYSICS").put("title", "Friction");
    return b;
  }

  @Test void importCheckCorrectMapAndSignOff() throws Exception {
    String sha = "a".repeat(64);
    try {
      assertEquals("SOURCE_HASH_REQUIRED", call("POST", "/api/v1/studio/syllabus/import", PLATFORM, map("not-a-hash")).body().get("error").asText());
      ObjectNode orphan = map(sha); ((ObjectNode) orphan.get("nodes").get(2)).put("parentId", "NOPE");
      assertEquals("BAD_NODE", call("POST", "/api/v1/studio/syllabus/import", PLATFORM, orphan).body().get("error").asText());
      assertEquals(403, call("POST", "/api/v1/studio/syllabus/import", REVIEWER, map(sha)).status());
      var imp = call("POST", "/api/v1/studio/syllabus/import", PLATFORM, map(sha)); assertEquals(201, imp.status(), imp.body().toString());
      assertEquals("DRAFT", imp.body().get("status").asText()); assertTrue(imp.body().get("label").asText().contains("provisional"), "copied exam rules are labelled");
      assertEquals(4, imp.body().get("nodes").asInt()); assertEquals(2, imp.body().get("objectives").asInt()); assertEquals(0, imp.body().get("verified").asInt());
      assertEquals(201, call("POST", "/api/v1/studio/syllabus/import", PLATFORM, map(sha)).status(), "re-import allowed while nothing is checked");

      String a = PID + ":PHY.MECH.PROJ";
      ObjectNode v = o(); v.putArray("nodeIds").add(PID + ":PHY").add(PID + ":PHY.MECH").add(a).add(PID + ":PHY.MECH.FRIC");
      assertEquals("CONFIRMATION_REQUIRED", call("POST", "/api/v1/studio/syllabus/" + PID + "/verify", REVIEWER, v).body().get("error").asText());
      v.put("comparedWithOfficialDocument", true);
      PlanningIT.sql("INSERT INTO user_roles(user_id, role) SELECT id, 'CONTENT_REVIEWER' FROM users WHERE email = '" + PLATFORM + "' ON CONFLICT DO NOTHING");
      try { assertEquals(403, call("POST", "/api/v1/studio/syllabus/" + PID + "/verify", PLATFORM, v).status(), "the importer cannot check their own map"); }
      finally { PlanningIT.sql("DELETE FROM user_roles WHERE role = 'CONTENT_REVIEWER' AND user_id = (SELECT id FROM users WHERE email = '" + PLATFORM + "')"); }
      assertEquals(4, call("POST", "/api/v1/studio/syllabus/" + PID + "/verify", REVIEWER, v).body().get("verified").asInt());
      assertEquals("CHECKS_IN_PROGRESS", call("POST", "/api/v1/studio/syllabus/import", PLATFORM, map(sha)).body().get("error").asText(), "checked work is not overwritten");

      var corr = call("PUT", "/api/v1/studio/syllabus/" + PID + "/nodes/" + a, REVIEWER, o().put("title", "Projectile motion (2D)"));
      assertEquals(3, corr.body().get("verified").asInt(), "a correction sends that entry back for checking");
      assertEquals("NOT_ALL_VERIFIED", call("POST", "/api/v1/studio/syllabus/" + PID + "/sign-off", APPROVER, o().put("confirm", true)).body().get("error").asText());
      ObjectNode one = o().put("comparedWithOfficialDocument", true); one.putArray("nodeIds").add(a);
      assertEquals(403, call("POST", "/api/v1/studio/syllabus/" + PID + "/verify", REVIEWER, one).status(), "the corrector cannot check their own correction");
      assertEquals(4, call("POST", "/api/v1/studio/syllabus/" + PID + "/verify", APPROVER, one).body().get("verified").asInt());

      ObjectNode cm = o(); cm.putArray("concepts").addObject().put("code", "PHY.KIN.PROJECTILE");
      assertEquals(1, call("PUT", "/api/v1/studio/syllabus/" + PID + "/nodes/" + a + "/concepts", APPROVER, cm).body().get("objectivesMapped").asInt());
      ObjectNode bad = o(); bad.putArray("concepts").addObject().put("code", "BIO.CELL.NEW").put("title", "x");
      assertEquals(400, call("PUT", "/api/v1/studio/syllabus/" + PID + "/nodes/" + a + "/concepts", APPROVER, bad).status(), "a physics objective cannot be mapped to a biology concept");
      ObjectNode nw = o(); nw.putArray("concepts").addObject().put("code", "PHY.MECH.FRICTION_P9").put("title", "Static and kinetic friction");
      assertEquals(2, call("PUT", "/api/v1/studio/syllabus/" + PID + "/nodes/" + PID + ":PHY.MECH.FRIC/concepts", APPROVER, nw).body().get("objectivesMapped").asInt(), "new concepts are created on the way");

      assertEquals("CONFIRMATION_REQUIRED", call("POST", "/api/v1/studio/syllabus/" + PID + "/sign-off", APPROVER, o()).body().get("error").asText());
      var signed = call("POST", "/api/v1/studio/syllabus/" + PID + "/sign-off", APPROVER, o().put("confirm", true)); assertEquals("VERIFIED", signed.body().get("status").asText(), signed.body().toString());
      assertEquals("PROFILE_VERIFIED", call("POST", "/api/v1/studio/syllabus/import", PLATFORM, map(sha)).body().get("error").asText());
      assertTrue(call("GET", "/api/v1/launch/readiness", APPROVER, null).body().toString().contains("Profile JEE_ADVANCED-2027 is VERIFIED"));
    } finally {
      PlanningIT.sql("DELETE FROM syllabus_concept_map WHERE syllabus_node_id LIKE '" + PID + ":%'");
      for (int i = 0; i < 4; i++) PlanningIT.sql("DELETE FROM syllabus_nodes x WHERE exam_profile_id = '" + PID + "' AND NOT EXISTS (SELECT 1 FROM syllabus_nodes k WHERE k.parent_id = x.id)");
      PlanningIT.sql("DELETE FROM exam_profiles WHERE id = '" + PID + "'"); PlanningIT.sql("DELETE FROM concepts WHERE code = 'PHY.MECH.FRICTION_P9'");
    }
  }
}
