package app.neetiitpro.security;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.PasswordHasher;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** Password recovery, multi-factor sign-in setup and the person's own security history. */
public final class SecurityModule {
  private static final SecureRandom RNG = new SecureRandom();
  private final Db db; private final IdentityModule id; private final EmailProvider email;

  public SecurityModule(Db db, IdentityModule id, EmailProvider email) { this.db = db; this.id = id; this.email = email; }

  public void register(Http http) {
    http.route("POST", "/api/v1/auth/forgot", this::forgot);
    http.route("POST", "/api/v1/auth/reset", this::reset);
    http.route("POST", "/api/v1/me/email/verify-request", this::verifyRequest);
    http.route("POST", "/api/v1/auth/verify-email", this::verifyEmail);
    http.route("GET", "/api/v1/me/security", this::mySecurity);
    http.route("POST", "/api/v1/me/mfa/setup", this::mfaSetup);
    http.route("POST", "/api/v1/me/mfa/enable", this::mfaEnable);
    http.route("POST", "/api/v1/me/mfa/disable", this::mfaDisable);
    http.route("GET", "/api/v1/dev/outbox", this::devOutbox);
  }

  private static boolean strong(String p) { return p.length() >= 10 && p.matches(".*[A-Za-z].*") && p.matches(".*\\d.*"); }
  private void notify(String to, String subject, String body) { try { email.send(to, subject, body); } catch (Exception e) { Log.warn("email.failed", "error", e.getClass().getSimpleName()); } }

  // ------------------------------------------------------------------ recovery
  /** Always answers the same way, so nobody can use it to find out which addresses have accounts. */
  private Object forgot(Http.Ctx ctx) throws Exception {
    String addr = ctx.body().path("email").asText("").trim().toLowerCase(); String ip = ctx.remoteIp();
    ObjectNode generic = Json.obj().put("ok", true).put("message", "If that address has an account, we have sent a link to reset the password. It works for 30 minutes.");
    if (addr.isEmpty() || addr.length() > 200) return generic;
    String[] mail = db.tx(c -> {
      var u = Db.one(c, "SELECT id FROM users WHERE lower(email) = ? AND status = 'ACTIVE'", addr);
      if (u.isEmpty()) return null;
      UUID uid = u.get().uuid("id");
      if (Db.one(c, "SELECT count(*) AS n FROM password_resets WHERE user_id = ? AND created_at > now() - interval '1 hour'", uid).orElseThrow().integer("n") >= 3) return null; // at most 3 mails an hour
      byte[] raw = new byte[32]; RNG.nextBytes(raw); String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
      Db.update(c, "INSERT INTO password_resets(token_hash, user_id, expires_at) VALUES (?,?,?)", IdentityModule.sha256(token), uid, Instant.now().plus(Duration.ofMinutes(30)));
      Db.update(c, "INSERT INTO security_events(user_id, kind, ip) VALUES (?, 'PASSWORD_RESET_REQUESTED', ?)", uid, ip);
      return new String[]{addr, SecurityPolicy.publicUrl + "/reset?token=" + token};
    });
    if (mail != null) notify(mail[0], "Reset your NEETIITPro password", "Open this link within 30 minutes to choose a new password:\n" + mail[1] + "\n\nIf you did not ask for this, ignore this message: your password has not changed.");
    return generic;
  }

  // ------------------------------------------------------------------ ID-06: email address verification
  /** Sends a single-use link (24 hours, at most 3 an hour) to the signed-in user's own address. */
  private Object verifyRequest(Http.Ctx ctx) throws Exception {
    var p = id.require(ctx);
    String[] mail = db.tx(c -> {
      var u = Db.one(c, "SELECT email, email_verified_at FROM users WHERE id = ?", p.userId()).orElseThrow();
      if (u.get("email_verified_at") != null) return new String[]{"VERIFIED"};
      if (Db.one(c, "SELECT count(*) AS n FROM email_verifications WHERE user_id = ? AND created_at > now() - interval '1 hour'", p.userId()).orElseThrow().integer("n") >= 3)
        throw new ApiException(429, "TOO_MANY_LINKS", "We have sent 3 links in the last hour. Check your inbox and spam folder, or try again later.");
      byte[] raw = new byte[32]; RNG.nextBytes(raw); String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
      Db.update(c, "INSERT INTO email_verifications(token_hash, user_id, email, expires_at) VALUES (?,?,?,?)", IdentityModule.sha256(token), p.userId(), u.str("email"), Instant.now().plus(Duration.ofHours(24)));
      Db.update(c, "INSERT INTO security_events(user_id, kind, ip) VALUES (?, 'EMAIL_VERIFICATION_SENT', ?)", p.userId(), ctx.remoteIp());
      return new String[]{u.str("email"), SecurityPolicy.publicUrl + "/verify-email?token=" + token};
    });
    if (mail[0].equals("VERIFIED")) return Json.obj().put("verified", true).put("message", "Your email address is already verified.");
    notify(mail[0], "Confirm your NEETIITPro email address", "Open this link within 24 hours to confirm that this address is yours:\n" + mail[1] + "\n\nIf you did not ask for this, ignore this message.");
    return Json.obj().put("verified", false).put("sent", true).put("message", "We sent a link to " + mail[0] + ". It works for 24 hours.")
        .put("deliveryNote", email.real() ? null : "This installation has no real email service, so the message was only recorded (development).");
  }

  /** Public: the link proves the person controls the mailbox. Works only while the account still has that address. */
  private Object verifyEmail(Http.Ctx ctx) throws Exception {
    String token = ctx.body().path("token").asText("");
    return db.tx(c -> {
      var r = Db.one(c, "SELECT * FROM email_verifications WHERE token_hash = ? AND used_at IS NULL AND expires_at > now() FOR UPDATE", IdentityModule.sha256(token))
          .orElseThrow(() -> new ApiException(400, "VERIFY_LINK_INVALID", "This link is not valid any more. Sign in and ask for a new one."));
      UUID uid = r.uuid("user_id");
      var u = Db.one(c, "SELECT email, tenant_id FROM users WHERE id = ? AND status = 'ACTIVE'", uid).orElseThrow(() -> new ApiException(400, "VERIFY_LINK_INVALID", "This link is not valid any more."));
      if (!u.str("email").equalsIgnoreCase(r.str("email"))) throw new ApiException(400, "VERIFY_LINK_INVALID", "The account's address has changed since this link was sent. Ask for a new one.");
      Db.update(c, "UPDATE email_verifications SET used_at = now() WHERE user_id = ? AND used_at IS NULL", uid);
      Db.update(c, "UPDATE users SET email_verified_at = coalesce(email_verified_at, now()) WHERE id = ?", uid);
      Db.update(c, "INSERT INTO security_events(user_id, kind, ip) VALUES (?, 'EMAIL_VERIFIED', ?)", uid, ctx.remoteIp());
      Db.audit(c, u.uuid("tenant_id"), uid, "auth.email_verified", "USER", uid.toString(), null);
      return Json.obj().put("verified", true).put("message", "Thank you. Your email address is confirmed.");
    });
  }

  private Object reset(Http.Ctx ctx) throws Exception {
    String token = ctx.body().path("token").asText(""), next = ctx.body().path("newPassword").asText("");
    if (!strong(next)) throw ApiException.badRequest("The new password needs at least 10 characters including a letter and a number");
    String[] who = db.tx(c -> {
      var r = Db.one(c, "SELECT * FROM password_resets WHERE token_hash = ? AND used_at IS NULL AND expires_at > now() FOR UPDATE", IdentityModule.sha256(token)).orElseThrow(() -> new ApiException(400, "RESET_LINK_INVALID", "This reset link is not valid any more. Ask for a new one."));
      UUID uid = r.uuid("user_id");
      Db.update(c, "UPDATE users SET password_hash = ?, must_change_password = false, email_verified_at = coalesce(email_verified_at, now()) WHERE id = ?", PasswordHasher.hash(next), uid); // the link reached the mailbox, which proves the address
      Db.update(c, "UPDATE password_resets SET used_at = now() WHERE user_id = ? AND used_at IS NULL", uid); // every outstanding link dies with this one
      int revoked = Db.update(c, "UPDATE sessions SET revoked_at = now() WHERE user_id = ? AND revoked_at IS NULL", uid);
      Db.update(c, "INSERT INTO security_events(user_id, kind, ip, detail) VALUES (?, 'PASSWORD_RESET', ?, ?)", uid, ctx.remoteIp(), revoked + " session(s) signed out");
      var u = Db.one(c, "SELECT email, tenant_id FROM users WHERE id = ?", uid).orElseThrow();
      Db.audit(c, u.uuid("tenant_id"), uid, "auth.password_reset", "USER", uid.toString(), null);
      return new String[]{u.str("email")};
    });
    notify(who[0], "Your NEETIITPro password was changed", "Your password was just reset and every device was signed out. If this was not you, contact your institute administrator immediately.");
    return Json.obj().put("ok", true).put("message", "Your password was changed. Sign in with the new one.");
  }

  // ------------------------------------------------------------------ history
  private Object mySecurity(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      ArrayNode ev = Json.arr();
      for (var r : Db.query(c, "SELECT kind, detail, ip, created_at FROM security_events WHERE user_id = ? ORDER BY id DESC LIMIT 30", p.userId())) ev.addObject().put("kind", r.str("kind")).put("detail", r.str("detail")).put("ip", r.str("ip")).put("at", r.instant("created_at").toString());
      var m = Db.one(c, "SELECT enabled_at, jsonb_array_length(backup_hashes) AS codes FROM mfa_credentials WHERE user_id = ?", p.userId());
      ObjectNode out = Json.obj(); out.set("events", ev);
      out.put("mfaEnabled", m.isPresent() && m.get().get("enabled_at") != null); out.put("backupCodesLeft", m.isPresent() && m.get().get("enabled_at") != null ? m.get().integer("codes") : 0);
      out.put("mfaRequiredForYou", p.mfaEnrollmentRequired() || (SecurityPolicy.mfaRequiredForPrivileged && isPrivileged(p)));
      out.put("activeSessions", Db.one(c, "SELECT count(*) AS n FROM sessions WHERE user_id = ? AND revoked_at IS NULL AND expires_at > now()", p.userId()).orElseThrow().integer("n"));
      return out;
    });
  }

  private static boolean isPrivileged(Principal p) { return p.roles().stream().anyMatch(app.neetiitpro.identity.IdentityModule.PRIVILEGED); } // one list, shared with the sign-in gate

  // ------------------------------------------------------------------ multi-factor setup
  private Object mfaSetup(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      if (MfaService.enabled(c, p.userId())) throw ApiException.conflict("MFA_ALREADY_ON", "Two-step sign-in is already on. Turn it off first to set it up again.");
      String secret = Totp.newSecret();
      Db.update(c, "INSERT INTO mfa_credentials(user_id, secret_enc) VALUES (?,?) ON CONFLICT (user_id) DO UPDATE SET secret_enc = EXCLUDED.secret_enc, enabled_at = NULL, backup_hashes = '[]', last_step = 0", p.userId(), SecurityPolicy.box.seal(secret));
      return Json.obj().put("secret", secret).put("otpauthUri", Totp.otpauthUri("NEETIITPro", p.email(), secret)).put("note", "Add this to an authenticator app (Google Authenticator, Microsoft Authenticator, Authy, 1Password...), then enter the 6-digit code to finish.");
    });
  }

  private Object mfaEnable(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); String code = ctx.body().path("code").asText("").trim();
    List<String> codes = db.tx(c -> {
      var cred = Db.one(c, "SELECT * FROM mfa_credentials WHERE user_id = ? FOR UPDATE", p.userId()).orElseThrow(() -> ApiException.conflict("NO_SETUP", "Start the setup first"));
      if (cred.get("enabled_at") != null) throw ApiException.conflict("MFA_ALREADY_ON", "Two-step sign-in is already on.");
      long step = Totp.verify(SecurityPolicy.box.open(cred.str("secret_enc")), code, Instant.now().getEpochSecond());
      if (step < 0) throw new ApiException(400, "MFA_CODE_INVALID", "That code is not correct. Check the time on your phone and try the next code.");
      List<String> bc = MfaService.newBackupCodes(10); ArrayNode hashes = Json.arr(); bc.forEach((x) -> hashes.add(IdentityModule.sha256(x)));
      Db.update(c, "UPDATE mfa_credentials SET enabled_at = now(), last_step = ?, backup_hashes = ?::jsonb WHERE user_id = ?", step, hashes, p.userId());
      Db.update(c, "INSERT INTO security_events(user_id, kind, ip) VALUES (?, 'MFA_ENABLED', ?)", p.userId(), ctx.remoteIp());
      Db.audit(c, p.tenantId(), p.userId(), "auth.mfa_enabled", "USER", p.userId().toString(), null);
      return bc;
    });
    notify(p.email(), "Two-step sign-in is on", "Two-step sign-in was turned on for your NEETIITPro account. If this was not you, contact your institute administrator.");
    ArrayNode arr = Json.arr(); codes.forEach(arr::add);
    return Json.obj().put("enabled", true).put("note", "Save these backup codes somewhere safe. Each works once if you lose your phone. They are shown only now.").set("backupCodes", arr);
  }

  private Object mfaDisable(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx); String code = ctx.body().path("code").asText("").trim(), pw = ctx.body().path("password").asText("");
    if (SecurityPolicy.mfaRequiredForPrivileged && isPrivileged(p)) throw ApiException.conflict("MFA_REQUIRED_BY_POLICY", "Your role requires two-step sign-in, so it cannot be turned off.");
    db.tx(c -> {
      var u = Db.one(c, "SELECT password_hash FROM users WHERE id = ?", p.userId()).orElseThrow();
      if (!PasswordHasher.verify(pw, u.str("password_hash"))) throw new ApiException(401, "INVALID_CREDENTIALS", "The password is not correct");
      if (!MfaService.verifyAndConsume(c, p.userId(), code, Instant.now().getEpochSecond())) throw new ApiException(400, "MFA_CODE_INVALID", "That code is not correct.");
      Db.update(c, "DELETE FROM mfa_credentials WHERE user_id = ?", p.userId());
      Db.update(c, "INSERT INTO security_events(user_id, kind, ip) VALUES (?, 'MFA_DISABLED', ?)", p.userId(), ctx.remoteIp());
      return null;
    });
    notify(p.email(), "Two-step sign-in was turned off", "Two-step sign-in was turned off for your NEETIITPro account. If this was not you, reset your password now.");
    return Json.obj().put("enabled", false);
  }

  /** Development only: shows what the email adapter recorded, because nothing is really sent. Absent outside APP_ENV=dev. */
  private Object devOutbox(Http.Ctx ctx) {
    if (!SecurityPolicy.devInbox) throw ApiException.notFound("Resource");
    String to = ctx.query("to"); if (to == null) throw ApiException.badRequest("to is required");
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT subject, body, status, created_at FROM email_outbox WHERE lower(to_email) = ? ORDER BY id DESC LIMIT 10", to.toLowerCase())) arr.addObject().put("subject", r.str("subject")).put("body", r.str("body")).put("status", r.str("status")).put("at", r.instant("created_at").toString());
      return Json.obj().put("note", "Development outbox: these messages were NOT delivered anywhere.").set("emails", arr);
    });
  }
}
