package de.billery.tenant;

/**
 * Settings that only the people who run a company may change (its SMTP accounts), and what only its
 * owner may do (the company export). Self-host and desktop have one user, who may do everything
 * ({@link NoManagerAccess}); in SaaS the owners and administrators of the active company may
 * ({@code saas.provisioning.SaasManagerAccess}), the same group that manages the team.
 */
@FunctionalInterface
public interface ManagerAccess {

  /**
   * Refuses the request unless the acting user manages the active company.
   *
   * @throws RuntimeException mapped to HTTP 403 when the role is not allowed
   */
  void requireManager();

  /**
   * Refuses the request unless the acting user owns the active company: what only an owner may do,
   * such as downloading all of the company's data (the company export, #17 / #76). Self-host and
   * desktop: the one user is the owner.
   *
   * @throws RuntimeException mapped to HTTP 403 when the role is not allowed
   */
  default void requireOwner() {
    requireManager();
  }
}
