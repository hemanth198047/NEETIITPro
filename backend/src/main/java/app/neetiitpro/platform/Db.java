package app.neetiitpro.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.*;
import java.util.*;

/** Thin JDBC helper: explicit transactions, parameterised SQL only. */
public final class Db implements AutoCloseable {
  private final HikariDataSource ds;

  public Db(Config c) {
    HikariConfig hc = new HikariConfig();
    hc.setJdbcUrl(c.dbUrl()); hc.setUsername(c.dbUser()); hc.setPassword(c.dbPassword());
    hc.setMaximumPoolSize(10); hc.setPoolName("neetiitpro");
    ds = new HikariDataSource(hc);
  }

  public interface TxFn<T> { T run(Connection c) throws Exception; }

  public <T> T tx(TxFn<T> fn) {
    try (Connection c = ds.getConnection()) {
      c.setAutoCommit(false);
      try { T r = fn.run(c); c.commit(); return r; }
      catch (Throwable e) { c.rollback(); throw e; }
    } catch (ApiException e) { throw e; }
    catch (RuntimeException e) { throw e; }
    catch (Exception e) { throw new RuntimeException(e); }
  }

  /** Connection-pool figures for the metrics endpoint. */
  public int poolActive() { var m = ds.getHikariPoolMXBean(); return m == null ? 0 : m.getActiveConnections(); }
  public int poolIdle() { var m = ds.getHikariPoolMXBean(); return m == null ? 0 : m.getIdleConnections(); }
  public int poolWaiting() { var m = ds.getHikariPoolMXBean(); return m == null ? 0 : m.getThreadsAwaitingConnection(); }

  public boolean ping() {
    try (Connection c = ds.getConnection(); Statement s = c.createStatement()) { return s.execute("SELECT 1"); }
    catch (SQLException e) { return false; }
  }

  @Override public void close() { ds.close(); }

  // ---- static helpers --------------------------------------------------------------------
  public static final class Row extends LinkedHashMap<String, Object> {
    public String str(String k) { Object v = get(k); return v == null ? null : v.toString(); }
    public UUID uuid(String k) { return (UUID) get(k); }
    public Integer integer(String k) { Object v = get(k); return v == null ? null : ((Number) v).intValue(); }
    public boolean bool(String k) { return Boolean.TRUE.equals(get(k)); }
    public java.time.Instant instant(String k) { Object v = get(k); return v == null ? null : ((Timestamp) v).toInstant(); }
    public JsonNode json(String k) { Object v = get(k); return v == null ? null : Json.parse(v.toString()); }
  }

  public static List<Row> query(Connection c, String sql, Object... params) throws SQLException {
    try (PreparedStatement ps = c.prepareStatement(sql)) {
      bind(ps, params);
      try (ResultSet rs = ps.executeQuery()) {
        ResultSetMetaData md = rs.getMetaData();
        List<Row> out = new ArrayList<>();
        while (rs.next()) {
          Row r = new Row();
          for (int i = 1; i <= md.getColumnCount(); i++) r.put(md.getColumnLabel(i), rs.getObject(i));
          out.add(r);
        }
        return out;
      }
    }
  }

  public static Optional<Row> one(Connection c, String sql, Object... params) throws SQLException {
    List<Row> rows = query(c, sql, params);
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  public static int update(Connection c, String sql, Object... params) throws SQLException {
    try (PreparedStatement ps = c.prepareStatement(sql)) { bind(ps, params); return ps.executeUpdate(); }
  }

  private static void bind(PreparedStatement ps, Object... params) throws SQLException {
    for (int i = 0; i < params.length; i++) {
      Object p = params[i];
      if (p instanceof JsonNode j) ps.setString(i + 1, Json.write(j));
      else if (p instanceof java.time.Instant t) ps.setTimestamp(i + 1, Timestamp.from(t));
      else if (p instanceof String[] a) ps.setArray(i + 1, ps.getConnection().createArrayOf("text", a));
      else ps.setObject(i + 1, p);
    }
  }

  public static void audit(Connection c, UUID tenant, UUID actor, String action, String type, String id, JsonNode details) throws SQLException {
    update(c, "INSERT INTO audit_log(tenant_id, actor_id, action, target_type, target_id, details) VALUES (?,?,?,?,?,?::jsonb)",
        tenant, actor, action, type, id, details == null ? Json.obj() : details);
  }
}
