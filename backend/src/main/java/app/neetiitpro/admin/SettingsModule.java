package app.neetiitpro.admin;

import app.neetiitpro.ai.AiCatalog;
import app.neetiitpro.ai.AiModule;
import app.neetiitpro.ai.AiProvider;
import app.neetiitpro.ai.HttpChatProvider;
import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

/**
 * The platform admin's Settings page (update 11): every setting from the env files that is safe to change while running, with
 * AI services (free and paid) as cards. Values are validated, secrets are sealed and never sent back, and every change is audited
 * (names only for secrets). AI changes apply at once; others at the next start.
 */
@Controller
public final class SettingsModule {
  private final Db db; private final IdentityModule id; private final AiModule ai; private final Map<String, String> fileEnv;
  /** Settings saved since this server started that apply only after a restart. */
  private static final Set<String> PENDING = Collections.synchronizedSet(new TreeSet<>());

  public SettingsModule(Db db, IdentityModule id, AiModule ai, Map<String, String> fileEnv) { this.db = db; this.id = id; this.ai = ai; this.fileEnv = fileEnv; }

  private Principal admin(Http.Ctx ctx) { return id.require(ctx).require(Role.PLATFORM_ADMIN); }
  private Map<String, String> effective() { return Settings.merge(fileEnv, Settings.stored(db, fileEnv)); }

  @GetMapping("/api/v1/admin/settings")
  public Object list(Http.Ctx ctx) {
    admin(ctx);
    Map<String, String> stored = Settings.stored(db, fileEnv);
    ObjectNode out = Json.obj();
    out.putArray("groups").addAll(Settings.GROUPS.stream().map(com.fasterxml.jackson.databind.node.TextNode::valueOf).toList());
    ArrayNode arr = out.putArray("settings");
    for (Settings.Def d : Settings.DEFS) {
      ObjectNode n = arr.addObject().put("key", d.key()).put("group", d.group()).put("type", d.type().name()).put("label", d.label()).put("help", d.help()).put("live", d.live());
      if (!d.options().isEmpty()) n.putArray("options").addAll(d.options().stream().map(com.fasterxml.jackson.databind.node.TextNode::valueOf).toList());
      if (d.type() == Settings.Type.INT) n.put("min", d.min()).put("max", d.max());
      String fromPage = stored.get(d.key()), fromFile = fileEnv.get(d.key());
      String v = fromPage != null ? fromPage : fromFile;
      n.put("source", fromPage != null ? "page" : fromFile != null && !fromFile.isBlank() ? "file" : "default");
      if (d.type() == Settings.Type.SECRET) n.put("isSet", v != null && !v.isBlank()); // secrets are never sent back
      else n.put("value", v == null ? "" : v);
    }
    ArrayNode fo = out.putArray("fileOnly");
    for (String k : Settings.FILE_ONLY) { String v = fileEnv.get(k); ObjectNode n = fo.addObject().put("key", k).put("isSet", v != null && !v.isBlank());
      if (k.equals("APP_ENV") || k.equals("PORT") || k.equals("SITE_ADDRESS")) n.put("value", v == null ? "" : v); }
    ObjectNode a = out.putObject("ai"); a.set("status", ai.status());
    ArrayNode ps = a.putArray("providers");
    Map<String, String> eff = Settings.merge(fileEnv, stored);
    for (AiCatalog.Provider p : AiCatalog.ALL) {
      String key = eff.get("AI_KEY_" + p.id().toUpperCase());
      ps.addObject().put("id", p.id()).put("label", p.label()).put("free", p.free()).put("keyUrl", p.keyUrl()).put("note", p.note())
          .put("keySet", (key != null && !key.isBlank()) || (p.id().equals(eff.getOrDefault("AI_PROVIDER", "")) && !eff.getOrDefault("AI_API_KEY", "").isBlank()));
    }
    out.put("startupProblem", Settings.startupProblem);
    out.putArray("restartNeeded").addAll(PENDING.stream().map(com.fasterxml.jackson.databind.node.TextNode::valueOf).toList());
    return out;
  }

  @PutMapping("/api/v1/admin/settings")
  public Object save(Http.Ctx ctx) throws Exception {
    Principal p = admin(ctx);
    JsonNode values = ctx.body().path("values");
    if (!values.isObject() || values.size() == 0) throw ApiException.badRequest("Nothing to save");
    if (values.size() > 80) throw ApiException.badRequest("Too many settings at once");
    Map<String, String> changes = new LinkedHashMap<>();
    for (var it = values.fields(); it.hasNext(); ) {
      var e = it.next();
      if (Settings.FILE_ONLY.contains(e.getKey())) throw ApiException.badRequest(e.getKey() + " can be changed only in the settings file");
      Settings.Def d = Settings.def(e.getKey()).orElseThrow(() -> ApiException.badRequest("Unknown setting " + e.getKey()));
      changes.put(d.key(), e.getValue().isNull() ? null : Settings.clean(d, e.getValue().asText()));
    }
    if ("extractive".equals(changes.get("AI_PROVIDER")) && !"dev".equals(fileEnv.getOrDefault("APP_ENV", "dev")))
      throw ApiException.badRequest("The built-in test helper is for development only");
    // check the whole resulting set the way the server checks it at start-up
    Map<String, String> next = new HashMap<>(Settings.stored(db, fileEnv));
    changes.forEach((k, v) -> { if (v == null) next.remove(k); else next.put(k, v); });
    String problem = Settings.validate(Settings.merge(fileEnv, next));
    if (problem != null) throw new ApiException(400, "SETTINGS_INVALID", problem + " Nothing was saved.");
    db.tx(c -> {
      ObjectNode audit = Json.obj();
      for (var e : changes.entrySet()) {
        Settings.save(c, fileEnv, e.getKey(), e.getValue(), p.userId());
        boolean secret = Settings.def(e.getKey()).orElseThrow().type() == Settings.Type.SECRET;
        audit.put(e.getKey(), e.getValue() == null ? "(back to the settings file)" : secret ? "(secret changed)" : e.getValue());
      }
      Db.audit(c, p.tenantId(), p.userId(), "platform.settings", "PLATFORM", "settings", audit);
      return null;
    });
    Map<String, String> eff = effective();
    boolean aiChanged = false;
    for (String k : changes.keySet()) { if (Settings.def(k).orElseThrow().live()) aiChanged = true; else PENDING.add(k); }
    if (aiChanged) ai.reconfigure(eff);
    return Json.obj().put("ok", true).<ObjectNode>set("ai", ai.status())
        .set("restartNeeded", Json.arr().addAll(PENDING.stream().map(com.fasterxml.jackson.databind.node.TextNode::valueOf).toList()));
  }

  private String keyFor(String provider, JsonNode b) {
    String given = b.path("apiKey").asText("").trim();
    if (!given.isEmpty()) return given;
    Map<String, String> eff = effective();
    String own = eff.get("AI_KEY_" + provider.toUpperCase());
    return own != null && !own.isBlank() ? own.trim() : eff.getOrDefault("AI_API_KEY", "").trim();
  }
  private String baseFor(JsonNode b) { String g = b.path("baseUrl").asText("").trim(); return g.isEmpty() ? effective().getOrDefault("AI_BASE_URL", "") : g; }
  private static String provider(JsonNode b) {
    String p = b.path("provider").asText("");
    if (AiCatalog.get(p).isEmpty()) throw ApiException.badRequest("Choose one of the listed AI services");
    return p;
  }

  @PostMapping("/api/v1/admin/settings/ai/models")
  public Object models(Http.Ctx ctx) throws Exception {
    admin(ctx); JsonNode b = ctx.body(); String prov = provider(b);
    if (!b.path("baseUrl").asText("").isBlank()) Settings.clean(Settings.def("AI_BASE_URL").orElseThrow(), b.path("baseUrl").asText());
    List<AiCatalog.Model> list;
    try { list = AiCatalog.listModels(prov, keyFor(prov, b), baseFor(b)); }
    catch (IllegalArgumentException e) { throw ApiException.badRequest(e.getMessage()); }
    catch (Exception e) { throw new ApiException(502, "AI_SERVICE_ERROR", "Could not read the model list: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())); }
    ObjectNode out = Json.obj(); ArrayNode arr = out.putArray("models");
    for (AiCatalog.Model m : list) { ObjectNode n = arr.addObject().put("id", m.id()).put("name", m.name()).put("free", m.free()).put("vision", m.vision()); if (m.context() != null) n.put("context", m.context()); }
    AiCatalog.pickDefault(prov, list).ifPresent((d) -> out.put("defaultModel", d));
    out.put("freeCount", list.stream().filter(AiCatalog.Model::free).count());
    return out;
  }

  @PostMapping("/api/v1/admin/settings/ai/test")
  public Object test(Http.Ctx ctx) throws Exception {
    admin(ctx); JsonNode b = ctx.body(); String prov = provider(b);
    String model = b.path("model").asText("").trim(); if (model.isEmpty() || model.length() > 200) throw ApiException.badRequest("Choose a model first");
    String key = keyFor(prov, b); if (key.isEmpty()) throw ApiException.badRequest("Enter the key first");
    String url = AiCatalog.chatUrl(prov, baseFor(b)); if (url.isBlank()) throw ApiException.badRequest("Give the service's base address first");
    var p = new HttpChatProvider(url, key, model, Duration.ofSeconds(30), false, prov);
    long t0 = System.nanoTime();
    try {
      var r = p.complete(new AiProvider.Request("SETTINGS_TEST", "This is a connection test. Reply with the single word: ready", List.of(), "Are you there?", true, 0, 20));
      String text = r.text() == null ? "" : r.text().strip();
      return Json.obj().put("ok", true).put("ms", (System.nanoTime() - t0) / 1_000_000).put("reply", text.length() > 200 ? text.substring(0, 200) : text);
    } catch (Exception e) {
      return Json.obj().put("ok", false).put("ms", (System.nanoTime() - t0) / 1_000_000).put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }
  }
}
