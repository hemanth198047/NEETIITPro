package app.neetiitpro.platform;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executors;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.HandlerMethodReturnValueHandler;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurationSupport;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

/**
 * The web adapter: Spring Boot's embedded Tomcat and Spring MVC (ADR-001, ARC-04). Every module is a Spring
 * {@code @Controller}; each route is a {@code @GetMapping}/{@code @PostMapping}/... method taking one {@link Ctx} and
 * returning a JSON tree, {@link Text} or {@link Binary}. This class keeps the rules that applied before the move:
 * request ids, JSON error bodies, the JSON content-type check on mutations, per-route body limits, security headers,
 * ETag revalidation, gzip, metrics, request logging and the static web app with its single-page fallback.
 * No Spring auto-configuration is used: everything the server does is set up here.
 */
public final class Http {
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
  private static final String CTX = Http.class.getName() + ".CTX";

  private final Path webDist;
  private final List<Object> controllers = new ArrayList<>();
  private AnnotationConfigServletWebServerApplicationContext spring;

  public Http(Path webDist) { this.webDist = webDist; }

  /** Adds a module whose {@code @GetMapping}-style methods become routes. Must be called before {@link #start}. */
  public void register(Object controller) {
    if (spring != null) throw new IllegalStateException("The server has already started");
    controllers.add(controller);
  }

  public static final class Ctx {
    private final HttpServletRequest req;
    public final String requestId = UUID.randomUUID().toString();
    public final String path;
    public Object principal;
    private JsonNode body;
    int status = 200;
    final List<String[]> extraHeaders = new ArrayList<>();
    boolean revalidate;
    private byte[] raw;
    Ctx(HttpServletRequest req) {
      this.req = req;
      String p;
      try { p = java.net.URI.create(req.getRequestURI()).getPath(); } catch (IllegalArgumentException e) { p = req.getRequestURI(); }
      this.path = p == null ? "" : p;
    }
    @SuppressWarnings("unchecked")
    public String param(String k) {
      Object vars = req.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
      return vars instanceof Map<?, ?> m ? ((Map<String, String>) m).get(k) : null;
    }
    public String query(String k) {
      String q = req.getQueryString();
      if (q == null) return null;
      for (String p : q.split("&")) {
        int i = p.indexOf('=');
        String key = i < 0 ? p : p.substring(0, i);
        if (key.equals(k)) return i < 0 ? "" : java.net.URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8);
      }
      return null;
    }
    public String header(String k) { return req.getHeader(k); }
    /** Marks this response as safe to revalidate with an ETag (public-ish content such as lessons and offline manifests). Everything else stays no-store. */
    public void revalidate() { this.revalidate = true; }
    /** The client address. Only when the direct peer is a configured trusted proxy is X-Forwarded-For used: the rightmost entry that is not itself a trusted proxy. */
    public String remoteIp() {
      String peer = req.getRemoteAddr();
      if (!trustedProxies.contains(peer)) return peer; // a client cannot spoof its address by sending the header itself
      String xff = header("X-Forwarded-For"); if (xff == null) return peer;
      String[] parts = xff.split(",");
      for (int i = parts.length - 1; i >= 0; i--) { String ip = parts[i].trim(); if (!ip.isEmpty() && !trustedProxies.contains(ip)) return ip.length() > 64 ? peer : ip; }
      return peer;
    }
    /** The matched route pattern, such as /api/v1/doubts/{did}/messages ("unmatched" before routing or when nothing matched). */
    String routeTemplate() {
      Object p = req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
      return p == null ? "unmatched" : p.toString();
    }
    /** Most requests are small; media uploads (base64 JSON) may be larger. A body over the limit is refused, never cut short. */
    public static final int MAX_BODY = 1_000_000, MAX_UPLOAD_BODY = 21_500_000, MAX_PHOTO_BODY = 3_000_000; // base64 adds a third: 15 MB audio is about 20 MB, a 2 MB photo about 2.8 MB
    int bodyLimit() {
      return switch (routeTemplate()) {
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
        byte[] b = req.getInputStream().readNBytes(limit + 1);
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

  public void start(int port) {
    quietFrameworkLogs();
    var tomcat = new TomcatServletWebServerFactory(port);
    tomcat.addProtocolHandlerCustomizers(ph -> ph.setExecutor(Executors.newVirtualThreadPerTaskExecutor())); // one virtual thread per request, as before
    tomcat.addConnectorCustomizers(c -> { c.setProperty("maxSwallowSize", "-1"); c.setProperty("acceptCount", "256"); }); // a refused large body still gets its 413 answer read by the client
    tomcat.addContextCustomizers(context -> { // requests Tomcat refuses itself (malformed paths) get a bare page: no report, no server name or version
      var valve = new org.apache.catalina.valves.ErrorReportValve(); valve.setShowReport(false); valve.setShowServerInfo(false);
      if (context.getParent() != null) context.getParent().getPipeline().addValve(valve);
    });
    var ctx = new AnnotationConfigServletWebServerApplicationContext();
    ctx.registerBean("tomcatServletWebServerFactory", TomcatServletWebServerFactory.class, () -> tomcat);
    ctx.registerBean(MvcConfig.class);
    ctx.registerBean("dispatcherServlet", DispatcherServlet.class, () -> {
      var ds = new DispatcherServlet(); ds.setDetectAllHandlerExceptionResolvers(false); return ds;
    });
    ctx.registerBean("neetiitproFilter", FilterRegistrationBean.class, () -> {
      var reg = new FilterRegistrationBean<>(new EdgeFilter(webDist)); reg.addUrlPatterns("/*"); reg.setOrder(Ordered.HIGHEST_PRECEDENCE); return reg;
    });
    int i = 0;
    for (Object c : controllers) registerController(ctx, "controller" + (i++) + "_" + c.getClass().getSimpleName(), c);
    ctx.refresh();
    spring = ctx;
  }

  @SuppressWarnings("unchecked")
  private static <T> void registerController(AnnotationConfigServletWebServerApplicationContext ctx, String name, T c) {
    ctx.registerBean(name, (Class<T>) c.getClass(), () -> c); // the real class, so Spring finds its @Controller mappings
  }

  /** Every mapped route as "METHOD /path", read back from Spring MVC (used by the contract test). */
  public Set<String> routes() {
    var mapping = spring.getBean(org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
    Set<String> out = new TreeSet<>();
    for (var info : mapping.getHandlerMethods().keySet())
      for (var m : info.getMethodsCondition().getMethods()) for (String p : info.getPatternValues()) out.add(m.name() + " " + p);
    return out;
  }

  public int port() { return spring.getWebServer().getPort(); }
  public void stop() { if (spring != null) spring.close(); }

  /** Held so the settings stay: java.util.logging keeps loggers only weakly. Our own JSON log already records every request. */
  private static final List<java.util.logging.Logger> FRAMEWORK_LOGGERS = List.of(java.util.logging.Logger.getLogger("org.apache"), java.util.logging.Logger.getLogger("org.springframework"));
  private static void quietFrameworkLogs() { for (var l : FRAMEWORK_LOGGERS) l.setLevel(java.util.logging.Level.WARNING); }

  /** Spring MVC set up by hand: only our argument resolver, our response writer and our error writer are used. */
  @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
  static class MvcConfig extends WebMvcConfigurationSupport {
    @Override protected RequestMappingHandlerAdapter createRequestMappingHandlerAdapter() {
      var a = new RequestMappingHandlerAdapter();
      a.setArgumentResolvers(List.of(new CtxResolver()));
      a.setReturnValueHandlers(List.of(new ResponseWriter()));
      return a;
    }
    @Override protected void configureHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) { resolvers.add(new ErrorWriter()); }
  }

  static Ctx ctx(HttpServletRequest req) {
    Object c = req.getAttribute(CTX);
    if (c instanceof Ctx x) return x;
    Ctx n = new Ctx(req); req.setAttribute(CTX, n); return n;
  }

  static final class CtxResolver implements HandlerMethodArgumentResolver {
    @Override public boolean supportsParameter(MethodParameter p) { return p.getParameterType() == Ctx.class; }
    @Override public Object resolveArgument(MethodParameter p, ModelAndViewContainer mav, NativeWebRequest web, WebDataBinderFactory binders) {
      return ctx(web.getNativeRequest(HttpServletRequest.class));
    }
  }

  static final class ResponseWriter implements HandlerMethodReturnValueHandler {
    @Override public boolean supportsReturnType(MethodParameter p) { return true; }
    @Override public void handleReturnValue(Object result, MethodParameter p, ModelAndViewContainer mav, NativeWebRequest web) throws Exception {
      mav.setRequestHandled(true);
      var req = web.getNativeRequest(HttpServletRequest.class); var res = web.getNativeResponse(HttpServletResponse.class);
      Ctx ctx = ctx(req);
      if (result instanceof Text t) sendText(res, ctx, t); else if (result instanceof Binary b) sendBinary(res, ctx, b);
      else sendJson(req, res, ctx, ctx.status, result == null ? Json.obj() : result);
    }
  }

  /** Every failure inside routing or a handler becomes the same JSON error body as before. */
  static final class ErrorWriter implements HandlerExceptionResolver {
    @Override public ModelAndView resolveException(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
      try { writeError(req, res, ctx(req), ex); } catch (IOException io) { Log.error("response.failed", "error", io.toString()); }
      return new ModelAndView();
    }
  }

  static void writeError(HttpServletRequest req, HttpServletResponse res, Ctx ctx, Throwable ex) throws IOException {
    if (ex instanceof ApiException e) sendError(req, res, ctx, e.status, e.code, e.getMessage());
    else if (ex instanceof IllegalArgumentException e) sendError(req, res, ctx, 400, "BAD_REQUEST", e.getMessage());
    else if (ex instanceof HttpRequestMethodNotSupportedException) sendError(req, res, ctx, 405, "METHOD_NOT_ALLOWED", "Method not allowed");
    else if (ex instanceof NoHandlerFoundException) { var nf = ApiException.notFound("Route"); sendError(req, res, ctx, nf.status, nf.code, nf.getMessage()); }
    else {
      Log.error("request.failed", "requestId", ctx.requestId, "path", ctx.path, "error", ex.toString());
      sendError(req, res, ctx, 500, "INTERNAL", "Unexpected error. Reference: " + ctx.requestId);
    }
  }

  /** Runs for every request: static files, the content-type check, request logging and metrics. API requests go on to Spring MVC. */
  static final class EdgeFilter extends OncePerRequestFilter {
    private final Path webDist;
    EdgeFilter(Path webDist) { this.webDist = webDist; }
    @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
      long t0 = System.nanoTime();
      Ctx ctx = ctx(req);
      String method = req.getMethod();
      boolean isStatic = !ctx.path.startsWith("/api/");
      try {
        if (isStatic) { serveStatic(res, ctx, webDist, ctx.path); return; }
        // CSRF defence for cookie-authenticated mutations: require JSON content type on non-GET.
        if (!method.equals("GET") && !method.equals("HEAD")) {
          String ct = ctx.header("Content-Type");
          if (ct == null || !ct.toLowerCase().startsWith("application/json"))
            throw new ApiException(415, "UNSUPPORTED_MEDIA_TYPE", "Use Content-Type: application/json");
        }
        chain.doFilter(req, res);
      } catch (Exception e) {
        Throwable cause = e instanceof ServletException se && se.getRootCause() != null ? se.getRootCause() : e;
        if (!res.isCommitted()) { res.reset(); writeError(req, res, ctx, cause); }
        else Log.error("request.failed", "requestId", ctx.requestId, "path", ctx.path, "error", cause.toString());
      } finally {
        long ms = (System.nanoTime() - t0) / 1_000_000;
        Log.info("http", "requestId", ctx.requestId, "method", method, "path", ctx.path, "status", ctx.status, "ms", ms);
        Metrics.http(method, isStatic ? "static" : ctx.routeTemplate(), ctx.status, ms);
      }
    }
  }

  private static void sendError(HttpServletRequest req, HttpServletResponse res, Ctx ctx, int status, String code, String msg) throws IOException {
    var n = Json.obj(); n.put("error", code); n.put("message", msg); n.put("requestId", ctx.requestId);
    ctx.revalidate = false;
    sendJson(req, res, ctx, status, n);
  }

  private static void sendJson(HttpServletRequest req, HttpServletResponse res, Ctx ctx, int status, Object body) throws IOException {
    ctx.status = status;
    String json = Json.write(body);
    byte[] b = json.getBytes(StandardCharsets.UTF_8);
    res.setContentType("application/json; charset=utf-8");
    res.setHeader("Cache-Control", ctx.revalidate && status == 200 ? "private, no-cache" : "no-store");
    securityHeaders(res);
    res.setHeader("X-Request-Id", ctx.requestId);
    for (String[] kv : ctx.extraHeaders) res.addHeader(kv[0], kv[1]);
    if (ctx.revalidate && status == 200) {
      String etag = "\"" + Migrator.sha256(json).substring(0, 32) + "\"";
      res.setHeader("ETag", etag);
      if (etag.equals(req.getHeader("If-None-Match"))) { ctx.status = 304; res.setStatus(304); return; }
    }
    res.addHeader("Vary", "Accept-Encoding");
    String ae = req.getHeader("Accept-Encoding");
    if (b.length > 1024 && ae != null && ae.toLowerCase().contains("gzip")) { // saves most of the bandwidth on lesson and manifest payloads
      var bos = new java.io.ByteArrayOutputStream();
      try (var gz = new java.util.zip.GZIPOutputStream(bos)) { gz.write(b); }
      b = bos.toByteArray(); res.setHeader("Content-Encoding", "gzip");
    }
    write(res, status, b);
  }

  private static void sendBinary(HttpServletResponse res, Ctx ctx, Binary b) throws IOException {
    res.setContentType(b.contentType()); securityHeaders(res); res.setHeader("X-Request-Id", ctx.requestId);
    res.setHeader("Cache-Control", "private, max-age=86400"); // assets are immutable: a changed file gets a new id
    res.setHeader("Content-Disposition", (b.inline() ? "inline" : "attachment") + "; filename=\"" + b.fileName().replaceAll("[^A-Za-z0-9._-]", "_") + "\"");
    write(res, ctx.status, b.bytes());
  }

  private static void sendText(HttpServletResponse res, Ctx ctx, Text t) throws IOException {
    res.setContentType(t.contentType()); res.setHeader("Cache-Control", "no-store"); securityHeaders(res); res.setHeader("X-Request-Id", ctx.requestId);
    write(res, ctx.status, t.body().getBytes(StandardCharsets.UTF_8));
  }

  private static void write(HttpServletResponse res, int status, byte[] b) throws IOException {
    res.setStatus(status);
    res.setContentLength(b.length);
    try (OutputStream os = res.getOutputStream()) { os.write(b); }
  }

  private static void securityHeaders(HttpServletResponse res) {
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("Referrer-Policy", "no-referrer");
    res.setHeader("X-Frame-Options", "DENY");
    res.setHeader("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; " + MediaPolicy.cspDirective() + "; style-src 'self' 'unsafe-inline'; font-src 'self' data:; object-src 'none'; frame-ancestors 'none'");
  }

  private static final Map<String, String> MIME = Map.of(".html", "text/html; charset=utf-8", ".js", "text/javascript",
      ".css", "text/css", ".svg", "image/svg+xml", ".json", "application/json", ".woff2", "font/woff2",
      ".ttf", "font/ttf", ".woff", "font/woff", ".png", "image/png", ".ico", "image/x-icon");

  private static void serveStatic(HttpServletResponse res, Ctx ctx, Path webDist, String path) throws IOException {
    Path root = webDist.toAbsolutePath().normalize();
    Path file;
    try { file = root.resolve(path.substring(1)).normalize(); } catch (java.nio.file.InvalidPathException e) { file = root.resolve("index.html"); }
    if (!file.startsWith(root) || !Files.isRegularFile(file)) file = root.resolve("index.html"); // SPA fallback
    securityHeaders(res);
    if (!Files.isRegularFile(file)) {
      ctx.status = 503;
      res.setContentType("text/plain; charset=utf-8");
      write(res, 503, "Web app not built. Run scripts/setup.sh (see docs/RUNBOOK.md).".getBytes(StandardCharsets.UTF_8));
      return;
    }
    String name = file.getFileName().toString();
    String ext = name.contains(".") ? name.substring(name.lastIndexOf('.')) : "";
    res.setContentType(MIME.getOrDefault(ext, "application/octet-stream"));
    res.setHeader("Cache-Control", name.equals("index.html") ? "no-cache" : "public, max-age=31536000, immutable");
    write(res, 200, Files.readAllBytes(file));
  }
}
