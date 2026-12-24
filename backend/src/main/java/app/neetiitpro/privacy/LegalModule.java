package app.neetiitpro.privacy;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.time.*;
import java.util.UUID;

/**
 * Reviewed legal notices (published by the platform administrator as links with versions), dates of birth (recorded by the
 * institute administrator) and the guardian-consent rule for minors. The texts and the age rule's legal basis come from the
 * owner's legal review; this module only applies them.
 */
@Controller
public final class LegalModule {
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  public static final int ADULT_AGE = 18;
  private final Db db; private final IdentityModule id;
  public LegalModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  /** The current (latest published) version of a notice kind, or null when none has been published yet. */
  public static String currentVersion(Connection c, String kind) throws Exception {
    return Db.one(c, "SELECT version FROM legal_notices WHERE kind = ? ORDER BY published_at DESC, id DESC LIMIT 1", kind).map((r) -> r.str("version")).orElse(null);
  }

  /** Adult only with a recorded date of birth showing 18 or more today (IST). No date of birth counts as a minor: the careful default. */
  public static boolean adult(LocalDate dob) { return dob != null && Period.between(dob, LocalDate.now(IST)).getYears() >= ADULT_AGE; }

  /** True when this student is (or may be) a minor and has no current guardian consent. */
  public static boolean guardianConsentMissing(Connection c, UUID user) throws Exception {
    var u = Db.one(c, "SELECT date_of_birth FROM users WHERE id = ?", user).orElseThrow();
    if (adult(u.get("date_of_birth") == null ? null : ((java.sql.Date) u.get("date_of_birth")).toLocalDate())) return false;
    var last = Db.one(c, "SELECT granted, version FROM consents WHERE user_id = ? AND kind = 'GUARDIAN' ORDER BY at DESC, id DESC LIMIT 1", user);
    if (last.isEmpty() || !last.get().bool("granted")) return true;
    String cur = currentVersion(c, "GUARDIAN");
    return cur != null && !cur.equals(last.get().str("version")); // a newer guardian notice needs fresh consent
  }

  @GetMapping("/api/v1/legal/notices")
  public Object current(Http.Ctx ctx) {
    return db.tx(c -> {
      ObjectNode out = Json.obj(); var n = out.putObject("notices");
      for (String k : new String[] {"TERMS", "PRIVACY", "GUARDIAN"}) {
        var r = Db.one(c, "SELECT version, url, summary, published_at FROM legal_notices WHERE kind = ? ORDER BY published_at DESC, id DESC LIMIT 1", k);
        if (r.isPresent()) n.putObject(k).put("version", r.get().str("version")).put("url", r.get().str("url")).put("summary", r.get().str("summary")).put("publishedAt", r.get().instant("published_at").toString());
        else n.putNull(k);
      }
      return out.put("note", "Notices are written and reviewed by the business's legal advisers. Until one is published here, the app uses a draft placeholder version.");
    });
  }

  @PostMapping("/api/v1/admin/legal-notices")
  public Object publish(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.PLATFORM_ADMIN); JsonNode b = ctx.body();
    String kind = b.path("kind").asText(""), version = b.path("version").asText("").trim(), url = b.path("url").asText("").trim(), summary = b.path("summary").asText("").trim();
    if (!kind.matches("TERMS|PRIVACY|GUARDIAN")) throw ApiException.badRequest("kind must be TERMS, PRIVACY or GUARDIAN");
    if (!version.matches("[A-Za-z0-9._-]{1,40}")) throw ApiException.badRequest("version: 1-40 letters, digits, . _ -");
    if (!url.startsWith("https://")) throw ApiException.badRequest("url must be the https address of the published text");
    if (summary.length() < 10 || summary.length() > 1000) throw ApiException.badRequest("summary needs 10-1000 characters");
    if (!b.path("legallyReviewed").asBoolean(false)) throw new ApiException(400, "REVIEW_REQUIRED", "Confirm that this text has been reviewed by a legal adviser");
    return db.tx(c -> {
      if (Db.one(c, "SELECT 1 FROM legal_notices WHERE kind = ? AND version = ?", kind, version).isPresent()) throw ApiException.conflict("VERSION_EXISTS", "That version was already published; versions are never reused");
      Db.update(c, "INSERT INTO legal_notices(kind, version, url, summary, published_by) VALUES (?,?,?,?,?)", kind, version, url, summary, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "legal.notice_published", "LEGAL_NOTICE", kind + ":" + version, Json.obj().put("url", url));
      ctx.status(201); return Json.obj().put("kind", kind).put("version", version);
    });
  }

  /** Institute admin records (or clears) a student's date of birth. Only used to decide whether guardian consent is needed. */
  @PutMapping("/api/v1/admin/users/{uid}/date-of-birth")
  public Object setBirthDate(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(Role.INSTITUTE_ADMIN); UUID uid = IdentityModule.parseUuid(ctx.param("uid")); JsonNode b = ctx.body();
    LocalDate dob = null;
    if (b.hasNonNull("dateOfBirth") && !b.get("dateOfBirth").asText().isBlank()) {
      try { dob = LocalDate.parse(b.get("dateOfBirth").asText()); } catch (DateTimeException e) { throw ApiException.badRequest("dateOfBirth must be YYYY-MM-DD"); }
      if (dob.isAfter(LocalDate.now(IST).minusYears(8)) || dob.isBefore(LocalDate.of(1940, 1, 1))) throw ApiException.badRequest("That date of birth is not plausible for a student");
    }
    final LocalDate d = dob;
    return db.tx(c -> {
      var u = Db.one(c, "SELECT u.id FROM users u JOIN user_roles r ON r.user_id = u.id AND r.role = 'STUDENT' WHERE u.id = ? AND u.tenant_id = ?", uid, p.tenantId()).orElseThrow(() -> ApiException.notFound("Student"));
      Db.update(c, "UPDATE users SET date_of_birth = ? WHERE id = ?", d == null ? null : java.sql.Date.valueOf(d), uid);
      Db.audit(c, p.tenantId(), p.userId(), "user.date_of_birth_set", "USER", uid.toString(), Json.obj().put("recorded", d != null)); // the date itself is not copied into the audit log
      return Json.obj().put("userId", uid.toString()).put("dateOfBirthRecorded", d != null).put("adult", adult(d));
    });
  }

  @GetMapping("/api/v1/me/guardian-status")
  public Object status(Http.Ctx ctx) {
    Principal p = id.require(ctx);
    return db.tx(c -> {
      var u = Db.one(c, "SELECT date_of_birth FROM users WHERE id = ?", p.userId()).orElseThrow();
      LocalDate dob = u.get("date_of_birth") == null ? null : ((java.sql.Date) u.get("date_of_birth")).toLocalDate();
      return Json.obj().put("policyOn", app.neetiitpro.security.SecurityPolicy.guardianConsentForMinors).put("dateOfBirthRecorded", dob != null).put("adult", adult(dob))
          .put("consentNeeded", p.has(Role.STUDENT) && guardianConsentMissing(c, p.userId())).put("blocked", p.guardianConsentRequired()).put("currentGuardianVersion", currentVersion(c, "GUARDIAN"));
    });
  }
}
