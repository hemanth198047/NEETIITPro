package app.neetiitpro.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small HTTP adapter over the JDK server (see ADR-001: replaced by Spring Boot web adapter once Maven Central
 * is available). Handles routing, JSON, errors, request ids, security headers, and static web assets.
 */
public final class Http {
  public interface Handler { Object handle(Ctx ctx) throws Exception; }
  public interface AuthResolver { Object resolve(Ctx ctx); }

  private record Route(String method, String template, Pattern pattern, List<String> names, Handler h) {}
  /** A plain-text response (used by the metrics endpoint). */
  public record Text(String contentType, String body) {}
  /** A binary response (assets). Served with nosniff and, for non-images, as an attachment so browsers never render it in the app's origin. */
  public record Binary(String contentType, byte[] bytes, String fileName, boolean inline) {}
  /** Proxies whose X-Forwarded-For header is believed (TRUSTED_PROXIES, comma-separated IPs). Empty means the direct peer is the client. */
  public static volatile Set<String> trustedProxies = Set.of();
  public static void trustProxies(String csv) {
    Set<String> s = new HashSet<>(); if (csv != null) for (String x : csv.split(",")) if (!x.isBlank()) s.add(x.trim());
    trustedProxies = Set.copyOf(s);
  }
  private final List<Route> routes = new ArrayList<>();
  private HttpServer server;
  private final Path webDist;

  public Http(Path webDist) { this.webDist = webDist; }

  public void route(String method, String path, Handler h) {
    List<String> names = new ArrayList<>();
    Matcher m = Pattern.compile("\\{(\\w+)}").matcher(path);
    StringBuilder rx = new StringBuilder("^");
    int last = 0;
    while (m.find()) { rx.append(Pattern.quote(path.substring(last, m.start()))).append("([^/]+)"); names.add(m.group(1)); last = m.end(); }
    rx.append(Pattern.quote(path.substring(last))).append("$");
    routes.add(new Route(method, path, Pattern.compile(rx.toString()), names, h));
  }

  public static final class Ctx {
    public final HttpExchange ex;
    public final Map<String, String> params = new HashMap<>();
    public final String requestId = UUID.randomUUID().toString();
    public String path = "";
    public Object principal;
    private JsonNode body;
    int status = 200;
    final List<String[]> extraHeaders = new ArrayList<>();
    Ctx(HttpExchange ex) { this.ex = ex; }
    public String param(String k) { return params.get(k); }
    public String query(String k) {
      String q = ex.getRequestURI().getRawQuery();
      if (q == null) return null;
      for (String p : q.split("&")) {
        int i = p.indexOf('=');
        String key = i < 0 ? p : p.substring(0, i);
        if (key.equals(k)) return i < 0 ? "" : java.net.URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8);
      }
      return null;
    }
    public String header(String k) { return ex.getRequestHeaders().getFirst(k); }
    /** The client address. Only when the direct peer is a configured trusted proxy is X-Forwarded-For used: the rightmost entry that is not itself a trusted proxy. */
    boolean revalidate;
    /** Marks this response as safe to revalidate with an ETag (public-ish content such as lessons and offline manifests). Everything else stays no-store. */
    public void revalidate() { this.revalidate = true; }
    public String remoteIp() {
      String peer = ex.getRemoteAddress().getAddress().getHostAddress();
      if (!trustedProxies.contains(peer)) return peer; // a client cannot spoof its address by sending the header itself
      String xff = header("X-Forwarded-For"); if (xff == null) return peer;
      String[] parts = xff.split(",");
      for (int i = parts.length - 1; i >= 0; i--) { String ip = parts[i].trim(); if (!ip.isEmpty() && !trustedProxies.contains(ip)) return ip.length() > 64 ? peer : ip; }
      return peer;
    }
    String routeTemplate = "unmatched";
    private byte[] raw;
    /** Most requests are small; media uploads (base64 JSON) may be larger. A body over the limit is refused, never cut short. */
    public static final int MAX_BODY = 1_000_000, MAX_UPLOAD_BODY = 21_500_000, MAX_PHOTO_BODY = 3_000_000; // base64 adds a third: 15 MB audio is about 20 MB, a 2 MB photo about 2.8 MB
    int bodyLimit() {
      return switch (routeTemplate) {
        case "/api/v1/studio/assets", "/api/v1/studio/import/pdf" -> MAX_UPLOAD_BODY; // a PDF of at most 15 MB is checked by the import itself
        case "/api/v1/doubts", "/api/v1/doubts/{did}/messages" -> MAX_PHOTO_BODY; // one photo of at most 2 MB is checked by the doubts module itself
        default -> MAX_BODY;
      };
    }
    /** The exact request bytes. Signatures cover these bytes, so they must be checked before the JSON is parsed. */
    public byte[] rawBody() throws IOException {
      if (raw == null) {
        int limit = bodyLimit();
        String cl = header("Content-Length");
        if (cl != null) { try { if (Long.parseLong(cl.trim()) > limit) throw tooLarge(limit); } catch (NumberFormatException e) { throw ApiException.badRequest("Invalid Content-Length"); } }
        byte[] b = ex.getRequestBody().readNBytes(limit + 1);
        if (b.length > limit) throw tooLarge(limit);
        raw = b;
      }
      return raw;
    }
    private static ApiException tooLarge(int limit) { return new ApiException(413, "PAYLOAD_TOO_LARGE", "The request is larger than " + (limit / 1_000_000) + " MB."); }
    public JsonNode body() throws IOException {
      if (body == null) {
        byte[] b = rawBody();
        body = b.length == 0 ? Json.obj() : Json.parse(new String(b, StandardCharsets.UTF_8));
      }
      return body;
    }
    public void status(int s) { this.status = s; }
    public void addHeader(String k, String v) { extraHeaders.add(new String[]{k, v}); }
  }

  public void start(int port) throws IOException {
    server = HttpServer.create(new InetSocketAddress(port), 256);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext("/", this::dispatch);
    server.start();
  }

  public int port() { return server.getAddress().getPort(); }
  public void stop() { if (server != null) server.stop(0); }

  private void dispatch(HttpExchange ex) throws IOException {
    long t0 = System.nanoTime();
    Ctx ctx = new Ctx(ex);
    String path = ex.getRequestURI().getPath();
    ctx.path = path;
    String method = ex.getRequestMethod();
    try {
      if (!path.startsWith("/api/")) { ctx.routeTemplate = "static"; serveStatic(ex, path); return; }
      // CSRF defence for cookie-authenticated mutations: require JSON content type on non-GET.
      if (!method.equals("GET") && !method.equals("HEAD")) {
        String ct = ctx.header("Content-Type");
        if (ct == null || !ct.toLowerCase().startsWith("application/json"))
          throw new ApiException(415, "UNSUPPORTED_MEDIA_TYPE", "Use Content-Type: application/json");
      }
      boolean pathMatched = false;
      for (Route r : routes) {
        Matcher m = r.pattern.matcher(path);
        if (!m.matches()) continue;
        pathMatched = true;
        if (!r.method.equals(method)) continue;
        ctx.routeTemplate = r.template;
        for (int i = 0; i < r.names.size(); i++)
          ctx.params.put(r.names.get(i), java.net.URLDecoder.decode(m.group(i + 1), StandardCharsets.UTF_8));
        Object result = r.h.handle(ctx);
        if (result instanceof Text t) sendText(ex, ctx, t); else if (result instanceof Binary bin) sendBinary(ex, ctx, bin); else sendJson(ex, ctx, ctx.status, result == null ? Json.obj() : result);
        return;
      }
      throw pathMatched ? new ApiException(405, "METHOD_NOT_ALLOWED", "Method not allowed") : ApiException.notFound("Route");
    } catch (ApiException e) {
      sendError(ex, ctx, e.status, e.code, e.getMessage());
    } catch (IllegalArgumentException e) {
      sendError(ex, ctx, 400, "BAD_REQUEST", e.getMessage());
    } catch (Exception e) {
      Log.error("request.failed", "requestId", ctx.requestId, "path", path, "error", e.toString());
      sendError(ex, ctx, 500, "INTERNAL", "Unexpected error. Reference: " + ctx.requestId);
    } finally {
      long ms = (System.nanoTime() - t0) / 1_000_000;
      Log.info("http", "requestId", ctx.requestId, "method", method, "path", path, "status", ctx.status, "ms", ms);
      Metrics.http(method, ctx.routeTemplate, ctx.status, ms);
      ex.close();
    }
  }

  private void sendError(HttpExchange ex, Ctx ctx, int status, String code, String msg) throws IOException {
    var n = Json.obj(); n.put("error", code); n.put("message", msg); n.put("requestId", ctx.requestId);
    sendJson(ex, ctx, status, n);
  }

  private void sendJson(HttpExchange ex, Ctx ctx, int status, Object body) throws IOException {
    ctx.status = status;
    byte[] b = Json.write(body).getBytes(StandardCharsets.UTF_8);
    var h = ex.getResponseHeaders();
    h.set("Content-Type", "application/json; charset=utf-8");
    h.set("Cache-Control", ctx.revalidate && status == 200 ? "private, no-cache" : "no-store");
    securityHeaders(h);
    h.set("X-Request-Id", ctx.requestId);
    for (String[] kv : ctx.extraHeaders) h.add(kv[0], kv[1]);
    if (ctx.revalidate && status == 200) {
      String etag = "\"" + Migrator.sha256(Json.write(body)).substring(0, 32) + "\"";
      h.set("ETag", etag);
      String inm = ex.getRequestHeaders().getFirst("If-None-Match");
      if (etag.equals(inm)) { ctx.status = 304; ex.sendResponseHeaders(304, -1); return; }
    }
    h.add("Vary", "Accept-Encoding");
    String ae = ex.getRequestHeaders().getFirst("Accept-Encoding");
    if (b.length > 1024 && ae != null && ae.toLowerCase().contains("gzip")) { // saves most of the bandwidth on lesson and manifest payloads
      var bos = new java.io.ByteArrayOutputStream();
      try (var gz = new java.util.zip.GZIPOutputStream(bos)) { gz.write(b); }
      b = bos.toByteArray(); h.set("Content-Encoding", "gzip");
    }
    ex.sendResponseHeaders(status, b.length);
    try (OutputStream os = ex.getResponseBody()) { os.write(b); }
  }

  private void sendBinary(HttpExchange ex, Ctx ctx, Binary b) throws IOException {
    var h = ex.getResponseHeaders(); h.set("Content-Type", b.contentType()); securityHeaders(h); h.set("X-Request-Id", ctx.requestId);
    h.set("Cache-Control", "private, max-age=86400"); // assets are immutable: a changed file gets a new id
    h.set("Content-Disposition", (b.inline() ? "inline" : "attachment") + "; filename=\"" + b.fileName().replaceAll("[^A-Za-z0-9._-]", "_") + "\"");
    ex.sendResponseHeaders(ctx.status, b.bytes().length);
    try (OutputStream os = ex.getResponseBody()) { os.write(b.bytes()); }
  }

  private void sendText(HttpExchange ex, Ctx ctx, Text t) throws IOException {
    byte[] b = t.body().getBytes(StandardCharsets.UTF_8); var h = ex.getResponseHeaders();
    h.set("Content-Type", t.contentType()); h.set("Cache-Control", "no-store"); securityHeaders(h); h.set("X-Request-Id", ctx.requestId);
    ex.sendResponseHeaders(ctx.status, b.length);
    try (OutputStream os = ex.getResponseBody()) { os.write(b); }
  }

  private static void securityHeaders(com.sun.net.httpserver.Headers h) {
    h.set("X-Content-Type-Options", "nosniff");
    h.set("Referrer-Policy", "no-referrer");
    h.set("X-Frame-Options", "DENY");
    h.set("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; " + MediaPolicy.cspDirective() + "; style-src 'self' 'unsafe-inline'; font-src 'self' data:; object-src 'none'; frame-ancestors 'none'");
  }

  private static final Map<String, String> MIME = Map.of(".html", "text/html; charset=utf-8", ".js", "text/javascript",
      ".css", "text/css", ".svg", "image/svg+xml", ".json", "application/json", ".woff2", "font/woff2",
      ".ttf", "font/ttf", ".woff", "font/woff", ".png", "image/png", ".ico", "image/x-icon");

  private void serveStatic(HttpExchange ex, String path) throws IOException {
    Path root = webDist.toAbsolutePath().normalize();
    Path file = root.resolve(path.substring(1)).normalize();
    if (!file.startsWith(root) || !Files.isRegularFile(file)) file = root.resolve("index.html"); // SPA fallback
    var h = ex.getResponseHeaders();
    securityHeaders(h);
    if (!Files.isRegularFile(file)) {
      byte[] b = "Web app not built. Run scripts/setup.sh (see docs/RUNBOOK.md).".getBytes(StandardCharsets.UTF_8);
      h.set("Content-Type", "text/plain; charset=utf-8");
      ex.sendResponseHeaders(503, b.length);
      try (OutputStream os = ex.getResponseBody()) { os.write(b); }
      return;
    }
    String name = file.getFileName().toString();
    String ext = name.contains(".") ? name.substring(name.lastIndexOf('.')) : "";
    h.set("Content-Type", MIME.getOrDefault(ext, "application/octet-stream"));
    h.set("Cache-Control", name.equals("index.html") ? "no-cache" : "public, max-age=31536000, immutable");
    byte[] b = Files.readAllBytes(file);
    ex.sendResponseHeaders(200, b.length);
    try (OutputStream os = ex.getResponseBody()) { os.write(b); }
  }
}
