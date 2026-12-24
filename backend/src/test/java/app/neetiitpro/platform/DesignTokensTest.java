package app.neetiitpro.platform;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** ARC-03: web CSS and the mobile theme are generated from one token file and must not drift from it or from each other. */
class DesignTokensTest {
  static final Path ROOT = Path.of("..");

  @Test void generatedFilesCarryEveryToken() throws Exception {
    var t = Json.parse(Files.readString(ROOT.resolve("packages/design-tokens/tokens.json")));
    String css = Files.readString(ROOT.resolve("frontend/web/src/tokens.css")), ts = Files.readString(ROOT.resolve("frontend/mobile/src/tokens.ts"));
    assertTrue(css.startsWith("/* GENERATED") && ts.startsWith("// GENERATED"), "generated files say so");
    for (String scheme : new String[] {"light", "dark", "contrastLight", "contrastDark"})
      t.path("color").path(scheme).fields().forEachRemaining(e -> assertTrue(css.contains("--" + e.getKey() + ": " + e.getValue().asText() + ";"), scheme + " " + e.getKey() + " missing from tokens.css; run node scripts/gen-tokens.mjs"));
    Map<String, String> light = new TreeMap<>(); t.path("color").path("light").fields().forEachRemaining(e -> light.put(e.getKey(), e.getValue().asText()));
    for (var e : light.entrySet()) {
      String k = e.getKey().equals("paper") ? "bg" : e.getKey().equals("ink-2") ? "ink2" : camel(e.getKey());
      assertTrue(ts.contains(k + ": \"" + e.getValue() + "\""), "light " + k + " missing from mobile tokens.ts; run node scripts/gen-tokens.mjs");
    }
    String styles = Files.readString(ROOT.resolve("frontend/web/src/styles.css"));
    assertTrue(styles.startsWith("@import \"./tokens.css\""), "styles.css takes its variables from the generated file");
    assertFalse(styles.matches("(?s).*--teal:\\s*#.*"), "no colour values are defined by hand in styles.css");
    String app = Files.readString(ROOT.resolve("frontend/mobile/App.tsx"));
    assertFalse(app.matches("(?s).*const light = \\{.*"), "the mobile app has no hand-written palette any more");
  }

  static String camel(String k) { StringBuilder b = new StringBuilder(); boolean up = false; for (char ch : k.toCharArray()) { if (ch == '-') { up = true; continue; } b.append(up ? Character.toUpperCase(ch) : ch); up = false; } return b.toString(); }
}
