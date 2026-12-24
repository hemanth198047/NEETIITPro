package app.neetiitpro.security;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** AES-256-GCM for secrets stored in the database (MFA seeds). The key comes from MFA_ENCRYPTION_KEY; outside dev the application refuses to use a built-in key. */
public final class SecretBox {
  private final SecretKeySpec key; private static final SecureRandom RNG = new SecureRandom();
  public SecretBox(String passphrase) { try { key = new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(passphrase.getBytes(java.nio.charset.StandardCharsets.UTF_8)), "AES"); } catch (Exception e) { throw new IllegalStateException(e); } }

  public String seal(String plain) {
    try { byte[] iv = new byte[12]; RNG.nextBytes(iv); Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
      byte[] ct = c.doFinal(plain.getBytes(java.nio.charset.StandardCharsets.UTF_8)); byte[] all = new byte[iv.length + ct.length]; System.arraycopy(iv, 0, all, 0, 12); System.arraycopy(ct, 0, all, 12, ct.length); return Base64.getEncoder().encodeToString(all);
    } catch (Exception e) { throw new IllegalStateException(e); }
  }

  public String open(String sealed) {
    try { byte[] all = Base64.getDecoder().decode(sealed); Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, all, 0, 12));
      return new String(c.doFinal(all, 12, all.length - 12), java.nio.charset.StandardCharsets.UTF_8);
    } catch (Exception e) { throw new IllegalStateException("cannot open sealed secret", e); }
  }
}
