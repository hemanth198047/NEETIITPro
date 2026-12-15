package app.neetiitpro.platform;

import java.sql.Connection;
import java.util.UUID;

/** Feature flags (BIZ-01): a platform default per key with optional per-institute overrides. Unknown keys are OFF. */
public final class Flags {
  private Flags() {}
  public static boolean on(Connection c, String key, UUID tenant) throws Exception {
    var o = tenant == null ? java.util.Optional.<Db.Row>empty() : Db.one(c, "SELECT enabled FROM feature_flag_overrides WHERE key = ? AND tenant_id = ?", key, tenant);
    if (o.isPresent()) return o.get().bool("enabled");
    return Db.one(c, "SELECT enabled FROM feature_flags WHERE key = ?", key).map((r) -> r.bool("enabled")).orElse(false);
  }
  public static void require(Connection c, String key, UUID tenant) throws Exception {
    if (!on(c, key, tenant)) throw new ApiException(404, "FEATURE_OFF", "This feature is switched off for your institute.");
  }
}
