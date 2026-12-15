package app.neetiitpro.identity;

import app.neetiitpro.platform.ApiException;
import java.util.Set;
import java.util.UUID;

public record Principal(UUID userId, UUID tenantId, String email, String displayName, Set<Role> roles, boolean demoContentEnabled, boolean mustChangePassword, boolean mfaEnrollmentRequired, boolean guardianConsentRequired) {
  public boolean has(Role r) { return roles.contains(r); }
  public Principal require(Role... any) {
    for (Role r : any) if (roles.contains(r)) return this;
    throw ApiException.forbidden("This action needs one of: " + java.util.Arrays.toString(any));
  }
}
