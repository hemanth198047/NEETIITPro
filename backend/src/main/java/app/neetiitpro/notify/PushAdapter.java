package app.neetiitpro.notify;

/** Provider seam for push delivery: a development adapter that only logs, and ExpoPushAdapter (Expo forwards to FCM and APNs; tested against a fake server only). */
public interface PushAdapter {
  String name();
  /** True only for an adapter that really hands the message to a push provider. */
  boolean realDelivery();
  void send(String platform, String token, String title, String body) throws Exception;
}
