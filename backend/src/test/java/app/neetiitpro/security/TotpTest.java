package app.neetiitpro.security;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TotpTest {
  static final String RFC_SECRET = Totp.base32("12345678901234567890".getBytes(java.nio.charset.StandardCharsets.US_ASCII)); // the secret used in RFC 6238 Appendix B

  @Test void matchesTheRfc6238TestVectors() {
    byte[] key = Totp.unbase32(RFC_SECRET);
    assertEquals("94287082", Totp.code(key, Totp.stepAt(59), 8)); assertEquals("07081804", Totp.code(key, Totp.stepAt(1111111109L), 8));
    assertEquals("14050471", Totp.code(key, Totp.stepAt(1111111111L), 8)); assertEquals("89005924", Totp.code(key, Totp.stepAt(1234567890L), 8));
    assertEquals("69279037", Totp.code(key, Totp.stepAt(2000000000L), 8));
  }

  @Test void base32RoundTripsAndRejectsGarbage() {
    byte[] b = {1, 2, 3, (byte) 250, 99, 0, 7}; assertArrayEquals(b, Totp.unbase32(Totp.base32(b)));
    assertEquals(32, Totp.newSecret().length()); assertThrows(IllegalArgumentException.class, () -> Totp.unbase32("not base32!"));
  }

  @Test void verifyAcceptsOneStepEitherSideButNotMoreAndRefusesMalformedCodes() {
    long t = 1234567890L; String c = Totp.code(Totp.unbase32(RFC_SECRET), Totp.stepAt(t), 6);
    assertEquals(Totp.stepAt(t), Totp.verify(RFC_SECRET, c, t)); assertEquals(Totp.stepAt(t), Totp.verify(RFC_SECRET, c, t + 30)); assertEquals(Totp.stepAt(t), Totp.verify(RFC_SECRET, c, t - 30));
    assertEquals(-1, Totp.verify(RFC_SECRET, c, t + 95)); assertEquals(-1, Totp.verify(RFC_SECRET, "12345", t)); assertEquals(-1, Totp.verify(RFC_SECRET, "abcdef", t)); assertEquals(-1, Totp.verify(RFC_SECRET, null, t));
  }

  @Test void sealedSecretsAreRandomisedDecryptAndFailForTheWrongKeyOrTampering() {
    var box = new SecretBox("a-long-test-passphrase"); String a = box.seal("JBSWY3DPEHPK3PXP"), b = box.seal("JBSWY3DPEHPK3PXP");
    assertNotEquals(a, b); assertEquals("JBSWY3DPEHPK3PXP", box.open(a));
    assertThrows(IllegalStateException.class, () -> new SecretBox("another-passphrase-here").open(a));
    char[] ch = a.toCharArray(); ch[ch.length - 3] = ch[ch.length - 3] == 'A' ? 'B' : 'A'; assertThrows(IllegalStateException.class, () -> box.open(new String(ch)));
  }
}
