package de.billery.saas.provisioning;

import de.billery.saas.api.ApiError;
import de.billery.saas.api.SaasErrorCode;
import de.billery.saas.identity.Capability;
import de.billery.saas.identity.Role;
import de.billery.saas.tenant.TenantContext;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** What the acting user (from the {@link TenantContext}) may do in the active tenant. */
final class Permissions {

  private Permissions() {}

  /** The acting user's id. */
  static UUID user() {
    String id = TenantContext.userId();
    if (id == null) {
      throw new ApiError(HttpStatus.UNAUTHORIZED, SaasErrorCode.NOT_SIGNED_IN.with());
    }
    return UUID.fromString(id);
  }

  /** The active tenant's id. */
  static int tenant() {
    Integer id = TenantContext.tenantId();
    if (id == null) {
      throw new ApiError(HttpStatus.BAD_REQUEST, SaasErrorCode.TENANT_HEADER_MISSING.with());
    }
    return id;
  }

  /** The acting user's role in the active tenant. */
  static Role role() {
    Role role = TenantContext.role();
    if (role == null) {
      throw new ApiError(HttpStatus.FORBIDDEN, SaasErrorCode.NO_ROLE.with());
    }
    return role;
  }

  /** Requires a capability of the active membership. */
  static void require(Capability capability) {
    if (!role().has(capability)) {
      throw new ApiError(HttpStatus.FORBIDDEN, SaasErrorCode.ROLE_NOT_ALLOWED.with());
    }
  }

  /** Owners manage all roles. Other team managers may manage only non-managers. */
  static boolean mayManage(Role target) {
    Role actual = role();
    return actual.has(Capability.OWNER_ACTIONS)
        || (actual.has(Capability.MANAGE_TEAM) && !target.has(Capability.MANAGE_TEAM));
  }

  /** Requires that the acting user may manage {@code target}. */
  static void requireManage(Role target) {
    if (!mayManage(target)) {
      throw new ApiError(
          HttpStatus.FORBIDDEN, SaasErrorCode.ROLE_NOT_MANAGEABLE.with("role", target));
    }
  }
}
