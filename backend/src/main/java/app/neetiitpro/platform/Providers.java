package app.neetiitpro.platform;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** What each external seam is wired to in this process, for the provider-health page (BIZ-01). Filled at start-up by App. */
public final class Providers {
  private Providers() {}
  public record Info(String kind, String adapter, boolean realDelivery, String note) {}
  private static final Map<String, Info> INFO = new ConcurrentHashMap<>();
  private static final Map<String, String> LAST_ERROR = new ConcurrentHashMap<>();
  public static void register(String kind, String adapter, boolean real, String note) { INFO.put(kind, new Info(kind, adapter, real, note)); }
  /** Adapters report their latest delivery failure (message only, never secrets or recipients). */
  public static void failure(String kind, String message) { LAST_ERROR.put(kind, java.time.Instant.now() + " " + (message == null ? "error" : message.length() > 200 ? message.substring(0, 200) : message)); }
  public static void success(String kind) { LAST_ERROR.remove(kind); }
  public static Map<String, Info> all() { return new TreeMap<>(INFO); }
  public static String lastError(String kind) { return LAST_ERROR.get(kind); }
}
