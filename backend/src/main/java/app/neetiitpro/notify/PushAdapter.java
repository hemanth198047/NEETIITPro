package app.neetiitpro.notify;

/** Provider seam for push delivery. Real adapters (Firebase Cloud Messaging, Apple Push Notification service) need credentials and are NOT implemented. */
public interface PushAdapter {
  String name();
  /** True only for an adapter that really hands the message to a push provider. */
  boolean realDelivery();
  void send(String platform, String token, String title, String body) throws Exception;
}
