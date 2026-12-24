package app.neetiitpro.billing;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;

/**
 * Platform administrator: tax (GST) set-up and real prices. The software does not decide either; it records what the business
 * enters after professional advice, validates the format, keeps an audit trail, and refuses to sell until both are confirmed.
 */
@Controller
public final class CommerceAdmin {
  private final Db db; private final IdentityModule id;
  public CommerceAdmin(Db db, IdentityModule id) { this.db = db; this.id = id; }


  private Principal platform(Http.Ctx ctx) { return id.require(ctx).require(Role.PLATFORM_ADMIN); }

  @GetMapping("/api/v1/admin/tax")
  public Object getTax(Http.Ctx ctx) {
    platform(ctx);
    return db.tx(c -> render(Tax.load(c)));
  }

  static ObjectNode render(Tax.Settings s) {
    ObjectNode n = Json.obj().put("mode", s.mode()).put("legalName", s.legalName()).put("address", s.address()).put("gstin", s.gstin()).put("stateCode", s.stateCode())
        .put("state", s.stateCode() == null ? null : Tax.STATES.get(s.stateCode())).put("sacCode", s.sacCode()).put("ratePercent", s.rateBp() == null ? null : s.rateBp() / 100.0)
        .put("pricesIncludeTax", s.pricesIncludeTax()).put("confirmed", s.confirmed())
        .put("note", "Enter what your chartered accountant advises. NEETIITPro does not choose the registration status, SAC code or rate, and checks only the format of the GSTIN.");
    ArrayNode st = n.putArray("states"); Tax.STATES.forEach((k, v) -> st.addObject().put("code", k).put("name", v));
    return n;
  }

  @PutMapping("/api/v1/admin/tax")
  public Object putTax(Http.Ctx ctx) throws Exception {
    Principal p = platform(ctx); JsonNode b = ctx.body();
    if (!b.path("confirm").asBoolean(false)) throw new ApiException(400, "CONFIRMATION_REQUIRED", "Confirm that these details come from your tax adviser");
    String mode = b.path("mode").asText("");
    if (!mode.equals("NOT_REGISTERED") && !mode.equals("REGISTERED")) throw ApiException.badRequest("mode must be NOT_REGISTERED or REGISTERED");
    if (b.has("pricesIncludeTax") && !b.get("pricesIncludeTax").asBoolean()) throw new ApiException(400, "NOT_SUPPORTED", "Only prices that include GST are supported");
    String legal = b.path("legalName").asText("").trim(), addr = b.path("address").asText("").trim(), gstin = b.path("gstin").asText("").trim().toUpperCase(), sac = b.path("sacCode").asText("").trim();
    Integer rateBp = null;
    if (mode.equals("REGISTERED")) {
      if (legal.length() < 3 || addr.length() < 10) throw ApiException.badRequest("Legal name and full address are required on tax invoices");
      if (!Tax.validGstin(gstin)) throw new ApiException(400, "GSTIN_INVALID", "That GSTIN is not valid (format or check character)");
      if (!Tax.validSac(sac)) throw new ApiException(400, "SAC_INVALID", "The SAC code must be 6 digits starting with 99");
      BigDecimal rate; try { rate = new BigDecimal(b.path("ratePercent").asText("")); } catch (NumberFormatException e) { throw ApiException.badRequest("ratePercent must be a number such as 18"); }
      if (rate.signum() <= 0 || rate.compareTo(BigDecimal.valueOf(28)) > 0 || rate.scale() > 2) throw ApiException.badRequest("ratePercent must be more than 0 and at most 28, with up to 2 decimals");
      rateBp = rate.movePointRight(2).intValueExact();
    }
    final Integer rb = rateBp; final String g = mode.equals("REGISTERED") ? gstin : null;
    return db.tx(c -> {
      Tax.Settings before = Tax.load(c);
      Db.update(c, "UPDATE tax_settings SET mode = ?, legal_name = ?, address = ?, gstin = ?, state_code = ?, sac_code = ?, rate_bp = ?, prices_include_tax = true, confirmed_by = ?, confirmed_at = now(), updated_at = now() WHERE id = 1",
          mode, legal.isEmpty() ? null : legal, addr.isEmpty() ? null : addr, g, g == null ? null : g.substring(0, 2), mode.equals("REGISTERED") ? sac : null, rb, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "tax.settings_changed", "TAX", "1", Json.obj().put("from", before.mode()).put("to", mode).put("gstin", g).put("rateBp", rb));
      return render(Tax.load(c));
    });
  }

  @GetMapping("/api/v1/admin/plans")
  public Object plans(Http.Ctx ctx) {
    platform(ctx);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT * FROM plans ORDER BY audience, price_minor"))
        arr.addObject().put("id", r.str("id")).put("name", r.str("name")).put("audience", r.str("audience")).put("priceMinor", r.integer("price_minor")).put("periodDays", r.integer("period_days"))
            .put("seats", r.integer("seats")).put("active", r.bool("active")).put("priceConfirmed", r.bool("price_confirmed"));
      ObjectNode out = Json.obj(); out.set("plans", arr); return out;
    });
  }

  /** Sets a real price (in paise, GST included where applicable) and marks it confirmed. Orders already placed keep their amounts. */
  @PutMapping("/api/v1/admin/plans/{pid}")
  public Object putPlan(Http.Ctx ctx) throws Exception {
    Principal p = platform(ctx); JsonNode b = ctx.body(); String pid = ctx.param("pid");
    if (!b.path("confirm").asBoolean(false)) throw new ApiException(400, "CONFIRMATION_REQUIRED", "Confirm that this is the real price");
    if (!b.path("priceMinor").canConvertToInt() || b.get("priceMinor").asInt() < 100 || b.get("priceMinor").asInt() > 10_000_000) throw ApiException.badRequest("priceMinor is in paise: between 100 (\u20B91) and 10000000 (\u20B91,00,000)");
    int price = b.get("priceMinor").asInt(); boolean active = b.path("active").asBoolean(true);
    return db.tx(c -> {
      var plan = Db.one(c, "SELECT * FROM plans WHERE id = ? FOR UPDATE", pid).orElseThrow(() -> ApiException.notFound("Plan"));
      if (plan.str("audience").equals("FREE")) throw ApiException.badRequest("The free plan has no price");
      Db.update(c, "UPDATE plans SET price_minor = ?, active = ?, price_confirmed = true WHERE id = ?", price, active, pid);
      Db.audit(c, p.tenantId(), p.userId(), "plan.price_set", "PLAN", pid, Json.obj().put("fromMinor", plan.integer("price_minor")).put("toMinor", price).put("active", active));
      return Json.obj().put("id", pid).put("priceMinor", price).put("active", active).put("priceConfirmed", true);
    });
  }
}
