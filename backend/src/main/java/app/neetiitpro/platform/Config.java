package app.neetiitpro.platform;

import java.nio.file.Path;
import java.util.Map;

/** All runtime configuration comes from environment variables (see .env.example). */
public record Config(String dbUrl, String dbUser, String dbPassword, int port, String appEnv,
                     Path seedDir, Path webDist, int sessionTtlHours, boolean aiEnabled, boolean seedDemoUsers) {

  public static Config fromEnv() { return from(System.getenv()); }

  public static Config from(Map<String, String> env) {
    String appEnv = env.getOrDefault("APP_ENV", "dev");
    if (!appEnv.equals("dev") && Boolean.parseBoolean(env.getOrDefault("SEED_DEMO_USERS", "false")))
      throw new IllegalStateException("SEED_DEMO_USERS=true is only allowed when APP_ENV=dev (demo accounts share a published password).");
    return new Config(
        env.getOrDefault("DB_URL", "jdbc:postgresql://localhost:5432/neetiitpro"),
        env.getOrDefault("DB_USER", "neetiitpro"),
        req(env, "DB_PASSWORD", appEnv),
        Integer.parseInt(env.getOrDefault("PORT", "8080")),
        appEnv,
        Path.of(env.getOrDefault("SEED_DIR", "../content/seed")),
        Path.of(env.getOrDefault("WEB_DIST", "../frontend/web/dist")),
        Integer.parseInt(env.getOrDefault("SESSION_TTL_HOURS", "12")),
        // AI is OFF unless a provider is explicitly configured (Phase 7). No provider exists yet.
        Boolean.parseBoolean(env.getOrDefault("AI_ENABLED", "false")),
        Boolean.parseBoolean(env.getOrDefault("SEED_DEMO_USERS", appEnv.equals("dev") ? "true" : "false")));
  }

  private static String req(Map<String, String> env, String key, String appEnv) {
    String v = env.get(key);
    if (v == null || v.isBlank()) {
      if (appEnv.equals("dev")) return "neetiitpro_dev_only";
      throw new IllegalStateException("Missing required env var " + key);
    }
    return v;
  }
}
