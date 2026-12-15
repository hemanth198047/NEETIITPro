package app.neetiitpro.billing;

import app.neetiitpro.platform.ApiException;
import app.neetiitpro.platform.Json;
import app.neetiitpro.platform.Log;
import app.neetiitpro.platform.Providers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Razorpay adapter using Payment Links (a hosted page, so no third-party script runs inside NEETIITPro and no card data reaches us).
 * Checkout: POST /v1/payment_links with reference_id = our order id. Confirmation: only the "payment_link.paid" webhook, signed with
 * the webhook secret (X-Razorpay-Signature = hex HMAC-SHA256 of the raw body). Refund: POST /v1/payments/{paymentId}/refund with
 * notes.refundId, confirmed by the "refund.processed" webhook.
 * TESTED ONLY AGAINST A FAKE SERVER (RazorpayProviderIT). Using it for real needs the business's Razorpay account, keys,
 * webhook set-up in the Razorpay dashboard, and the owner's authorisation.
 */
public final class RazorpayProvider implements PaymentProvider {
  private final String base, keyId, keySecret, returnUrl; private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
  public RazorpayProvider(String base, String keyId, String keySecret, String returnUrl) {
    if (keyId == null || keyId.isBlank() || keySecret == null || keySecret.length() < 8) throw new IllegalStateException("RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET are required for PAYMENT_PROVIDER=razorpay");
    this.base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base; this.keyId = keyId; this.keySecret = keySecret; this.returnUrl = returnUrl;
  }
  @Override public String name() { return "razorpay"; }
  @Override public boolean real() { return true; }

  JsonNode post(String path, ObjectNode body) throws Exception {
    String auth = Base64.getEncoder().encodeToString((keyId + ":" + keySecret).getBytes(StandardCharsets.UTF_8));
    HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(30)).header("Authorization", "Basic " + auth).header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(Json.write(body))).build(), HttpResponse.BodyHandlers.ofString());
    if (r.statusCode() / 100 != 2) { Providers.failure("payment", "HTTP " + r.statusCode() + " from " + path); throw new IllegalStateException("Razorpay answered HTTP " + r.statusCode()); }
    Providers.success("payment"); return Json.parse(r.body());
  }

  @Override public Session createCheckout(String orderId, int amountMinor, String currency) throws Exception {
    ObjectNode b = Json.obj().put("amount", amountMinor).put("currency", currency).put("accept_partial", false).put("reference_id", orderId)
        .put("description", "NEETIITPro plan").put("callback_url", returnUrl + "/billing?order=" + orderId).put("callback_method", "get");
    b.putObject("notes").put("orderId", orderId); b.putObject("notify").put("sms", false).put("email", false);
    JsonNode r = post("/v1/payment_links", b);
    String id = r.path("id").asText(""), url = r.path("short_url").asText("");
    if (id.isEmpty() || !url.startsWith("https://")) throw new IllegalStateException("Unexpected payment link response");
    return new Session(id, url);
  }

  @Override public void refund(String paymentId, int amountMinor, String reason, String refundId) throws Exception {
    if (paymentId == null || !paymentId.startsWith("pay_")) throw new IllegalStateException("No Razorpay payment id recorded for this order");
    ObjectNode b = Json.obj().put("amount", amountMinor).put("speed", "normal"); b.putObject("notes").put("refundId", refundId).put("reason", reason.length() > 200 ? reason.substring(0, 200) : reason);
    post("/v1/payments/" + paymentId + "/refund", b);
  }

  static String hmacHex(String secret, byte[] body) {
    try { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256")); return HexFormat.of().formatHex(m.doFinal(body)); }
    catch (Exception e) { throw new IllegalStateException(e); }
  }

  /**
   * Verifies a Razorpay webhook and converts it to the internal event format {id, type, data}. Returns null for event types we do not use.
   * Throws 400 INVALID_SIGNATURE on a bad signature. The event id comes from X-Razorpay-Event-Id (used for idempotency).
   */
  public static byte[] normalize(byte[] raw, String signature, String eventId, String secret) {
    if (signature == null || !MessageDigest.isEqual(hmacHex(secret, raw).getBytes(StandardCharsets.UTF_8), signature.trim().getBytes(StandardCharsets.UTF_8))) {
      Log.warn("billing.webhook_rejected", "reason", "razorpay_signature"); throw new ApiException(400, "INVALID_SIGNATURE", "Webhook signature is not valid");
    }
    if (eventId == null || eventId.isBlank()) throw ApiException.badRequest("X-Razorpay-Event-Id is required");
    JsonNode ev; try { ev = Json.parse(new String(raw, StandardCharsets.UTF_8)); } catch (Exception e) { throw ApiException.badRequest("Invalid JSON"); }
    String type = ev.path("event").asText(""); ObjectNode out = Json.obj().put("id", "rzp_" + eventId); ObjectNode data = out.putObject("data");
    switch (type) {
      case "payment_link.paid" -> {
        JsonNode link = ev.at("/payload/payment_link/entity"), pay = ev.at("/payload/payment/entity");
        out.put("type", "payment.succeeded"); data.put("orderId", link.path("reference_id").asText("")).put("amountMinor", pay.path("amount").asInt(-1)).put("providerPaymentRef", pay.path("id").asText(null));
      }
      case "refund.processed" -> { JsonNode rf = ev.at("/payload/refund/entity"); out.put("type", "refund.processed"); data.put("refundId", rf.at("/notes/refundId").asText("")); }
      case "payment_link.expired", "payment_link.cancelled" -> { out.put("type", "payment.failed"); data.put("orderId", ev.at("/payload/payment_link/entity/reference_id").asText("")); }
      default -> { return null; }
    }
    return Json.write(out).getBytes(StandardCharsets.UTF_8);
  }
}
