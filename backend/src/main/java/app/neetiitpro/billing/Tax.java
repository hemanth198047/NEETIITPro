package app.neetiitpro.billing;

import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * GST arithmetic and validation. The software never chooses a rate, SAC code or registration status: the platform admin
 * enters what their chartered accountant advises. This class only applies it consistently and keeps every paisa accounted for.
 */
public final class Tax {
  private Tax() {}

  public record Settings(String mode, String legalName, String address, String gstin, String stateCode, String sacCode, Integer rateBp, boolean pricesIncludeTax, boolean confirmed) {
    public boolean registered() { return mode.equals("REGISTERED"); }
  }
  /** One document's figures. total = taxable + cgst + sgst + igst, always exactly. */
  public record Breakdown(String kind, int total, int taxable, int cgst, int sgst, int igst, String placeOfSupply) {}

  public static Settings load(Connection c) throws Exception {
    var r = Db.one(c, "SELECT * FROM tax_settings WHERE id = 1").orElseThrow();
    return new Settings(r.str("mode"), r.str("legal_name"), r.str("address"), r.str("gstin"), r.str("state_code"), r.str("sac_code"), r.integer("rate_bp"), r.bool("prices_include_tax"), r.get("confirmed_at") != null);
  }

  /** GST state and union-territory codes (place of supply). 97 = other territory. Checked against the official list by the CA before use. */
  public static final Map<String, String> STATES = new TreeMap<>(Map.ofEntries(
      Map.entry("01", "Jammu and Kashmir"), Map.entry("02", "Himachal Pradesh"), Map.entry("03", "Punjab"), Map.entry("04", "Chandigarh"), Map.entry("05", "Uttarakhand"),
      Map.entry("06", "Haryana"), Map.entry("07", "Delhi"), Map.entry("08", "Rajasthan"), Map.entry("09", "Uttar Pradesh"), Map.entry("10", "Bihar"), Map.entry("11", "Sikkim"),
      Map.entry("12", "Arunachal Pradesh"), Map.entry("13", "Nagaland"), Map.entry("14", "Manipur"), Map.entry("15", "Mizoram"), Map.entry("16", "Tripura"), Map.entry("17", "Meghalaya"),
      Map.entry("18", "Assam"), Map.entry("19", "West Bengal"), Map.entry("20", "Jharkhand"), Map.entry("21", "Odisha"), Map.entry("22", "Chhattisgarh"), Map.entry("23", "Madhya Pradesh"),
      Map.entry("24", "Gujarat"), Map.entry("26", "Dadra and Nagar Haveli and Daman and Diu"), Map.entry("27", "Maharashtra"), Map.entry("29", "Karnataka"), Map.entry("30", "Goa"),
      Map.entry("31", "Lakshadweep"), Map.entry("32", "Kerala"), Map.entry("33", "Tamil Nadu"), Map.entry("34", "Puducherry"), Map.entry("35", "Andaman and Nicobar Islands"),
      Map.entry("36", "Telangana"), Map.entry("37", "Andhra Pradesh"), Map.entry("38", "Ladakh"), Map.entry("97", "Other Territory")));

  static final Pattern GSTIN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");
  static final String CS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

  /** Format plus the published mod-36 check character, and a known state code. Says nothing about whether the number is registered. */
  public static boolean validGstin(String g) {
    if (g == null || !GSTIN.matcher(g).matches() || !STATES.containsKey(g.substring(0, 2))) return false;
    int sum = 0;
    for (int i = 0; i < 14; i++) { int p = CS.indexOf(g.charAt(i)) * (i % 2 == 0 ? 1 : 2); sum += p / 36 + p % 36; }
    return CS.charAt((36 - sum % 36) % 36) == g.charAt(14);
  }

  /** SAC codes for services are 6 digits beginning with 99. Which one applies is the CA's decision. */
  public static boolean validSac(String s) { return s != null && s.matches("^99[0-9]{4}$"); }

  /**
   * Splits a charged amount. Prices are entered INCLUDING tax (what the buyer sees is what they pay; prices excluding tax are
   * refused by the settings screen). Intra-state supply: CGST + SGST, the odd paisa to SGST; inter-state: IGST.
   * Place of supply is the buyer's state code given at checkout, or the supplier's state when none was given (confirm with the CA).
   */
  public static Breakdown split(Settings s, int priceMinor, String buyerState) {
    if (!s.registered()) return new Breakdown("RECEIPT", priceMinor, priceMinor, 0, 0, 0, null);
    String pos = buyerState != null ? buyerState : s.stateCode();
    int taxable = (int) Math.round(priceMinor * 10000.0 / (10000 + s.rateBp())), tax = priceMinor - taxable;
    if (pos.equals(s.stateCode())) { int cg = tax / 2; return new Breakdown("TAX_INVOICE", priceMinor, taxable, cg, tax - cg, 0, pos); }
    return new Breakdown("TAX_INVOICE", priceMinor, taxable, 0, 0, tax, pos);
  }

  public static ObjectNode supplierJson(Settings s) {
    return Json.obj().put("legalName", s.legalName()).put("address", s.address()).put("gstin", s.gstin()).put("state", STATES.get(s.stateCode())).put("stateCode", s.stateCode());
  }
}
