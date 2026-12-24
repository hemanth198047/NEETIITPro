package app.neetiitpro.notify;

import app.neetiitpro.platform.Json;
import app.neetiitpro.platform.Log;
import app.neetiitpro.platform.Providers;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * SMS seam [NOT-01]. SMS goes only to people who added a phone number and switched SMS on. Two implementations: a development one
 * that logs and sends nothing, and a generic JSON-over-HTTPS one (POST {to, message, sender, templateId} with a Bearer key) that fits
 * gateways offering such an API. Indian SMS needs DLT registration of the sender and every template: that is the business's task.
 * The HTTP adapter is TESTED ONLY AGAINST A FAKE SERVER (ProvidersIT).
 */
public interface SmsProvider {
  String name(); boolean realDelivery();
  void send(String phoneE164, String message) throws Exception;

  final class Dev implements SmsProvider {
    @Override public String name() { return "dev-sms-log"; }
    @Override public boolean realDelivery() { return false; }
    @Override public void send(String phone, String message) { Log.info("sms.dev_logged", "chars", message.length()); }
  }

  final class HttpJson implements SmsProvider {
    private final String url, key, sender, template; private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    public HttpJson(String url, String key, String sender, String template) {
      if (url == null || !url.startsWith("https://") && !url.startsWith("http://127.0.0.1") && !url.startsWith("http://localhost")) throw new IllegalStateException("SMS_API_URL must be https");
      if (key == null || key.length() < 8) throw new IllegalStateException("SMS_API_KEY is required for SMS_PROVIDER=http");
      this.url = url; this.key = key; this.sender = sender; this.template = template;
    }
    @Override public String name() { return "http-json-sms"; }
    @Override public boolean realDelivery() { return true; }
    @Override public void send(String phone, String message) throws Exception {
      var body = Json.obj().put("to", phone).put("message", message.length() > 300 ? message.substring(0, 297) + "..." : message).put("sender", sender).put("templateId", template);
      HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(Json.write(body))).build(), HttpResponse.BodyHandlers.ofString());
      if (r.statusCode() / 100 != 2) { Providers.failure("sms", "HTTP " + r.statusCode()); throw new IllegalStateException("SMS gateway answered HTTP " + r.statusCode()); }
      Providers.success("sms");
    }
  }
}
