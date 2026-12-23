package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.billing.RazorpayProvider;
import app.neetiitpro.billing.SandboxProvider;
import app.neetiitpro.notify.ExpoPushAdapter;
import app.neetiitpro.notify.SmsProvider;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import app.neetiitpro.security.SmtpEmailProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

/**
 * Real provider adapters against FAKE local servers only: Razorpay Payment Links (and its webhook through the billing route), Expo push,
 * a JSON SMS gateway and SMTP. Nothing here talks to a real provider; that needs the business's accounts and the owner's approval.
 */
class ProvidersIT {
  record Req(String method, String path, Map<String, String> headers, String body) {}

  /** A fake HTTP API on 127.0.0.1 that records requests and answers with the given function (status, body). */
  static final class Fake implements AutoCloseable {
    final HttpServer server; final List<Req> seen = new CopyOnWriteArrayList<>();
    Fake(Function<Req, Object[]> answer) throws IOException {
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext("/", ex -> {
        Map<String, String> h = new TreeMap<>(String.CASE_INSENSITIVE_ORDER); ex.getRequestHeaders().forEach((k, v) -> h.put(k, v.get(0)));
        Req r = new Req(ex.getRequestMethod(), ex.getRequestURI().getPath(), h, new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); seen.add(r);
        Object[] a = answer.apply(r); byte[] b = ((String) a[1]).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json"); ex.sendResponseHeaders((Integer) a[0], b.length); ex.getResponseBody().write(b); ex.close();
      });
      server.start();
    }
    String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    @Override public void close() { server.stop(0); }
  }
  static String hmac(String secret, String body) throws Exception {
    Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256")); return HexFormat.of().formatHex(m.doFinal(body.getBytes(StandardCharsets.UTF_8)));
  }

  @Test void razorpayCreatesLinksAndRefundsWithBasicAuth() throws Exception {
    try (Fake f = new Fake(r -> r.path().equals("/v1/payment_links") ? new Object[] {200, "{\"id\":\"plink_T1\",\"short_url\":\"https://rzp.io/i/abc\"}"}
        : r.path().startsWith("/v1/payments/pay_") ? new Object[] {200, "{\"id\":\"rfnd_1\"}"} : new Object[] {500, "{}"})) {
      var p = new RazorpayProvider(f.url(), "rzp_test_key", "secret-123456", "https://app.example.org");
      var s = p.createCheckout("order-1", 49900, "INR");
      assertEquals("plink_T1", s.providerRef()); assertEquals("https://rzp.io/i/abc", s.url());
      Req link = f.seen.get(0);
      assertEquals("Basic " + Base64.getEncoder().encodeToString("rzp_test_key:secret-123456".getBytes(StandardCharsets.UTF_8)), link.headers().get("Authorization"));
      JsonNode lb = Json.parse(link.body());
      assertEquals(49900, lb.get("amount").asInt()); assertEquals("order-1", lb.get("reference_id").asText()); assertFalse(lb.get("accept_partial").asBoolean());
      assertTrue(lb.get("callback_url").asText().startsWith("https://app.example.org/billing"));
      assertThrows(IllegalStateException.class, () -> p.refund("plink_T1", 100, "x", "r1"), "refunds need the payment id, not the link id");
      p.refund("pay_ABC", 49900, "Requested by the parent within 7 days", "ref-42");
      Req rf = f.seen.get(f.seen.size() - 1);
      assertEquals("/v1/payments/pay_ABC/refund", rf.path()); assertEquals("ref-42", Json.parse(rf.body()).at("/notes/refundId").asText());
    }
    try (Fake down = new Fake(r -> new Object[] {503, "{}"})) {
      assertThrows(IllegalStateException.class, () -> new RazorpayProvider(down.url(), "k", "secret-123456", "https://x").createCheckout("o", 1, "INR"));
    }
    assertThrows(IllegalStateException.class, () -> new RazorpayProvider("https://api.razorpay.com", "", "", "https://x"), "keys are required");
  }

  @Test void razorpayWebhooksAreVerifiedNormalisedAndIdempotent() throws Exception {
    String secret = "rzp-webhook-secret-for-tests", student = PlanningIT.newStudent("rzp");
    var billing = ApiSupport.app().billing;
    try (Fake f = new Fake(r -> new Object[] {200, "{\"id\":\"plink_" + UUID.randomUUID().toString().substring(0, 8) + "\",\"short_url\":\"https://rzp.io/i/t\"}"})) {
      billing.configure(new RazorpayProvider(f.url(), "rzp_test_key", "secret-123456", "https://app.example.org"), secret);
      var co = ApiSupport.call("POST", "/api/v1/billing/checkout", ApiSupport.token(student), Json.obj().put("planId", "student-monthly").put("idempotencyKey", UUID.randomUUID().toString()));
      assertEquals(201, co.status(), co.body().toString());
      assertEquals("https://rzp.io/i/t", co.body().get("checkoutUrl").asText());
      String order = co.body().get("orderId").asText();
      String ev = "{\"event\":\"payment_link.paid\",\"payload\":{\"payment_link\":{\"entity\":{\"reference_id\":\"" + order + "\"}},\"payment\":{\"entity\":{\"id\":\"pay_T" + order.substring(0, 8) + "\",\"amount\":49900}}}}";
      String eid = "evt_" + UUID.randomUUID();
      assertEquals(400, hook("razorpay", ev, "deadbeef", eid).statusCode(), "bad signature");
      assertEquals(404, hook("sandbox", ev, "x", eid).statusCode(), "only the active provider's route accepts events");
      var ok = hook("razorpay", ev, hmac(secret, ev), eid);
      assertEquals(200, ok.statusCode(), ok.body());
      assertEquals("PAID", status(order));
      assertEquals("pay_T" + order.substring(0, 8), ApiSupport.db().tx(c -> Db.one(c, "SELECT provider_ref FROM orders WHERE id = ?::uuid", order).get().str("provider_ref")), "refunds go against the payment id");
      var again = hook("razorpay", ev, hmac(secret, ev), eid);
      assertEquals(200, again.statusCode()); assertTrue(again.body().contains("DUPLICATE") || again.body().contains("duplicate"), again.body());
      String other = "{\"event\":\"order.paid\",\"payload\":{}}";
      assertTrue(hook("razorpay", other, hmac(secret, other), "evt_" + UUID.randomUUID()).body().contains("IGNORED"));
      String wrongAmount = ev.replace("49900", "100"), eid2 = "evt_" + UUID.randomUUID();
      String order2 = ApiSupport.call("POST", "/api/v1/billing/checkout", ApiSupport.token(PlanningIT.newStudent("rzp2")), Json.obj().put("planId", "student-monthly").put("idempotencyKey", UUID.randomUUID().toString())).body().get("orderId").asText();
      wrongAmount = wrongAmount.replace(order, order2);
      hook("razorpay", wrongAmount, hmac(secret, wrongAmount), eid2);
      assertEquals("CREATED", status(order2), "a payment for the wrong amount grants nothing");
    } finally {
      billing.configure(new SandboxProvider(), "sandbox-dev-webhook-secret");
    }
  }
  static HttpResponse<String> hook(String provider, String body, String sig, String eventId) throws Exception {
    return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + "/api/v1/billing/webhook/" + provider)).header("Content-Type", "application/json")
        .header("X-Razorpay-Signature", sig).header("X-Razorpay-Event-Id", eventId).header("X-Signature", sig).POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
  }
  static String status(String order) throws Exception { return ApiSupport.db().tx(c -> Db.one(c, "SELECT status FROM orders WHERE id = ?::uuid", order).get().str("status")); }

  @Test void expoPushSendsAndReportsGoneDevices() throws Exception {
    try (Fake f = new Fake(r -> r.body().contains("Gone") ? new Object[] {200, "{\"data\":[{\"status\":\"error\",\"message\":\"not registered\",\"details\":{\"error\":\"DeviceNotRegistered\"}}]}"}
        : r.body().contains("Bad") ? new Object[] {200, "{\"data\":[{\"status\":\"error\",\"message\":\"MessageTooBig\"}]}"} : new Object[] {200, "{\"data\":[{\"status\":\"ok\",\"id\":\"t1\"}]}"})) {
      var push = new ExpoPushAdapter(f.url() + "/--/api/v2/push/send", "expo-access");
      push.send("android", "ExponentPushToken[abc]", "Revise projectiles", "Your plan has 3 items today");
      JsonNode sent = Json.parse(f.seen.get(0).body()).get(0);
      assertEquals("ExponentPushToken[abc]", sent.get("to").asText()); assertEquals("Bearer expo-access", f.seen.get(0).headers().get("Authorization"));
      assertThrows(ExpoPushAdapter.DeviceGone.class, () -> push.send("ios", "ExponentPushToken[Gone]", "t", "b"));
      assertThrows(IllegalStateException.class, () -> push.send("ios", "ExponentPushToken[Bad]", "t", "b"));
      assertThrows(IllegalArgumentException.class, () -> push.send("ios", "fcm-raw-token", "t", "b"), "only Expo tokens");
    }
  }

  @Test void smsGatewayGetsAShortMessageWithTheTemplate() throws Exception {
    try (Fake f = new Fake(r -> new Object[] {r.body().contains("+910000000000") ? 422 : 200, "{}"})) {
      var sms = new SmsProvider.HttpJson(f.url() + "/send", "sms-key-12345", "NEETPR", "DLT-1107");
      sms.send("+919876543210", "x".repeat(400));
      JsonNode b = Json.parse(f.seen.get(0).body());
      assertEquals("+919876543210", b.get("to").asText()); assertEquals(300, b.get("message").asText().length()); assertEquals("DLT-1107", b.get("templateId").asText());
      assertEquals("Bearer sms-key-12345", f.seen.get(0).headers().get("Authorization"));
      assertThrows(IllegalStateException.class, () -> sms.send("+910000000000", "hi"));
    }
    assertThrows(IllegalStateException.class, () -> new SmsProvider.HttpJson("http://gateway.example.org/send", "sms-key-12345", "S", "T"), "https only outside this machine");
    assertThrows(IllegalStateException.class, () -> new SmsProvider.HttpJson("https://gateway.example.org/send", "short", "S", "T"));
  }

  @Test void smtpSubmitsAUtf8MessageAndNeverStoresTheBody() throws Exception {
    List<String> lines = new CopyOnWriteArrayList<>();
    String to = "parent-" + UUID.randomUUID().toString().substring(0, 6) + "@example.org", body = "Reset link: https://app.example.org/reset?t=SECRET-TOKEN — మీ ఖాతా";
    try (ServerSocket ss = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
      Thread t = new Thread(() -> {
        try (Socket s = ss.accept(); var in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII)); var out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.US_ASCII), true)) {
          out.print("220 fake ESMTP\r\n"); out.flush(); String l; boolean data = false;
          while ((l = in.readLine()) != null) {
            lines.add(l);
            if (data) { if (l.equals(".")) { data = false; out.print("250 queued\r\n"); out.flush(); } continue; }
            if (l.startsWith("EHLO")) out.print("250-fake\r\n250 AUTH PLAIN\r\n");
            else if (l.startsWith("AUTH PLAIN")) out.print("235 ok\r\n");
            else if (l.startsWith("MAIL FROM") || l.startsWith("RCPT TO")) out.print("250 ok\r\n");
            else if (l.equals("DATA")) { out.print("354 go\r\n"); data = true; }
            else if (l.equals("QUIT")) { out.print("221 bye\r\n"); out.flush(); break; }
            else out.print("500 what\r\n");
            out.flush();
          }
        } catch (IOException ignored) { }
      });
      t.start();
      var smtp = new SmtpEmailProvider(ApiSupport.db(), "127.0.0.1", ss.getLocalPort(), "mailer", "pw-123", "noreply@neetiitpro.example", "none");
      smtp.send(to, "Reset your NEETIITPro password", body);
      t.join(5000);
    }
    assertTrue(lines.contains("RCPT TO:<" + to + ">"), lines.toString());
    assertTrue(lines.contains("AUTH PLAIN " + Base64.getEncoder().encodeToString("\0mailer\0pw-123".getBytes(StandardCharsets.UTF_8))));
    assertTrue(lines.stream().anyMatch(l -> l.startsWith("Subject: =?UTF-8?B?")), "encoded subject");
    String encoded = String.join("", lines.subList(lines.indexOf("") + 1, lines.indexOf(".")));
    assertTrue(new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8).contains("మీ ఖాతా"), "UTF-8 body survives");
    String stored = ApiSupport.db().tx(c -> Db.one(c, "SELECT body FROM email_outbox WHERE to_email = ?", to).get().str("body"));
    assertEquals("(not stored)", stored, "reset links are secrets: the body is not kept");
    assertThrows(IllegalStateException.class, () -> new SmtpEmailProvider(ApiSupport.db(), "smtp.example.org", 25, "u", "p", "noreply@x.org", "none"),
        "no password over a plain connection to another machine");
    assertThrows(IllegalStateException.class, () -> new SmtpEmailProvider(ApiSupport.db(), "smtp.example.org", 587, "u", "p", "noreply@x.org", "plain"));
    assertThrows(IllegalArgumentException.class, () -> new SmtpEmailProvider(ApiSupport.db(), "127.0.0.1", 1, null, null, "noreply@x.org", "none").send("not-an-address", "s", "b"));
  }
}
