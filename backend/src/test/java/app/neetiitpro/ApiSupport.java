package app.neetiitpro;

import app.neetiitpro.platform.Config;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

/** Boots the real application once per JVM against the test database (schema reset, migrations, seed). */
public final class ApiSupport {
  public static final String PW = "NEETIITPro#Dev2026";
  private static App app;
  private static String base;
  public static String baseUrl() throws Exception { app(); return base; }
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static final Map<String, String> TOKENS = new HashMap<>();

  public record Resp(int status, JsonNode body) {}

  public static synchronized App app() throws Exception {
    if (app != null) return app;
    Map<String, String> env = new HashMap<>(System.getenv());
    env.putIfAbsent("DB_URL", "jdbc:postgresql://localhost:5432/neetiitpro_test");
    env.putIfAbsent("DB_PASSWORD", "neetiitpro_dev_only");
    env.putIfAbsent("SEED_DIR", "../content/seed");
    env.put("PORT", "0");
    env.put("APP_ENV", "dev");
    if (!env.get("DB_URL").contains("test")) throw new IllegalStateException("Refusing to reset a non-test database: " + env.get("DB_URL"));
    Config cfg = Config.from(env);
    app = new App(cfg);
    app.db.tx(c -> { try (Statement s = c.createStatement()) { s.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public;"); } return null; });
    app.migrateAndSeed();
    app.serve();
    base = "http://localhost:" + app.http.port();
    return app;
  }

  public static Db db() throws Exception { return app().db; }

  /** Drops a cached sign-in token (another test may have revoked every session of that account). */
  public static void forget(String email) { synchronized (TOKENS) { TOKENS.remove(email); } }

  public static String token(String email) throws Exception {
    app();
    synchronized (TOKENS) {
      if (TOKENS.containsKey(email)) return TOKENS.get(email);
      Resp r = call("POST", "/api/v1/auth/login", null, Json.obj().put("email", email).put("password", PW), Map.of("X-NeetIITPro-Client", "mobile"));
      if (r.status != 200) throw new IllegalStateException("login failed for " + email + ": " + r.body);
      TOKENS.put(email, r.body.get("token").asText());
      return TOKENS.get(email);
    }
  }

  public static Resp call(String method, String path, String token, JsonNode body) throws Exception {
    return call(method, path, token, body, Map.of());
  }

  public static Resp call(String method, String path, String token, JsonNode body, Map<String, String> headers) throws Exception {
    app();
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json");
    headers.forEach(b::header);
    if (token != null) b.header("Authorization", "Bearer " + token);
    b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body)));
    HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
    return new Resp(r.statusCode(), r.body().isEmpty() ? Json.obj() : Json.parse(r.body()));
  }

  public static Resp get(String path, String token) throws Exception { return call("GET", path, token, null); }
  /** For non-JSON responses (calendar files, metrics): status and the body as text. */
  public static String[] raw(String path, String token) throws Exception {
    app();
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)); if (token != null) b.header("Authorization", "Bearer " + token);
    HttpResponse<String> r = HTTP.send(b.GET().build(), HttpResponse.BodyHandlers.ofString());
    return new String[] {String.valueOf(r.statusCode()), r.body(), r.headers().firstValue("Content-Type").orElse("")};
  }
  public static Resp post(String path, String token, JsonNode body) throws Exception { return call("POST", path, token, body == null ? Json.obj() : body); }
  public static Resp put(String path, String token, JsonNode body) throws Exception { return call("PUT", path, token, body); }

  /** Creates an isolated test definition (copy of the demo scheme) so tests do not interfere. */
  public static void createTest(String id, int durationSec, String... questionIds) throws Exception {
    var arr = Json.arr(); for (String q : questionIds) arr.add(q);
    db().tx(c -> Db.update(c, """
        INSERT INTO tests(id, title, label, scheme, duration_sec, question_ids, solution_release, demo)
        SELECT ?, 'IT ' || ?, label, scheme, ?, ?::jsonb, 'AFTER_SUBMIT', true FROM tests WHERE id = 'demo-mixed-short-01'""", id, id, durationSec, arr));
  }
}
