package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.content.PdfImportModule;
import app.neetiitpro.platform.Json;
import app.neetiitpro.platform.UploadScanner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

/** DBT-01 malware scanning of uploads (fake clamd only) and CNT-07 PDF import with an optional OCR service (fake only). */
class ScanPdfIT {
  static final String AUTHOR = QualityIT.AUTHOR;
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static final byte[] PNG = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

  /** A fake clamd: reads one INSTREAM request and answers with the reply; counts the bytes it was sent. */
  static ServerSocket fakeClamd(String reply, AtomicInteger bytesSeen) throws Exception {
    ServerSocket ss = new ServerSocket(0);
    Thread t = new Thread(() -> {
      while (!ss.isClosed()) try (Socket s = ss.accept()) {
        var in = new DataInputStream(s.getInputStream());
        byte[] cmd = new byte[10]; in.readFully(cmd);
        assertEquals("zINSTREAM\0", new String(cmd, StandardCharsets.US_ASCII));
        for (int n; (n = in.readInt()) > 0; ) { in.readFully(new byte[n]); bytesSeen.addAndGet(n); }
        s.getOutputStream().write((reply + "\0").getBytes(StandardCharsets.US_ASCII));
      } catch (Exception e) { /* closed */ }
    });
    t.setDaemon(true); t.start();
    return ss;
  }

  static ObjectNode photoDoubt() {
    ObjectNode b = o().put("subject", "PHYSICS").put("title", "Projectile range doubt").put("body", "Why does 45 degrees give the maximum range on level ground?");
    b.putObject("attachment").put("contentType", "image/png").put("dataBase64", Base64.getEncoder().encodeToString(PNG));
    return b;
  }

  @Test void uploadsAreScannedAndRefusedWhenInfectedOrUnscannable() throws Exception {
    String student = PlanningIT.newStudent("av");
    ObjectNode asset = o().put("kind", "IMAGE").put("contentType", "image/png").put("altText", "A single test pixel").put("rightsNote", "Made by the test suite").put("dataBase64", Base64.getEncoder().encodeToString(PNG));
    try {
      UploadScanner.use(null, 0, 0);
      var plain = call("POST", "/api/v1/studio/assets", AUTHOR, asset.deepCopy().put("altText", "Unscanned pixel " + System.nanoTime()));
      assertTrue(plain.status() == 201 || plain.status() == 200, plain.body().toString());

      AtomicInteger seen = new AtomicInteger();
      try (ServerSocket clean = fakeClamd("stream: OK", seen)) {
        UploadScanner.use("127.0.0.1", clean.getLocalPort(), 3000);
        // different bytes from the first upload, so the duplicate check does not short-cut it
        var ok = call("POST", "/api/v1/studio/assets", AUTHOR, asset.deepCopy().put("dataBase64", Base64.getEncoder().encodeToString(withComment(PNG))));
        assertEquals(201, ok.status(), ok.body().toString()); assertEquals("CLEAN", ok.body().get("scanStatus").asText());
        assertTrue(seen.get() > 0, "the bytes really went to the scanner");
        long cleanBefore = PrivacyIT.count("SELECT count(*) AS n FROM doubt_attachments WHERE scan_status = 'CLEAN'");
        var d = call("POST", "/api/v1/doubts", student, photoDoubt()); assertEquals(201, d.status(), d.body().toString());
        assertEquals(cleanBefore + 1, PrivacyIT.count("SELECT count(*) AS n FROM doubt_attachments WHERE scan_status = 'CLEAN'"), "the doubt photo is recorded as scanned");
      }
      try (ServerSocket bad = fakeClamd("stream: Eicar-Test-Signature FOUND", new AtomicInteger())) {
        UploadScanner.use("127.0.0.1", bad.getLocalPort(), 3000);
        long before = PrivacyIT.count("SELECT count(*) AS n FROM doubt_attachments");
        var r = call("POST", "/api/v1/doubts", student, photoDoubt());
        assertEquals(422, r.status()); assertEquals("MALWARE_DETECTED", r.body().get("error").asText());
        assertEquals(before, PrivacyIT.count("SELECT count(*) AS n FROM doubt_attachments"), "nothing stored");
        assertEquals(422, call("POST", "/api/v1/studio/assets", AUTHOR, asset.deepCopy().put("dataBase64", Base64.getEncoder().encodeToString(withComment(withComment(PNG))))).status());
      }
      int dead; try (ServerSocket s = new ServerSocket(0)) { dead = s.getLocalPort(); }
      UploadScanner.use("127.0.0.1", dead, 1000);
      var down = call("POST", "/api/v1/doubts", student, photoDoubt());
      assertEquals(503, down.status(), "fails closed when the scanner is configured but unreachable"); assertEquals("SCANNER_UNAVAILABLE", down.body().get("error").asText());
    } finally { UploadScanner.use(null, 0, 0); }
    assertThrows(IllegalStateException.class, () -> UploadScanner.configure("clamd", "", null));
    assertThrows(IllegalStateException.class, () -> UploadScanner.configure("virustotal", "x", null));
    assertThrows(IllegalStateException.class, () -> UploadScanner.configure("clamd", "localhost", "99999"));
    UploadScanner.configure("none", null, null);
  }

  /** The same PNG with a trailing byte: still a PNG to the type check, but new bytes (and a new checksum). */
  static byte[] withComment(byte[] png) { byte[] out = new byte[png.length + 1]; System.arraycopy(png, 0, out, 0, png.length); out[png.length] = 0; return out; }

  static byte[] pdf(String[] lines, boolean blankSecondPage) throws Exception {
    try (PDDocument doc = new PDDocument(); var bos = new ByteArrayOutputStream()) {
      PDPage page = new PDPage(); doc.addPage(page);
      try (var cs = new PDPageContentStream(doc, page)) {
        cs.beginText(); cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11); cs.setLeading(14); cs.newLineAtOffset(50, 740);
        for (String l : lines) { cs.showText(l); cs.newLine(); }
        cs.endText();
      }
      if (blankSecondPage) doc.addPage(new PDPage());
      doc.save(bos); return bos.toByteArray();
    }
  }

  @Test void pdfImportReadsTheTextLayerAndUsesOcrOnlyWhenConfigured() throws Exception {
    String[] paper = {"Instructions: answer all questions.", "1. A body is thrown up with speed 20 m/s. Taking g = 10 m/s^2, the maximum height is",
        "(A) 10 m (B) 20 m (C) 30 m (D) 40 m", "Answer: B", "Solution: h = u^2 / 2g = 400 / 20 = 20 m.",
        "2. Which quantities are vectors?", "(A) velocity", "(B) speed", "(C) displacement", "(D) mass", "Answer: A, C",
        "Solution: Velocity and displacement have direction; speed and mass do not.", "3. Find the range in metres of a projectile with u = 10 m/s at 45 degrees (g = 10).", "Ans: 10"};
    ObjectNode req = o().put("rightsConfirmed", true).put("dataBase64", Base64.getEncoder().encodeToString(pdf(paper, true)));
    req.putObject("defaults").put("subject", "PHYSICS").put("conceptCode", QualityIT.CONCEPT);
    assertEquals(400, call("POST", "/api/v1/studio/import/pdf", AUTHOR, req.deepCopy().put("rightsConfirmed", false)).status());
    assertEquals(400, call("POST", "/api/v1/studio/import/pdf", AUTHOR, req.deepCopy().put("dataBase64", Base64.getEncoder().encodeToString("hello".getBytes()))).status(), "not a PDF");
    assertEquals(403, call("POST", "/api/v1/studio/import/pdf", "student@demo.neetiitpro.local", req).status());
    var r = call("POST", "/api/v1/studio/import/pdf", AUTHOR, req);
    assertEquals(200, r.status(), r.body().toString());
    JsonNode b = r.body();
    assertEquals("TEXT_LAYER", b.at("/pages/0/source").asText()); assertEquals("NEEDS_OCR", b.at("/pages/1/source").asText());
    assertTrue(b.get("warnings").toString().contains("No OCR service is configured"));
    assertEquals(3, b.get("questions").size(), b.get("questions").toString());
    JsonNode q1 = b.at("/questions/0");
    assertEquals("SINGLE", q1.get("qtype").asText()); assertEquals(4, q1.get("options").size()); assertEquals("20 m", q1.at("/options/1/text").asText());
    assertEquals("B", q1.at("/answerKey/correct/0").asText()); assertTrue(q1.get("solution").asText().startsWith("h = u^2"));
    assertEquals(0, q1.get("needsReview").size(), q1.toString());
    JsonNode q2 = b.at("/questions/1"); assertEquals("MULTI", q2.get("qtype").asText()); assertEquals(2, q2.at("/answerKey/correct").size());
    JsonNode q3 = b.at("/questions/2"); assertEquals("NUMERIC", q3.get("qtype").asText()); assertEquals("10", q3.at("/answerKey/value").asText());
    assertTrue(q3.get("needsReview").toString().contains("tolerance")); assertTrue(q3.get("needsReview").toString().contains("solution"));
    // the drafts are accepted by the existing import preview, which applies every rule again
    var pv = call("POST", "/api/v1/studio/import/questions/preview", AUTHOR, o().put("format", "json").put("content", Json.write(b.get("questions"))));
    assertEquals(200, pv.status(), pv.body().toString());
    assertEquals("ERROR", pv.body().at("/rows/2/status").asText(), "the numeric draft still lacks a solution: " + pv.body());

    AtomicReference<String> got = new AtomicReference<>();
    HttpServer ocr = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    ocr.createContext("/ocr", ex -> { got.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); byte[] out = "{\"text\":\"4. Scanned question text from the OCR service\"}".getBytes(); ex.sendResponseHeaders(200, out.length); ex.getResponseBody().write(out); ex.close(); });
    ocr.start();
    try {
      assertThrows(IllegalStateException.class, () -> PdfImportModule.configure("http", "http://ocr.example.org/x", null), "plain http only to this machine");
      PdfImportModule.configure("http", "http://127.0.0.1:" + ocr.getAddress().getPort() + "/ocr", "k");
      var withOcr = call("POST", "/api/v1/studio/import/pdf", AUTHOR, req.deepCopy().put("mode", "text")).body();
      assertEquals("OCR", withOcr.at("/pages/1/source").asText(), withOcr.toString());
      assertTrue(withOcr.at("/pages/1/text").asText().contains("Scanned question"));
      assertTrue(Json.parse(got.get()).get("imageBase64").asText().length() > 100, "the page image was sent");
      assertNull(withOcr.get("questions"), "text mode returns pages only");
    } finally { ocr.stop(0); PdfImportModule.configure("none", null, null); }
  }
}
