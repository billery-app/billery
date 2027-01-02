package de.billery.portability;

import de.billery.api.error.ErrorCode;
import de.billery.document.DocumentStateException;
import de.billery.tenant.CurrentTenant;

/** Selects the company for an import (#172). Single-company installations cannot create one. */
public interface ImportDestination {

  /** Request metadata needed only when provisioning a new company. */
  record Signup(String sourceIp, String termsVersion, String dpaVersion) {}

  /** The current company, also used to restore the request after cleanup. */
  default int currentCompany() {
    return CurrentTenant.DEFAULT_TENANT_ID;
  }

  /** Reject a populated single-company installation before reading any owner rows. */
  default boolean requiresNewCompany(boolean empty) {
    if (!empty) {
      throw new DocumentStateException(ErrorCode.COMPANY_IMPORT_NOT_EMPTY.with());
    }
    return false;
  }

  /** Creates and activates a company in the import transaction, or refuses a second company. */
  default int createCompany(String name, Signup signup) {
    throw new DocumentStateException(ErrorCode.COMPANY_IMPORT_NOT_EMPTY.with());
  }

  /** Restores the request's file storage context after commit or cleanup. */
  default void restoreCompany(int id) {
    // Single-company installations never switch.
  }
}
