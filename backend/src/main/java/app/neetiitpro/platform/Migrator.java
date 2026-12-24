package app.neetiitpro.platform;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Statement;
import java.util.HexFormat;

/**
 * Minimal versioned-migration runner (Flyway-compatible file naming). Applies db/migration/V*.sql listed in
 * db/migration/index.txt, records checksums and refuses to run if an applied file was edited.
 */
public final class Migrator {
  private Migrator() {}

  public static int migrate(Db db) {
    return db.tx(c -> {
      try (Statement s = c.createStatement()) {
        s.execute("SELECT pg_advisory_xact_lock(4242)");
        s.execute("CREATE TABLE IF NOT EXISTS schema_migrations (version text PRIMARY KEY, sha256 text NOT NULL, applied_at timestamptz NOT NULL DEFAULT now())");
      }
      String index = resource("db/migration/index.txt");
      int applied = 0;
      for (String line : index.split("\\R")) {
        String file = line.trim();
        if (file.isEmpty() || file.startsWith("#")) continue;
        String sql = resource("db/migration/" + file);
        String sha = sha256(sql);
        var existing = Db.one(c, "SELECT sha256 FROM schema_migrations WHERE version = ?", file);
        if (existing.isPresent()) {
          if (!existing.get().str("sha256").equals(sha))
            throw new IllegalStateException("Migration " + file + " was modified after being applied. Add a new migration instead.");
          continue;
        }
        try (Statement s = c.createStatement()) { s.execute(sql); }
        Db.update(c, "INSERT INTO schema_migrations(version, sha256) VALUES (?,?)", file, sha);
        Log.info("migration.applied", "file", file);
        applied++;
      }
      return applied;
    });
  }

  static String resource(String path) throws Exception {
    try (InputStream in = Migrator.class.getClassLoader().getResourceAsStream(path)) {
      if (in == null) throw new IllegalStateException("Missing resource " + path);
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  public static String sha256(String s) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); }
    catch (Exception e) { throw new IllegalStateException(e); }
  }
}
