import java.sql.*;
import java.util.regex.*;

/**
 * Checks or provisions the PostgreSQL role and databases NEETIITPro needs. Needs no psql: it talks to PostgreSQL through the bundled JDBC driver.
 *   java -cp backend/libs/postgresql-*.jar scripts/DbSetup.java check|provision|reset <jdbc-url>
 * reset (development only; the launcher asks first): drops and recreates the public schema as the application's own role.
 * Credentials come from environment variables so they never appear in process lists:
 *   SETUP_APP_USER, SETUP_APP_PASSWORD (the application's role), SETUP_ADMIN_USER, SETUP_ADMIN_PASSWORD (a PostgreSQL administrator, provision only).
 * Exit codes: 0 ok, 2 PostgreSQL not reachable, 3 application role or database missing / wrong password, 4 unsupported URL, 5 other error, 6 administrator login failed.
 */
public class DbSetup {
  static final Pattern IDENT = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,62}$");

  public static void main(String[] a) throws Exception {
    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC")); // Windows reports "Asia/Calcutta", which PostgreSQL 16 images reject
    if (a.length < 2) { System.err.println("usage: DbSetup check|provision|reset <jdbc-url>"); System.exit(4); }
    String mode = a[0], url = a[1];
    Matcher m = Pattern.compile("^jdbc:postgresql://([^:/]+)(?::(\\d+))?/([A-Za-z0-9_]+)$").matcher(url);
    if (!m.matches()) { System.err.println("Unsupported DB_URL (expected jdbc:postgresql://host:port/database): " + url); System.exit(4); }
    String host = m.group(1), port = m.group(2) == null ? "5432" : m.group(2), db = m.group(3);
    String user = System.getenv("SETUP_APP_USER"), pw = System.getenv("SETUP_APP_PASSWORD");
    if (user == null || pw == null || !IDENT.matcher(user).matches() || !IDENT.matcher(db).matches()) { System.err.println("Database and user names may contain only letters, digits and underscores"); System.exit(4); }

    if (mode.equals("check")) {
      try (Connection c = open(url, user, pw)) { System.out.println("OK: connected to " + db + " as " + user); return; }
      catch (SQLException e) { System.exit(classify(e)); }
    }

    if (mode.equals("reset")) {
      if (!db.equals("neetiitpro") && !db.equals("neetiitpro_test")) { System.err.println("Refusing to reset database " + db); System.exit(4); }
      try (Connection c = open(url, user, pw); Statement s = c.createStatement()) {
        s.execute("DROP SCHEMA public CASCADE"); s.execute("CREATE SCHEMA public");
        System.out.println("Emptied database " + db); return;
      } catch (SQLException e) { System.exit(classify(e)); }
    }

    String admin = System.getenv("SETUP_ADMIN_USER"), adminPw = System.getenv("SETUP_ADMIN_PASSWORD");
    if (admin == null || adminPw == null) { System.err.println("Administrator credentials are required to provision"); System.exit(6); }
    try (Connection c = open("jdbc:postgresql://" + host + ":" + port + "/postgres", admin, adminPw); Statement s = c.createStatement()) {
      boolean role = exists(c, "SELECT 1 FROM pg_roles WHERE rolname = ?", user);
      String quotedPw = "'" + pw.replace("'", "''") + "'";
      s.execute((role ? "ALTER ROLE \"" + user + "\" WITH LOGIN CREATEDB PASSWORD " : "CREATE ROLE \"" + user + "\" LOGIN CREATEDB PASSWORD ") + quotedPw);
      System.out.println(role ? "Role " + user + " updated" : "Role " + user + " created");
      for (String name : db.endsWith("_test") ? new String[]{db} : new String[]{db, db + "_test"}) {
        if (!exists(c, "SELECT 1 FROM pg_database WHERE datname = ?", name)) { s.execute("CREATE DATABASE \"" + name + "\" OWNER \"" + user + "\""); System.out.println("Database " + name + " created"); }
        else System.out.println("Database " + name + " already exists");
      }
      System.out.println("PROVISIONED");
    } catch (SQLException e) {
      String st = e.getSQLState() == null ? "" : e.getSQLState();
      System.err.println("Could not provision: " + e.getMessage());
      System.exit(st.startsWith("28") ? 6 : classify(e));
    }
  }

  /** Connects with timeouts, so a program on the port that is not PostgreSQL cannot make the launcher wait forever. */
  static Connection open(String url, String user, String pw) throws SQLException {
    java.util.Properties p = new java.util.Properties();
    p.setProperty("user", user); p.setProperty("password", pw);
    p.setProperty("connectTimeout", "5"); p.setProperty("loginTimeout", "10"); p.setProperty("socketTimeout", "20");
    return DriverManager.getConnection(url, p);
  }

  static boolean exists(Connection c, String sql, String arg) throws SQLException {
    try (PreparedStatement p = c.prepareStatement(sql)) { p.setString(1, arg); try (ResultSet r = p.executeQuery()) { return r.next(); } }
  }

  /** Maps a connection failure to an exit code the launcher understands. */
  static int classify(SQLException e) {
    String st = e.getSQLState() == null ? "" : e.getSQLState();
    if (st.equals("08001") || st.equals("08006") || st.equals("57P03") || String.valueOf(e.getMessage()).contains("Connection refused")) { System.err.println("PostgreSQL is not reachable: " + e.getMessage()); return 2; }
    if (st.equals("28P01") || st.equals("28000") || st.equals("3D000")) { System.err.println("Role or database missing, or wrong password: " + e.getMessage()); return 3; }
    System.err.println("Database error: " + e.getMessage()); return 5;
  }
}
