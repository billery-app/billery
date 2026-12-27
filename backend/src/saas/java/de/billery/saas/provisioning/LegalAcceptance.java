package de.billery.saas.provisioning;

import de.billery.saas.api.ApiError;
import de.billery.saas.api.SaasErrorCode;
import de.billery.saas.identity.Capability;
import de.billery.saas.legal.LegalDocuments;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Who accepted which version of the terms and the AV-Vertrag (#36).
 *
 * <p>A company accepts when it is created ({@link #requireAccepted} before, {@link #record} in the
 * same transaction, called by {@link TenantProvisioningService#createTenant}), and its owner again
 * after the operator published a new version ({@link #accept}). Each acceptance is a {@link
 * TenantAuditLog#LEGAL_ACCEPTED} row of {@code tenant_audit} with the versions ({@link
 * LegalDocuments#versionsKey()}) and the acting user, so the proof cannot be changed by the
 * application. A company is {@code pending} while it has no such row for the current versions; it
 * can still work (nothing is blocked), the owner is asked in the app and told by mail ({@link
 * LegalNoticeMailer}). Without configured documents nothing is required.
 */
@Service
@Profile("saas")
public class LegalAcceptance {

  /** The advisory lock space of acceptances ("LEGA"), the company is the second key. */
  private static final int LOCK_SPACE = 0x4C454741;

  private final LegalDocuments documents;
  private final TenantAuditLog audit;
  private final JdbcClient jdbc;
  private final TransactionTemplate transactions;

  /**
   * @param documents the configured documents and versions
   * @param audit where the acceptance is recorded
   * @param jdbc reads the recorded acceptances
   * @param transactions writes an acceptance
   */
  public LegalAcceptance(
      LegalDocuments documents,
      TenantAuditLog audit,
      JdbcClient jdbc,
      TransactionTemplate transactions) {
    this.documents = documents;
    this.audit = audit;
    this.jdbc = jdbc;
    this.transactions = transactions;
  }

  /**
   * Refuses a sign-up that does not accept the current versions.
   *
   * @param termsVersion the terms version the user ticked
   * @param dpaVersion the AV-Vertrag version the user ticked
   * @throws ApiError 400 when the documents are configured and the versions are missing or old
   */
  public void requireAccepted(String termsVersion, String dpaVersion) {
    if (documents.acceptanceRequired() && !documents.matches(termsVersion, dpaVersion)) {
      throw new ApiError(HttpStatus.BAD_REQUEST, SaasErrorCode.LEGAL_ACCEPTANCE_REQUIRED.with());
    }
  }

  /**
   * Records the acceptance of the current versions for the active tenant, in the caller's
   * transaction. Nothing when no document is configured.
   */
  public void record() {
    if (documents.acceptanceRequired()) {
      audit.record(TenantAuditLog.LEGAL_ACCEPTED, documents.versionsKey());
    }
  }

  /**
   * The state for the app: what is configured, and whether the active tenant still has to accept
   * the current versions.
   *
   * @return {@code required}, {@code pending}, {@code mayAccept} (the owner), and the documents
   */
  public Map<String, Object> state() {
    Map<String, Object> state = new LinkedHashMap<>();
    boolean required = documents.acceptanceRequired();
    state.put("required", required);
    state.put("pending", required && !acceptedCurrent());
    state.put("mayAccept", Permissions.role().has(Capability.OWNER_ACTIONS));
    state.put("termsUrl", documents.terms().url());
    state.put("termsVersion", documents.terms().version());
    state.put("dpaUrl", documents.dpa().url());
    state.put("dpaVersion", documents.dpa().version());
    return state;
  }

  /**
   * The owner accepts the current versions for the active tenant (after a new version came out).
   * Accepting what is already accepted changes nothing, also when two requests arrive at once (a
   * transaction-scoped advisory lock per company serialises check and record).
   *
   * @param termsVersion the terms version the owner ticked
   * @param dpaVersion the AV-Vertrag version the owner ticked
   * @return the state afterwards
   * @throws ApiError 403 for anyone but an owner, 400 when the versions are not the current ones
   */
  public Map<String, Object> accept(String termsVersion, String dpaVersion) {
    Permissions.require(Capability.OWNER_ACTIONS);
    requireAccepted(termsVersion, dpaVersion);
    if (documents.acceptanceRequired()) {
      transactions.executeWithoutResult(
          status -> {
            // two clicks at the same time must not both find "not yet" and write twice
            jdbc.sql("SELECT pg_advisory_xact_lock(:space, :tenant)")
                .param("space", LOCK_SPACE)
                .param("tenant", Permissions.tenant())
                .query(String.class)
                .single();
            if (!acceptedCurrent()) {
              record();
            }
          });
    }
    return state();
  }

  /** Whether the active tenant has accepted the current versions. */
  private boolean acceptedCurrent() {
    return jdbc.sql(
                "SELECT count(*) FROM tenant_audit WHERE tenant_id = :tenant"
                    + " AND action = :action AND details = :versions")
            .param("tenant", Permissions.tenant())
            .param("action", TenantAuditLog.LEGAL_ACCEPTED)
            .param("versions", documents.versionsKey())
            .query(Integer.class)
            .single()
        > 0;
  }
}
