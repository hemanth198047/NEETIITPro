package app.neetiitpro.content;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * CNT-07: PDF import as a preview. Text comes from the PDF's own text layer (Apache PDFBox); a page without one is sent to an
 * OCR service only when one is configured (OCR_PROVIDER=http), otherwise it is reported as needing OCR. In "questions" mode the
 * text is cut into draft questions (numbered stems, (A)-(D) or (1)-(4) options, "Answer:" and "Solution:" lines) which go to the
 * existing question import preview, where every rule and the rights attestation still apply. Nothing is saved here.
 * The OCR adapter was tested only against a fake local server.
 */
public final class PdfImportModule {
  static final int MAX_BYTES = 15 * 1024 * 1024, MAX_PAGES = 60, MAX_QUESTIONS = 200;
  private static volatile String ocrUrl = null, ocrKey = null;
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

  private final Db db;
  private final IdentityModule id;

  public PdfImportModule(Db db, IdentityModule id) { this.db = db; this.id = id; }

  public void register(Http http) { http.route("POST", "/api/v1/studio/import/pdf", this::importPdf); }

  /** OCR_PROVIDER none|http with OCR_URL (https, or http only to this machine) and OCR_API_KEY. Invalid settings stop start-up. */
  public static void configure(String provider, String url, String key) {
    String p = provider == null || provider.isBlank() ? "none" : provider.trim();
    if (p.equals("none")) { ocrUrl = null; Providers.register("ocr", "none", false, "PDF pages without a text layer are reported, not read"); return; }
    if (!p.equals("http")) throw new IllegalStateException("OCR_PROVIDER must be none or http");
    if (url == null || url.isBlank()) throw new IllegalStateException("OCR_URL is required for OCR_PROVIDER=http");
    URI u;
    try { u = URI.create(url.trim()); } catch (IllegalArgumentException e) { throw new IllegalStateException("OCR_URL is not a valid URL"); }
    boolean local = u.getHost() != null && (u.getHost().equals("localhost") || u.getHost().equals("127.0.0.1"));
    if (!"https".equals(u.getScheme()) && !("http".equals(u.getScheme()) && local)) throw new IllegalStateException("OCR_URL must use https (http is allowed only to localhost)");
    ocrUrl = url.trim(); ocrKey = key == null || key.isBlank() ? null : key.trim();
    Providers.register("ocr", "http", true, "Pages without a text layer are sent to the configured OCR service; results are drafts for review");
  }

  record Page(int number, String text, String source) {}

  private Object importPdf(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR);
    JsonNode b = ctx.body();
    if (!b.path("rightsConfirmed").asBoolean(false)) throw new ApiException(400, "RIGHTS_CONFIRMATION", "Confirm you wrote this material or are licensed to use it");
    String mode = b.path("mode").asText("questions");
    if (!mode.equals("questions") && !mode.equals("text")) throw ApiException.badRequest("mode must be questions or text");
    byte[] pdf;
    try { pdf = Base64.getDecoder().decode(b.path("dataBase64").asText("")); } catch (IllegalArgumentException e) { throw ApiException.badRequest("dataBase64 is not valid base64"); }
    if (pdf.length == 0 || pdf.length > MAX_BYTES) throw ApiException.badRequest("A PDF must be 1 byte to 15 MB");
    if (pdf.length < 5 || !new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")) throw new ApiException(400, "FILE_TYPE", "The file is not a PDF");
    UploadScanner.scan(pdf); // DBT-01, before anything parses the file
    List<Page> pages = extract(pdf);
    ObjectNode out = Json.obj(); ArrayNode pj = out.putArray("pages"); int needOcr = 0, ocrDone = 0;
    for (Page pg : pages) {
      pj.addObject().put("page", pg.number()).put("source", pg.source()).put("characters", pg.text().length()).put("text", pg.text());
      if (pg.source().equals("NEEDS_OCR")) needOcr++; if (pg.source().equals("OCR")) ocrDone++;
    }
    ArrayNode warnings = out.putArray("warnings");
    if (needOcr > 0) warnings.add(needOcr + " page(s) have no text layer (scanned). No OCR service is configured, so they were not read.");
    if (ocrDone > 0) warnings.add(ocrDone + " page(s) were read by OCR. OCR makes mistakes, especially in equations, symbols and Hindi/Telugu: check every word.");
    if (mode.equals("questions")) {
      StringBuilder all = new StringBuilder(); for (Page pg : pages) all.append(pg.text()).append('\n');
      Parsed parsed = parseQuestions(all.toString(), b.path("defaults"));
      out.set("questions", parsed.questions()); parsed.warnings().forEach(warnings::add);
    }
    db.tx(c -> { Db.audit(c, p.tenantId(), p.userId(), "content.pdf_preview", "IMPORT", "pdf", Json.obj().put("pages", pages.size()).put("bytes", pdf.length).put("mode", mode)); return null; });
    return out.put("note", "Preview only: nothing is saved. Check every draft against the PDF, add solutions and the concept, then send the drafts to the question import preview, which checks them again and needs your rights attestation.");
  }

  static List<Page> extract(byte[] pdf) {
    try (PDDocument doc = Loader.loadPDF(pdf)) {
      if (doc.isEncrypted()) throw new ApiException(400, "PDF_ENCRYPTED", "The PDF is password-protected or encrypted; export an unprotected copy");
      int n = doc.getNumberOfPages();
      if (n > MAX_PAGES) throw ApiException.badRequest("At most " + MAX_PAGES + " pages per import (this PDF has " + n + "); split it");
      PDFTextStripper strip = new PDFTextStripper(); strip.setSortByPosition(true);
      List<Page> out = new ArrayList<>();
      for (int i = 1; i <= n; i++) {
        strip.setStartPage(i); strip.setEndPage(i);
        String text = strip.getText(doc).replace("\r", "").strip();
        if (text.replaceAll("\\s", "").length() >= 20) { out.add(new Page(i, text, "TEXT_LAYER")); continue; }
        String ocr = ocrUrl == null ? null : ocr(new PDFRenderer(doc), i - 1);
        out.add(ocr == null ? new Page(i, text, "NEEDS_OCR") : new Page(i, ocr.strip(), "OCR"));
      }
      return out;
    } catch (ApiException e) { throw e;
    } catch (java.io.IOException e) { throw new ApiException(400, "PDF_UNREADABLE", "The PDF could not be read (" + e.getClass().getSimpleName() + "). Try re-saving it as PDF."); }
  }

  /** Renders one page at 200 dpi and asks the OCR service for its text: POST {imageBase64, mime, languages} → {text}. */
  private static String ocr(PDFRenderer r, int pageIndex) {
    try {
      var img = r.renderImageWithDPI(pageIndex, 200, ImageType.GRAY);
      var png = new ByteArrayOutputStream(); javax.imageio.ImageIO.write(img, "png", png);
      ObjectNode req = Json.obj().put("imageBase64", Base64.getEncoder().encodeToString(png.toByteArray())).put("mime", "image/png");
      req.putArray("languages").add("en").add("hi").add("te");
      var hb = HttpRequest.newBuilder(URI.create(ocrUrl)).timeout(Duration.ofSeconds(60)).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(Json.write(req)));
      if (ocrKey != null) hb.header("Authorization", "Bearer " + ocrKey);
      var res = HTTP.send(hb.build(), HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() / 100 != 2) { Providers.failure("ocr", "HTTP " + res.statusCode()); return null; }
      String text = Json.parse(res.body()).path("text").asText(null);
      Providers.success("ocr");
      return text;
    } catch (Exception e) { Providers.failure("ocr", e.getClass().getSimpleName()); return null; }
  }

  // ------------------------------------------------------------------ text → draft questions (pure, unit-tested)
  record Parsed(ArrayNode questions, List<String> warnings) {}

  private static final Pattern QNUM = Pattern.compile("^\\s*(?:Q(?:uestion)?\\s*\\.?\\s*)?(\\d{1,3})\\s*[.:]\\s+(.*)$|^\\s*Q(?:uestion)?\\s*\\.?\\s*(\\d{1,3})\\s*[)]?\\s+(.*)$");
  private static final Pattern OPT = Pattern.compile("(?:^|\\s)\\(([A-Da-d1-4])\\)\\s*|^\\s*([A-Da-d])[.)]\\s+");
  private static final Pattern ANS = Pattern.compile("^\\s*(?:Ans(?:wer)?|Key|Correct\\s+(?:answer|option)s?)\\s*(?:[:.\\-]|(?=\\())\\s*(.+)$", Pattern.CASE_INSENSITIVE); // "Answer the following" is not an answer line
  private static final Pattern SOL = Pattern.compile("^\\s*(?:Sol(?:ution)?|Explanation)\\s*[:.\\-]\\s*(.*)$", Pattern.CASE_INSENSITIVE);
  private static final Pattern NUMBER = Pattern.compile("^[-+]?\\d+(?:\\.\\d+)?$");

  private static final class Draft {
    int number, page; StringBuilder stem = new StringBuilder(), solution = new StringBuilder();
    LinkedHashMap<String, StringBuilder> options = new LinkedHashMap<>(); String lastOption; String answer; int mode; // 0 stem, 1 options, 2 solution
  }

  static String optionId(String raw) { char ch = Character.toUpperCase(raw.charAt(0)); return ch >= '1' && ch <= '4' ? String.valueOf((char) ('A' + ch - '1')) : String.valueOf(ch); }

  static Parsed parseQuestions(String text, JsonNode defaults) {
    List<Draft> drafts = new ArrayList<>(); List<String> warnings = new ArrayList<>(); Draft cur = null; Boolean qStyle = null; // "Q1." or "1." style, fixed by the first question
    for (String raw : text.split("\n")) {
      String line = raw.strip();
      if (line.isEmpty()) continue;
      Matcher qm = QNUM.matcher(line);
      if (qm.matches()) {
        int num = Integer.parseInt(qm.group(1) != null ? qm.group(1) : qm.group(3));
        boolean q = line.toUpperCase().startsWith("Q");
        // numbers must run on and keep the paper's style, so "2. " inside a "Q1." paper's solution is not a new question
        if (cur == null || (num == cur.number + 1 && q == qStyle)) {
          qStyle = q;
          if (drafts.size() >= MAX_QUESTIONS) { warnings.add("Only the first " + MAX_QUESTIONS + " questions were read."); break; }
          cur = new Draft(); cur.number = num; drafts.add(cur);
          line = qm.group(2) != null ? qm.group(2) : qm.group(4);
          if (line.isBlank()) continue;
        }
      }
      if (cur == null) continue; // text before the first question (instructions, headers)
      Matcher am = ANS.matcher(line);
      if (am.matches()) { cur.answer = am.group(1).trim(); cur.mode = 2; continue; }
      Matcher sm = SOL.matcher(line);
      if (sm.matches()) { cur.mode = 2; if (!sm.group(1).isBlank()) cur.solution.append(sm.group(1).trim()).append(' '); continue; }
      if (cur.mode == 2) { cur.solution.append(line).append(' '); continue; }
      Matcher om = OPT.matcher(line);
      List<int[]> marks = new ArrayList<>(); List<String> ids = new ArrayList<>();
      while (om.find()) { marks.add(new int[]{om.start(), om.end()}); ids.add(optionId(om.group(1) != null ? om.group(1) : om.group(2))); }
      boolean atStart = !marks.isEmpty() && (marks.get(0)[0] == 0 || cur.mode == 1 || line.substring(0, marks.get(0)[0]).isBlank());
      // options often follow the stem on the same line: "... the height is (A) 10 m (B) 20 m ..." (needs (A) then (B), or (1) then (2))
      boolean inline = !atStart && marks.size() >= 2 && ids.get(0).equals("A") && ids.get(1).equals("B") && cur.mode == 0;
      if (inline) { cur.stem.append(line, 0, marks.get(0)[0]).append(' '); }
      if (atStart || inline) {
        for (int i = 0; i < marks.size(); i++) {
          String t = line.substring(marks.get(i)[1], i + 1 < marks.size() ? marks.get(i + 1)[0] : line.length()).trim();
          cur.options.put(ids.get(i), new StringBuilder(t)); cur.lastOption = ids.get(i);
        }
        cur.mode = 1; continue;
      }
      if (cur.mode == 1 && cur.lastOption != null) cur.options.get(cur.lastOption).append(' ').append(line);
      else cur.stem.append(line).append(' ');
    }
    ArrayNode out = Json.arr();
    for (Draft d : drafts) {
      ObjectNode q = out.addObject(); ArrayNode issues = Json.arr();
      q.put("stem", d.stem.toString().trim().replaceAll("\\s+", " "));
      for (String k : List.of("subject", "conceptCode", "cognitiveLevel")) if (defaults != null && defaults.hasNonNull(k)) q.put(k, defaults.get(k).asText());
      q.put("difficulty", defaults != null && defaults.has("difficulty") ? defaults.get("difficulty").asInt() : 3);
      q.put("expectedTimeSec", defaults != null && defaults.has("expectedTimeSec") ? defaults.get("expectedTimeSec").asInt() : 120);
      if (!q.has("cognitiveLevel")) q.put("cognitiveLevel", "APPLY");
      q.putArray("hints");
      q.put("solution", d.solution.toString().trim().replaceAll("\\s+", " "));
      List<String> answerIds = new ArrayList<>(); String numeric = null;
      if (d.answer != null) {
        String a = d.answer.replaceAll("[()\\[\\]]", " ").trim();
        if (d.options.isEmpty() && NUMBER.matcher(a.split("\\s+")[0]).matches()) numeric = a.split("\\s+")[0];
        else for (String tok : a.split("\\s*(?:,|&|\\band\\b|\\s)\\s*")) if (tok.matches("[A-Da-d1-4]")) answerIds.add(optionId(tok));
      }
      if (!d.options.isEmpty()) {
        ArrayNode opts = q.putArray("options"); d.options.forEach((k, v) -> opts.addObject().put("id", k).put("text", v.toString().trim().replaceAll("\\s+", " ")));
        q.put("qtype", answerIds.size() > 1 ? "MULTI" : "SINGLE");
        if (!answerIds.isEmpty()) { ArrayNode cor = q.putObject("answerKey").putArray("correct"); new LinkedHashSet<>(answerIds).forEach(cor::add); }
        else issues.add("No answer line found (write it as \"Answer: B\").");
        for (String aid : answerIds) if (!d.options.containsKey(aid)) issues.add("The answer " + aid + " is not one of the options found.");
        if (d.options.size() < 4) issues.add("Only " + d.options.size() + " options were found; check the PDF.");
      } else if (numeric != null) {
        q.put("qtype", "NUMERIC"); q.putObject("answerKey").put("value", numeric).put("absTol", "0");
        issues.add("Numerical answer: set the accepted tolerance (it is 0 now).");
      } else { q.put("qtype", "SINGLE"); issues.add("No options and no numerical answer were found."); }
      if (q.get("solution").asText().length() < 15) issues.add("No solution found; every question needs a worked solution.");
      if (q.get("stem").asText().length() < 15) issues.add("The question text is very short; check the PDF.");
      q.put("sourceNumber", d.number); q.set("needsReview", issues);
    }
    if (drafts.isEmpty()) warnings.add("No numbered questions were recognised. Questions must start with a number such as \"1.\" or \"Q1.\".");
    return new Parsed(out, warnings);
  }
}
