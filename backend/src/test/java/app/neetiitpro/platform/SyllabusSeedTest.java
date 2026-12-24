package app.neetiitpro.platform;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Update 11: the seed carries the complete syllabus of each exam and a notes page for every chapter. These checks keep it whole:
 *  the official unit counts, topics under every chapter, notes for every chapter, well-formed recall questions, and the
 *  generated files matching content/authoring (scripts/gen-content.py). */
class SyllabusSeedTest {
  static final Path SEED = Path.of("..", "content", "seed");

  static JsonNode read(String p) throws Exception { return Json.parse(Files.readString(SEED.resolve(p))); }

  static Map<String, Integer> unitsPerSubject(JsonNode s) {
    Map<String, Integer> m = new TreeMap<>();
    for (JsonNode n : s.get("nodes")) if (n.get("level").asText().equals("UNIT")) m.merge(n.get("subject").asText(), 1, Integer::sum);
    return m;
  }

  @Test void officialUnitCounts() throws Exception {
    assertEquals(Map.of("BIOLOGY", 10, "CHEMISTRY", 20, "PHYSICS", 20), unitsPerSubject(read("syllabus/neet_ug_2026.json")), "NEET-UG: 20 Physics, 20 Chemistry, 10 Biology units");
    assertEquals(Map.of("CHEMISTRY", 20, "MATHEMATICS", 14, "PHYSICS", 20), unitsPerSubject(read("syllabus/jee_main_2026.json")), "JEE Main: 20 Physics, 20 Chemistry, 14 Mathematics units");
    var adv = unitsPerSubject(read("syllabus/jee_advanced_2026.json"));
    assertEquals(Set.of("CHEMISTRY", "MATHEMATICS", "PHYSICS"), adv.keySet(), "JEE Advanced has the three subjects");
  }

  @Test void everyChapterHasTopicsAndNotes() throws Exception {
    Map<String, JsonNode> notesByConcept = new HashMap<>();
    try (var files = Files.list(SEED.resolve("packages"))) {
      for (Path f : files.filter(x -> x.getFileName().toString().startsWith("notes-")).toList()) {
        JsonNode l = Json.parse(Files.readString(f)).get("lesson");
        assertEquals("AI_DRAFT", l.get("provenance").asText(), f + " is marked as an AI draft");
        assertNull(notesByConcept.put(l.get("conceptCode").asText(), l), "one notes page per concept: " + f);
      }
    }
    assertTrue(notesByConcept.size() >= 90, "chapter notes present: " + notesByConcept.size());
    Set<String> concepts = new HashSet<>();
    for (JsonNode c : read("concepts.json").get("concepts")) concepts.add(c.get("code").asText());
    for (String file : List.of("neet_ug_2026.json", "jee_main_2026.json", "jee_advanced_2026.json")) {
      JsonNode s = read("syllabus/" + file);
      Map<String, Integer> children = new HashMap<>();
      Set<String> ids = new HashSet<>();
      for (JsonNode n : s.get("nodes")) {
        assertTrue(ids.add(n.get("id").asText()), file + " duplicate id " + n.get("id"));
        if (!n.get("parentId").isNull()) children.merge(n.get("parentId").asText(), 1, Integer::sum);
        assertEquals("EXTRACTED_PENDING_REVIEW", n.get("verification").asText(), "nothing is presented as verified: " + n.get("id"));
      }
      for (JsonNode n : s.get("nodes")) {
        if (!n.has("concepts")) continue;
        String id = n.get("id").asText();
        assertTrue(children.getOrDefault(id, 0) > 0, file + " " + id + " has topics");
        for (JsonNode k : n.get("concepts")) assertTrue(concepts.contains(k.asText()), file + " " + id + " maps to a known concept " + k);
        assertTrue(notesByConcept.containsKey(n.get("concepts").get(0).asText()), file + " " + id + " has chapter notes");
      }
    }
    for (var e : notesByConcept.entrySet()) {
      JsonNode b = e.getValue().get("body"), rc = b.get("recallCheck");
      Set<String> opts = new HashSet<>();
      rc.get("options").forEach(o -> opts.add(o.get("id").asText()));
      assertEquals(Set.of("A", "B", "C", "D"), opts, e.getKey() + " recall check has four options");
      assertTrue(opts.contains(rc.get("correct").asText()) && !rc.get("explanation").asText().isBlank(), e.getKey() + " recall check has a key and explanation");
      assertTrue(b.get("sections").size() >= 4, e.getKey() + " has the core sections");
    }
  }

  @Test void generatedFilesMatchTheAuthoringSources() throws Exception {
    // The generator is Python; where Python is available (CI, the dev machine) its --check must pass.
    ProcessBuilder pb = new ProcessBuilder("python3", "scripts/gen-content.py", "--check").directory(Path.of("..").toFile()).redirectErrorStream(true);
    Process p;
    try { p = pb.start(); } catch (java.io.IOException noPython) { System.out.println("SyllabusSeedTest: python3 not found; generator check skipped"); return; }
    String out = new String(p.getInputStream().readAllBytes());
    assertEquals(0, p.waitFor(), out);
  }
}
