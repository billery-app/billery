package de.billery.tenant;

/**
 * Owners and administrators manage SMTP accounts, mail templates, number schemes, dunning levels,
 * the company profile and company templates. Only owners transfer or close a company and accept
 * terms. Self-host and desktop grant every operation to their single user.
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

  /** Whether to show connection details in the mail account list. */
  default boolean canManageSettings() {
    return true;
  }

  /** Requires permission to change company data including the IBAN and logo. */
  default void requireCompanyProfile() {
    requireManager();
  }

  /** Requires permission to manage shared templates and defaults. */
  default void requireTemplates() {
    requireManager();
  }

  /** Requires access to the GoBD archive before recording or preparing an export. */
  default void requireGobdExport() {
    requireManager();
  }

  /** Requires access to the tax audit package, which includes the Verfahrensdokumentation. */
  default void requireAuditPackage() {
    requireManager();
  }
}
