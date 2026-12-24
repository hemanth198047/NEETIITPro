package app.neetiitpro.platform;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * Where lesson videos may be played from. The same list feeds the page's Content-Security-Policy (media-src) and lesson validation,
 * so a lesson can never be published with a video the browser would then refuse to play. Set by MEDIA_ORIGINS
 * (comma-separated https origins, for example "https://videos.example-cdn.in"); empty means only files served by NEETIITPro itself.
 */
public final class MediaPolicy {
  private static volatile List<String> origins = List.of();
  private MediaPolicy() {}

  public static void set(String csv) {
    List<String> out = new ArrayList<>();
    if (csv != null) for (String raw : csv.split(",")) {
      String o = raw.trim(); if (o.isEmpty()) continue;
      URI u; try { u = URI.create(o); } catch (IllegalArgumentException e) { throw new IllegalStateException("MEDIA_ORIGINS: not a valid origin: " + o); }
      if (!"https".equals(u.getScheme()) || u.getHost() == null || (u.getPath() != null && !u.getPath().isEmpty() && !u.getPath().equals("/")) || u.getQuery() != null)
        throw new IllegalStateException("MEDIA_ORIGINS: each entry must be an https origin without a path, like https://videos.example.org: " + o);
      out.add("https://" + u.getHost().toLowerCase(java.util.Locale.ROOT) + (u.getPort() > 0 ? ":" + u.getPort() : ""));
    }
    origins = List.copyOf(out);
  }
  public static List<String> origins() { return origins; }

  /** True when the url is https and its origin is on the list. */
  public static boolean allowed(String url) {
    try {
      URI u = URI.create(url);
      if (!"https".equals(u.getScheme()) || u.getHost() == null) return false;
      return origins.contains("https://" + u.getHost().toLowerCase(java.util.Locale.ROOT) + (u.getPort() > 0 ? ":" + u.getPort() : ""));
    } catch (IllegalArgumentException e) { return false; }
  }

  public static String cspDirective() { return "media-src 'self'" + (origins.isEmpty() ? "" : " " + String.join(" ", origins)); }
}
