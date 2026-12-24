package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** Content tools [CNT-06/07/08/09/10, CUR-07]: assets, media rules, notes, Markdown import, unit and expression checks, source monitoring, interface translations. */
class ContentToolsIT {
  static final String AUTHOR = "author@neetiitpro.local", REVIEWER = "reviewer@neetiitpro.local", APPROVER = "approver@neetiitpro.local", ADMIN = "admin@demo.neetiitpro.local",
      STUDENT = "student@demo.neetiitpro.local", NORTH = "student@north.neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  /** A file that starts with the PNG signature, made unique so each run uploads new bytes. */
  static String png() { byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}; byte[] tail = UUID.randomUUID().toString().getBytes(StandardCharsets.US_ASCII);
    byte[] b = new byte[sig.length + tail.length]; System.arraycopy(sig, 0, b, 0, sig.length); System.arraycopy(tail, 0, b, sig.length, tail.length); return Base64.getEncoder().encodeToString(b); }
  static ObjectNode image(String data) { return o().put("kind", "IMAGE").put("contentType", "image/png").put("dataBase64", data).put("altText", "Trajectory of a ball thrown at 45 degrees").put("rightsNote", "Drawn by the author for NEETIITPro"); }
  static HttpResponse<byte[]> raw(String path, String who) throws Exception {
    return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + path)).header("Authorization", "Bearer " + ApiSupport.token(who)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
  }

  @Test void assetsAreSniffedDescribedAndScoped() throws Exception {
    String data = png();
    var up = call("POST", "/api/v1/studio/assets", AUTHOR, image(data)); assertEquals(201, up.status(), up.body().toString());
    String aid = up.body().get("id").asText();
    assertTrue(call("POST", "/api/v1/studio/assets", AUTHOR, image(data)).body().get("duplicate").asBoolean(), "the same bytes are stored once");
    assertEquals("FILE_TYPE", call("POST", "/api/v1/studio/assets", AUTHOR, image(data).put("contentType", "image/jpeg")).body().get("error").asText(), "declared type must match the bytes");
    String svg = Base64.getEncoder().encodeToString("<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8));
    assertEquals(400, call("POST", "/api/v1/studio/assets", AUTHOR, image(svg).put("contentType", "image/svg+xml")).status(), "no SVG");
    assertEquals(400, call("POST", "/api/v1/studio/assets", AUTHOR, image(png()).put("altText", "")).status(), "images need alt text");
    assertEquals(400, call("POST", "/api/v1/studio/assets", AUTHOR, image(png()).put("rightsNote", "")).status(), "rights note required");
    assertEquals(403, call("POST", "/api/v1/studio/assets", AUTHOR, image(png()).put("kind", "LOGO")).status(), "logos are for institute admins");
    assertEquals(403, call("POST", "/api/v1/studio/assets", ADMIN, image(png())).status(), "learning assets are for content authors");
    var logo = call("POST", "/api/v1/studio/assets", ADMIN, image(png()).put("kind", "LOGO").put("altText", "Demo Academy logo"));
    assertEquals(201, logo.status(), logo.body().toString());
    var served = raw("/api/v1/assets/" + aid, STUDENT);
    assertEquals(200, served.statusCode()); assertEquals("image/png", served.headers().firstValue("Content-Type").orElse(""));
    assertEquals(200, raw("/api/v1/assets/" + logo.body().get("id").asText(), STUDENT).statusCode());
    assertEquals(404, raw("/api/v1/assets/" + logo.body().get("id").asText(), NORTH).statusCode(), "an institute's logo stays inside the institute");
    assertEquals(200, call("PUT", "/api/v1/admin/branding/logo", ADMIN, o().put("assetId", logo.body().get("id").asText())).status());
    assertEquals(400, call("PUT", "/api/v1/admin/branding/logo", ADMIN, o().put("assetId", aid)).status(), "only a LOGO asset of this institute");
    assertTrue(call("GET", "/api/v1/branding", STUDENT, null).body().get("logoUrl").asText().contains(logo.body().get("id").asText()));
    call("PUT", "/api/v1/admin/branding/logo", ADMIN, o().putNull("assetId"));
  }

  @Test void lessonMediaMustBeAccessible() throws Exception {
    String img = call("POST", "/api/v1/studio/assets", AUTHOR, image(png())).body().get("id").asText();
    ObjectNode lesson = o().put("title", "Media rules " + UUID.randomUUID().toString().substring(0, 6)).put("subject", "PHYSICS").put("conceptCode", "PHY.KIN.PROJECTILE");
    ObjectNode body = lesson.putObject("body"); body.putArray("objectives").add("See the path"); body.putArray("flashcards");
    ObjectNode sec = body.putArray("sections").addObject().put("id", "s1").put("title", "Watch"); sec.putArray("modes");
    ObjectNode video = sec.putArray("blocks").addObject().put("type", "video").put("title", "Throwing a ball").put("url", "http://videos.example.org/ball.mp4").put("transcript", "A ball is thrown at forty five degrees and lands far away.");
    var r = call("POST", "/api/v1/studio/lessons", AUTHOR, lesson); assertEquals("MEDIA_RULES", r.body().path("error").asText(), r.body().toString());
    video.put("url", "https://videos.example.org/ball.mp4");
    app.neetiitpro.platform.MediaPolicy.set("");
    assertTrue(call("POST", "/api/v1/studio/lessons", AUTHOR, lesson).body().path("message").asText().contains("MEDIA_ORIGINS"), "the browser would refuse a host that is not allowed");
    app.neetiitpro.platform.MediaPolicy.set("https://videos.example.org");
    try {
    assertEquals("MEDIA_RULES", call("POST", "/api/v1/studio/lessons", AUTHOR, lesson).body().path("error").asText(), "a video needs a captions asset");
    String vtt = Base64.getEncoder().encodeToString(("WEBVTT\n\n00:00.000 --> 00:02.000\nA ball is thrown " + UUID.randomUUID() + "\n").getBytes(StandardCharsets.UTF_8));
    var cap = call("POST", "/api/v1/studio/assets", AUTHOR, o().put("kind", "CAPTIONS").put("contentType", "text/vtt").put("dataBase64", vtt).put("rightsNote", "Written by the author"));
    assertEquals(201, cap.status(), cap.body().toString()); video.put("captionsAssetId", cap.body().get("id").asText());
    ((com.fasterxml.jackson.databind.node.ArrayNode) sec.get("blocks")).addObject().put("type", "image").put("assetId", img).put("caption", "The path");
    ((com.fasterxml.jackson.databind.node.ArrayNode) sec.get("blocks")).addObject().put("type", "simulation").put("kind", "projectile").put("textAlternative", "Change the launch angle and see how far the ball goes.").set("params", o().put("speed", 500));
    assertEquals("MEDIA_RULES", call("POST", "/api/v1/studio/lessons", AUTHOR, lesson).body().path("error").asText(), "simulation defaults out of range");
    ((ObjectNode) sec.get("blocks").get(2).get("params")).put("speed", 20);
    var ok = call("POST", "/api/v1/studio/lessons", AUTHOR, lesson); assertEquals(201, ok.status(), ok.body().toString());
    var csp = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + "/api/v1/health")).GET().build(), HttpResponse.BodyHandlers.discarding()).headers().firstValue("Content-Security-Policy").orElse("");
    assertTrue(csp.contains("media-src 'self' https://videos.example.org"), csp);
    } finally { app.neetiitpro.platform.MediaPolicy.set(""); }
    // the reader gets the image's alt text from the asset
    ObjectNode b2 = (ObjectNode) Json.parse("{\"sections\":[{\"id\":\"s1\",\"blocks\":[{\"type\":\"image\",\"assetId\":\"" + img + "\"}]}]}");
    ApiSupport.db().tx(c -> { app.neetiitpro.content.ContentToolsModule.enrichMedia(c, b2); return null; });
    assertEquals("Trajectory of a ball thrown at 45 degrees", b2.at("/sections/0/blocks/0/alt").asText());
    assertEquals("/api/v1/assets/" + img, b2.at("/sections/0/blocks/0/src").asText());
  }

  @Test void notesImportAndChecks() throws Exception {
    var notes = raw("/api/v1/lessons/lesson-phy-projectile/notes", STUDENT);
    assertEquals(200, notes.statusCode()); String md = new String(notes.body(), StandardCharsets.UTF_8);
    assertTrue(md.startsWith("# ")); assertTrue(md.contains("Source: NEETIITPro lesson lesson-phy-projectile"));

    String src = "# Projectile motion\n\n## The idea\nHorizontal and vertical motions are independent.\n\n$$R = \\frac{u^2 \\sin 2\\theta}{g}$$\n\n**Example: A ball at 20 m/s**\n- Use R formula\nAnswer: 40.8 m\n\n> Mistake: using degrees in radians mode\n";
    assertEquals("RIGHTS_CONFIRMATION", call("POST", "/api/v1/studio/lessons/import-markdown", AUTHOR, o().put("markdown", src)).body().get("error").asText());
    var imp = call("POST", "/api/v1/studio/lessons/import-markdown", AUTHOR, o().put("markdown", src).put("rightsConfirmed", true)).body();
    assertEquals("Projectile motion", imp.get("title").asText());
    String blocks = imp.at("/body/sections/0/blocks").toString();
    assertTrue(blocks.contains("\"equation\"") && blocks.contains("\"example\"") && blocks.contains("\"mistake\""), blocks);
    assertTrue(imp.get("warnings").toString().contains("plain-text reading"));
    assertEquals(403, call("POST", "/api/v1/studio/lessons/import-markdown", STUDENT, o().put("markdown", src).put("rightsConfirmed", true)).status());

    var u = call("POST", "/api/v1/studio/check/units", REVIEWER, o().put("unit", "km/h").put("expectedUnit", "m/s").put("value", 90)).body();
    assertTrue(u.get("sameDimension").asBoolean()); assertEquals(25.0, u.get("convertedValue").asDouble(), 1e-9);
    assertFalse(call("POST", "/api/v1/studio/check/units", REVIEWER, o().put("unit", "N").put("expectedUnit", "J")).body().get("sameDimension").asBoolean());
    assertEquals("UNIT_PARSE", call("POST", "/api/v1/studio/check/units", REVIEWER, o().put("unit", "furlong")).body().get("error").asText());
    assertTrue(call("POST", "/api/v1/studio/check/expressions", AUTHOR, o().put("a", "(x+1)^2").put("b", "x^2+2x+1")).body().get("equivalent").asBoolean());
    assertFalse(call("POST", "/api/v1/studio/check/expressions", AUTHOR, o().put("a", "-x^2").put("b", "x^2")).body().get("equivalent").asBoolean());
    assertEquals(403, call("POST", "/api/v1/studio/check/expressions", STUDENT, o().put("a", "x").put("b", "x")).status());
  }

  @Test void sourceChangesWaitForAPersonsDecision() throws Exception {
    String sid = "it-src-" + UUID.randomUUID().toString().substring(0, 6), url = "https://example.org/" + sid + ".pdf";
    PlanningIT.sql("INSERT INTO sources(id, title, url, publisher, retrieval_status, verification_status) VALUES ('" + sid + "', 'Test bulletin', '" + url + "', 'Test body', 'RETRIEVED', 'VERIFIED_OFFICIAL')");
    AtomicReference<String> doc = new AtomicReference<>("version one");
    var tools = ApiSupport.app().contentTools;
    tools.fetcher((u) -> { if (!u.equals(url)) throw new java.io.IOException("not fetched in tests"); return doc.get().getBytes(StandardCharsets.UTF_8); });
    try {
      assertEquals(403, call("POST", "/api/v1/admin/sources/check", AUTHOR, null).status());
      assertEquals(1, call("POST", "/api/v1/admin/sources/check", APPROVER, null).body().at("/outcomes/FIRST_HASH").asInt());
      assertEquals(1, call("POST", "/api/v1/admin/sources/check", APPROVER, null).body().at("/outcomes/UNCHANGED").asInt());
      doc.set("version two");
      assertEquals(1, call("POST", "/api/v1/admin/sources/check", APPROVER, null).body().at("/outcomes/CHANGED").asInt());
      assertEquals("VERIFIED_OFFICIAL", ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT verification_status FROM sources WHERE id = ?", sid).get().str("verification_status")), "nothing is applied automatically");
      long check = -1; for (JsonNode k : call("GET", "/api/v1/admin/source-checks", REVIEWER, null).body().get("checks")) if (k.get("sourceId").asText().equals(sid) && k.get("outcome").asText().equals("CHANGED")) check = k.get("id").asLong();
      assertTrue(check > 0);
      assertEquals(400, call("POST", "/api/v1/admin/source-checks/" + check + "/decision", APPROVER, o().put("decision", "IGNORE")).status());
      assertEquals(404, call("POST", "/api/v1/admin/source-checks/99999999999999999999/decision", APPROVER, o().put("decision", "NO_SYLLABUS_CHANGE")).status());
      assertEquals(200, call("POST", "/api/v1/admin/source-checks/" + check + "/decision", APPROVER, o().put("decision", "REIMPORT_NEEDED")).status());
      assertEquals("UNVERIFIED", ApiSupport.db().tx(c -> app.neetiitpro.platform.Db.one(c, "SELECT verification_status FROM sources WHERE id = ?", sid).get().str("verification_status")));
      assertEquals(409, call("POST", "/api/v1/admin/source-checks/" + check + "/decision", APPROVER, o().put("decision", "NO_SYLLABUS_CHANGE")).status(), "decided once");
    } finally {
      tools.fetcher(app.neetiitpro.content.ContentToolsModule.httpFetcher());
      PlanningIT.sql("DELETE FROM source_checks WHERE source_id = '" + sid + "' OR detail LIKE '%not fetched in tests%'");
      PlanningIT.sql("DELETE FROM sources WHERE id = '" + sid + "'");
    }
  }

  @Test void translationsNeedMatchingPlaceholdersAndASecondPerson() throws Exception {
    String key = "page.welcome";
    PlanningIT.sql("DELETE FROM ui_strings WHERE key = '" + key + "' AND language = 'te'");
    var list = call("GET", "/api/v1/studio/ui-strings/te", REVIEWER, null).body();
    assertTrue(list.get("total").asInt() > 20, "English strings are loaded from the seed folder");
    assertEquals(404, call("PUT", "/api/v1/studio/ui-strings/fr/" + key, AUTHOR, o().put("text", "Bienvenue")).status());
    assertEquals(404, call("PUT", "/api/v1/studio/ui-strings/te/no.such", AUTHOR, o().put("text", "x")).status());
    assertEquals("PLACEHOLDERS", call("PUT", "/api/v1/studio/ui-strings/te/" + key, AUTHOR, o().put("text", "స్వాగతం")).body().get("error").asText());
    assertEquals(200, call("PUT", "/api/v1/studio/ui-strings/te/" + key, AUTHOR, o().put("text", "స్వాగతం, {name}")).status());
    var pub = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + "/api/v1/i18n/te")).GET().build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(200, pub.statusCode(), "public, no sign-in"); assertFalse(pub.body().contains("స్వాగతం"), "drafts are not served");
    assertEquals(403, call("POST", "/api/v1/studio/ui-strings/te/" + key + "/approve", AUTHOR, null).status());
    PlanningIT.sql("UPDATE ui_strings SET translator_id = (SELECT id FROM users WHERE email = '" + REVIEWER + "') WHERE key = '" + key + "' AND language = 'te'");
    assertEquals(403, call("POST", "/api/v1/studio/ui-strings/te/" + key + "/approve", REVIEWER, null).status(), "not one's own translation");
    assertEquals(200, call("POST", "/api/v1/studio/ui-strings/te/" + key + "/approve", APPROVER, null).status());
    pub = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + "/api/v1/i18n/te")).GET().build(), HttpResponse.BodyHandlers.ofString());
    assertTrue(pub.body().contains("స్వాగతం"));
    PlanningIT.sql("DELETE FROM ui_strings WHERE key = '" + key + "' AND language = 'te'");
  }

  @Test void largeUploadsArriveWholeAndOversizedRequestsAreRefused() throws Exception {
    byte[] big = new byte[1_500_000]; new java.util.Random(7).nextBytes(big);
    byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}; System.arraycopy(sig, 0, big, 0, sig.length);
    var up = call("POST", "/api/v1/studio/assets", AUTHOR, image(Base64.getEncoder().encodeToString(big)));
    assertEquals(201, up.status(), "a 1.5 MB image (2 MB base64) is not cut short: " + up.body());
    var served = raw("/api/v1/assets/" + up.body().get("id").asText(), STUDENT);
    assertEquals(big.length, served.body().length);
    String huge = "{\"body\":\"" + "x".repeat(1_100_000) + "\"}";
    var r = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + "/api/v1/me/notes")).header("Authorization", "Bearer " + ApiSupport.token(STUDENT))
        .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(huge)).build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(413, r.statusCode(), "other requests keep the 1 MB limit, and say so");
  }
}
