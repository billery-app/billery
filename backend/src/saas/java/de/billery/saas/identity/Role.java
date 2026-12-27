package de.billery.saas.identity;

import static de.billery.saas.identity.Capability.*;

import java.util.Set;

/** Membership stored in tenant_member, independent of the identity provider's claims. */
public enum Role {
  /** All operations including company transfer, closure and acceptance of terms. */
  OWNER(Capability.values()),
  /** All document work, GoBD export, team, audit log, settings, profile and company templates. */
  ADMIN(
      EDIT_DOCUMENTS,
      EXPORT_GOBD,
      EXPORT_AUDIT_PACKAGE,
      MANAGE_COMPANY_PROFILE,
      MANAGE_TEMPLATES,
      MANAGE_SETTINGS,
      MANAGE_TEAM),
  /** Documents, their layouts, customers, catalogue, payments and GoBD export. */
  BOOKKEEPER(EDIT_DOCUMENTS, EXPORT_GOBD),
  /** Tax advisers read company data and download the GoBD export and the tax audit package. */
  ACCOUNTANT(EXPORT_GOBD, EXPORT_AUDIT_PACKAGE),
  /** Reads company data without bulk exports. */
  READER;

  private final Set<Capability> grants;

  Role(Capability... granted) {
    grants = Set.of(granted);
  }

  /** The immutable grants for this membership. */
  public Set<Capability> capabilities() {
    return grants;
  }

  /** Whether the role grants the requested operation. */
  public boolean has(Capability capability) {
    return grants.contains(capability);
  }

  /** Methods available even when a company is closed. */
  public static boolean readMethod(String method) {
    return "GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method);
  }

  /** Coarse tenant filter check before operation-specific controller checks. */
  public boolean allows(String method) {
    return readMethod(method) || has(EDIT_DOCUMENTS);
  }
}
