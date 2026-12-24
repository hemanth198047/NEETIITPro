package app.neetiitpro.platform;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;

/**
 * Optional OCR service (OCR_PROVIDER=http): POST {imageBase64, mime, languages} to OCR_URL, answer {text}. Used for scanned PDF pages
 * (CNT-07) and, for teachers, for the text in a student's doubt photo (DBT-01). Results are machine-read and always labelled so.
 * Tested only against a fake local server.
 */
public final class Ocr {
  private Ocr() {}
  private static volatile String url = null, key = null;
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

  /** OCR_PROVIDER none|http with OCR_URL (https, or http only to this machine) and OCR_API_KEY. Invalid settings stop start-up. */
  public static void configure(String provider, String ocrUrl, String apiKey) {
    String p = provider == null || provider.isBlank() ? "none" : provider.trim();
    if (p.equals("none")) { url = null; Providers.register("ocr", "none", false, "Scanned PDF pages and doubt photos are not read"); return; }
    if (!p.equals("http")) throw new IllegalStateException("OCR_PROVIDER must be none or http");
    if (ocrUrl == null || ocrUrl.isBlank()) throw new IllegalStateException("OCR_URL is required for OCR_PROVIDER=http");
    URI u;
    try { u = URI.create(ocrUrl.trim()); } catch (IllegalArgumentException e) { throw new IllegalStateException("OCR_URL is not a valid URL"); }
    boolean local = u.getHost() != null && (u.getHost().equals("localhost") || u.getHost().equals("127.0.0.1"));
    if (!"https".equals(u.getScheme()) && !("http".equals(u.getScheme()) && local)) throw new IllegalStateException("OCR_URL must use https (http is allowed only to localhost)");
    url = ocrUrl.trim(); key = apiKey == null || apiKey.isBlank() ? null : apiKey.trim();
    Providers.register("ocr", "http", true, "Scanned PDF pages and doubt photos are sent to the configured OCR service; results are machine-read drafts");
  }

  public static boolean enabled() { return url != null; }

  /** The text in the image, or null when no service is configured or it failed (the failure is reported on the provider page). */
  public static String read(byte[] image, String mime) {
    String target = url; if (target == null) return null;
    try {
      ObjectNode req = Json.obj().put("imageBase64", Base64.getEncoder().encodeToString(image)).put("mime", mime);
      req.putArray("languages").add("en").add("hi").add("te");
      var hb = HttpRequest.newBuilder(URI.create(target)).timeout(Duration.ofSeconds(60)).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(Json.write(req)));
      if (key != null) hb.header("Authorization", "Bearer " + key);
      var res = HTTP.send(hb.build(), HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() / 100 != 2) { Providers.failure("ocr", "HTTP " + res.statusCode()); return null; }
      String text = Json.parse(res.body()).path("text").asText(null);
      Providers.success("ocr");
      return text;
    } catch (Exception e) { Providers.failure("ocr", e.getClass().getSimpleName()); return null; }
  }
}
