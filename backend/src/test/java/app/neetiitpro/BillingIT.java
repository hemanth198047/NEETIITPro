package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.billing.WebhookSigner;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import app.neetiitpro.security.SecurityPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Phase 8: plans, trials, coupons, checkout, signed idempotent webhooks, receipts, refunds, scholarships and entitlements. The provider is a sandbox: no money ever moves. */
class BillingIT {
  static final String ADMIN = "admin@demo.neetiitpro.local", TEACHER = "teacher@demo.neetiitpro.local", PARENT = "parent@demo.neetiitpro.local", SECRET = "sandbox-dev-webhook-secret";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { var r = ApiSupport.call(m, path, ApiSupport.token(who), body); if (r.status() == 401) { ApiSupport.forget(who); r = ApiSupport.call(m, path, ApiSupport.token(who), body); } return r; }
  static ObjectNode o() { return Json.obj(); }
  static String key() { return "key-" + UUID.randomUUID(); }
  @AfterEach void reset() throws Exception { PlanningIT.sql("UPDATE tenants SET entitlement_enforced = false"); SecurityPolicy.devInbox = true; }
  static void enforce(boolean on) throws Exception { assertEquals(200, call("PUT", "/api/v1/admin/billing/enforcement", ADMIN, o().put("enforced", on)).status()); }

  /** Sends exactly these bytes with the given signature header, as a payment provider would. */
  static ApiSupport.Resp hook(String rawBody, String signature) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(ApiSupport.baseUrl() + "/api/v1/billing/webhook/sandbox")).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(rawBody));
    if (signature != null) b.header("X-Signature", signature);
    HttpResponse<String> r = HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    return new ApiSupport.Resp(r.statusCode(), r.body().isBlank() ? Json.obj() : Json.parse(r.body()));
  }
  static ApiSupport.Resp signed(String eventId, String type, ObjectNode data) throws Exception { ObjectNode e = o().put("id", eventId).put("type", type); e.set("data", data); String raw = Json.write(e); return hook(raw, WebhookSigner.header(SECRET, Instant.now().getEpochSecond(), raw.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }

  static JsonNode checkout(String who, String plan, String coupon, String key) throws Exception {
    ObjectNode b = o().put("planId", plan).put("idempotencyKey", key); if (coupon != null) b.put("couponCode", coupon);
    var r = call("POST", "/api/v1/billing/checkout", who, b); assertTrue(r.status() == 201 || r.status() == 200, r.body().toString()); return r.body();
  }
  static void pay(String who, String orderId) throws Exception { var r = call("POST", "/api/v1/billing/sandbox/" + orderId + "/succeed", who, o()); assertEquals(200, r.status(), r.body().toString()); assertEquals("PAID_AND_GRANTED", r.body().get("webhookResult").get("outcome").asText()); }
  static JsonNode ent(String who) throws Exception { return call("GET", "/api/v1/me/entitlement", who, null).body(); }
  static String coupon(String planId, int pct, Integer max) throws Exception {
    String code = "T" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(); ObjectNode b = o().put("code", code).put("percentOff", pct); if (max != null) b.put("maxRedemptions", max); if (planId != null) b.put("planId", planId);
    assertEquals(201, call("POST", "/api/v1/admin/billing/coupons", ADMIN, b).status()); return code;
  }

  @Test void everythingIsFreeUntilTheInstituteEnforcesPlansAndThenOnlyPaidExtrasAreGated() throws Exception {
    String s = PlanningIT.newStudent("free");
    var plans = call("GET", "/api/v1/billing/plans", s, null).body(); assertTrue(plans.get("placeholderPrices").asBoolean()); assertTrue(plans.get("note").asText().contains("placeholders")); assertTrue(plans.get("plans").size() >= 3);
    var e0 = ent(s); assertTrue(e0.get("entitled").asBoolean()); assertEquals("NOT_ENFORCED", e0.get("reason").asText());
    assertEquals(200, call("GET", "/api/v1/offline/manifest", s, null).status());
    assertEquals(403, call("PUT", "/api/v1/admin/billing/enforcement", s, o().put("enforced", true)).status());
    enforce(true);
    var e1 = ent(s); assertFalse(e1.get("entitled").asBoolean()); assertTrue(e1.get("trialAvailable").asBoolean());
    var blocked = call("GET", "/api/v1/offline/manifest", s, null); assertEquals(402, blocked.status()); assertEquals("PAYMENT_REQUIRED", blocked.body().get("error").asText());
    assertEquals(200, call("GET", "/api/v1/lessons", s, null).status(), "core learning is never gated"); assertEquals(200, call("GET", "/api/v1/practice/next", s, null).status());
    assertEquals(200, call("GET", "/api/v1/tests", s, null).status());
  }

  @Test void aTrialStartsOnceAndUnlocksExtras() throws Exception {
    String s = PlanningIT.newStudent("trial"); enforce(true);
    assertEquals(403, call("POST", "/api/v1/billing/trial", PARENT, o()).status());
    var t = call("POST", "/api/v1/billing/trial", s, o()); assertEquals(200, t.status()); assertEquals(14, t.body().get("days").asInt());
    var e = ent(s); assertTrue(e.get("entitled").asBoolean()); assertEquals("TRIAL", e.get("reason").asText()); assertFalse(e.get("trialAvailable").asBoolean());
    assertEquals(200, call("GET", "/api/v1/offline/manifest", s, null).status());
    assertEquals(409, call("POST", "/api/v1/billing/trial", s, o()).status());
    PlanningIT.sql("UPDATE subscriptions SET ends_at = now() - interval '1 minute' WHERE id IN (SELECT subscription_id FROM subscription_members WHERE student_id = (SELECT id FROM users WHERE email = '" + s + "'))");
    assertEquals(402, call("GET", "/api/v1/offline/manifest", s, null).status(), "an expired trial stops unlocking extras");
  }

  @Test void checkoutIsIdempotentPricesCouponsCorrectlyAndGrantsAccessOnlyWhenTheSignedWebhookArrives() throws Exception {
    String s = PlanningIT.newStudent("buy"); enforce(true); String k = key();
    JsonNode a = checkout(s, "student-monthly", null, k);
    assertEquals(49900, a.get("amountMinor").asInt()); assertEquals("CREATED", a.get("status").asText()); assertTrue(a.get("checkoutUrl").asText().contains("/billing/sandbox/")); assertFalse(a.get("replayedRequest").asBoolean());
    JsonNode again = checkout(s, "student-monthly", null, k); assertEquals(a.get("orderId").asText(), again.get("orderId").asText()); assertTrue(again.get("replayedRequest").asBoolean());
    assertEquals(409, call("POST", "/api/v1/billing/checkout", s, o().put("planId", "student-yearly").put("idempotencyKey", k)).status(), "the same key cannot buy something else");
    assertFalse(ent(s).get("entitled").asBoolean(), "creating an order grants nothing");
    assertEquals(400, call("POST", "/api/v1/billing/checkout", s, o().put("planId", "student-monthly").put("idempotencyKey", "short")).status());
    assertEquals(404, call("POST", "/api/v1/billing/checkout", s, o().put("planId", "free").put("idempotencyKey", key())).status(), "the free plan cannot be bought");
    assertEquals(400, call("POST", "/api/v1/billing/checkout", s, o().put("planId", "student-monthly").put("idempotencyKey", key()).put("couponCode", "NOPE-NOPE")).status());
    String half = coupon("student-monthly", 50, null);
    assertEquals(24950, checkout(s, "student-monthly", half.toLowerCase(), key()).get("amountMinor").asInt(), "50% off, and codes are not case sensitive");
    assertEquals(400, call("POST", "/api/v1/billing/checkout", s, o().put("planId", "student-yearly").put("idempotencyKey", key()).put("couponCode", half)).status(), "a coupon for one plan does not work on another");
    String id = a.get("orderId").asText(); pay(s, id);
    var e = ent(s); assertTrue(e.get("entitled").asBoolean()); assertEquals("PAID", e.get("reason").asText()); assertEquals("student-monthly", e.get("planId").asText());
    assertEquals(200, call("GET", "/api/v1/offline/manifest", s, null).status());
    var orders = call("GET", "/api/v1/billing/orders", s, null).body().get("orders"); JsonNode paid = null; for (JsonNode x : orders) if (x.get("orderId").asText().equals(id)) paid = x;
    assertTrue(paid.get("invoiceNumber").asText().matches("NP-\\d{4}-\\d{6}")); assertTrue(paid.get("taxNote").asText().contains("not a tax invoice")); assertEquals("PAID", paid.get("status").asText());
    var again2 = signedPaid(id, 49900, "evt_" + UUID.randomUUID()); assertEquals("ALREADY_PAID", again2.body().get("outcome").asText(), "a second payment event cannot extend access twice");
    long subs = ApiSupport.db().tx(c -> ((Number) Db.one(c, "SELECT count(*) AS n FROM subscriptions WHERE order_id = '" + id + "'").orElseThrow().get("n")).longValue()); assertEquals(1, subs);
  }
  static ApiSupport.Resp signedPaid(String orderId, int amount, String eventId) throws Exception { return signed(eventId, "payment.succeeded", o().put("orderId", orderId).put("amountMinor", amount)); }

  @Test void webhooksAreAuthenticatedIdempotentAmountCheckedAndTolerantOfNonsense() throws Exception {
    String s = PlanningIT.newStudent("hook"); enforce(true); String id = checkout(s, "student-monthly", null, key()).get("orderId").asText();
    String body = Json.write(o().put("id", "evt_x").put("type", "payment.succeeded").set("data", o().put("orderId", id).put("amountMinor", 49900)));
    assertEquals("INVALID_SIGNATURE", hook(body, null).body().get("error").asText());
    assertEquals(400, hook(body, "t=1,v1=deadbeef").status());
    long stale = Instant.now().getEpochSecond() - 3600; assertEquals(400, hook(body, WebhookSigner.header(SECRET, stale, body.getBytes())).status(), "an old but correctly signed request is refused");
    assertEquals(400, hook(body + " ", WebhookSigner.header(SECRET, Instant.now().getEpochSecond(), body.getBytes())).status(), "a changed body is refused");
    assertFalse(ent(s).get("entitled").asBoolean(), "none of that granted anything");
    var wrong = signedPaid(id, 100, "evt_" + UUID.randomUUID()); assertEquals("REJECTED_AMOUNT_MISMATCH", wrong.body().get("outcome").asText());
    assertFalse(ent(s).get("entitled").asBoolean(), "an event for the wrong amount grants nothing");
    String ev = "evt_" + UUID.randomUUID();
    assertEquals("PAID_AND_GRANTED", signedPaid(id, 49900, ev).body().get("outcome").asText());
    var dup = signedPaid(id, 49900, ev); assertEquals("DUPLICATE", dup.body().get("status").asText());
    assertEquals("ORDER_NOT_FOUND", signedPaid(UUID.randomUUID().toString(), 49900, "evt_" + UUID.randomUUID()).body().get("outcome").asText());
    assertEquals("ORDER_NOT_FOUND", signedPaid("not-a-uuid", 49900, "evt_" + UUID.randomUUID()).body().get("outcome").asText());
    assertEquals("IGNORED_UNKNOWN_TYPE", signed("evt_" + UUID.randomUUID(), "customer.updated", o()).body().get("outcome").asText());
    assertEquals(400, hook("not json", WebhookSigner.header(SECRET, Instant.now().getEpochSecond(), "not json".getBytes())).status());
    long invoices = ApiSupport.db().tx(c -> ((Number) Db.one(c, "SELECT count(*) AS n FROM invoices WHERE order_id = '" + id + "'").orElseThrow().get("n")).longValue()); assertEquals(1, invoices);
    String failing = checkout(s, "student-yearly", null, key()).get("orderId").asText();
    assertEquals("FAILED_RECORDED", signed("evt_" + UUID.randomUUID(), "payment.failed", o().put("orderId", failing)).body().get("outcome").asText());
    SecurityPolicy.devInbox = false; assertEquals(404, call("POST", "/api/v1/billing/sandbox/" + failing + "/succeed", s, o()).status(), "the development control does not exist outside dev");
  }

  @Test void withoutAConfiguredProviderCheckoutRefusesInsteadOfCreatingUnpayableOrders() throws Exception {
    String s = PlanningIT.newStudent("nopay");
    try {
      ApiSupport.app().billing.checkoutEnabled(false);
      var r = call("POST", "/api/v1/billing/checkout", s, o().put("planId", "student-monthly").put("idempotencyKey", key()));
      assertEquals(503, r.status()); assertEquals("PAYMENTS_NOT_CONFIGURED", r.body().get("error").asText());
      assertEquals(0, call("GET", "/api/v1/billing/orders", s, null).body().get("orders").size(), "no order was created");
      assertEquals(200, call("GET", "/api/v1/billing/plans", s, null).status(), "plans can still be shown");
    } finally { ApiSupport.app().billing.checkoutEnabled(true); }
  }

  /** A single-use coupon is reserved at checkout, so the second buyer is refused before paying, never after; a failed payment frees it. */
  @Test void aSingleUseCouponIsReservedAtCheckoutAndReleasedWhenPaymentFails() throws Exception {
    String a = PlanningIT.newStudent("cra"), b = PlanningIT.newStudent("crb"); String once = coupon("student-monthly", 25, 1);
    String oa = checkout(a, "student-monthly", once, key()).get("orderId").asText(); // reserved, not yet paid
    var refused = call("POST", "/api/v1/billing/checkout", b, o().put("planId", "student-monthly").put("idempotencyKey", key()).put("couponCode", once));
    assertEquals(400, refused.status()); assertEquals("COUPON_USED_UP", refused.body().get("error").asText(), "refused before paying, not after");
    var failed = call("POST", "/api/v1/billing/sandbox/" + oa + "/fail", a, o()); assertEquals("FAILED_RECORDED", failed.body().get("webhookResult").get("outcome").asText());
    String ob = checkout(b, "student-monthly", once, key()).get("orderId").asText(); pay(b, ob); // the failed payment gave it back
    Integer redeemed = ApiSupport.db().tx(c -> Db.one(c, "SELECT redeemed FROM coupons WHERE code = ?", once).get().integer("redeemed")); assertEquals(Integer.valueOf(1), redeemed, "redeemed exactly once");
  }

  @Test void couponsHaveLimitsAndAFullDiscountNeedsNoPayment() throws Exception {
    String a = PlanningIT.newStudent("cpa"), b = PlanningIT.newStudent("cpb"); enforce(true);
    String once = coupon(null, 20, 1); String oid = checkout(a, "student-monthly", once, key()).get("orderId").asText(); pay(a, oid);
    var used = call("POST", "/api/v1/billing/checkout", b, o().put("planId", "student-monthly").put("idempotencyKey", key()).put("couponCode", once)); assertEquals(400, used.status()); assertEquals("COUPON_USED_UP", used.body().get("error").asText());
    ObjectNode free = o().put("code", "F" + UUID.randomUUID().toString().substring(0, 8).toUpperCase()).put("percentOff", 100);
    assertEquals(201, call("POST", "/api/v1/admin/billing/coupons", ADMIN, free).status());
    var cross = call("POST", "/api/v1/billing/checkout", "student@north.neetiitpro.local", o().put("planId", "student-monthly").put("idempotencyKey", key()).put("couponCode", free.get("code").asText()));
    assertEquals(400, cross.status(), "a coupon belongs to the institute that made it"); assertEquals("COUPON_INVALID", cross.body().get("error").asText());
    var f = checkout(b, "student-monthly", free.get("code").asText(), key()); assertEquals(0, f.get("amountMinor").asInt()); assertEquals("PAID", f.get("status").asText()); assertTrue(ent(b).get("entitled").asBoolean());
    assertEquals(400, call("POST", "/api/v1/admin/billing/coupons", ADMIN, o().put("code", "X").put("percentOff", 10)).status());
    assertEquals(400, call("POST", "/api/v1/admin/billing/coupons", ADMIN, o().put("code", "BOTHKINDS").put("percentOff", 10).put("amountOffMinor", 100)).status());
    assertEquals(400, call("POST", "/api/v1/admin/billing/coupons", ADMIN, o().put("code", "TOOMUCH").put("percentOff", 150)).status());
    assertEquals(403, call("POST", "/api/v1/admin/billing/coupons", TEACHER, o().put("code", "NOPEONE").put("percentOff", 10)).status());
    String exp = "E" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(); assertEquals(201, call("POST", "/api/v1/admin/billing/coupons", ADMIN, o().put("code", exp).put("percentOff", 10).put("validUntil", "2020-01-01T00:00:00Z")).status());
    assertEquals("COUPON_EXPIRED", call("POST", "/api/v1/billing/checkout", b, o().put("planId", "student-yearly").put("idempotencyKey", key()).put("couponCode", exp)).body().get("error").asText());
    assertTrue(call("GET", "/api/v1/admin/billing/coupons", ADMIN, null).body().get("coupons").size() >= 3);
  }

  @Test void refundsFollowARequestDecisionWebhookChainAndEndAccess() throws Exception {
    String s = PlanningIT.newStudent("refund"), other = PlanningIT.newStudent("refund2"); enforce(true);
    String oid = checkout(s, "student-yearly", null, key()).get("orderId").asText();
    assertEquals(409, call("POST", "/api/v1/billing/orders/" + oid + "/refund-request", s, o().put("reason", "Changed my mind")).status(), "nothing to refund before payment");
    pay(s, oid);
    assertEquals(400, call("POST", "/api/v1/billing/orders/" + oid + "/refund-request", s, o().put("reason", "no")).status());
    assertEquals(404, call("POST", "/api/v1/billing/orders/" + oid + "/refund-request", other, o().put("reason", "Not my order")).status());
    var rq = call("POST", "/api/v1/billing/orders/" + oid + "/refund-request", s, o().put("reason", "Bought the wrong plan")); assertEquals(201, rq.status()); String rid = rq.body().get("refundId").asText();
    assertEquals(409, call("POST", "/api/v1/billing/orders/" + oid + "/refund-request", s, o().put("reason", "Asking twice")).status());
    assertTrue(ent(s).get("entitled").asBoolean(), "access continues while it is only requested");
    assertEquals(403, call("POST", "/api/v1/admin/billing/refunds/" + rid + "/decide", s, o().put("approve", true)).status());
    assertTrue(call("GET", "/api/v1/admin/billing/refunds", ADMIN, null).body().toString().contains(rid));
    var ok = call("POST", "/api/v1/admin/billing/refunds/" + rid + "/decide", ADMIN, o().put("approve", true).put("note", "Within policy"));
    assertEquals(200, ok.status(), ok.body().toString()); assertEquals("REFUNDED_AND_ACCESS_ENDED", ok.body().get("webhookResult").get("outcome").asText());
    assertFalse(ent(s).get("entitled").asBoolean(), "access ends with the refund"); assertEquals(402, call("GET", "/api/v1/offline/manifest", s, null).status());
    assertEquals(409, call("POST", "/api/v1/admin/billing/refunds/" + rid + "/decide", ADMIN, o().put("approve", true)).status(), "decided once");
    var inv = call("GET", "/api/v1/billing/orders", s, null).body().get("orders").get(0); assertEquals("REFUNDED", inv.get("status").asText()); assertNotNull(inv.get("invoiceNumber").asText(null), "the receipt is kept");
    String o2 = checkout(other, "student-monthly", null, key()).get("orderId").asText(); pay(other, o2);
    String r2 = call("POST", "/api/v1/billing/orders/" + o2 + "/refund-request", other, o().put("reason", "Not what I expected")).body().get("refundId").asText();
    assertEquals("REJECTED", call("POST", "/api/v1/admin/billing/refunds/" + r2 + "/decide", ADMIN, o().put("approve", false).put("note", "Used it")).body().get("status").asText()); assertTrue(ent(other).get("entitled").asBoolean());
    String s3 = PlanningIT.newStudent("refund3"); String o3 = checkout(s3, "student-monthly", null, key()).get("orderId").asText(); pay(s3, o3);
    PlanningIT.sql("UPDATE orders SET paid_at = now() - interval '10 days' WHERE id = '" + o3 + "'");
    assertEquals("REFUND_WINDOW_PASSED", call("POST", "/api/v1/billing/orders/" + o3 + "/refund-request", s3, o().put("reason", "Too late for this")).body().get("error").asText());
  }

  @Test void parentsBuyForApprovedLinkChildrenOnlyScholarshipsAreRecordedAndTheSummaryIsHonest() throws Exception {
    String child = PlanningIT.newStudent("kid"), stranger = PlanningIT.newStudent("stranger"); enforce(true);
    String childId = ApiSupport.db().tx(c -> Db.one(c, "SELECT id FROM users WHERE email = '" + child + "'").orElseThrow().str("id")), strangerId = ApiSupport.db().tx(c -> Db.one(c, "SELECT id FROM users WHERE email = '" + stranger + "'").orElseThrow().str("id"));
    PlanningIT.sql("INSERT INTO parent_links(id, tenant_id, parent_id, student_id, status, requested_at, decided_at) SELECT gen_random_uuid(), p.tenant_id, p.id, '" + childId + "', 'APPROVED', now(), now() FROM users p WHERE p.email = '" + PARENT + "' ON CONFLICT DO NOTHING");
    ObjectNode b = o().put("planId", "family-yearly").put("idempotencyKey", key()); b.putArray("studentIds").add(strangerId);
    assertEquals(404, call("POST", "/api/v1/billing/checkout", PARENT, b).status(), "not your child");
    ObjectNode many = o().put("planId", "student-monthly").put("idempotencyKey", key()); many.putArray("studentIds").add(childId).add(childId);
    assertEquals(400, call("POST", "/api/v1/billing/checkout", PARENT, many).status(), "more learners than the plan covers");
    ObjectNode ok = o().put("planId", "family-yearly").put("idempotencyKey", key()); ok.putArray("studentIds").add(childId);
    String oid = call("POST", "/api/v1/billing/checkout", PARENT, ok).body().get("orderId").asText(); pay(PARENT, oid);
    assertTrue(ent(child).get("entitled").asBoolean()); assertEquals("PAID", ent(child).get("reason").asText()); assertFalse(ent(stranger).get("entitled").asBoolean());
    assertEquals(400, call("POST", "/api/v1/admin/billing/scholarships", ADMIN, o().put("studentEmail", stranger).put("months", 0).put("reason", "Merit")).status());
    assertEquals(400, call("POST", "/api/v1/admin/billing/scholarships", ADMIN, o().put("studentEmail", stranger).put("months", 3).put("reason", "no")).status());
    assertEquals(404, call("POST", "/api/v1/admin/billing/scholarships", ADMIN, o().put("studentEmail", "ghost@nowhere.example").put("months", 3).put("reason", "Merit scholarship")).status());
    assertEquals(403, call("POST", "/api/v1/admin/billing/scholarships", TEACHER, o().put("studentEmail", stranger).put("months", 3).put("reason", "Merit scholarship")).status());
    assertEquals(201, call("POST", "/api/v1/admin/billing/scholarships", ADMIN, o().put("studentEmail", stranger).put("months", 3).put("reason", "Merit scholarship")).status());
    assertEquals("SCHOLARSHIP", ent(stranger).get("reason").asText());
    var sum = call("GET", "/api/v1/admin/billing/summary", ADMIN, null).body();
    assertTrue(sum.get("ordersPaid").asInt() >= 1 && sum.get("scholarshipsRunning").asInt() >= 1); assertFalse(sum.get("realPayments").asBoolean()); assertEquals("sandbox", sum.get("provider").asText()); assertTrue(sum.get("note").asText().contains("before any tax"));
    assertEquals(403, call("GET", "/api/v1/admin/billing/summary", TEACHER, null).status());
  }
}
