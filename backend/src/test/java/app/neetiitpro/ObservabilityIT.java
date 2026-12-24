package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Http;
import app.neetiitpro.platform.Json;
import app.neetiitpro.platform.Metrics;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Phase 8: the metrics endpoint and client-address handling behind a reverse proxy. */
class ObservabilityIT {
  static HttpResponse<String> raw(String path) throws Exception {
    return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test void metricsUseRouteTemplatesAndNeverLeakIdsOrEmails() throws Exception {
    String s = PlanningIT.newStudent("metrics"), tok = ApiSupport.token(s);
    String lessonId = ApiSupport.get("/api/v1/lessons", tok).body().get("lessons").get(0).get("id").asText();
    assertEquals(200, ApiSupport.get("/api/v1/lessons/" + lessonId, tok).status());
    ApiSupport.call("POST", "/api/v1/auth/login", null, Json.obj().put("email", s).put("password", "wrong-password-1"), Map.of());
    var r = raw("/api/v1/metrics"); assertEquals(200, r.statusCode());
    assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("text/plain"));
    String body = r.body();
    assertTrue(body.contains("neetiitpro_http_requests_total{method=\"GET\",route=\"/api/v1/lessons/{id}\",status=\"2xx\"}"), "labelled by template");
    assertTrue(body.contains("neetiitpro_http_request_duration_ms_bucket"));
    assertTrue(body.contains("neetiitpro_events_total{event=\"login_failed\"}"));
    assertTrue(body.contains("neetiitpro_db_pool_active") && body.contains("neetiitpro_notification_outbox_pending"));
    assertFalse(body.contains(lessonId), "no ids as labels"); assertFalse(body.contains("@"), "no email addresses");
  }

  @Test void outsideDevelopmentMetricsNeedAToken() {
    assertEquals(200, Metrics.access(true, null, null));
    assertEquals(404, Metrics.access(false, null, null), "no token configured: the endpoint does not exist");
    assertEquals(404, Metrics.access(false, "short", "Bearer short"), "too short a token counts as none");
    String t = "a-long-metrics-token-123";
    assertEquals(401, Metrics.access(false, t, null)); assertEquals(401, Metrics.access(false, t, "Bearer wrong-token-value-00"));
    assertEquals(200, Metrics.access(false, t, "Bearer " + t));
  }

  static String lastLoginIp(String email) throws Exception {
    return ApiSupport.db().tx(c -> Db.one(c, "SELECT e.ip FROM security_events e JOIN users u ON u.id = e.user_id WHERE u.email = ? AND e.kind = 'LOGIN' ORDER BY e.id DESC LIMIT 1", email).get().str("ip"));
  }
  static int login(String email, String xff) throws Exception {
    return ApiSupport.call("POST", "/api/v1/auth/login", null, Json.obj().put("email", email).put("password", ApiSupport.PW), Map.of("X-Forwarded-For", xff)).status();
  }

  @Test void forwardedForIsBelievedOnlyFromATrustedProxy() throws Exception {
    String s = PlanningIT.newStudent("proxy");
    try {
      Http.trustProxies(null);
      assertEquals(200, login(s, "203.0.113.7"));
      assertNotEquals("203.0.113.7", lastLoginIp(s), "an untrusted client cannot choose its own address");
      Http.trustProxies("127.0.0.1,0:0:0:0:0:0:0:1,::1");
      assertEquals(200, login(s, "198.51.100.1, 203.0.113.9"));
      assertEquals("203.0.113.9", lastLoginIp(s), "the proxy's view of the client (rightmost untrusted entry) is used");
    } finally { Http.trustProxies(null); }
  }
}
