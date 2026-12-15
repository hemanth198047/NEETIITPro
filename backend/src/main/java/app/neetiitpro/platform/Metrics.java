package app.neetiitpro.platform;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * In-process counters exposed in the Prometheus text format at GET /api/v1/metrics.
 * Labels use the route template ("/api/v1/lessons/{id}"), never the raw path, so ids and emails never become labels.
 */
public final class Metrics {
  private Metrics() {}
  static final double[] BUCKETS_MS = {5, 10, 25, 50, 100, 250, 500, 1000, 2500, 5000};
  private record Key(String method, String route, String statusClass) {}
  private static final class Series { final LongAdder count = new LongAdder(), sumMs = new LongAdder(); final LongAdder[] buckets = new LongAdder[BUCKETS_MS.length]; Series() { for (int i = 0; i < buckets.length; i++) buckets[i] = new LongAdder(); } }
  private static final Map<Key, Series> HTTP = new ConcurrentHashMap<>();
  private static final Map<String, LongAdder> EVENTS = new ConcurrentHashMap<>();
  private static final Map<String, Supplier<Number>> GAUGES = new ConcurrentHashMap<>();
  static final long STARTED = System.currentTimeMillis();

  public static void http(String method, String route, int status, long ms) {
    Series s = HTTP.computeIfAbsent(new Key(method, route, (status / 100) + "xx"), (k) -> new Series());
    s.count.increment(); s.sumMs.add(ms);
    for (int i = 0; i < BUCKETS_MS.length; i++) if (ms <= BUCKETS_MS[i]) s.buckets[i].increment();
  }

  /** Counts a named business or security event, e.g. "login_failed". Names must be fixed strings, never user data. */
  public static void event(String name) { EVENTS.computeIfAbsent(name, (k) -> new LongAdder()).increment(); }

  public static void gauge(String name, Supplier<Number> value) { GAUGES.put(name, value); }

  /** 200 = allowed; 404 = no token configured outside development (the endpoint does not exist); 401 = wrong or missing token. Constant-time comparison. */
  public static int access(boolean dev, String token, String authorization) {
    if (dev) return 200;
    if (token == null || token.length() < 16) return 404;
    byte[] given = (authorization == null ? "" : authorization).getBytes(java.nio.charset.StandardCharsets.UTF_8), want = ("Bearer " + token).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    return java.security.MessageDigest.isEqual(given, want) ? 200 : 401;
  }

  static String esc(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " "); }

  public static String render() {
    StringBuilder b = new StringBuilder();
    b.append("# HELP neetiitpro_uptime_seconds Seconds since the server started.\n# TYPE neetiitpro_uptime_seconds gauge\n")
        .append("neetiitpro_uptime_seconds ").append((System.currentTimeMillis() - STARTED) / 1000).append('\n');
    b.append("# HELP neetiitpro_http_requests_total HTTP requests by route template and status class.\n# TYPE neetiitpro_http_requests_total counter\n");
    var sorted = new TreeMap<String, Map.Entry<Key, Series>>();
    for (var e : HTTP.entrySet()) sorted.put(e.getKey().route() + " " + e.getKey().method() + " " + e.getKey().statusClass(), e);
    for (var e : sorted.values()) b.append("neetiitpro_http_requests_total").append(labels(e.getKey())).append(' ').append(e.getValue().count.sum()).append('\n');
    b.append("# HELP neetiitpro_http_request_duration_ms Request duration in milliseconds.\n# TYPE neetiitpro_http_request_duration_ms histogram\n");
    for (var e : sorted.values()) {
      Key k = e.getKey(); Series s = e.getValue(); String base = "method=\"" + k.method() + "\",route=\"" + esc(k.route()) + "\",status=\"" + k.statusClass() + "\"";
      for (int i = 0; i < BUCKETS_MS.length; i++) b.append("neetiitpro_http_request_duration_ms_bucket{").append(base).append(",le=\"").append((long) BUCKETS_MS[i]).append("\"} ").append(s.buckets[i].sum()).append('\n');
      b.append("neetiitpro_http_request_duration_ms_bucket{").append(base).append(",le=\"+Inf\"} ").append(s.count.sum()).append('\n');
      b.append("neetiitpro_http_request_duration_ms_sum{").append(base).append("} ").append(s.sumMs.sum()).append('\n');
      b.append("neetiitpro_http_request_duration_ms_count{").append(base).append("} ").append(s.count.sum()).append('\n');
    }
    b.append("# HELP neetiitpro_events_total Named application events.\n# TYPE neetiitpro_events_total counter\n");
    for (var e : new TreeMap<>(EVENTS).entrySet()) b.append("neetiitpro_events_total{event=\"").append(esc(e.getKey())).append("\"} ").append(e.getValue().sum()).append('\n');
    for (var e : new TreeMap<>(GAUGES).entrySet()) {
      Number v; try { v = e.getValue().get(); } catch (RuntimeException ex) { continue; } // a failing gauge is skipped, never fails the scrape
      b.append("# TYPE ").append(e.getKey()).append(" gauge\n").append(e.getKey()).append(' ').append(v).append('\n');
    }
    return b.toString();
  }

  private static String labels(Key k) { return "{method=\"" + k.method() + "\",route=\"" + esc(k.route()) + "\",status=\"" + k.statusClass() + "\"}"; }
}
