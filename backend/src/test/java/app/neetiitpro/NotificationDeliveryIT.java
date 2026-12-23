package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.notify.NotificationModule;
import app.neetiitpro.notify.PushAdapter;
import app.neetiitpro.notify.SmsProvider;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Json;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Background delivery: claim before sending, never twice, retries, crash recovery. Uses its own push adapters; nothing leaves the machine. */
class NotificationDeliveryIT {
  static final class Counting implements PushAdapter {
    final String token; final AtomicInteger sent = new AtomicInteger(); final boolean fail;
    Counting(String token, boolean fail) { this.token = token; this.fail = fail; }
    public String name() { return "test-push"; } public boolean realDelivery() { return true; }
    public void send(String platform, String t, String title, String body) throws Exception {
      if (!t.equals(token)) return; // rows of other tests are not ours to count
      if (fail) throw new IllegalStateException("provider down");
      Thread.sleep(5); sent.incrementAndGet();
    }
  }
  static String studentWithDevice(String tag, String token) throws Exception {
    String s = PlanningIT.newStudent(tag);
    assertEquals(201, ApiSupport.call("POST", "/api/v1/me/devices", ApiSupport.token(s), Json.obj().put("platform", "ANDROID").put("pushToken", token)).status());
    return s;
  }
  static long queue(UUID user, String key) throws Exception {
    return ApiSupport.db().tx(c -> ((Number) Db.one(c, "INSERT INTO notification_outbox(tenant_id, user_id, category, title, body, deliver_after, dedupe_key, channel) SELECT tenant_id, id, 'SUPPORT', 'Reply', 'There is a reply', now(), ?, 'PUSH' FROM users WHERE id = ? RETURNING id", key, user).orElseThrow().get("id")).longValue());
  }
  static Db.Row row(long id) throws Exception { return ApiSupport.db().tx(c -> Db.one(c, "SELECT * FROM notification_outbox WHERE id = ?", id).orElseThrow()); }

  @Test void overlappingRunsSendEachNotificationOnce() throws Exception {
    String token = "ExponentPushToken[" + UUID.randomUUID() + "]", s = studentWithDevice("deliver", token); UUID u = PrivacyIT.uid(s);
    long[] ids = new long[30]; for (int i = 0; i < ids.length; i++) ids[i] = queue(u, "T:" + UUID.randomUUID());
    Counting push = new Counting(token, false);
    NotificationModule m = new NotificationModule(ApiSupport.db(), null, push, null, new SmsProvider.Dev());
    ExecutorService pool = Executors.newFixedThreadPool(4); CountDownLatch go = new CountDownLatch(1);
    for (int i = 0; i < 4; i++) pool.submit(() -> { go.await(); return m.deliverDue(null, 10); });
    go.countDown(); pool.shutdown(); assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS));
    for (int k = 0; k < 5; k++) m.deliverDue(null, 500); // whatever is left
    assertEquals(ids.length, push.sent.get(), "each row exactly once, even with four runs at the same time");
    for (long id : ids) { var r = row(id); assertEquals("SENT", r.str("status")); assertEquals(1, r.integer("attempts")); }
  }

  @Test void failedSendsAreRetriedThenMarkedFailed() throws Exception {
    String token = "ExponentPushToken[" + UUID.randomUUID() + "]", s = studentWithDevice("retry", token); UUID u = PrivacyIT.uid(s);
    long id = queue(u, "R:" + UUID.randomUUID());
    NotificationModule m = new NotificationModule(ApiSupport.db(), null, new Counting(token, true), null, new SmsProvider.Dev());
    for (int attempt = 1; attempt <= NotificationModule.MAX_ATTEMPTS; attempt++) {
      m.deliverDue(null, 500);
      var r = row(id); assertEquals(attempt, r.integer("attempts"));
      if (attempt < NotificationModule.MAX_ATTEMPTS) {
        assertEquals("PENDING", r.str("status"), "retried later"); assertTrue(r.instant("deliver_after").isAfter(java.time.Instant.now()), "not immediately");
        ApiSupport.db().tx(c -> Db.update(c, "UPDATE notification_outbox SET deliver_after = now() WHERE id = ?", id));
      } else assertEquals("FAILED", r.str("status"), "gives up after " + NotificationModule.MAX_ATTEMPTS);
    }
  }

  @Test void aRowLeftSendingByACrashIsReclaimedAndPreferencesAreRespected() throws Exception {
    String token = "ExponentPushToken[" + UUID.randomUUID() + "]", s = studentWithDevice("crash", token); UUID u = PrivacyIT.uid(s);
    long stuck = queue(u, "C:" + UUID.randomUUID()), fresh = queue(u, "C:" + UUID.randomUUID());
    ApiSupport.db().tx(c -> Db.update(c, "UPDATE notification_outbox SET status = 'SENDING', claimed_at = now() - interval '20 minutes', attempts = 1 WHERE id = ?", stuck));
    ApiSupport.db().tx(c -> Db.update(c, "UPDATE notification_outbox SET status = 'SENDING', claimed_at = now(), attempts = 1 WHERE id = ?", fresh));
    Counting push = new Counting(token, false);
    new NotificationModule(ApiSupport.db(), null, push, null, new SmsProvider.Dev()).deliverDue(null, 500);
    assertEquals("SENT", row(stuck).str("status"), "reclaimed after 15 minutes");
    assertEquals("SENDING", row(fresh).str("status"), "a row another run is sending right now is left alone");
    long sms = ApiSupport.db().tx(c -> ((Number) Db.one(c, "INSERT INTO notification_outbox(tenant_id, user_id, category, title, body, deliver_after, dedupe_key, channel) SELECT tenant_id, id, 'SUPPORT', 'Reply', 'x', now(), ?, 'SMS' FROM users WHERE id = ? RETURNING id", "S:" + UUID.randomUUID(), u).orElseThrow().get("id")).longValue());
    new NotificationModule(ApiSupport.db(), null, push, null, new SmsProvider.Dev()).deliverDue(null, 500);
    assertEquals("SKIPPED_PREFERENCE", row(sms).str("status"), "SMS only after the person switches it on");
  }
}
