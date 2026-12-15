package app.neetiitpro.identity;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** PBKDF2-HMAC-SHA256 (JDK built-in). Format: pbkdf2_sha256$iterations$salt$hash. */
public final class PasswordHasher {
  static final int ITERATIONS = 600_000; // OWASP Password Storage Cheat Sheet recommendation for PBKDF2-HMAC-SHA256
  private static final SecureRandom RNG = new SecureRandom();
  private PasswordHasher() {}

  public static String hash(String password) { return hash(password, ITERATIONS); }

  static String hash(String password, int iterations) {
    if (password == null || password.length() < 8) throw new IllegalArgumentException("Password must have at least 8 characters");
    byte[] salt = new byte[16]; RNG.nextBytes(salt);
    byte[] dk = derive(password, salt, iterations);
    var e = Base64.getEncoder().withoutPadding();
    return "pbkdf2_sha256$" + iterations + "$" + e.encodeToString(salt) + "$" + e.encodeToString(dk);
  }

  public static boolean verify(String password, String stored) {
    if (password == null || stored == null) return false;
    String[] p = stored.split("\\$");
    if (p.length != 4 || !p[0].equals("pbkdf2_sha256")) return false;
    var d = Base64.getDecoder();
    byte[] expected = d.decode(p[3]);
    byte[] actual = derive(password, d.decode(p[2]), Integer.parseInt(p[1]));
    return MessageDigest.isEqual(expected, actual);
  }

  private static byte[] derive(String pw, byte[] salt, int it) {
    try {
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(pw.toCharArray(), salt, it, 256)).getEncoded();
    } catch (Exception e) { throw new IllegalStateException(e); }
  }
}
