package app.neetiitpro.content;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.identity.Role;
import app.neetiitpro.platform.ApiException;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ContentWorkflowTest {
  static final Set<Role> AUTHOR = Set.of(Role.CONTENT_AUTHOR), REVIEWER = Set.of(Role.CONTENT_REVIEWER), APPROVER = Set.of(Role.CONTENT_APPROVER);
  static final Set<Role> ALL = Set.of(Role.CONTENT_AUTHOR, Role.CONTENT_REVIEWER, Role.CONTENT_APPROVER, Role.PLATFORM_ADMIN);

  @Test void happyPath() {
    ContentWorkflow.check("DRAFT", "IN_REVIEW", AUTHOR, true);
    ContentWorkflow.check("IN_REVIEW", "APPROVED", REVIEWER, false);
    ContentWorkflow.check("APPROVED", "PUBLISHED", APPROVER, false);
  }

  @Test void authorCannotReviewOrPublishOwnWorkEvenWithAllRoles() {
    var e = assertThrows(ApiException.class, () -> ContentWorkflow.check("IN_REVIEW", "APPROVED", ALL, true));
    assertEquals(403, e.status);
    assertThrows(ApiException.class, () -> ContentWorkflow.check("APPROVED", "PUBLISHED", ALL, true));
  }

  @Test void cannotSkipReview() {
    assertEquals(409, assertThrows(ApiException.class, () -> ContentWorkflow.check("DRAFT", "PUBLISHED", ALL, false)).status);
    assertEquals(409, assertThrows(ApiException.class, () -> ContentWorkflow.check("DRAFT", "APPROVED", ALL, false)).status);
    assertEquals(409, assertThrows(ApiException.class, () -> ContentWorkflow.check("PUBLISHED_DEMO", "PUBLISHED", ALL, false)).status);
  }

  @Test void wrongRoleForbidden() {
    assertEquals(403, assertThrows(ApiException.class, () -> ContentWorkflow.check("IN_REVIEW", "APPROVED", AUTHOR, false)).status);
    assertEquals(403, assertThrows(ApiException.class, () -> ContentWorkflow.check("DRAFT", "IN_REVIEW", AUTHOR, false)).status);
  }

  @Test void learnerVisibility() {
    assertTrue(ContentWorkflow.learnerVisible("PUBLISHED", "HUMAN_REVIEWED", 1, false));
    assertFalse(ContentWorkflow.learnerVisible("PUBLISHED_DEMO", "DEMO_REVIEW_PENDING", 1, false));
    assertTrue(ContentWorkflow.learnerVisible("PUBLISHED_DEMO", "DEMO_REVIEW_PENDING", 1, true));
    assertFalse(ContentWorkflow.learnerVisible("DRAFT", "NOT_REVIEWED", null, true));
    assertFalse(ContentWorkflow.learnerVisible("RETIRED", "HUMAN_REVIEWED", 2, true));
  }
}
