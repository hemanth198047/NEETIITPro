package app.neetiitpro.billing;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import app.neetiitpro.security.SecurityPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.Year;
import java.util.*;

/**
 * Plans, trials, coupons, checkout through a payment adapter, signed idempotent webhooks, invoices, refunds, scholarships and the entitlement switch.
 * All amounts are integers in minor units (paise). Prices are PLACEHOLDERS and tax is NOT configured: invoices say so.
 */
public final class BillingModule {
  static final int REFUND_WINDOW_DAYS = 7, TRIAL_DAYS = 14, WEBHOOK_TOLERANCE_SECONDS = 300;
  static final String NOT_REGISTERED_NOTE = "Receipt. The supplier has confirmed it is not registered under GST, so no GST is charged.";
  static final String TAX_NOTE = "Tax (GST) is not configured for this installation, so this document is a receipt and not a tax invoice. The institute must complete its tax and legal set-up before charging real money.";
  private final Db db; private final IdentityModule id; private volatile PaymentProvider provider; private volatile String webhookSecret;

  public BillingModule(Db db, IdentityModule id, PaymentProvider provider, String webhookSecret) { this.db = db; this.id = id; this.provider = provider; this.webhookSecret = webhookSecret; }
  public void configure(PaymentProvider p, String secret) { this.provider = p; this.webhookSecret = secret; }
  /** False when no payment provider is configured for this environment: checkout then refuses instead of creating orders nobody can pay. */
  private volatile boolean checkoutEnabled = true;
  public void checkoutEnabled(boolean on) { this.checkoutEnabled = on; }
  /** Outside development: refuse checkout until tax treatment is confirmed and the plan's price is confirmed (never sell placeholders). */
  private volatile boolean requireCommercialSetup = false;
  public void requireCommercialSetup(boolean on) { this.requireCommercialSetup = on; }

  public void register(Http http) {
    http.route("GET", "/api/v1/billing/plans", this::plans);
    http.route("GET", "/api/v1/me/entitlement", this::entitlement);
    http.route("POST", "/api/v1/billing/trial", this::trial);
    http.route("POST", "/api/v1/billing/checkout", this::checkout);
    http.route("POST", "/api/v1/billing/sandbox/{oid}/{outcome}", this::sandboxControl);
    http.route("POST", "/api/v1/billing/webhook/{provider}", this::webhook);
    http.route("GET", "/api/v1/billing/orders", this::myOrders);
    http.route("POST", "/api/v1/billing/orders/{oid}/refund-request", this::refundRequest);
    http.route("GET", "/api/v1/admin/billing/summary", this::summary);
    http.route("GET", "/api/v1/admin/billing/coupons", this::listCoupons);
    http.route("POST", "/api/v1/admin/billing/coupons", this::createCoupon);
    http.route("POST", "/api/v1/admin/billing/scholarships", this::scholarship);
    http.route("GET", "/api/v1/admin/billing/refunds", this::listRefunds);
    http.route("POST", "/api/v1/admin/billing/refunds/{rid}/decide", this::decideRefund);
    http.route("PUT", "/api/v1/admin/billing/enforcement", this::enforcement);
  }

  private static String money(int minor, String cur) { return (cur.equals("INR") ? "\u20B9" : cur + " ") + String.format("%d.%02d", minor / 100, minor % 100); }

  // ------------------------------------------------------------------ catalogue and status
  private Object plans(Http.Ctx ctx) {
    id.require(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM plans WHERE active ORDER BY price_minor")) arr.addObject().put("id", r.str("id")).put("name", r.str("name")).put("audience", r.str("audience")).put("priceMinor", r.integer("price_minor")).put("price", money(r.integer("price_minor"), r.str("currency"))).put("currency", r.str("currency")).put("periodDays", r.integer("period_days")).put("seats", r.integer("seats")).put("description", r.str("description")).put("priceConfirmed", r.bool("price_confirmed"));
      boolean placeholders = Db.one(c, "SELECT 1 FROM plans WHERE active AND audience <> 'FREE' AND NOT price_confirmed LIMIT 1").isPresent();
      String mode = Tax.load(c).mode();
      ObjectNode out = Json.obj().put("placeholderPrices", placeholders).put("taxMode", mode).put("note", (placeholders ? "Some prices are placeholders for building and testing and are not for sale outside development. " : "")
          + (mode.equals("REGISTERED") ? "Prices include GST. " : mode.equals("NOT_REGISTERED") ? "No GST is charged (the supplier is not GST-registered). " : "Tax (GST) treatment has not been confirmed yet. ") + "Plans do not renew by themselves.");
      out.set("plans", arr); return out;
    });
  }

  private Object entitlement(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      var st = Entitlements.of(c, p.userId(), p.tenantId());
      boolean trialUsed = Db.one(c, "SELECT 1 FROM subscriptions s JOIN subscription_members m ON m.subscription_id = s.id WHERE m.student_id = ? AND s.source = 'TRIAL'", p.userId()).isPresent();
      return Json.obj().put("enforced", st.enforced()).put("entitled", st.entitled()).put("reason", st.reason()).put("planId", st.planId()).put("endsAt", st.endsAt() == null ? null : st.endsAt().toString()).put("trialAvailable", p.has(Role.STUDENT) && !trialUsed)
          .put("paidFeatures", String.join(", ", new TreeSet<>(Entitlements.PAID_FEATURES))).put("note", st.enforced() ? "Your institute limits some extras to people with a plan. Lessons, practice and tests stay available." : "Your institute has not turned on paid plans, so everything is available.");
    });
  }

  private void grant(Connection c, UUID tenant, UUID owner, String planId, String status, String source, Instant start, Instant end, int seats, UUID orderId, Collection<UUID> members) throws Exception {
    UUID sid = UUID.randomUUID();
    Db.update(c, "INSERT INTO subscriptions(id, tenant_id, user_id, plan_id, status, source, starts_at, ends_at, seats, order_id) VALUES (?,?,?,?,?,?,?,?,?,?)", sid, tenant, owner, planId, status, source, start, end, seats, orderId);
    for (UUID m : members) Db.update(c, "INSERT INTO subscription_members(subscription_id, student_id) VALUES (?,?)", sid, m);
  }

  private Object trial(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM subscriptions s JOIN subscription_members m ON m.subscription_id = s.id WHERE m.student_id = ? AND s.source = 'TRIAL'", p.userId()).isPresent()) throw ApiException.conflict("TRIAL_USED", "You have already used your free trial.");
      Instant now = Instant.now(); grant(c, p.tenantId(), p.userId(), "student-monthly", "TRIAL", "TRIAL", now, now.plus(Duration.ofDays(TRIAL_DAYS)), 1, null, List.of(p.userId()));
      Db.audit(c, p.tenantId(), p.userId(), "billing.trial", "USER", p.userId().toString(), null);
      return Json.obj().put("endsAt", now.plus(Duration.ofDays(TRIAL_DAYS)).toString()).put("days", TRIAL_DAYS);
    });
  }

  // ------------------------------------------------------------------ coupons and checkout
  record Priced(int amount, String coupon) {}

  private Priced price(Connection c, Db.Row plan, String code, UUID tenant) throws Exception {
    int amount = plan.integer("price_minor");
    if (code == null || code.isBlank()) return new Priced(amount, null);
    var cp = Db.one(c, "SELECT * FROM coupons WHERE tenant_id = ? AND code = ? AND active", tenant, code.trim().toUpperCase()).orElseThrow(() -> new ApiException(400, "COUPON_INVALID", "That coupon code is not valid."));
    if (cp.get("valid_until") != null && cp.instant("valid_until").isBefore(Instant.now())) throw new ApiException(400, "COUPON_EXPIRED", "That coupon has expired.");
    if (cp.get("max_redemptions") != null && cp.integer("redeemed") >= cp.integer("max_redemptions")) throw new ApiException(400, "COUPON_USED_UP", "That coupon has been used up.");
    if (cp.get("plan_id") != null && !cp.str("plan_id").equals(plan.str("id"))) throw new ApiException(400, "COUPON_NOT_FOR_PLAN", "That coupon is for a different plan.");
    int off = cp.get("percent_off") != null ? amount * cp.integer("percent_off") / 100 : cp.integer("amount_off_minor");
    return new Priced(Math.max(0, amount - off), cp.str("code"));
  }

  private Object checkout(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); JsonNode b = ctx.body();
    String planId = b.path("planId").asText(""), key = b.path("idempotencyKey").asText("");
    if (key.length() < 8 || key.length() > 80) throw ApiException.badRequest("idempotencyKey must be 8-80 characters (the same key never charges twice)");
    if (!p.has(Role.STUDENT) && !p.has(Role.PARENT)) throw ApiException.forbidden("Only students and parents can buy a plan");
    if (!checkoutEnabled) throw new ApiException(503, "PAYMENTS_NOT_CONFIGURED", "Buying a plan is not available yet. Your institute can still give you access.");
    String buyerState = b.hasNonNull("billingState") && !b.get("billingState").asText().isBlank() ? b.get("billingState").asText().trim() : null;
    if (buyerState != null && !Tax.STATES.containsKey(buyerState)) throw ApiException.badRequest("billingState must be a GST state code such as 29 (Karnataka)");
    List<UUID> members = new ArrayList<>(); if (p.has(Role.STUDENT) && !b.has("studentIds")) members.add(p.userId());
    for (JsonNode x : b.path("studentIds")) members.add(IdentityModule.parseUuid(x.asText()));
    return db.tx(c -> {
      // Simultaneous retries with the same key (double-click, client retry) queue here, so the later one finds the first order and
      // replays it, instead of both missing it and the second failing on the unique key. Found by scripts/stress-billing.py.
      Db.one(c, "SELECT pg_advisory_xact_lock(hashtext(?)) IS NULL AS x", "checkout:" + p.userId() + ":" + key);
      var existing = Db.one(c, "SELECT * FROM orders WHERE user_id = ? AND idempotency_key = ?", p.userId(), key);
      if (existing.isPresent()) { // a retry of the same request returns the same order, never a second one
        if (!existing.get().str("plan_id").equals(planId)) throw ApiException.conflict("IDEMPOTENCY_CONFLICT", "That key was already used for a different purchase.");
        return orderJson(existing.get(), true);
      }
      var plan = Db.one(c, "SELECT * FROM plans WHERE id = ? AND active AND audience <> 'FREE'", planId).orElseThrow(() -> ApiException.notFound("Plan"));
      if (requireCommercialSetup) {
        if (Tax.load(c).mode().equals("NOT_CONFIGURED")) throw new ApiException(503, "TAX_NOT_CONFIGURED", "Buying is not available yet: the business has not confirmed its tax set-up.");
        if (!plan.bool("price_confirmed")) throw new ApiException(503, "PRICE_NOT_CONFIRMED", "Buying is not available yet: this plan's price has not been confirmed.");
      }
      if (members.isEmpty() || members.size() > plan.integer("seats")) throw ApiException.badRequest("This plan covers " + plan.integer("seats") + " learner(s)");
      for (UUID m : members) {
        boolean self = m.equals(p.userId()), linked = Db.one(c, "SELECT 1 FROM parent_links WHERE parent_id = ? AND student_id = ? AND status = 'APPROVED' AND tenant_id = ?", p.userId(), m, p.tenantId()).isPresent();
        if (!self && !linked) throw ApiException.notFound("Learner"); // only yourself or an approved-link child
      }
      Priced pr = price(c, plan, b.path("couponCode").asText(null), p.tenantId());
      // The coupon is reserved now, atomically, so a used-up coupon is refused BEFORE anyone pays (never after the money is taken).
      // A failed payment gives the reservation back. Found by scripts/stress-billing.py.
      if (pr.coupon() != null && Db.update(c, "UPDATE coupons SET redeemed = redeemed + 1 WHERE tenant_id = ? AND code = ? AND (max_redemptions IS NULL OR redeemed < max_redemptions)", p.tenantId(), pr.coupon()) == 0)
        throw new ApiException(400, "COUPON_USED_UP", "That coupon has been used up.");
      UUID oid = UUID.randomUUID(); PaymentProvider pv = provider;
      ArrayNode memberJson = Json.arr(); members.forEach((m) -> memberJson.add(m.toString())); // who the plan covers; they are attached when the payment succeeds
      Db.update(c, "INSERT INTO orders(id, tenant_id, user_id, plan_id, coupon_code, amount_minor, currency, status, provider, idempotency_key, member_ids) VALUES (?,?,?,?,?,?,?,'CREATED',?,?,?::jsonb)", oid, p.tenantId(), p.userId(), planId, pr.coupon(), pr.amount(), plan.str("currency"), pv.name(), key, memberJson);
      if (pr.amount() == 0) { settle(c, oid, 0); ctx.status(201); return orderJson(Db.one(c, "SELECT * FROM orders WHERE id = ?", oid).orElseThrow(), false); } // a 100% coupon needs no payment
      var sess = pv.createCheckout(oid.toString(), pr.amount(), plan.str("currency"));
      Db.update(c, "UPDATE orders SET provider_ref = ?, buyer_state = ? WHERE id = ?", sess.providerRef(), buyerState, oid);
      ctx.status(201);
      return orderJson(Db.one(c, "SELECT * FROM orders WHERE id = ?", oid).orElseThrow(), false).put("checkoutUrl", sess.url());
    });
  }

  private ObjectNode orderJson(Db.Row o, boolean replay) {
    return Json.obj().put("orderId", o.str("id")).put("planId", o.str("plan_id")).put("status", o.str("status")).put("amountMinor", o.integer("amount_minor")).put("amount", money(o.integer("amount_minor"), o.str("currency"))).put("couponCode", o.str("coupon_code")).put("provider", o.str("provider")).put("replayedRequest", replay);
  }

  // ------------------------------------------------------------------ webhooks (the only way an order becomes paid)
  private Object sandboxControl(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    if (!SecurityPolicy.devInbox) throw ApiException.notFound("Resource");
    String outcome = ctx.param("outcome");
    String type = outcome.equals("succeed") ? "payment.succeeded" : outcome.equals("fail") ? "payment.failed" : null;
    if (type == null) throw ApiException.badRequest("outcome must be succeed or fail");
    ObjectNode data = db.tx(c -> {
      var o = Db.one(c, "SELECT * FROM orders WHERE id = ? AND user_id = ? AND provider = 'sandbox'", IdentityModule.parseUuid(ctx.param("oid")), p.userId()).orElseThrow(() -> ApiException.notFound("Order"));
      return Json.obj().put("orderId", o.str("id")).put("amountMinor", o.integer("amount_minor"));
    });
    // Sent after the read transaction has closed: the webhook runs in its own transaction, exactly as a provider's call would.
    return Json.obj().put("sent", type).set("webhookResult", emitSandbox(type, data));
  }

  /** Sends a correctly signed event through the same entry point a real provider would use. Development only. */
  private JsonNode emitSandbox(String type, ObjectNode data) {
    ObjectNode ev = Json.obj().put("id", "evt_" + UUID.randomUUID()).put("type", type); ev.set("data", data);
    byte[] body = Json.write(ev).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    return processWebhook("sandbox", body, WebhookSigner.header(webhookSecret, Instant.now().getEpochSecond(), body));
  }

  private Object webhook(Http.Ctx ctx) throws Exception {
    byte[] raw = ctx.rawBody();
    if (ctx.param("provider").equals("razorpay")) {
      if (!(provider instanceof RazorpayProvider)) throw ApiException.notFound("Provider");
      if (webhookSecret == null || webhookSecret.isBlank()) throw new ApiException(503, "WEBHOOKS_NOT_CONFIGURED", "Payment webhooks are not configured.");
      byte[] normalized = RazorpayProvider.normalize(raw, ctx.header("X-Razorpay-Signature"), ctx.header("X-Razorpay-Event-Id"), webhookSecret);
      if (normalized == null) return Json.obj().put("status", "IGNORED").put("note", "Event type not used.");
      // re-signed internally so the single verified path below handles it (the Razorpay signature was checked above)
      long ts = Instant.now().getEpochSecond();
      return processWebhook("razorpay", normalized, WebhookSigner.header(webhookSecret, ts, normalized));
    }
    // Only the active provider's events are accepted: with Razorpay live, a "sandbox" event is refused even if correctly signed.
    if (provider == null || !ctx.param("provider").equals(provider.name())) throw ApiException.notFound("Provider");
    return processWebhook(ctx.param("provider"), raw, ctx.header("X-Signature"));
  }

  JsonNode processWebhook(String providerName, byte[] raw, String signature) {
    if (webhookSecret == null || webhookSecret.isBlank()) throw new ApiException(503, "WEBHOOKS_NOT_CONFIGURED", "Payment webhooks are not configured.");
    if (!WebhookSigner.verify(webhookSecret, signature, raw, Instant.now().getEpochSecond(), WEBHOOK_TOLERANCE_SECONDS)) { Log.warn("billing.webhook_rejected", "reason", "signature_or_timestamp"); app.neetiitpro.platform.Metrics.event("webhook_rejected"); throw new ApiException(400, "INVALID_SIGNATURE", "The signature is missing, wrong or too old."); }
    JsonNode ev; try { ev = Json.parse(new String(raw, java.nio.charset.StandardCharsets.UTF_8)); } catch (Exception e) { throw ApiException.badRequest("Invalid JSON"); }
    String eid = ev.path("id").asText(""), type = ev.path("type").asText("");
    if (eid.isEmpty() || type.isEmpty()) throw ApiException.badRequest("id and type are required");
    return db.tx(c -> {
      if (Db.update(c, "INSERT INTO webhook_events(provider, event_id, type, outcome) VALUES (?,?,?,'RECEIVED') ON CONFLICT DO NOTHING", providerName, eid, type) == 0)
        return Json.obj().put("status", "DUPLICATE").put("note", "Already processed; nothing changed."); // providers retry: the second delivery must change nothing
      String outcome = switch (type) {
        case "payment.succeeded" -> onPaid(c, ev.path("data"));
        case "payment.failed" -> {
          var failed = Db.one(c, "UPDATE orders SET status = 'FAILED' WHERE id = ?::uuid AND status = 'CREATED' RETURNING tenant_id, coupon_code", ev.path("data").path("orderId").asText(""));
          if (failed.isPresent() && failed.get().str("coupon_code") != null) // give the reserved coupon use back
            Db.update(c, "UPDATE coupons SET redeemed = redeemed - 1 WHERE tenant_id = ? AND code = ? AND redeemed > 0", failed.get().uuid("tenant_id"), failed.get().str("coupon_code"));
          yield "FAILED_RECORDED"; }
        case "refund.processed" -> onRefunded(c, ev.path("data"));
        default -> "IGNORED_UNKNOWN_TYPE";
      };
      Db.update(c, "UPDATE webhook_events SET outcome = ? WHERE provider = ? AND event_id = ?", outcome, providerName, eid);
      return Json.obj().put("status", "OK").put("outcome", outcome);
    });
  }

  private String onPaid(Connection c, JsonNode d) throws Exception {
    UUID oid; try { oid = UUID.fromString(d.path("orderId").asText()); } catch (IllegalArgumentException e) { return "ORDER_NOT_FOUND"; }
    var o = Db.one(c, "SELECT * FROM orders WHERE id = ? FOR UPDATE", oid); if (o.isEmpty()) return "ORDER_NOT_FOUND";
    if (o.get().integer("amount_minor") != d.path("amountMinor").asInt(-1)) { Log.warn("billing.amount_mismatch", "order", oid.toString()); return "REJECTED_AMOUNT_MISMATCH"; } // never grant access for a different amount
    if (o.get().str("status").equals("PAID") || o.get().str("status").equals("REFUNDED")) return "ALREADY_PAID";
    if (d.hasNonNull("providerPaymentRef")) Db.update(c, "UPDATE orders SET provider_ref = ? WHERE id = ?", d.get("providerPaymentRef").asText(), oid); // refunds are made against the payment, not the checkout link
    return settle(c, oid, o.get().integer("amount_minor"));
  }

  /** Marks the order paid, issues the receipt, redeems the coupon exactly once and grants access. */
  private String settle(Connection c, UUID oid, int amount) throws Exception {
    var o = Db.one(c, "SELECT * FROM orders WHERE id = ?", oid).orElseThrow(); var plan = Db.one(c, "SELECT * FROM plans WHERE id = ?", o.str("plan_id")).orElseThrow();
    Db.update(c, "UPDATE orders SET status = 'PAID', paid_at = now() WHERE id = ?", oid);
    String num = "NP-" + Year.now().getValue() + "-" + String.format("%06d", ((Number) Db.one(c, "SELECT nextval('invoice_number_seq') AS n").orElseThrow().get("n")).longValue());
    ArrayNode lines = Json.arr(); lines.addObject().put("description", plan.str("name") + (o.str("coupon_code") != null ? " (coupon " + o.str("coupon_code") + ")" : "")).put("amountMinor", amount);
    Tax.Settings ts = Tax.load(c); Tax.Breakdown bd = Tax.split(ts, amount, o.str("buyer_state"));
    String note = ts.mode().equals("REGISTERED") ? "Tax invoice. Prices include GST." : ts.mode().equals("NOT_REGISTERED") ? NOT_REGISTERED_NOTE : TAX_NOTE;
    Db.update(c, "INSERT INTO invoices(id, order_id, number, tenant_id, user_id, amount_minor, tax_minor, currency, lines, tax_note, kind, taxable_minor, cgst_minor, sgst_minor, igst_minor, supplier, place_of_supply, sac_code, rate_bp) VALUES (?,?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?,?,?::jsonb,?,?,?)", UUID.randomUUID(), oid, num, o.uuid("tenant_id"), o.uuid("user_id"), amount, bd.cgst() + bd.sgst() + bd.igst(), o.str("currency"), lines, note,
        bd.kind(), bd.taxable(), bd.cgst(), bd.sgst(), bd.igst(), bd.kind().equals("TAX_INVOICE") ? Tax.supplierJson(ts).toString() : null, bd.placeOfSupply(), bd.kind().equals("TAX_INVOICE") ? ts.sacCode() : null, bd.kind().equals("TAX_INVOICE") ? ts.rateBp() : null);
    List<UUID> members = new ArrayList<>(); for (JsonNode m : o.json("member_ids")) members.add(UUID.fromString(m.asText()));
    Instant start = Instant.now(); // renewing while still active extends from the end of the current period
    for (UUID m : members) { var cur = Db.one(c, "SELECT max(s.ends_at) AS e FROM subscriptions s JOIN subscription_members x ON x.subscription_id = s.id WHERE x.student_id = ? AND s.status IN ('ACTIVE','TRIAL') AND s.ends_at > now()", m); if (cur.isPresent() && cur.get().get("e") != null && cur.get().instant("e").isAfter(start)) start = cur.get().instant("e"); }
    grant(c, o.uuid("tenant_id"), o.uuid("user_id"), plan.str("id"), "ACTIVE", "PAYMENT", start, start.plus(Duration.ofDays(plan.integer("period_days"))), plan.integer("seats"), oid, members);
    Db.audit(c, o.uuid("tenant_id"), o.uuid("user_id"), "billing.paid", "ORDER", oid.toString(), Json.obj().put("amountMinor", amount).put("invoice", num));
    return "PAID_AND_GRANTED";
  }

  private String onRefunded(Connection c, JsonNode d) throws Exception {
    UUID rid; try { rid = UUID.fromString(d.path("refundId").asText()); } catch (IllegalArgumentException e) { return "REFUND_NOT_FOUND"; }
    var r = Db.one(c, "SELECT * FROM refunds WHERE id = ? FOR UPDATE", rid); if (r.isEmpty()) return "REFUND_NOT_FOUND";
    if (r.get().str("status").equals("PROCESSED")) return "ALREADY_REFUNDED";
    Db.update(c, "UPDATE refunds SET status = 'PROCESSED' WHERE id = ?", rid);
    var inv = Db.one(c, "SELECT * FROM invoices WHERE order_id = ?", r.get().uuid("order_id"));
    if (inv.isPresent() && r.get().integer("amount_minor").equals(inv.get().integer("amount_minor"))) { // full refund: the credit note mirrors the original document exactly
      String cn = "CN-" + Year.now().getValue() + "-" + String.format("%06d", ((Number) Db.one(c, "SELECT nextval('credit_note_number_seq') AS n").orElseThrow().get("n")).longValue());
      var iv = inv.get();
      Db.update(c, "INSERT INTO credit_notes(id, refund_id, invoice_id, number, amount_minor, taxable_minor, cgst_minor, sgst_minor, igst_minor) VALUES (?,?,?,?,?,?,?,?,?)",
          UUID.randomUUID(), rid, iv.uuid("id"), cn, iv.integer("amount_minor"), iv.integer("taxable_minor"), iv.integer("cgst_minor"), iv.integer("sgst_minor"), iv.integer("igst_minor"));
    }
    Db.update(c, "UPDATE orders SET status = 'REFUNDED' WHERE id = ?", r.get().uuid("order_id"));
    Db.update(c, "UPDATE subscriptions SET status = 'REFUNDED', ends_at = now() WHERE order_id = ?", r.get().uuid("order_id")); // access ends with the refund
    return "REFUNDED_AND_ACCESS_ENDED";
  }

  // ------------------------------------------------------------------ own orders, receipts, refund requests
  private Object myOrders(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var o : Db.query(c, "SELECT o.*, i.number, i.tax_note, i.kind AS doc_kind, i.taxable_minor, i.cgst_minor, i.sgst_minor, i.igst_minor, i.place_of_supply, i.sac_code, i.rate_bp, i.supplier, cn.number AS credit_note FROM orders o LEFT JOIN invoices i ON i.order_id = o.id LEFT JOIN credit_notes cn ON cn.invoice_id = i.id WHERE o.user_id = ? ORDER BY o.created_at DESC LIMIT 50", p.userId())) {
        ObjectNode n = orderJson(o, false); n.put("createdAt", o.instant("created_at").toString()); n.put("invoiceNumber", o.str("number")); n.put("taxNote", o.str("tax_note")); n.put("documentKind", o.str("doc_kind")); n.put("creditNote", o.str("credit_note"));
        if ("TAX_INVOICE".equals(o.str("doc_kind"))) { var t = n.putObject("tax"); t.put("taxableMinor", o.integer("taxable_minor")).put("cgstMinor", o.integer("cgst_minor")).put("sgstMinor", o.integer("sgst_minor")).put("igstMinor", o.integer("igst_minor"))
            .put("placeOfSupply", o.str("place_of_supply") + " " + Tax.STATES.getOrDefault(o.str("place_of_supply"), "")).put("sacCode", o.str("sac_code")).put("ratePercent", o.integer("rate_bp") / 100.0); t.set("supplier", o.json("supplier")); }
        var rf = Db.one(c, "SELECT status FROM refunds WHERE order_id = ? ORDER BY created_at DESC LIMIT 1", o.uuid("id")); n.put("refundStatus", rf.map((x) -> x.str("status")).orElse(null));
        n.put("refundableUntil", o.get("paid_at") == null ? null : o.instant("paid_at").plus(Duration.ofDays(REFUND_WINDOW_DAYS)).toString());
        arr.add(n);
      }
      return Json.obj().set("orders", arr);
    });
  }

  private Object refundRequest(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); String reason = ctx.body().path("reason").asText("").trim();
    if (reason.length() < 5 || reason.length() > 500) throw ApiException.badRequest("Tell us briefly why (5-500 characters)");
    return db.tx(c -> {
      var o = Db.one(c, "SELECT * FROM orders WHERE id = ? AND user_id = ? FOR UPDATE", IdentityModule.parseUuid(ctx.param("oid")), p.userId()).orElseThrow(() -> ApiException.notFound("Order"));
      if (!o.str("status").equals("PAID")) throw ApiException.conflict("NOT_REFUNDABLE", "Only a paid order can be refunded.");
      if (o.instant("paid_at").plus(Duration.ofDays(REFUND_WINDOW_DAYS)).isBefore(Instant.now())) throw ApiException.conflict("REFUND_WINDOW_PASSED", "Refunds can be requested within " + REFUND_WINDOW_DAYS + " days of payment.");
      if (Db.one(c, "SELECT 1 FROM refunds WHERE order_id = ? AND status IN ('REQUESTED','APPROVED','PROCESSED')", o.uuid("id")).isPresent()) throw ApiException.conflict("REFUND_EXISTS", "A refund has already been requested for this order.");
      UUID rid = UUID.randomUUID();
      Db.update(c, "INSERT INTO refunds(id, order_id, amount_minor, reason, status, requested_by) VALUES (?,?,?,?,'REQUESTED',?)", rid, o.uuid("id"), o.integer("amount_minor"), reason, p.userId());
      ctx.status(201);
      return Json.obj().put("refundId", rid.toString()).put("status", "REQUESTED").put("note", "Your institute will review it. Access continues until it is approved.");
    });
  }

  // ------------------------------------------------------------------ institute admin
  private Principal admin(Http.Ctx ctx) { return id.require(ctx).require(Role.INSTITUTE_ADMIN); }

  private Object listRefunds(Http.Ctx ctx) {
    Principal p = admin(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT r.*, u.display_name, o.plan_id FROM refunds r JOIN orders o ON o.id = r.order_id JOIN users u ON u.id = r.requested_by WHERE o.tenant_id = ? ORDER BY r.created_at DESC LIMIT 100", p.tenantId()))
        arr.addObject().put("refundId", r.str("id")).put("orderId", r.str("order_id")).put("status", r.str("status")).put("amountMinor", r.integer("amount_minor")).put("reason", r.str("reason")).put("requestedBy", r.str("display_name")).put("planId", r.str("plan_id"));
      return Json.obj().set("refunds", arr);
    });
  }

  private Object decideRefund(Http.Ctx ctx) throws Exception {
    Principal p = admin(ctx); boolean approve = ctx.body().path("approve").asBoolean(false); String note = ctx.body().path("note").asText(null);
    String[] sandboxRefund = {null};
    ObjectNode result = db.tx(c -> {
      var r = Db.one(c, "SELECT r.*, o.provider_ref, o.provider, o.tenant_id FROM refunds r JOIN orders o ON o.id = r.order_id WHERE r.id = ? AND o.tenant_id = ? FOR UPDATE OF r", IdentityModule.parseUuid(ctx.param("rid")), p.tenantId()).orElseThrow(() -> ApiException.notFound("Refund"));
      if (!r.str("status").equals("REQUESTED")) throw ApiException.conflict("ALREADY_DECIDED", "This refund was already decided.");
      Db.update(c, "UPDATE refunds SET status = ?, decided_by = ?, note = ? WHERE id = ?", approve ? "APPROVED" : "REJECTED", p.userId(), note, r.uuid("id"));
      Db.audit(c, p.tenantId(), p.userId(), "billing.refund_decision", "REFUND", r.str("id"), Json.obj().put("approved", approve));
      ObjectNode out = Json.obj().put("status", approve ? "APPROVED" : "REJECTED");
      if (approve) {
        try { provider.refund(r.str("provider_ref"), r.integer("amount_minor"), r.str("reason"), r.str("id")); } catch (Exception e) { throw new ApiException(502, "PROVIDER_ERROR", "The payment provider could not process the refund. Try again."); }
        if (provider instanceof SandboxProvider) sandboxRefund[0] = r.str("id"); // a real provider confirms later by webhook
        else out.put("note", "The provider will confirm by webhook; access ends then.");
      }
      return out;
    });
    // The sandbox's confirmation must be sent only after this transaction has committed and released the refund row lock;
    // sending it inside the transaction made the webhook wait for a lock its own caller held (a deadlock that hung the tests).
    if (sandboxRefund[0] != null) result.set("webhookResult", emitSandbox("refund.processed", Json.obj().put("refundId", sandboxRefund[0])));
    return result;
  }

  private Object summary(Http.Ctx ctx) {
    Principal p = admin(ctx);
    return db.tx(c -> {
      var r = Db.one(c, """
          SELECT count(*) FILTER (WHERE status = 'PAID') AS paid, count(*) FILTER (WHERE status = 'REFUNDED') AS refunded, count(*) FILTER (WHERE status = 'FAILED') AS failed, count(*) FILTER (WHERE status = 'CREATED') AS pending,
                 coalesce(sum(amount_minor) FILTER (WHERE status = 'PAID'), 0) AS revenue FROM orders WHERE tenant_id = ?""", p.tenantId()).orElseThrow();
      var s = Db.one(c, "SELECT count(*) FILTER (WHERE status = 'ACTIVE' AND source = 'PAYMENT' AND ends_at > now()) AS paying, count(*) FILTER (WHERE status = 'TRIAL' AND ends_at > now()) AS trials, count(*) FILTER (WHERE source = 'SCHOLARSHIP' AND ends_at > now()) AS scholarships FROM subscriptions WHERE tenant_id = ?", p.tenantId()).orElseThrow();
      var t = Db.one(c, "SELECT entitlement_enforced FROM tenants WHERE id = ?", p.tenantId()).orElseThrow();
      return Json.obj().put("ordersPaid", r.integer("paid")).put("ordersRefunded", r.integer("refunded")).put("ordersFailed", r.integer("failed")).put("ordersPending", r.integer("pending")).put("revenueMinor", ((Number) r.get("revenue")).longValue()).put("currency", "INR")
          .put("payingSubscriptions", s.integer("paying")).put("trialsRunning", s.integer("trials")).put("scholarshipsRunning", s.integer("scholarships")).put("enforced", t.bool("entitlement_enforced"))
          .put("provider", provider.name()).put("realPayments", provider.real()).put("note", "Counts and totals for your institute only. Revenue is before refunds and before any tax.");
    });
  }

  private Object enforcement(Http.Ctx ctx) throws Exception {
    Principal p = admin(ctx); boolean on = ctx.body().path("enforced").asBoolean(false);
    return db.tx(c -> { Db.update(c, "UPDATE tenants SET entitlement_enforced = ? WHERE id = ?", on, p.tenantId()); Db.audit(c, p.tenantId(), p.userId(), "billing.enforcement", "TENANT", p.tenantId().toString(), Json.obj().put("enforced", on)); return Json.obj().put("enforced", on); });
  }

  private Object listCoupons(Http.Ctx ctx) {
    Principal p = admin(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM coupons WHERE tenant_id = ? ORDER BY created_at DESC LIMIT 100", p.tenantId())) arr.addObject().put("code", r.str("code")).put("percentOff", r.get("percent_off") == null ? null : r.integer("percent_off")).put("amountOffMinor", r.get("amount_off_minor") == null ? null : r.integer("amount_off_minor")).put("redeemed", r.integer("redeemed")).put("maxRedemptions", r.get("max_redemptions") == null ? null : r.integer("max_redemptions")).put("active", r.bool("active")).put("planId", r.str("plan_id"));
      return Json.obj().set("coupons", arr);
    });
  }

  private Object createCoupon(Http.Ctx ctx) throws Exception {
    Principal p = admin(ctx); JsonNode b = ctx.body(); String code = b.path("code").asText("").trim().toUpperCase();
    Integer pct = b.hasNonNull("percentOff") ? b.get("percentOff").asInt() : null, amt = b.hasNonNull("amountOffMinor") ? b.get("amountOffMinor").asInt() : null;
    if (!code.matches("[A-Z0-9_-]{3,32}")) throw ApiException.badRequest("code must be 3-32 letters, digits, - or _");
    if ((pct == null) == (amt == null)) throw ApiException.badRequest("Give either percentOff or amountOffMinor");
    if (pct != null && (pct < 1 || pct > 100)) throw ApiException.badRequest("percentOff must be 1-100"); if (amt != null && amt < 1) throw ApiException.badRequest("amountOffMinor must be positive");
    Integer max = b.hasNonNull("maxRedemptions") ? b.get("maxRedemptions").asInt() : null; if (max != null && max < 1) throw ApiException.badRequest("maxRedemptions must be at least 1");
    return db.tx(c -> {
      try { Db.update(c, "INSERT INTO coupons(tenant_id, code, percent_off, amount_off_minor, max_redemptions, valid_until, plan_id, created_by) VALUES (?,?,?,?,?,?,?,?)", p.tenantId(), code, pct, amt, max, b.hasNonNull("validUntil") ? Instant.parse(b.get("validUntil").asText()) : null, b.path("planId").asText(null), p.userId()); }
      catch (java.sql.SQLException e) { throw ApiException.conflict("COUPON_EXISTS", "That coupon code already exists or the plan is unknown."); }
      Db.audit(c, p.tenantId(), p.userId(), "billing.coupon_create", "COUPON", code, null);
      ctx.status(201); return Json.obj().put("code", code);
    });
  }

  private Object scholarship(Http.Ctx ctx) throws Exception {
    Principal p = admin(ctx); JsonNode b = ctx.body(); int months = b.path("months").asInt(0); String reason = b.path("reason").asText("").trim();
    if (months < 1 || months > 24) throw ApiException.badRequest("months must be 1-24"); if (reason.length() < 5) throw ApiException.badRequest("Record the reason (at least 5 characters)");
    return db.tx(c -> {
      var s = Db.one(c, "SELECT u.id FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'STUDENT' WHERE lower(u.email) = ? AND u.tenant_id = ? AND u.status = 'ACTIVE'", b.path("studentEmail").asText("").trim().toLowerCase(), p.tenantId()).orElseThrow(() -> ApiException.notFound("Student in your institute"));
      Instant end = Instant.now().plus(Duration.ofDays(30L * months));
      Db.update(c, "INSERT INTO scholarships(id, tenant_id, student_id, granted_by, reason, ends_at) VALUES (?,?,?,?,?,?)", UUID.randomUUID(), p.tenantId(), s.uuid("id"), p.userId(), reason, end);
      grant(c, p.tenantId(), p.userId(), "student-yearly", "ACTIVE", "SCHOLARSHIP", Instant.now(), end, 1, null, List.of(s.uuid("id")));
      Db.audit(c, p.tenantId(), p.userId(), "billing.scholarship", "USER", s.str("id"), Json.obj().put("months", months));
      ctx.status(201); return Json.obj().put("endsAt", end.toString());
    });
  }
}
