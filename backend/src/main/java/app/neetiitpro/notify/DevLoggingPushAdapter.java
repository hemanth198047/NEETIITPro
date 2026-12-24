package app.neetiitpro.notify;

import app.neetiitpro.platform.Log;

/** Development adapter: writes a log line and delivers nothing. The device token is never logged. */
public final class DevLoggingPushAdapter implements PushAdapter {
  @Override public String name() { return "dev-log"; }
  @Override public boolean realDelivery() { return false; }
  @Override public void send(String platform, String token, String title, String body) { Log.info("push.dev_logged", "platform", platform, "title", title); }
}
