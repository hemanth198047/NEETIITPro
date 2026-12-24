package app.neetiitpro.notify;

import app.neetiitpro.platform.Db;
import java.sql.Connection;
import java.time.Instant;
import java.util.UUID;

/** Shared way for any module to queue a notification. Delivery (and preference checks) happen in NotificationModule's run. */
public final class Outbox {
  private Outbox() {}
  /** Returns 1 if queued, 0 if the same dedupe key was already queued for this person. */
  public static int enqueue(Connection c, UUID tenant, UUID user, String category, String title, String body, Instant when, String dedupeKey, String channel) throws Exception {
    return Db.update(c, "INSERT INTO notification_outbox(tenant_id, user_id, category, title, body, deliver_after, dedupe_key, channel) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT (user_id, dedupe_key) DO NOTHING",
        tenant, user, category, title, body, java.sql.Timestamp.from(when), dedupeKey, channel == null ? "PUSH" : channel);
  }
}
