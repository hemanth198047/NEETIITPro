package app.neetiitpro.platform;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class MediaPolicyTest {
  @AfterEach void reset() { MediaPolicy.set(""); }

  @Test void onlyListedHttpsOriginsAreAllowed() {
    MediaPolicy.set(" https://Videos.Example.org , https://cdn.example.in:8443 ");
    assertEquals("media-src 'self' https://videos.example.org https://cdn.example.in:8443", MediaPolicy.cspDirective());
    assertTrue(MediaPolicy.allowed("https://videos.example.org/a/b.mp4"));
    assertTrue(MediaPolicy.allowed("https://cdn.example.in:8443/x.mp4"));
    assertFalse(MediaPolicy.allowed("https://cdn.example.in/x.mp4"), "the port is part of the origin");
    assertFalse(MediaPolicy.allowed("http://videos.example.org/a.mp4"));
    assertFalse(MediaPolicy.allowed("https://videos.example.org.evil.test/a.mp4"));
    assertFalse(MediaPolicy.allowed("not a url"));
  }
  @Test void badSettingsStopStartUp() {
    assertThrows(IllegalStateException.class, () -> MediaPolicy.set("http://videos.example.org"));
    assertThrows(IllegalStateException.class, () -> MediaPolicy.set("https://videos.example.org/path"));
    MediaPolicy.set("");
    assertEquals("media-src 'self'", MediaPolicy.cspDirective());
  }
}
