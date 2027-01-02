package de.billery.saas.provisioning;

import de.billery.saas.api.ApiError;
import de.billery.saas.api.SaasErrorCode;
import de.billery.saas.identity.Capability;
import de.billery.tenant.ManagerAccess;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * SaaS: company settings such as the SMTP accounts are changed by the owners and administrators of
 * the active company, the same group that manages the team ({@code SaasRoleMatrixTest}: MANAGERS).
 */
@Component
@Profile("saas")
public class SaasManagerAccess implements ManagerAccess {

  @Override
  public void requireManager() {
    Permissions.require(Capability.MANAGE_SETTINGS);
  }

  /** The company export: all of the company's data, for its owners only. */
  @Override
  public void requireOwner() {
    Permissions.require(Capability.OWNER_ACTIONS);
  }

  @Override
  public boolean canManageSettings() {
    return Permissions.role().has(Capability.MANAGE_SETTINGS);
  }

  @Override
  public void requireCompanyProfile() {
    Permissions.require(Capability.MANAGE_COMPANY_PROFILE);
  }

  @Override
  public void requireTemplates() {
    Permissions.require(Capability.MANAGE_TEMPLATES);
  }

  @Override
  public void requireGobdExport() {
    if (!Permissions.role().has(Capability.EXPORT_GOBD)) {
      throw new ApiError(HttpStatus.FORBIDDEN, SaasErrorCode.GOBD_EXPORT_DENIED.with());
    }
  }

  /** The tax audit package (#75): also for the tax adviser, who prepares the audit. */
  @Override
  public void requireAuditPackage() {
    Permissions.require(Capability.EXPORT_AUDIT_PACKAGE);
  }
}
