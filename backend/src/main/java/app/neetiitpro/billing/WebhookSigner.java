package app.neetiitpro.billing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Webhook signatures: header "t=<unix seconds>,v1=<hex HMAC-SHA256 of 't.' + raw body>". A stale timestamp is refused, which stops old captured requests being replayed. */
public final class WebhookSigner {
  private WebhookSigner() {}

  static String hmac(String secret, long ts, byte[] body) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256")); mac.update((ts + ".").getBytes(StandardCharsets.UTF_8));
      return java.util.HexFormat.of().formatHex(mac.doFinal(body));
    } catch (Exception e) { throw new IllegalStateException(e); }
  }

  public static String header(String secret, long ts, byte[] body) { return "t=" + ts + ",v1=" + hmac(secret, ts, body); }

  public static boolean verify(String secret, String header, byte[] body, long nowEpoch, long toleranceSeconds) {
    if (secret == null || secret.isEmpty() || header == null) return false;
    Long ts = null; String sig = null;
    for (String part : header.split(",")) { String[] kv = part.trim().split("=", 2); if (kv.length != 2) continue; if (kv[0].equals("t")) { try { ts = Long.parseLong(kv[1]); } catch (NumberFormatException e) { return false; } } else if (kv[0].equals("v1")) sig = kv[1]; }
    if (ts == null || sig == null || Math.abs(nowEpoch - ts) > toleranceSeconds) return false;
    return MessageDigest.isEqual(hmac(secret, ts, body).getBytes(StandardCharsets.UTF_8), sig.getBytes(StandardCharsets.UTF_8));
  }
}
