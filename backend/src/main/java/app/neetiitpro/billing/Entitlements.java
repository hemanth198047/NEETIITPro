package app.neetiitpro.billing;

import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.ApiException;
import app.neetiitpro.platform.Db;
import java.sql.Connection;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Who may use paid extras. Enforcement is a per-institute switch that is OFF by default: with it off everything stays free (development, demos, pilots). Core learning is never gated here. */
public final class Entitlements {
  private Entitlements() {}
  public static final Set<String> PAID_FEATURES = Set.of("OFFLINE", "AI_TUTOR");

  public record Status(boolean enforced, boolean entitled, String reason, String planId, Instant endsAt) {}

  public static Status of(Connection c, UUID userId, UUID tenantId) throws Exception {
    boolean enforced = Db.one(c, "SELECT entitlement_enforced FROM tenants WHERE id = ?", tenantId).orElseThrow().bool("entitlement_enforced");
    var s = Db.one(c, """
        SELECT s.plan_id, s.source, s.status, s.ends_at FROM subscriptions s
        WHERE s.status IN ('TRIAL','ACTIVE') AND s.ends_at > now() AND s.starts_at <= now()
          AND (s.id IN (SELECT subscription_id FROM subscription_members WHERE student_id = ?) OR (s.source = 'INSTITUTE' AND s.tenant_id = ?))
        ORDER BY s.ends_at DESC LIMIT 1""", userId, tenantId);
    if (s.isPresent()) return new Status(enforced, true, s.get().str("source").equals("PAYMENT") ? "PAID" : s.get().str("source"), s.get().str("plan_id"), s.get().instant("ends_at"));
    return new Status(enforced, !enforced, enforced ? "NONE" : "NOT_ENFORCED", null, null);
  }

  /** Throws 402 when the institute enforces access and the person has no active plan, trial, scholarship or institute licence. Staff are never blocked. */
  public static void require(Connection c, Principal p, String feature) throws Exception {
    if (!p.has(Role.STUDENT) || !PAID_FEATURES.contains(feature)) return;
    Status st = of(c, p.userId(), p.tenantId());
    if (!st.entitled()) throw new ApiException(402, "PAYMENT_REQUIRED", "This feature is part of a paid plan. Start a free trial or choose a plan on the Plans page.");
  }

  public static boolean has(Connection c, Principal p, String feature) throws Exception {
    try { require(c, p, feature); return true; } catch (ApiException e) { return false; }
  }
}
