package app.neetiitpro.tools;

import app.neetiitpro.admin.AdminModule;
import app.neetiitpro.identity.PasswordHasher;
import app.neetiitpro.platform.Config;
import app.neetiitpro.platform.Db;
import app.neetiitpro.platform.Migrator;
import app.neetiitpro.seed.SeedLoader;
import java.util.*;

/**
 * One-time set-up on a fresh production database, where no accounts exist (demo users are never seeded there).
 * Creates an institute with its first administrator, or the platform administrator, and prints a temporary password once.
 * The person must change it at first sign-in and, with MFA_REQUIRED_FOR_PRIVILEGED on, set up two-step sign-in before anything else.
 *
 *   java -cp "classes:lib/*" app.neetiitpro.tools.CreateAdmin institute <slug> "<institute name>" <admin email> "<admin name>"
 *   java -cp "classes:lib/*" app.neetiitpro.tools.CreateAdmin platform <email> "<name>"
 * Reads DB_URL, DB_USER, DB_PASSWORD (and APP_ENV) from the environment, like the server.
 */
public final class CreateAdmin {
  private CreateAdmin() {}
  public record Result(UUID tenantId, UUID userId, String email, String temporaryPassword) {}

  public static void main(String[] a) throws Exception {
    Config cfg = Config.fromEnv();
    try (Db db = new Db(cfg)) {
      Migrator.migrate(db);
      Result r;
      if (a.length == 5 && a[0].equals("institute")) r = institute(db, a[1], a[2], a[3], a[4]);
      else if (a.length == 3 && a[0].equals("platform")) r = platform(db, a[1], a[2]);
      else { System.err.println("Usage:\n  CreateAdmin institute <slug> \"<institute name>\" <admin email> \"<admin name>\"\n  CreateAdmin platform <email> \"<name>\""); System.exit(2); return; }
      System.out.println("Created " + r.email() + " (institute " + r.tenantId() + ").");
      System.out.println("Temporary password (shown only now; give it to the person privately): " + r.temporaryPassword());
      System.out.println("They must change it at first sign-in, then set up two-step sign-in.");
    } catch (IllegalArgumentException e) { System.err.println("Not created: " + e.getMessage()); System.exit(1); }
  }

  static String email(String e) {
    String x = e == null ? "" : e.trim().toLowerCase();
    if (!x.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") || x.length() > 200) throw new IllegalArgumentException("not a valid email address: " + e);
    return x;
  }
  static String name(String n) {
    String x = n == null ? "" : n.trim();
    if (x.length() < 2 || x.length() > 120) throw new IllegalArgumentException("a name needs 2-120 characters");
    return x;
  }

  public static Result institute(Db db, String slug, String instituteName, String adminEmail, String adminName) {
    String s = slug == null ? "" : slug.trim().toLowerCase(), mail = email(adminEmail), who = name(adminName), inst = name(instituteName);
    if (!s.matches("[a-z0-9][a-z0-9-]{1,40}")) throw new IllegalArgumentException("slug must be 2-41 lowercase letters, digits or -");
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM tenants WHERE slug = ?", s).isPresent()) throw new IllegalArgumentException("an institute with slug " + s + " already exists");
      UUID tid = UUID.randomUUID();
      Db.update(c, "INSERT INTO tenants(id, slug, name, demo_content_enabled) VALUES (?,?,?,false)", tid, s, inst);
      return user(c, tid, mail, who, "INSTITUTE_ADMIN");
    });
  }

  public static Result platform(Db db, String adminEmail, String adminName) {
    String mail = email(adminEmail), who = name(adminName);
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM tenants WHERE id = ?", SeedLoader.PLATFORM_TENANT).isEmpty())
        Db.update(c, "INSERT INTO tenants(id, slug, name, demo_content_enabled) VALUES (?, 'neetiitpro-platform', 'NEETIITPro Platform Content Team', false)", SeedLoader.PLATFORM_TENANT);
      return user(c, SeedLoader.PLATFORM_TENANT, mail, who, "PLATFORM_ADMIN");
    });
  }

  private static Result user(java.sql.Connection c, UUID tenant, String mail, String who, String role) throws Exception {
    if (Db.one(c, "SELECT 1 FROM users WHERE lower(email) = ?", mail).isPresent()) throw new IllegalArgumentException("an account with " + mail + " already exists");
    UUID uid = UUID.randomUUID(); String temp = AdminModule.temporaryPassword();
    Db.update(c, "INSERT INTO users(id, tenant_id, email, display_name, password_hash, status, must_change_password) VALUES (?,?,?,?,?,'ACTIVE',true)", uid, tenant, mail, who, PasswordHasher.hash(temp));
    Db.update(c, "INSERT INTO user_roles(user_id, role) VALUES (?,?)", uid, role);
    Db.audit(c, tenant, null, "bootstrap.admin_created", "USER", uid.toString(), app.neetiitpro.platform.Json.obj().put("role", role));
    return new Result(tenant, uid, mail, temp);
  }
}
