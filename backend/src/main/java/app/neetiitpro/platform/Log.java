package app.neetiitpro.platform;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Set;

/** Structured JSON-line logging with redaction of secret-bearing keys. */
public final class Log {
  private static final Set<String> REDACT = Set.of("password", "token", "authorization", "cookie", "answer_key");
  private Log() {}
  public static void info(String event, Object... kv) { emit("INFO", event, kv); }
  public static void warn(String event, Object... kv) { emit("WARN", event, kv); }
  public static void error(String event, Object... kv) { emit("ERROR", event, kv); }
  private static void emit(String level, String event, Object... kv) {
    ObjectNode n = Json.obj();
    n.put("ts", Instant.now().toString()); n.put("level", level); n.put("event", event);
    for (int i = 0; i + 1 < kv.length; i += 2) {
      String k = String.valueOf(kv[i]);
      n.put(k, REDACT.contains(k.toLowerCase()) ? "[REDACTED]" : String.valueOf(kv[i + 1]));
    }
    System.out.println(Json.write(n));
  }
}
