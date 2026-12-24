package app.neetiitpro.content;

import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.ApiException;
import java.util.Map;
import java.util.Set;

/**
 * Editor -> subject reviewer -> approver -> published. Separation of duties: an item's author may never review,
 * approve or publish it. No role (including platform admin) bypasses review.
 */
public final class ContentWorkflow {
  private ContentWorkflow() {}

  private record Edge(String from, String to) {}
  private record Requirement(Role role, boolean authorOnly, boolean authorForbidden) {}

  private static final Map<Edge, Requirement> EDGES = Map.of(
      new Edge("DRAFT", "IN_REVIEW"), new Requirement(Role.CONTENT_AUTHOR, true, false),
      new Edge("CHANGES_REQUESTED", "IN_REVIEW"), new Requirement(Role.CONTENT_AUTHOR, true, false),
      new Edge("IN_REVIEW", "CHANGES_REQUESTED"), new Requirement(Role.CONTENT_REVIEWER, false, true),
      new Edge("IN_REVIEW", "APPROVED"), new Requirement(Role.CONTENT_REVIEWER, false, true),
      new Edge("APPROVED", "PUBLISHED"), new Requirement(Role.CONTENT_APPROVER, false, true),
      new Edge("PUBLISHED_DEMO", "IN_REVIEW"), new Requirement(Role.CONTENT_REVIEWER, false, true),
      new Edge("PUBLISHED", "RETIRED"), new Requirement(Role.CONTENT_APPROVER, false, false),
      new Edge("PUBLISHED_DEMO", "RETIRED"), new Requirement(Role.CONTENT_APPROVER, false, false));

  public static void check(String from, String to, Set<Role> roles, boolean actorIsAuthor) {
    Requirement req = EDGES.get(new Edge(from, to));
    if (req == null) throw ApiException.conflict("ILLEGAL_TRANSITION", "Cannot move content from " + from + " to " + to);
    if (!roles.contains(req.role())) throw ApiException.forbidden("Moving " + from + " -> " + to + " requires " + req.role());
    if (req.authorOnly() && !actorIsAuthor) throw ApiException.forbidden("Only the item's author can submit it for review");
    if (req.authorForbidden() && actorIsAuthor) throw ApiException.forbidden("Authors cannot review, approve or publish their own work");
  }

  /** Visibility rule for learners. Demo content is only visible in tenants that explicitly enable demo content. */
  public static boolean learnerVisible(String state, String academicStatus, Integer publishedVersion, boolean tenantDemoEnabled) {
    if (publishedVersion == null || state.equals("RETIRED")) return false;
    if (academicStatus.equals("HUMAN_REVIEWED")) return true;
    return tenantDemoEnabled && academicStatus.equals("DEMO_REVIEW_PENDING");
  }
}
