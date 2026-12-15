package app.neetiitpro.security;

import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Log;

/** Writes the message to the email_outbox table (status LOGGED_DEV). Nothing is sent. The body is logged nowhere else. */
public final class DevEmailProvider implements EmailProvider {
  private final Db db; public DevEmailProvider(Db db) { this.db = db; }
  @Override public String name() { return "dev-outbox"; }
  @Override public boolean real() { return false; }
  @Override public void send(String to, String subject, String body) throws Exception {
    db.tx((c) -> Db.update(c, "INSERT INTO email_outbox(to_email, subject, body, status) VALUES (?,?,?,'LOGGED_DEV')", to, subject, body));
    Log.info("email.dev_logged", "subject", subject);
  }
}
