package app.neetiitpro.identity;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PasswordHasherTest {
  @Test void hashesAreSaltedAndVerify() {
    String a = PasswordHasher.hash("correct horse", 1000), b = PasswordHasher.hash("correct horse", 1000);
    assertNotEquals(a, b);
    assertTrue(PasswordHasher.verify("correct horse", a));
    assertFalse(PasswordHasher.verify("wrong horse", a));
    assertFalse(PasswordHasher.verify("x", "garbage"));
    assertTrue(a.startsWith("pbkdf2_sha256$1000$"));
  }
  @Test void productionIterationCount() { assertTrue(PasswordHasher.ITERATIONS >= 600_000); }
  @Test void shortPasswordsRejected() { assertThrows(IllegalArgumentException.class, () -> PasswordHasher.hash("short")); }
}
