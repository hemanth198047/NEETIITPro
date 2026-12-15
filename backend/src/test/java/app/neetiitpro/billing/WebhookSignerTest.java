package app.neetiitpro.billing;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class WebhookSignerTest {
  static final byte[] BODY = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\"}".getBytes(StandardCharsets.UTF_8);
  static final String SECRET = "a-long-shared-secret-123";

  @Test void acceptsACorrectFreshSignature() { long t = 1_800_000_000L; assertTrue(WebhookSigner.verify(SECRET, WebhookSigner.header(SECRET, t, BODY), BODY, t + 10, 300)); }

  @Test void rejectsWrongSecretTamperedBodyAndMissingOrMalformedHeaders() {
    long t = 1_800_000_000L; String h = WebhookSigner.header(SECRET, t, BODY);
    assertFalse(WebhookSigner.verify("another-secret-value-9", h, BODY, t, 300));
    assertFalse(WebhookSigner.verify(SECRET, h, "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"x\":1}".getBytes(StandardCharsets.UTF_8), t, 300));
    assertFalse(WebhookSigner.verify(SECRET, null, BODY, t, 300)); assertFalse(WebhookSigner.verify(SECRET, "", BODY, t, 300)); assertFalse(WebhookSigner.verify(SECRET, "t=abc,v1=00", BODY, t, 300));
    assertFalse(WebhookSigner.verify(SECRET, "v1=" + h.substring(h.indexOf("v1=") + 3), BODY, t, 300), "no timestamp");
    assertFalse(WebhookSigner.verify("", h, BODY, t, 300), "an unconfigured secret never verifies anything");
  }

  @Test void refusesStaleAndFutureTimestampsSoCapturedRequestsCannotBeReplayed() {
    long t = 1_800_000_000L; String h = WebhookSigner.header(SECRET, t, BODY);
    assertTrue(WebhookSigner.verify(SECRET, h, BODY, t + 300, 300)); assertFalse(WebhookSigner.verify(SECRET, h, BODY, t + 301, 300)); assertFalse(WebhookSigner.verify(SECRET, h, BODY, t - 301, 300));
  }

  @Test void changingTheTimestampInTheHeaderBreaksTheSignature() {
    long t = 1_800_000_000L; String h = WebhookSigner.header(SECRET, t, BODY); String forged = h.replace("t=" + t, "t=" + (t + 5));
    assertFalse(WebhookSigner.verify(SECRET, forged, BODY, t + 5, 300));
  }
}
