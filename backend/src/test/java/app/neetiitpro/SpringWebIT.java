package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** The Spring MVC web adapter (ARC-04): the mapped routes are exactly the published contract, and the edge rules still hold. */
class SpringWebIT {
  private static final HttpClient HTTP = HttpClient.newHttpClient();

  @Test void everyContractRouteIsMappedAndNothingElse() throws Exception {
    App app = ApiSupport.app();
    var spec = Json.parse(Files.readString(Path.of("../packages/contracts/openapi.json")));
    Set<String> documented = new TreeSet<>(); // the spec lists paths under its server URL /api/v1
    spec.get("paths").fields().forEachRemaining(e -> e.getValue().fieldNames().forEachRemaining(m -> documented.add(m.toUpperCase() + " /api/v1" + e.getKey())));
    assertEquals(documented, app.http.routes());
    assertTrue(documented.size() >= 347, "contract shrank: " + documented.size());
  }

  @Test void unknownRoutesWrongMethodsAndGzipBehaveAsBefore() throws Exception {
    ApiSupport.app();
    String base = ApiSupport.baseUrl();
    var nf = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/no-such-route")).GET().build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(404, nf.statusCode());
    assertEquals("NOT_FOUND", Json.parse(nf.body()).get("error").asText());
    assertEquals("nosniff", nf.headers().firstValue("X-Content-Type-Options").orElse(""));
    assertTrue(nf.headers().firstValue("Content-Security-Policy").orElse("").contains("frame-ancestors 'none'"));

    var wm = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/health")).header("Content-Type", "application/json").DELETE().build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(405, wm.statusCode());
    assertEquals("METHOD_NOT_ALLOWED", Json.parse(wm.body()).get("error").asText());

    var slash = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/health/")).GET().build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(404, slash.statusCode(), "no trailing-slash matching, as before");

    String tok = ApiSupport.token(PlanningIT.newStudent("springweb"));
    var gz = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/lessons/lesson-bio-cell")).header("Authorization", "Bearer " + tok)
        .header("Accept-Encoding", "gzip").GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    assertEquals(200, gz.statusCode());
    assertEquals("gzip", gz.headers().firstValue("Content-Encoding").orElse(""));
    try (var in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(gz.body()))) {
      assertEquals("lesson-bio-cell", Json.parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).path("id").asText());
    }
  }
}
