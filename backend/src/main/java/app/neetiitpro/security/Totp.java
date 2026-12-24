package app.neetiitpro.security;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Time-based one-time passwords (RFC 6238, SHA-1, 6 digits, 30 s), compatible with common authenticator apps. */
public final class Totp {
  private Totp() {}
  static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

  public static String newSecret() { byte[] b = new byte[20]; new SecureRandom().nextBytes(b); return base32(b); }

  public static String base32(byte[] data) {
    StringBuilder sb = new StringBuilder(); int buffer = 0, bits = 0;
    for (byte x : data) { buffer = (buffer << 8) | (x & 0xFF); bits += 8; while (bits >= 5) { sb.append(ALPHABET.charAt((buffer >> (bits - 5)) & 31)); bits -= 5; } }
    if (bits > 0) sb.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
    return sb.toString();
  }

  public static byte[] unbase32(String s) {
    String t = s.replace("=", "").replace(" ", "").toUpperCase(); ByteBuffer out = ByteBuffer.allocate(t.length() * 5 / 8 + 1); int buffer = 0, bits = 0;
    for (char c : t.toCharArray()) { int v = ALPHABET.indexOf(c); if (v < 0) throw new IllegalArgumentException("bad base32"); buffer = (buffer << 5) | v; bits += 5; if (bits >= 8) { out.put((byte) ((buffer >> (bits - 8)) & 0xFF)); bits -= 8; } }
    byte[] r = new byte[out.position()]; out.flip(); out.get(r); return r;
  }

  public static String code(byte[] key, long step, int digits) {
    try {
      Mac mac = Mac.getInstance("HmacSHA1"); mac.init(new SecretKeySpec(key, "HmacSHA1"));
      byte[] h = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array()); int o = h[h.length - 1] & 0xF;
      int bin = ((h[o] & 0x7F) << 24) | ((h[o + 1] & 0xFF) << 16) | ((h[o + 2] & 0xFF) << 8) | (h[o + 3] & 0xFF);
      return String.format("%0" + digits + "d", bin % (int) Math.pow(10, digits));
    } catch (Exception e) { throw new IllegalStateException(e); }
  }

  public static long stepAt(long epochSeconds) { return epochSeconds / 30; }

  /** Returns the matching time step (within one step either side) or -1. The caller must refuse a step it has already accepted. */
  public static long verify(String base32Secret, String submitted, long nowEpochSeconds) {
    if (submitted == null || !submitted.matches("\\d{6}")) return -1;
    byte[] key = unbase32(base32Secret); long now = stepAt(nowEpochSeconds);
    for (long s = now - 1; s <= now + 1; s++) if (java.security.MessageDigest.isEqual(code(key, s, 6).getBytes(), submitted.getBytes())) return s;
    return -1;
  }

  public static String otpauthUri(String issuer, String account, String secret) { return "otpauth://totp/" + java.net.URLEncoder.encode(issuer + ":" + account, java.nio.charset.StandardCharsets.UTF_8) + "?secret=" + secret + "&issuer=" + java.net.URLEncoder.encode(issuer, java.nio.charset.StandardCharsets.UTF_8) + "&algorithm=SHA1&digits=6&period=30"; }
}
