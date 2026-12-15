package app.neetiitpro.platform;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

public final class Json {
  public static final ObjectMapper M = new ObjectMapper()
      .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
  private Json() {}
  public static ObjectNode obj() { return M.createObjectNode(); }
  public static ArrayNode arr() { return M.createArrayNode(); }
  public static JsonNode parse(String s) {
    try { return s == null ? null : M.readTree(s); } catch (Exception e) { throw new IllegalArgumentException("Invalid JSON", e); }
  }
  public static String write(Object o) {
    try { return M.writeValueAsString(o); } catch (Exception e) { throw new IllegalStateException(e); }
  }
}
