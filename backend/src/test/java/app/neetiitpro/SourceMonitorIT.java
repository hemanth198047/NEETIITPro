package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.content.ContentToolsModule;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** Source monitor fixes (25 Dec): busy servers are retried, moved documents get a clear message, the request looks like a browser,
 *  and reloading the seed keeps the fingerprint and review the monitor learned unless the source moved to a new address. */
class SourceMonitorIT {
  @Test void busyServersAreRetriedAndFailuresExplained() throws Exception {
    HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    AtomicInteger busyHits = new AtomicInteger(); AtomicReference<String> agent = new AtomicReference<>();
    srv.createContext("/busy", ex -> { agent.set(ex.getRequestHeaders().getFirst("User-Agent"));
      byte[] b = "bulletin".getBytes(StandardCharsets.UTF_8);
      if (busyHits.incrementAndGet() == 1) { ex.sendResponseHeaders(503, -1); ex.close(); return; }
      ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close(); });
    srv.createContext("/gone", ex -> { ex.sendResponseHeaders(404, -1); ex.close(); });
    srv.createContext("/blocked", ex -> { ex.sendResponseHeaders(403, -1); ex.close(); });
    srv.start();
    try {
      String base = "http://127.0.0.1:" + srv.getAddress().getPort();
      var f = ContentToolsModule.httpFetcher(true);
      assertEquals("bulletin", new String(f.fetch(base + "/busy"), StandardCharsets.UTF_8), "a 503 is retried");
      assertEquals(2, busyHits.get());
      assertTrue(agent.get().startsWith("Mozilla/5.0") && agent.get().contains("NEETIITPro-source-monitor"), "browser-like and still names itself: " + agent.get());
      var gone = assertThrows(ContentToolsModule.FetchFailed.class, () -> f.fetch(base + "/gone"));
      assertTrue(gone.getMessage().contains("no longer at this address"), gone.getMessage());
      var blocked = assertThrows(ContentToolsModule.FetchFailed.class, () -> f.fetch(base + "/blocked"));
      assertTrue(blocked.getMessage().contains("refused"), blocked.getMessage());
      assertThrows(IllegalArgumentException.class, () -> ContentToolsModule.httpFetcher().fetch(base + "/busy"), "real sources must be https");
    } finally { srv.stop(0); }
  }

  @Test void reloadingTheSeedKeepsWhatTheMonitorLearned() throws Exception {
    String sid = "it-seed-" + UUID.randomUUID().toString().substring(0, 6);
    var db = ApiSupport.db();
    var src = Json.obj().put("id", sid).put("title", "Test bulletin").put("url", "https://example.org/a.pdf").put("publisher", "Test body")
        .put("retrievalStatus", "RETRIEVED").put("verificationStatus", "UNVERIFIED");
    try {
      db.tx(c -> { app.neetiitpro.seed.SeedLoader.sources(c, src); return null; });
      PlanningIT.sql("UPDATE sources SET sha256 = 'abc', verification_status = 'VERIFIED_OFFICIAL', human_reviewer = 'Reviewer' WHERE id = '" + sid + "'");
      db.tx(c -> { app.neetiitpro.seed.SeedLoader.sources(c, src); return null; }); // a restart reloads the seed
      var r = db.tx(c -> Db.one(c, "SELECT sha256, verification_status, human_reviewer FROM sources WHERE id = ?", sid).get());
      assertEquals("abc", r.str("sha256")); assertEquals("VERIFIED_OFFICIAL", r.str("verification_status")); assertEquals("Reviewer", r.str("human_reviewer"));
      src.put("url", "https://example.org/moved.pdf");
      db.tx(c -> { app.neetiitpro.seed.SeedLoader.sources(c, src); return null; }); // the seed moved the source
      var m = db.tx(c -> Db.one(c, "SELECT url, sha256, verification_status, human_reviewer FROM sources WHERE id = ?", sid).get());
      assertEquals("https://example.org/moved.pdf", m.str("url")); assertNull(m.str("sha256"), "a new address starts with a first check");
      assertEquals("UNVERIFIED", m.str("verification_status")); assertNull(m.str("human_reviewer"), "a new document needs a new review");
    } finally { PlanningIT.sql("DELETE FROM sources WHERE id = '" + sid + "'"); }
  }
}
