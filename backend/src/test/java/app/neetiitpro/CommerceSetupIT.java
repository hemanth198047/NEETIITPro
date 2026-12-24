package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.billing.Tax;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Tax set-up, real prices and the rule that nothing is sold outside development until both are confirmed. */
class CommerceSetupIT {
  static final String PLATFORM = "platform.admin@neetiitpro.local";
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static String key() { return "k-" + UUID.randomUUID(); }
  /** Builds a GSTIN with a correct check character, the way the published algorithm defines it. */
  static String gstin(String first14) {
    String cs = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"; int sum = 0;
    for (int i = 0; i < 14; i++) { int p = cs.indexOf(first14.charAt(i)) * (i % 2 == 0 ? 1 : 2); sum += p / 36 + p % 36; }
    return first14 + cs.charAt((36 - sum % 36) % 36);
  }

  @AfterEach void reset() throws Exception {
    ApiSupport.app().billing.requireCommercialSetup(false);
    PlanningIT.sql("UPDATE tax_settings SET mode = 'NOT_CONFIGURED', legal_name = NULL, address = NULL, gstin = NULL, state_code = NULL, sac_code = NULL, rate_bp = NULL, confirmed_by = NULL, confirmed_at = NULL WHERE id = 1");
    PlanningIT.sql("UPDATE plans SET price_minor = 49900, price_confirmed = false WHERE id = 'student-monthly'");
  }

  @Test void gstinCheckCharacterAndTaxArithmetic() {
    assertTrue(Tax.validGstin("27AAPFU0939F1ZV"), "the commonly published sample GSTIN");
    assertFalse(Tax.validGstin("27AAPFU0939F1ZW"), "wrong check character");
    assertFalse(Tax.validGstin("99AAPFU0939F1ZV"), "unknown state code");
    assertFalse(Tax.validGstin("27AAPFU0939F1Z"), "too short");
    assertTrue(Tax.validSac("999293")); assertFalse(Tax.validSac("123456")); assertFalse(Tax.validSac("9992"));
    var s = new Tax.Settings("REGISTERED", "X", "Y", "29AAPFU0939F1ZX", "29", "999293", 1800, true, true);
    var intra = Tax.split(s, 49900, "29"); assertEquals(42288, intra.taxable()); assertEquals(3806, intra.cgst()); assertEquals(3806, intra.sgst()); assertEquals(0, intra.igst());
    var inter = Tax.split(s, 49900, "27"); assertEquals(7612, inter.igst()); assertEquals(0, inter.cgst());
    var odd = Tax.split(s, 10001, null); assertEquals("29", odd.placeOfSupply(), "no buyer state: supplier's state");
    for (var b : new Tax.Breakdown[] {intra, inter, odd}) assertEquals(b.total(), b.taxable() + b.cgst() + b.sgst() + b.igst(), "every paisa accounted for");
    var unreg = Tax.split(new Tax.Settings("NOT_REGISTERED", null, null, null, null, null, null, true, true), 49900, "29");
    assertEquals("RECEIPT", unreg.kind()); assertEquals(49900, unreg.taxable());
  }

  @Test void outsideDevelopmentNothingIsSoldUntilTaxAndPriceAreConfirmed() throws Exception {
    String s = PlanningIT.newStudent("commerce");
    ApiSupport.app().billing.requireCommercialSetup(true);
    var r1 = call("POST", "/api/v1/billing/checkout", s, o().put("planId", "student-monthly").put("idempotencyKey", key()));
    assertEquals(503, r1.status()); assertEquals("TAX_NOT_CONFIGURED", r1.body().get("error").asText());
    assertEquals(400, call("PUT", "/api/v1/admin/tax", PLATFORM, o().put("mode", "NOT_REGISTERED")).status(), "confirmation is required");
    assertEquals(403, call("PUT", "/api/v1/admin/tax", "admin@demo.neetiitpro.local", o().put("mode", "NOT_REGISTERED").put("confirm", true)).status(), "only the platform admin");
    assertEquals(200, call("PUT", "/api/v1/admin/tax", PLATFORM, o().put("mode", "NOT_REGISTERED").put("confirm", true)).status());
    var r2 = call("POST", "/api/v1/billing/checkout", s, o().put("planId", "student-monthly").put("idempotencyKey", key()));
    assertEquals("PRICE_NOT_CONFIRMED", r2.body().get("error").asText(), "placeholder prices are never sold");
    assertTrue(call("GET", "/api/v1/billing/plans", s, null).body().get("placeholderPrices").asBoolean());
    assertEquals(400, call("PUT", "/api/v1/admin/plans/student-monthly", PLATFORM, o().put("priceMinor", 59900)).status(), "confirmation is required");
    assertEquals(400, call("PUT", "/api/v1/admin/plans/student-monthly", PLATFORM, o().put("priceMinor", 5).put("confirm", true)).status(), "at least one rupee");
    assertEquals(200, call("PUT", "/api/v1/admin/plans/student-monthly", PLATFORM, o().put("priceMinor", 59900).put("confirm", true)).status());
    var plans = call("GET", "/api/v1/billing/plans", s, null).body(); assertEquals("NOT_REGISTERED", plans.get("taxMode").asText());
    var r3 = call("POST", "/api/v1/billing/checkout", s, o().put("planId", "student-monthly").put("idempotencyKey", key()));
    assertEquals(201, r3.status(), r3.body().toString()); assertEquals(59900, r3.body().get("amountMinor").asInt());
    call("POST", "/api/v1/billing/sandbox/" + r3.body().get("orderId").asText() + "/succeed", s, o());
    JsonNode order = call("GET", "/api/v1/billing/orders", s, null).body().get("orders").get(0);
    assertEquals("RECEIPT", order.get("documentKind").asText()); assertTrue(order.get("taxNote").asText().contains("not registered under GST"));
    Long audited = ApiSupport.db().tx(c -> ((Number) Db.one(c, "SELECT count(*) AS n FROM audit_log WHERE action = 'plan.price_set' AND target_id = 'student-monthly' AND details->>'toMinor' = '59900'").get().get("n")).longValue());
    assertEquals(Long.valueOf(1), audited, "price changes are audited");
  }

  @Test void registeredBusinessesIssueTaxInvoicesAndRefundsGetCreditNotes() throws Exception {
    String g = gstin("29AAPFU0939F1Z");
    ObjectNode tax = o().put("mode", "REGISTERED").put("legalName", "Sunrise Learning Pvt Ltd").put("address", "12 MG Road, Bengaluru 560001").put("gstin", g).put("sacCode", "999293").put("ratePercent", "18").put("confirm", true);
    assertEquals("GSTIN_INVALID", call("PUT", "/api/v1/admin/tax", PLATFORM, tax.deepCopy().put("gstin", g.substring(0, 14) + (g.charAt(14) == 'A' ? 'B' : 'A'))).body().get("error").asText());
    assertEquals("SAC_INVALID", call("PUT", "/api/v1/admin/tax", PLATFORM, tax.deepCopy().put("sacCode", "123456")).body().get("error").asText());
    assertEquals(400, call("PUT", "/api/v1/admin/tax", PLATFORM, tax.deepCopy().put("ratePercent", "30")).status());
    assertEquals("NOT_SUPPORTED", call("PUT", "/api/v1/admin/tax", PLATFORM, tax.deepCopy().put("pricesIncludeTax", false)).body().get("error").asText());
    var saved = call("PUT", "/api/v1/admin/tax", PLATFORM, tax); assertEquals(200, saved.status(), saved.body().toString()); assertEquals("Karnataka", saved.body().get("state").asText());

    String local = PlanningIT.newStudent("gst-ka"), away = PlanningIT.newStudent("gst-mh");
    assertEquals(400, call("POST", "/api/v1/billing/checkout", local, o().put("planId", "student-monthly").put("idempotencyKey", key()).put("billingState", "99")).status());
    String oa = call("POST", "/api/v1/billing/checkout", local, o().put("planId", "student-monthly").put("idempotencyKey", key()).put("billingState", "29")).body().get("orderId").asText();
    String ob = call("POST", "/api/v1/billing/checkout", away, o().put("planId", "student-monthly").put("idempotencyKey", key()).put("billingState", "27")).body().get("orderId").asText();
    call("POST", "/api/v1/billing/sandbox/" + oa + "/succeed", local, o()); call("POST", "/api/v1/billing/sandbox/" + ob + "/succeed", away, o());
    JsonNode a = call("GET", "/api/v1/billing/orders", local, null).body().get("orders").get(0), b = call("GET", "/api/v1/billing/orders", away, null).body().get("orders").get(0);
    assertEquals("TAX_INVOICE", a.get("documentKind").asText()); assertEquals(3806, a.at("/tax/cgstMinor").asInt()); assertEquals(3806, a.at("/tax/sgstMinor").asInt()); assertEquals(42288, a.at("/tax/taxableMinor").asInt());
    assertEquals(g, a.at("/tax/supplier/gstin").asText()); assertEquals("999293", a.at("/tax/sacCode").asText()); assertTrue(a.at("/tax/placeOfSupply").asText().contains("Karnataka"));
    assertEquals(7612, b.at("/tax/igstMinor").asInt(), "another state: IGST"); assertEquals(0, b.at("/tax/cgstMinor").asInt());

    assertEquals(201, call("POST", "/api/v1/billing/orders/" + oa + "/refund-request", local, o().put("reason", "Changed my mind")).status());
    String rid = call("GET", "/api/v1/admin/billing/refunds", "admin@demo.neetiitpro.local", null).body().get("refunds").findValues("refundId").stream()
        .map(JsonNode::asText).filter((x) -> { try { return ApiSupport.db().tx(c -> Db.one(c, "SELECT 1 FROM refunds WHERE id = ?::uuid AND order_id = ?::uuid", x, oa).isPresent()); } catch (Exception e) { return false; } }).findFirst().orElseThrow();
    assertEquals(200, call("POST", "/api/v1/admin/billing/refunds/" + rid + "/decide", "admin@demo.neetiitpro.local", o().put("approve", true)).status());
    JsonNode after = call("GET", "/api/v1/billing/orders", local, null).body().get("orders").get(0);
    assertTrue(after.get("creditNote").asText().matches("CN-\\d{4}-\\d{6}"), after.toString());
    var cn = ApiSupport.db().tx(c -> Db.one(c, "SELECT cn.* FROM credit_notes cn JOIN invoices i ON i.id = cn.invoice_id WHERE i.order_id = ?::uuid", oa).get());
    assertEquals(3806, cn.integer("cgst_minor")); assertEquals(49900, cn.integer("amount_minor"), "the credit note mirrors the invoice");
  }
}
