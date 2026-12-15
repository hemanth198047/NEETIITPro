package app.neetiitpro.security;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.platform.Db;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.security.SecureRandom;
import java.sql.Connection;
import java.util.UUID;

public final class MfaService {
  private MfaService() {}
  private static final SecureRandom RNG = new SecureRandom();
  static final String BACKUP_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";

  public static boolean enabled(Connection c, UUID uid) throws Exception { return Db.one(c, "SELECT 1 FROM mfa_credentials WHERE user_id = ? AND enabled_at IS NOT NULL", uid).isPresent(); }

  /** Accepts a current authenticator code (once per time step, so a copied code cannot be replayed) or an unused backup code (which is then spent). */
  public static boolean verifyAndConsume(Connection c, UUID uid, String code, long nowEpoch) throws Exception {
    var cred = Db.one(c, "SELECT * FROM mfa_credentials WHERE user_id = ? AND enabled_at IS NOT NULL FOR UPDATE", uid);
    if (cred.isEmpty()) return false;
    if (code != null && code.matches("\\d{6}")) {
      long step = Totp.verify(SecurityPolicy.box.open(cred.get().str("secret_enc")), code, nowEpoch);
      if (step > ((Number) cred.get().get("last_step")).longValue()) { Db.update(c, "UPDATE mfa_credentials SET last_step = ? WHERE user_id = ?", step, uid); return true; }
      return false;
    }
    String norm = code == null ? "" : code.trim().toLowerCase();
    if (!norm.matches("[a-z0-9]{4}-[a-z0-9]{4}")) return false;
    String h = IdentityModule.sha256(norm); JsonNode hashes = cred.get().json("backup_hashes"); ArrayNode keep = app.neetiitpro.platform.Json.arr(); boolean found = false;
    for (JsonNode x : hashes) { if (!found && x.asText().equals(h)) found = true; else keep.add(x); }
    if (found) Db.update(c, "UPDATE mfa_credentials SET backup_hashes = ?::jsonb WHERE user_id = ?", keep, uid);
    return found;
  }

  public static java.util.List<String> newBackupCodes(int n) {
    java.util.List<String> out = new java.util.ArrayList<>();
    for (int i = 0; i < n; i++) { StringBuilder sb = new StringBuilder(); for (int j = 0; j < 8; j++) { if (j == 4) sb.append('-'); sb.append(BACKUP_ALPHABET.charAt(RNG.nextInt(BACKUP_ALPHABET.length()))); } out.add(sb.toString()); }
    return out;
  }
}
