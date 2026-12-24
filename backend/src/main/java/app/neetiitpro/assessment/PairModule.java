package app.neetiitpro.assessment;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

import app.neetiitpro.identity.IdentityModule;
import app.neetiitpro.identity.Principal;
import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;

/**
 * ASM-07: JEE Advanced paired papers. Two tests form one exam: paper 2 can be started only after paper 1 has been submitted,
 * and the combined result (total and per subject) appears only when both papers are final and their solutions released.
 * Raw marks only; no rank, percentile or qualifying cut-off is estimated.
 */
@Controller
public final class PairModule {
  private static final Role[] STAFF = {Role.TEACHER, Role.INSTITUTE_ADMIN};
  private final Db db;
  private final IdentityModule id;

  public PairModule(Db db, IdentityModule id) { this.db = db; this.id = id; }


  /** The pair (of this institute, or a platform pair) that a test belongs to, if any. */
  static Optional<Db.Row> pairOf(Connection c, UUID tenant, String testId) throws Exception {
    return Db.one(c, "SELECT * FROM test_pairs WHERE (tenant_id IS NULL OR tenant_id = ?) AND (paper1_test_id = ? OR paper2_test_id = ?) ORDER BY tenant_id NULLS LAST LIMIT 1", tenant, testId, testId);
  }

  static void checkOrder(Connection c, Principal p, String testId) throws Exception {
    var pair = pairOf(c, p.tenantId(), testId);
    if (pair.isEmpty() || !pair.get().str("paper2_test_id").equals(testId)) return;
    if (Db.one(c, "SELECT 1 FROM test_attempts WHERE user_id = ? AND test_id = ? AND status <> 'IN_PROGRESS'", p.userId(), pair.get().str("paper1_test_id")).isEmpty())
      throw ApiException.conflict("PAPER1_FIRST", "This is Paper 2 of \"" + pair.get().str("title") + "\". Submit Paper 1 first, as in the real exam.");
  }

  /** Adds {@code pair: {id, title, paper}} to an attempt view when its test is part of a pair. */
  static void describe(Connection c, String testId, Principal p, ObjectNode n) throws Exception {
    var pair = pairOf(c, p.tenantId(), testId);
    pair.ifPresent(r -> n.putObject("pair").put("id", r.str("id")).put("title", r.str("title")).put("paper", r.str("paper1_test_id").equals(testId) ? 1 : 2));
  }

  @PostMapping("/api/v1/teacher/test-pairs")
  public Object create(Http.Ctx ctx) throws Exception {
    Principal p = id.require(ctx).require(STAFF);
    JsonNode b = ctx.body();
    String title = b.path("title").asText("").trim(), t1 = b.path("paper1TestId").asText(""), t2 = b.path("paper2TestId").asText("");
    if (title.length() < 3 || title.length() > 120) throw ApiException.badRequest("title must be 3-120 characters");
    if (t1.equals(t2)) throw ApiException.badRequest("Paper 1 and Paper 2 must be different tests");
    return db.tx(c -> {
      for (String t : List.of(t1, t2)) {
        if (Db.one(c, "SELECT 1 FROM tests WHERE id = ? AND (tenant_id IS NULL OR tenant_id = ?) AND (NOT demo OR ?)", t, p.tenantId(), p.demoContentEnabled()).isEmpty()) throw ApiException.notFound("Test " + t);
        if (Db.one(c, "SELECT 1 FROM test_pairs WHERE tenant_id = ? AND (paper1_test_id = ? OR paper2_test_id = ?)", p.tenantId(), t, t).isPresent()) throw ApiException.conflict("ALREADY_PAIRED", "Test " + t + " is already part of a pair");
      }
      String pid = "tp-" + UUID.randomUUID().toString().substring(0, 8);
      Db.update(c, "INSERT INTO test_pairs(id, tenant_id, title, paper1_test_id, paper2_test_id, created_by) VALUES (?,?,?,?,?,?)", pid, p.tenantId(), title, t1, t2, p.userId());
      Db.audit(c, p.tenantId(), p.userId(), "test_pair.create", "TEST", t1, Json.obj().put("pair", pid).put("paper2", t2));
      ctx.status(201);
      return Json.obj().put("id", pid).put("title", title).put("paper1TestId", t1).put("paper2TestId", t2)
          .put("note", "Assign both papers to the same students, usually on the same day. Paper 2 opens for a student only after they submit Paper 1.");
    });
  }

  @GetMapping("/api/v1/teacher/test-pairs")
  public Object list(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STAFF);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, "SELECT tp.*, a.title AS t1, b.title AS t2 FROM test_pairs tp JOIN tests a ON a.id = tp.paper1_test_id JOIN tests b ON b.id = tp.paper2_test_id WHERE tp.tenant_id = ? ORDER BY tp.created_at DESC", p.tenantId()))
        arr.addObject().put("id", r.str("id")).put("title", r.str("title")).put("paper1TestId", r.str("paper1_test_id")).put("paper1Title", r.str("t1")).put("paper2TestId", r.str("paper2_test_id")).put("paper2Title", r.str("t2"));
      ObjectNode out = Json.obj(); out.set("pairs", arr); return out;
    });
  }

  @DeleteMapping("/api/v1/teacher/test-pairs/{pid}")
  public Object delete(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STAFF);
    return db.tx(c -> {
      int n = Db.update(c, "DELETE FROM test_pairs WHERE id = ? AND tenant_id = ?", ctx.param("pid"), p.tenantId());
      if (n == 0) throw ApiException.notFound("Pair");
      Db.audit(c, p.tenantId(), p.userId(), "test_pair.delete", "TEST", ctx.param("pid"), Json.obj());
      return Json.obj().put("deleted", true);
    });
  }

  /** Combined raw marks of one student's latest final attempt of each paper; null when either is missing or still withheld. */
  static ObjectNode combined(Connection c, Db.Row pair, UUID student) throws Exception {
    ObjectNode n = Json.obj(); ObjectNode bySubject = Json.obj();
    BigDecimal total = BigDecimal.ZERO, max = BigDecimal.ZERO; boolean complete = true, released = true;
    ArrayNode papers = n.putArray("papers");
    for (String col : List.of("paper1_test_id", "paper2_test_id")) {
      var a = Db.one(c, "SELECT * FROM test_attempts WHERE user_id = ? AND test_id = ? AND status <> 'IN_PROGRESS' ORDER BY submitted_at DESC LIMIT 1", student, pair.str(col));
      ObjectNode pn = papers.addObject().put("paper", col.startsWith("paper1") ? 1 : 2).put("testId", pair.str(col));
      if (a.isEmpty()) { complete = false; pn.put("status", "NOT_SUBMITTED"); continue; }
      boolean rel = AssessmentModule.releaseInfo(c, a.get()).released(); released &= rel;
      pn.put("status", a.get().str("status")).put("attemptId", a.get().str("id")).put("score", a.get().str("score")).put("maxScore", a.get().str("max_score"));
      total = total.add(new BigDecimal(a.get().str("score"))); max = max.add(new BigDecimal(a.get().str("max_score")));
      a.get().json("result").path("bySubject").fields().forEachRemaining(e -> {
        ObjectNode s = bySubject.has(e.getKey()) ? (ObjectNode) bySubject.get(e.getKey()) : bySubject.putObject(e.getKey()).put("score", "0").put("max", "0");
        s.put("score", new BigDecimal(s.get("score").asText()).add(new BigDecimal(e.getValue().path("score").asText("0"))).toPlainString());
        s.put("max", new BigDecimal(s.get("max").asText()).add(new BigDecimal(e.getValue().path("max").asText("0"))).toPlainString());
      });
    }
    n.put("complete", complete);
    if (complete) { n.put("total", total.toPlainString()).put("maxTotal", max.toPlainString()); n.set("bySubject", bySubject); n.put("solutionsReleased", released); }
    n.put("note", complete ? "Combined raw marks of Paper 1 and Paper 2 under the schemes shown on each paper. Not an official score, rank or qualifying decision."
        : "The combined result appears when both papers have been submitted.");
    return n;
  }

  @GetMapping("/api/v1/me/test-pairs")
  public Object mine(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(Role.STUDENT);
    return db.tx(c -> {
      ArrayNode arr = Json.arr();
      for (var r : Db.query(c, """
          SELECT tp.*, a.title AS t1, b.title AS t2 FROM test_pairs tp JOIN tests a ON a.id = tp.paper1_test_id JOIN tests b ON b.id = tp.paper2_test_id
          WHERE (tp.tenant_id IS NULL OR tp.tenant_id = ?) AND (NOT a.demo OR ?) ORDER BY tp.created_at DESC""", p.tenantId(), p.demoContentEnabled())) {
        ObjectNode n = arr.addObject().put("id", r.str("id")).put("title", r.str("title")).put("paper1TestId", r.str("paper1_test_id")).put("paper1Title", r.str("t1"))
            .put("paper2TestId", r.str("paper2_test_id")).put("paper2Title", r.str("t2"));
        n.set("result", combined(c, r, p.userId()));
      }
      ObjectNode out = Json.obj(); out.set("pairs", arr); return out;
    });
  }

  @GetMapping("/api/v1/teacher/test-pairs/{pid}/results")
  public Object classResults(Http.Ctx ctx) {
    Principal p = id.require(ctx).require(STAFF);
    String cls = ctx.query("classId");
    if (cls == null) throw ApiException.badRequest("classId is required");
    UUID cid = IdentityModule.parseUuid(cls);
    return db.tx(c -> {
      var pair = Db.one(c, "SELECT * FROM test_pairs WHERE id = ? AND (tenant_id IS NULL OR tenant_id = ?)", ctx.param("pid"), p.tenantId()).orElseThrow(() -> ApiException.notFound("Pair"));
      if (!AssignmentModule.mayManageClass(c, p, cid)) throw ApiException.notFound("Class");
      ArrayNode rows = Json.arr();
      for (var s : Db.query(c, "SELECT u.id, u.display_name FROM class_members cm JOIN users u ON u.id = cm.student_id WHERE cm.class_id = ? ORDER BY u.display_name", cid)) {
        ObjectNode r = rows.addObject().put("studentId", s.str("id")).put("student", s.str("display_name"));
        r.set("result", combined(c, pair, s.uuid("id")));
      }
      ObjectNode out = Json.obj().put("title", pair.str("title")); out.set("rows", rows);
      out.put("note", "Raw marks for this class only; no rank or percentile.");
      return out;
    });
  }
}
