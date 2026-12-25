package app.neetiitpro.content;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.time.Duration;
import java.util.*;

/**
 * Content tooling: asset library with type-checked uploads [CNT-06]; media blocks that require captions, transcripts and text
 * alternatives, downloadable notes, simulations [CNT-08]; Markdown lesson import with preview [CNT-07]; unit and expression checks
 * [CNT-10]; official-source monitoring with staged changes for human decision [CUR-07]; interface-string translations with
 * second-person review [CNT-09].
 */
@Controller
public final class ContentToolsModule {
  /** Fetches a source document. The real one uses HTTPS; tests use a fake. */
  public interface SourceFetcher { byte[] fetch(String url) throws Exception; }
  static final int MAX_SOURCE_BYTES = 50 * 1024 * 1024;
  /** Thrown when a source cannot be downloaded; the message is shown to admins as it is. */
  public static final class FetchFailed extends Exception { public FetchFailed(String m) { super(m); } }

  public static SourceFetcher httpFetcher() { return httpFetcher(false); }

  /** allowPlainHttp is only for tests against a local fake server; real sources must be https. */
  public static SourceFetcher httpFetcher(boolean allowPlainHttp) {
    // HTTP/1.1 and ordinary browser headers: several exam and coaching sites answer 403/503 to unknown robot names or HTTP/2 clients
    HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(20)).build();
    return (url) -> {
      if (!url.startsWith("https://") && !(allowPlainHttp && url.startsWith("http://127.0.0.1:"))) throw new IllegalArgumentException("Only https sources are fetched");
      HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
          .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36 NEETIITPro-source-monitor/2")
          .header("Accept", "text/html,application/xhtml+xml,application/pdf,application/xml;q=0.9,*/*;q=0.8")
          .header("Accept-Language", "en-IN,en;q=0.9").GET().build();
      HttpResponse<byte[]> r = null;
      for (int attempt = 1; attempt <= 3; attempt++) { // busy or rate-limited servers often answer on a later try
        r = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
        int st = r.statusCode();
        if (st != 429 && st != 502 && st != 503 && st != 504) break;
        if (attempt < 3) Thread.sleep(attempt * 4000L);
      }
      int st = r.statusCode();
      if (st == 404 || st == 410) throw new FetchFailed("HTTP " + st + ": the document is no longer at this address (moved or removed). Update its url in content/seed/sources.json.");
      if (st == 401 || st == 403) throw new FetchFailed("HTTP " + st + ": the site refused the download (it may block automated tools). Check the page in a browser.");
      if (st == 429 || st >= 500) throw new FetchFailed("HTTP " + st + ": the site was busy or unavailable after 3 tries. It will be tried again at the next check.");
      if (st != 200) throw new FetchFailed("HTTP " + st);
      if (r.body().length > MAX_SOURCE_BYTES) throw new FetchFailed("Document larger than 50 MB");
      return r.body();
    };
  }

  static final Map<String, Integer> MAX_BYTES = Map.of("IMAGE", 2 * 1024 * 1024, "LOGO", 512 * 1024, "CAPTIONS", 512 * 1024, "AUDIO", 15 * 1024 * 1024, "DOCUMENT", 10 * 1024 * 1024);
  public static final Set<String> SIM_KINDS = Set.of("projectile");
  private final Db db; private final IdentityModule id; private final java.nio.file.Path seedDir; private volatile SourceFetcher fetcher;
  public ContentToolsModule(Db db, IdentityModule id, java.nio.file.Path seedDir, SourceFetcher fetcher) { this.db = db; this.id = id; this.seedDir = seedDir; this.fetcher = fetcher; }
  public void fetcher(SourceFetcher f) { this.fetcher = f; }


  // ------------------------------------------------------------------ assets
  /** Detects the real type from the bytes; the declared type must match. SVG and HTML are never accepted (they can carry scripts). */
  public static String sniff(byte[] b) {
    if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
    if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
    if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
    if (b.length > 6 && new String(b, 0, Math.min(b.length, 10), StandardCharsets.UTF_8).replace("﻿", "").startsWith("WEBVTT")) return "text/vtt";
    if (b.length > 3 && b[0] == 'I' && b[1] == 'D' && b[2] == '3' || b.length > 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xE0) == 0xE0) return "audio/mpeg";
    if (b.length > 4 && b[0] == 'O' && b[1] == 'g' && b[2] == 'g' && b[3] == 'S') return "audio/ogg";
    if (b.length > 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') return "application/pdf";
    return null;
  }
  static final Map<String, Set<String>> ALLOWED = Map.of("IMAGE", Set.of("image/png", "image/jpeg", "image/webp"), "LOGO", Set.of("image/png", "image/jpeg", "image/webp"),
      "CAPTIONS", Set.of("text/vtt"), "AUDIO", Set.of("audio/mpeg", "audio/ogg"), "DOCUMENT", Set.of("application/pdf"));
  static String hex(byte[] d) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(d)); } catch (Exception e) { throw new IllegalStateException(e); } }

  @PostMapping("/api/v1/studio/assets")
  public Object upload(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR, Role.INSTITUTE_ADMIN); JsonNode b = ctx.body();
    String kind = b.path("kind").asText(""), declared = b.path("contentType").asText(""), alt = b.path("altText").asText("").trim(), rights = b.path("rightsNote").asText("").trim();
    if (!ALLOWED.containsKey(kind)) throw ApiException.badRequest("kind must be one of " + ALLOWED.keySet());
    if (kind.equals("LOGO") ? !p.has(Role.INSTITUTE_ADMIN) : !p.has(Role.CONTENT_AUTHOR)) throw ApiException.forbidden(kind.equals("LOGO") ? "Institute admins upload logos" : "Content authors upload learning assets");
    byte[] bytes; try { bytes = Base64.getDecoder().decode(b.path("dataBase64").asText("")); } catch (IllegalArgumentException e) { throw ApiException.badRequest("dataBase64 is not valid base64"); }
    if (bytes.length == 0 || bytes.length > MAX_BYTES.get(kind)) throw ApiException.badRequest(kind + " files must be 1 byte to " + (MAX_BYTES.get(kind) / 1024) + " KB");
    String real = sniff(bytes);
    if (real == null || !real.equals(declared) || !ALLOWED.get(kind).contains(real)) throw new ApiException(400, "FILE_TYPE", "The file must really be one of " + ALLOWED.get(kind) + " and match the declared type");
    if ((kind.equals("IMAGE") || kind.equals("LOGO")) && (alt.length() < 3 || alt.length() > 300)) throw ApiException.badRequest("altText (3-300 characters) describes the image for people who cannot see it");
    if (rights.length() < 5) throw ApiException.badRequest("rightsNote: say who made it and under what licence (5+ characters)");
    String sha = hex(bytes); boolean platform = !kind.equals("LOGO");
    var scan = app.neetiitpro.platform.UploadScanner.scan(bytes); // DBT-01: outside the transaction; infected or unscannable files are refused
    return db.tx(c -> {
      UUID tenant = platform ? null : p.tenantId();
      var dup = Db.one(c, "SELECT id FROM assets WHERE sha256 = ? AND tenant_id IS NOT DISTINCT FROM ? AND kind = ?", sha, tenant, kind);
      if (dup.isPresent()) return Json.obj().put("id", dup.get().str("id")).put("duplicate", true);
      UUID aid = UUID.randomUUID();
      Db.update(c, "INSERT INTO assets(id, tenant_id, kind, mime, size_bytes, sha256, bytes, alt_text, rights_note, uploaded_by, scan_status) VALUES (?,?,?,?,?,?,?,?,?,?,?)", aid, tenant, kind, real, bytes.length, sha, bytes, alt.isEmpty() ? null : alt, rights, p.userId(), scan.name());
      Db.audit(c, p.tenantId(), p.userId(), "asset.uploaded", "ASSET", aid.toString(), Json.obj().put("kind", kind).put("sha256", sha).put("bytes", bytes.length));
      ctx.status(201); return Json.obj().put("id", aid.toString()).put("url", "/api/v1/assets/" + aid).put("sha256", sha).put("scanStatus", scan.name());
    });
  }
  @GetMapping("/api/v1/studio/assets")
  public Object listAssets(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER, Role.INSTITUTE_ADMIN); String kind = ctx.query("kind");
    return db.tx(c -> { ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT a.id, a.kind, a.mime, a.size_bytes, a.alt_text, a.rights_note, a.created_at, a.scan_status, u.display_name FROM assets a JOIN users u ON u.id = a.uploaded_by WHERE (a.tenant_id IS NULL OR a.tenant_id = ?) AND (?::text IS NULL OR a.kind = ?::text) ORDER BY a.created_at DESC LIMIT 300", p.tenantId(), kind, kind))
        arr.addObject().put("id", r.str("id")).put("kind", r.str("kind")).put("mime", r.str("mime")).put("sizeBytes", r.integer("size_bytes")).put("altText", r.str("alt_text")).put("rightsNote", r.str("rights_note")).put("uploadedBy", r.str("display_name")).put("url", "/api/v1/assets/" + r.str("id")).put("scanStatus", r.str("scan_status"));
      ObjectNode o = Json.obj(); o.set("assets", arr); return o; });
  }
  /** Signed-in users of any institute see platform assets; institute assets (logos) only inside that institute. */
  @GetMapping("/api/v1/assets/{aid}")
  public Object serve(Http.Ctx ctx) {
    Principal p = id.require(ctx); UUID aid = IdentityModule.parseUuid(ctx.param("aid"));
    return db.tx(c -> {
      var r = Db.one(c, "SELECT * FROM assets WHERE id = ? AND (tenant_id IS NULL OR tenant_id = ?)", aid, p.tenantId()).orElseThrow(() -> ApiException.notFound("Asset"));
      String mime = r.str("mime"); String ext = Map.of("image/png", "png", "image/jpeg", "jpg", "image/webp", "webp", "text/vtt", "vtt", "audio/mpeg", "mp3", "audio/ogg", "ogg", "application/pdf", "pdf").getOrDefault(mime, "bin");
      return new Http.Binary(mime.equals("text/vtt") ? "text/vtt; charset=utf-8" : mime, (byte[]) r.get("bytes"), "asset-" + aid + "." + ext, !mime.equals("application/pdf"));
    });
  }

  /** Validates image/video/audio/simulation blocks in a lesson body. Called when a lesson draft is created or saved. */
  public static void validateMedia(Connection c, JsonNode body) throws Exception {
    for (JsonNode s : body.path("sections")) for (JsonNode blk : s.path("blocks")) {
      String t = blk.path("type").asText();
      switch (t) {
        case "image" -> { var a = asset(c, blk.path("assetId").asText(""), "IMAGE", "image"); if (blk.path("caption").asText("").length() > 300) throw ApiException.badRequest("image caption: at most 300 characters"); if (a == null) throw ApiException.badRequest("image needs assetId"); }
        case "video" -> {
          String url = blk.path("url").asText("");
          if (!url.startsWith("https://")) throw new ApiException(400, "MEDIA_RULES", "A video needs an https url");
          if (!app.neetiitpro.platform.MediaPolicy.allowed(url)) throw new ApiException(400, "MEDIA_RULES", "Videos may only come from the hosts in MEDIA_ORIGINS (now: " + (app.neetiitpro.platform.MediaPolicy.origins().isEmpty() ? "none" : String.join(", ", app.neetiitpro.platform.MediaPolicy.origins())) + "). Ask the platform admin to add the host, or the browser would refuse to play it.");
          if (blk.path("transcript").asText("").trim().length() < 20) throw new ApiException(400, "MEDIA_RULES", "Every video needs a full transcript (20+ characters)");
          asset(c, blk.path("captionsAssetId").asText(""), "CAPTIONS", "video captions");
          if (blk.path("title").asText("").isBlank()) throw new ApiException(400, "MEDIA_RULES", "A video needs a title");
        }
        case "audio" -> { asset(c, blk.path("assetId").asText(""), "AUDIO", "audio"); if (blk.path("transcript").asText("").trim().length() < 20) throw new ApiException(400, "MEDIA_RULES", "Every audio clip needs a full transcript (20+ characters)"); }
        case "simulation" -> {
          if (!SIM_KINDS.contains(blk.path("kind").asText())) throw new ApiException(400, "MEDIA_RULES", "Unknown simulation kind; supported: " + SIM_KINDS);
          if (blk.path("textAlternative").asText("").trim().length() < 20) throw new ApiException(400, "MEDIA_RULES", "A simulation needs a text alternative that describes what it shows (20+ characters)");
          JsonNode pr = blk.path("params");
          double u = pr.path("speed").asDouble(20), ang = pr.path("angleDeg").asDouble(45), g = pr.path("g").asDouble(9.8);
          if (u <= 0 || u > 200 || ang <= 0 || ang >= 90 || g <= 0 || g > 30) throw new ApiException(400, "MEDIA_RULES", "Simulation defaults out of range (speed 0-200 m/s, angle 0-90 degrees, g 0-30 m/s²)");
        }
        default -> { }
      }
    }
  }
  /** Adds what the reader needs to the media blocks of a lesson body: the image's alt text and served addresses. Changes the given body. */
  public static void enrichMedia(Connection c, JsonNode body) throws Exception {
    for (JsonNode s : body.path("sections")) for (JsonNode blk : s.path("blocks")) {
      if (!(blk instanceof ObjectNode o)) continue;
      switch (blk.path("type").asText()) {
        case "image", "audio" -> {
          UUID u; try { u = UUID.fromString(blk.path("assetId").asText("")); } catch (IllegalArgumentException e) { continue; }
          var a = Db.one(c, "SELECT alt_text FROM assets WHERE id = ? AND tenant_id IS NULL", u);
          if (a.isEmpty()) { o.put("missing", true); continue; }
          o.put("src", "/api/v1/assets/" + u); if (blk.path("type").asText().equals("image")) o.put("alt", a.get().str("alt_text"));
        }
        case "video" -> { if (blk.hasNonNull("captionsAssetId")) o.put("captionsUrl", "/api/v1/assets/" + blk.get("captionsAssetId").asText()); }
        default -> { }
      }
    }
  }
  static Db.Row asset(Connection c, String aid, String kind, String what) throws Exception {
    UUID u; try { u = UUID.fromString(aid); } catch (IllegalArgumentException e) { throw new ApiException(400, "MEDIA_RULES", what + " needs a valid " + kind.toLowerCase(Locale.ROOT) + " asset id"); }
    return Db.one(c, "SELECT * FROM assets WHERE id = ? AND kind = ? AND tenant_id IS NULL", u, kind).orElseThrow(() -> new ApiException(400, "MEDIA_RULES", what + ": no platform " + kind.toLowerCase(Locale.ROOT) + " asset " + aid));
  }

  /** Plain-text study notes of a lesson (text-first; equations as their plain form), for download and printing. */
  @GetMapping("/api/v1/lessons/{id}/notes")
  public Object notes(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      var l = ContentModule.visibleLesson(c, p, ctx.param("id")); JsonNode body = l.json("body");
      StringBuilder b = new StringBuilder("# ").append(l.str("title")).append("\n\n");
      if (body.path("objectives").size() > 0) { b.append("## You will be able to\n"); body.get("objectives").forEach((o) -> b.append("- ").append(o.asText()).append('\n')); b.append('\n'); }
      for (JsonNode s : body.path("sections")) {
        b.append("## ").append(s.path("title").asText()).append("\n\n");
        for (JsonNode blk : s.path("blocks")) {
          switch (blk.path("type").asText()) {
            case "equation" -> b.append("    ").append(blk.path("plain").asText(blk.path("latex").asText())).append("\n\n");
            case "example" -> { b.append("**").append(blk.path("title").asText("Example")).append("**\n").append(blk.path("problem").asText()).append('\n'); blk.path("steps").forEach((st) -> b.append("  ").append(st.asText()).append('\n')); if (blk.has("answer")) b.append("Answer: ").append(blk.get("answer").asText()).append('\n'); b.append('\n'); }
            case "list" -> { blk.path("items").forEach((it) -> b.append("- ").append(it.asText()).append('\n')); b.append('\n'); }
            case "figure", "image" -> b.append("[Figure: ").append(blk.path("alt").asText(blk.path("caption").asText("see the lesson"))).append("]\n\n");
            case "video", "audio" -> b.append("[").append(blk.path("type").asText()).append(" transcript] ").append(blk.path("transcript").asText()).append("\n\n");
            case "simulation" -> b.append("[Simulation] ").append(blk.path("textAlternative").asText()).append("\n\n");
            default -> { String txt = blk.path("text").asText(blk.path("body").asText("")); if (!txt.isBlank()) b.append(blk.has("term") ? "**" + blk.get("term").asText() + "**: " : "").append(txt).append("\n\n"); }
          }
        }
      }
      b.append("---\n").append(l.str("academic_status").equals("DEMO_REVIEW_PENDING") ? "Demo content: academic review pending.\n" : "").append("Source: NEETIITPro lesson ").append(l.str("item_id")).append(" version ").append(l.integer("published_version")).append(", ").append(l.str("license")).append('\n');
      return new Http.Text("text/markdown; charset=utf-8", b.toString());
    });
  }

  // ------------------------------------------------------------------ Markdown import (preview only; nothing is saved)
  /**
   * Converts Markdown to the lesson body format: "# " title, "## " sections, paragraphs, "- " lists, "$$...$$" equations,
   * "**Example: ...**" blocks with following lines as steps, "> Mistake: ..." as common-mistake blocks. Unknown constructs are kept as text
   * and listed as warnings so an author fixes them in the editor.
   */
  public static ObjectNode markdownToLesson(String md) {
    ObjectNode out = Json.obj(); ArrayNode warnings = out.putArray("warnings"); ObjectNode body = out.putObject("body"); ArrayNode sections = body.putArray("sections"); body.putArray("objectives"); body.putArray("flashcards");
    String title = null; ObjectNode cur = null; ArrayNode blocks = null; List<String> para = new ArrayList<>(); ArrayNode list = null; ObjectNode example = null; int sec = 0;
    String[] lines = md.replace("\r\n", "\n").split("\n", -1);
    for (int i = 0; i < lines.length; i++) {
      String ln = lines[i], t = ln.trim();
      boolean structural = t.startsWith("#") || t.startsWith("- ") || t.startsWith("* ") || t.startsWith("$$") || t.startsWith(">") || t.isEmpty() || t.matches("\\*\\*Example.*\\*\\*.*");
      if (structural && !para.isEmpty() && blocks != null) { blocks.addObject().put("type", "p").put("text", String.join(" ", para)); para.clear(); }
      if (!(t.startsWith("- ") || t.startsWith("* "))) list = null;
      if (t.isEmpty()) { example = null; continue; }
      if (t.startsWith("# ")) { if (title != null) warnings.add("Line " + (i + 1) + ": a second '# ' title was treated as a section"); else { title = t.substring(2).trim(); continue; } }
      if (t.startsWith("# ") || t.startsWith("## ")) { cur = sections.addObject().put("id", "s" + (++sec)).put("title", t.replaceFirst("^#+\\s*", "")); cur.putArray("modes"); blocks = cur.putArray("blocks"); example = null; continue; }
      if (t.startsWith("###")) warnings.add("Line " + (i + 1) + ": sub-headings are not supported; kept as bold text");
      if (blocks == null) { cur = sections.addObject().put("id", "s" + (++sec)).put("title", "Introduction"); cur.putArray("modes"); blocks = cur.putArray("blocks"); }
      if (t.startsWith("###")) { blocks.addObject().put("type", "p").put("text", t.replaceFirst("^#+\\s*", "")); continue; }
      if (t.startsWith("$$")) {
        StringBuilder eq = new StringBuilder(t.substring(2)); while (!eq.toString().trim().endsWith("$$") && i + 1 < lines.length) eq.append(' ').append(lines[++i].trim());
        String latex = eq.toString().trim(); if (!latex.endsWith("$$")) { warnings.add("Line " + (i + 1) + ": unclosed $$ equation"); } else latex = latex.substring(0, latex.length() - 2).trim();
        blocks.addObject().put("type", "equation").put("latex", latex).put("plain", latex); warnings.add("Equation near line " + (i + 1) + ": add a plain-text reading in the editor"); continue;
      }
      if (t.matches("\\*\\*Example.*\\*\\*.*")) { String head = t.replaceAll("\\*\\*", "").trim(); int colon = head.indexOf(':');
        example = blocks.addObject().put("type", "example").put("title", colon > 0 ? head.substring(0, colon).trim() : head).put("problem", colon > 0 ? head.substring(colon + 1).trim() : ""); example.putArray("steps"); continue; }
      if (t.startsWith(">")) { String q = t.replaceFirst("^>\\s*", ""); if (q.toLowerCase(Locale.ROOT).startsWith("mistake:")) blocks.addObject().put("type", "mistake").put("text", q.substring(8).trim()); else blocks.addObject().put("type", "p").put("text", q); continue; }
      if (t.startsWith("- ") || t.startsWith("* ")) {
        String item = t.substring(2).trim();
        if (example != null) { ((ArrayNode) example.get("steps")).add(item); continue; }
        if (list == null) { list = blocks.addObject().put("type", "list").putArray("items"); } list.add(item); continue;
      }
      if (example != null) { if (t.toLowerCase(Locale.ROOT).startsWith("answer:")) example.put("answer", t.substring(7).trim()); else ((ArrayNode) example.get("steps")).add(t); continue; }
      if (t.contains("![") ) warnings.add("Line " + (i + 1) + ": images must be uploaded as assets and added in the editor");
      para.add(t);
    }
    if (!para.isEmpty() && blocks != null) blocks.addObject().put("type", "p").put("text", String.join(" ", para));
    out.put("title", title == null ? "" : title); if (title == null) warnings.add("No '# ' title line found");
    if (sections.isEmpty()) warnings.add("No content found");
    return out;
  }
  @PostMapping("/api/v1/studio/lessons/import-markdown")
  public Object importMarkdown(Http.Ctx ctx) throws Exception {
    id.require(ctx).require(Role.CONTENT_AUTHOR); String md = ctx.body().path("markdown").asText("");
    if (md.isBlank() || md.length() > 200_000) throw ApiException.badRequest("markdown: 1-200000 characters");
    if (!ctx.body().path("rightsConfirmed").asBoolean(false)) throw new ApiException(400, "RIGHTS_CONFIRMATION", "Confirm you wrote this text or are licensed to use it");
    return markdownToLesson(md).put("note", "Preview only: nothing is saved. Check every block, add plain readings for equations, then create the lesson.");
  }

  // ------------------------------------------------------------------ unit and expression checks
  @PostMapping("/api/v1/studio/check/units")
  public Object checkUnits(Http.Ctx ctx) throws Exception {
    id.require(ctx).require(Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER); JsonNode b = ctx.body();
    try {
      MathCheck.Unit from = MathCheck.parseUnit(b.path("unit").asText(""));
      ObjectNode out = Json.obj().put("unit", b.path("unit").asText("")).put("dimension", MathCheck.describe(from)).put("toSi", from.factor());
      if (b.hasNonNull("expectedUnit")) {
        MathCheck.Unit exp = MathCheck.parseUnit(b.get("expectedUnit").asText()); out.put("expectedDimension", MathCheck.describe(exp)).put("sameDimension", from.sameDimension(exp));
        if (from.sameDimension(exp) && b.has("value")) out.put("convertedValue", MathCheck.convert(b.get("value").asDouble(), b.get("unit").asText(), b.get("expectedUnit").asText()));
      }
      return out;
    } catch (IllegalArgumentException e) { throw new ApiException(400, "UNIT_PARSE", e.getMessage()); }
  }
  @PostMapping("/api/v1/studio/check/expressions")
  public Object checkExpressions(Http.Ctx ctx) throws Exception {
    id.require(ctx).require(Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER); JsonNode b = ctx.body();
    String a = b.path("a").asText(""), e = b.path("b").asText("");
    if (a.isBlank() || e.isBlank() || a.length() > 300 || e.length() > 300) throw ApiException.badRequest("a and b: 1-300 characters");
    try { return Json.obj().put("equivalent", MathCheck.equivalent(a, e)).put("variables", String.join(",", MathCheck.variables(a + " " + e)))
        .put("method", "Both were evaluated at 40 random points (variables between 0.1 and 3.1). Agreement is strong evidence, not proof."); }
    catch (IllegalArgumentException ex) { throw new ApiException(400, "EXPRESSION_PARSE", ex.getMessage()); }
  }

  // ------------------------------------------------------------------ source monitoring
  /** Fetches every registered https source, hashes it and records UNCHANGED, CHANGED (staged for a human decision), FIRST_HASH or FAILED. */
  public ObjectNode runSourceChecks(UUID actor) {
    List<Db.Row> sources = db.tx(c -> Db.query(c, "SELECT id, url, sha256 FROM sources WHERE url LIKE 'https://%' ORDER BY id"));
    Map<String, Integer> tally = new TreeMap<>();
    for (var s : sources) {
      String outcome, sha = null, detail = null; Integer size = null;
      try { byte[] b = fetcher.fetch(s.str("url")); sha = hex(b); size = b.length; outcome = s.str("sha256") == null ? "FIRST_HASH" : s.str("sha256").equalsIgnoreCase(sha) ? "UNCHANGED" : "CHANGED"; }
      catch (Exception e) {
        outcome = "FAILED";
        String m = e.getMessage() == null ? "" : e.getMessage();
        if (!(e instanceof FetchFailed)) m = (e instanceof java.net.http.HttpTimeoutException ? "Timed out" : e instanceof java.net.ConnectException || e instanceof java.nio.channels.UnresolvedAddressException ? "Could not connect" : e.getClass().getSimpleName()) + (m.isBlank() ? "" : ": " + m);
        detail = m.length() > 300 ? m.substring(0, 300) : m;
      }
      final String o = outcome, h = sha, d = detail; final Integer z = size;
      db.tx(c -> {
        Db.update(c, "INSERT INTO source_checks(source_id, outcome, new_sha256, size_bytes, detail) VALUES (?,?,?,?,?)", s.str("id"), o, h, z, d);
        if (o.equals("FIRST_HASH")) Db.update(c, "UPDATE sources SET sha256 = ? WHERE id = ? AND sha256 IS NULL", h, s.str("id"));
        return null;
      });
      tally.merge(outcome, 1, Integer::sum);
    }
    ObjectNode out = Json.obj().put("checked", sources.size()); ObjectNode t = out.putObject("outcomes"); tally.forEach(t::put);
    if (actor != null) db.tx(c -> { Db.audit(c, null, actor, "sources.checked", "SOURCES", "all", out); return null; });
    return out.put("note", "A CHANGED document is never applied automatically. A person compares the new document and records a decision.");
  }
  @PostMapping("/api/v1/admin/sources/check")
  public Object checkSources(Http.Ctx ctx) { Principal p = id.require(ctx).require(Role.PLATFORM_ADMIN, Role.CONTENT_APPROVER); return runSourceChecks(p.userId()); }
  @GetMapping("/api/v1/admin/source-checks")
  public Object sourceChecks(Http.Ctx ctx) {
    id.require(ctx).require(Role.PLATFORM_ADMIN, Role.CONTENT_APPROVER, Role.CONTENT_REVIEWER);
    return db.tx(c -> { ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT k.*, s.title, s.url, s.sha256 AS recorded, u.display_name FROM source_checks k JOIN sources s ON s.id = k.source_id LEFT JOIN users u ON u.id = k.acknowledged_by ORDER BY (k.outcome = 'CHANGED' AND k.acknowledged_at IS NULL) DESC, k.id DESC LIMIT 200"))
        arr.addObject().put("id", ((Number) r.get("id")).longValue()).put("sourceId", r.str("source_id")).put("title", r.str("title")).put("url", r.str("url")).put("outcome", r.str("outcome")).put("checkedAt", r.instant("checked_at").toString())
            .put("recordedSha256", r.str("recorded")).put("newSha256", r.str("new_sha256")).put("detail", r.str("detail")).put("decision", r.str("decision")).put("decidedBy", r.str("display_name"));
      ObjectNode o = Json.obj(); o.set("checks", arr); return o; });
  }
  /** decision: REIMPORT_NEEDED (the hash is updated, the source becomes UNVERIFIED and a person must re-import the syllabus) or NO_SYLLABUS_CHANGE (hash updated). */
  @PostMapping("/api/v1/admin/source-checks/{cid}/decision")
  public Object decideSourceCheck(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_APPROVER); long cid; try { cid = Long.parseLong(ctx.param("cid")); } catch (NumberFormatException e) { throw ApiException.notFound("Check"); } String d = ctx.body().path("decision").asText("");
    if (!d.matches("REIMPORT_NEEDED|NO_SYLLABUS_CHANGE")) throw ApiException.badRequest("decision must be REIMPORT_NEEDED or NO_SYLLABUS_CHANGE");
    return db.tx(c -> {
      var k = Db.one(c, "SELECT * FROM source_checks WHERE id = ? FOR UPDATE", cid).orElseThrow(() -> ApiException.notFound("Check"));
      if (!k.str("outcome").equals("CHANGED") || k.get("acknowledged_at") != null) throw ApiException.conflict("NOT_PENDING", "Only an undecided CHANGED result needs a decision");
      Db.update(c, "UPDATE source_checks SET acknowledged_by = ?, acknowledged_at = now(), decision = ? WHERE id = ?", p.userId(), d, cid);
      Db.update(c, "UPDATE sources SET sha256 = ?" + (d.equals("REIMPORT_NEEDED") ? ", verification_status = 'UNVERIFIED'" : "") + " WHERE id = ?", k.str("new_sha256"), k.str("source_id"));
      Db.audit(c, null, p.userId(), "sources.change_decided", "SOURCE", k.str("source_id"), Json.obj().put("decision", d));
      return Json.obj().put("decision", d);
    });
  }

  // ------------------------------------------------------------------ interface strings (Hindi, Telugu)
  static final java.util.regex.Pattern PLACEHOLDER = java.util.regex.Pattern.compile("\\{[a-zA-Z]+\\}");
  static Set<String> placeholders(String s) { Set<String> o = new TreeSet<>(); var m = PLACEHOLDER.matcher(s); while (m.find()) o.add(m.group()); return o; }
  /** English source strings, shipped as content/seed/ui/en.json (the web app bundles the same file). */
  JsonNode english() throws Exception {
    java.nio.file.Path f = seedDir.resolve("ui").resolve("en.json");
    if (!java.nio.file.Files.exists(f)) throw new IllegalStateException("Missing English interface strings: " + f.toAbsolutePath());
    return Json.parse(java.nio.file.Files.readString(f));
  }
  /** Public: approved strings only. Missing keys fall back to English in the client. */
  @GetMapping("/api/v1/i18n/{lang}")
  public Object uiStrings(Http.Ctx ctx) {
    String lang = ctx.param("lang"); if (!lang.matches("hi|te")) throw ApiException.notFound("Language");
    return db.tx(c -> { ObjectNode s = Json.obj(); for (var r : Db.query(c, "SELECT key, text FROM ui_strings WHERE language = ? AND status = 'APPROVED'", lang)) s.put(r.str("key"), r.str("text"));
      ObjectNode out = Json.obj().put("language", lang); out.set("strings", s); return out; });
  }
  @GetMapping("/api/v1/studio/ui-strings/{lang}")
  public Object staffUiStrings(Http.Ctx ctx) throws Exception {
    id.require(ctx).require(Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER); String lang = ctx.param("lang"); if (!lang.matches("hi|te")) throw ApiException.notFound("Language");
    JsonNode en = english();
    return db.tx(c -> {
      Map<String, Db.Row> have = new HashMap<>(); for (var r : Db.query(c, "SELECT u.*, t.display_name AS tr, v.display_name AS rv FROM ui_strings u JOIN users t ON t.id = u.translator_id LEFT JOIN users v ON v.id = u.reviewer_id WHERE language = ?", lang)) have.put(r.str("key"), r);
      ArrayNode arr = Json.arr(); int approved = 0;
      for (var it = en.fieldNames(); it.hasNext(); ) { String k = it.next(); Db.Row r = have.get(k); if (r != null && r.str("status").equals("APPROVED")) approved++;
        arr.addObject().put("key", k).put("english", en.get(k).asText()).put("text", r == null ? null : r.str("text")).put("status", r == null ? "MISSING" : r.str("status")).put("translator", r == null ? null : r.str("tr")).put("reviewer", r == null ? null : r.str("rv")); }
      ObjectNode out = Json.obj().put("language", lang).put("total", en.size()).put("approved", approved); out.set("strings", arr); return out;
    });
  }
  @PutMapping("/api/v1/studio/ui-strings/{lang}/{key}")
  public Object saveUiString(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.CONTENT_AUTHOR); String lang = ctx.param("lang"), key = ctx.param("key"), text = ctx.body().path("text").asText("").trim();
    if (!lang.matches("hi|te")) throw ApiException.notFound("Language");
    JsonNode en = english(); if (!en.has(key)) throw ApiException.notFound("String key");
    if (text.isEmpty() || text.length() > 500) throw ApiException.badRequest("text: 1-500 characters");
    if (!placeholders(text).equals(placeholders(en.get(key).asText()))) throw new ApiException(400, "PLACEHOLDERS", "Keep exactly these placeholders: " + placeholders(en.get(key).asText()));
    return db.tx(c -> { Db.update(c, "INSERT INTO ui_strings(key, language, text, status, translator_id) VALUES (?,?,?,'DRAFT',?) ON CONFLICT (key, language) DO UPDATE SET text = EXCLUDED.text, status = 'DRAFT', translator_id = EXCLUDED.translator_id, reviewer_id = NULL, updated_at = now()", key, lang, text, p.userId());
      return Json.obj().put("status", "DRAFT"); });
  }
  @PostMapping("/api/v1/studio/ui-strings/{lang}/{key}/approve")
  public Object approveUiString(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER); String lang = ctx.param("lang"), key = ctx.param("key");
    return db.tx(c -> { var r = Db.one(c, "SELECT translator_id FROM ui_strings WHERE key = ? AND language = ?", key, lang).orElseThrow(() -> ApiException.notFound("Translation"));
      if (r.uuid("translator_id").equals(p.userId())) throw ApiException.forbidden("A different person must review a translation");
      Db.update(c, "UPDATE ui_strings SET status = 'APPROVED', reviewer_id = ?, updated_at = now() WHERE key = ? AND language = ?", p.userId(), key, lang);
      return Json.obj().put("status", "APPROVED"); });
  }
}
