package app.neetiitpro.content;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** The web app bundles its own copy of the English interface strings (its image is built from frontend/web only). They must not drift. */
class UiStringsTest {
  @Test void webCopyMatchesTheSeedFile() throws Exception {
    Path seed = Path.of("../content/seed/ui/en.json"), web = Path.of("../frontend/web/src/i18n/en.json");
    assertEquals(Files.readString(seed), Files.readString(web), "copy content/seed/ui/en.json to frontend/web/src/i18n/en.json");
    var en = Json.parse(Files.readString(seed));
    en.fields().forEachRemaining(e -> {
      assertTrue(e.getKey().matches("[a-z]+\\.[a-zA-Z]+"), "key format: " + e.getKey());
      assertFalse(e.getValue().asText().isBlank(), "blank string: " + e.getKey());
    });
  }
}
