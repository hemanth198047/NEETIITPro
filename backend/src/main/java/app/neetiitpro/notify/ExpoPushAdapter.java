package app.neetiitpro.notify;

import app.neetiitpro.platform.Json;
import app.neetiitpro.platform.Providers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Expo push service adapter (the mobile app is an Expo app; Expo forwards to FCM and APNs). Sends to "ExponentPushToken[...]" tokens.
 * Optional EXPO_ACCESS_TOKEN. A "DeviceNotRegistered" answer is reported so the caller can remove the token.
 * TESTED ONLY AGAINST A FAKE SERVER (ProvidersIT); FCM/APNs credentials must be set up in the Expo account for real delivery.
 */
public final class ExpoPushAdapter implements PushAdapter {
  public static final class DeviceGone extends Exception { public DeviceGone() { super("DeviceNotRegistered"); } }
  private final String url, token; private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
  public ExpoPushAdapter(String url, String accessToken) { this.url = url; this.token = accessToken; }
  @Override public String name() { return "expo-push"; }
  @Override public boolean realDelivery() { return true; }
  @Override public void send(String platform, String pushToken, String title, String body) throws Exception {
    if (pushToken == null || !pushToken.startsWith("ExponentPushToken[")) throw new IllegalArgumentException("Not an Expo push token");
    ArrayNode msgs = Json.arr(); msgs.addObject().put("to", pushToken).put("title", title).put("body", body).put("sound", "default").put("priority", "default");
    var req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json").header("Accept", "application/json");
    if (token != null && !token.isBlank()) req.header("Authorization", "Bearer " + token);
    HttpResponse<String> r = http.send(req.POST(HttpRequest.BodyPublishers.ofString(Json.write(msgs))).build(), HttpResponse.BodyHandlers.ofString());
    if (r.statusCode() / 100 != 2) { Providers.failure("push", "HTTP " + r.statusCode()); throw new IllegalStateException("Expo push answered HTTP " + r.statusCode()); }
    JsonNode t = Json.parse(r.body()).path("data").path(0);
    if ("error".equals(t.path("status").asText())) {
      if ("DeviceNotRegistered".equals(t.at("/details/error").asText())) throw new DeviceGone();
      Providers.failure("push", t.path("message").asText("error")); throw new IllegalStateException("Expo push error: " + t.path("message").asText());
    }
    Providers.success("push");
  }
}
