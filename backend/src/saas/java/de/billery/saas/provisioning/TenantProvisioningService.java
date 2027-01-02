package de.billery.saas.provisioning;

import de.billery.api.error.UserMessage;
import de.billery.data.InvoiceTemplate;
import de.billery.portability.ImportDestination;
import de.billery.repository.InvoiceTemplateRepository;
import de.billery.saas.api.ApiError;
import de.billery.saas.api.SaasErrorCode;
import de.billery.saas.identity.Capability;
import de.billery.saas.identity.Role;
import de.billery.saas.tenant.TenantContext;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates and closes tenants. A new tenant is usable at once: the signed-in user becomes its owner
 * and it gets its own copy of the default templates; number series and prefixes need no rows (the
 * repositories create and default them on first use), the company data are entered by the owner in
 * the app.
 */
@Service
@Profile("saas")
public class TenantProvisioningService implements ImportDestination {

  /** The tenant that owns the seed data of the core migrations (the default templates). */
  static final int SEED_TENANT_ID = 1;

  /** The quota's name in {@code daily_quota}. */
  static final String SIGNUP_QUOTA = "signup";

  private static final Logger LOG = LoggerFactory.getLogger(TenantProvisioningService.class);

  private final JdbcClient jdbc;
  private final TransactionTemplate transactions;
  private final InvoiceTemplateRepository templates;
  private final TenantAuditLog audit;
  private final LegalAcceptance legal;
  private final DailyQuota quota;
  private final SignUpLimits limits;

  /**
   * The limits of sign-up; a value of 0 switches a limit off.
   *
   * @param maxCompaniesPerUser how many companies (not closed) one user may own ({@code
   *     BILLERY_MAX_COMPANIES_PER_USER})
   * @param perUserPerDay how many companies one user may create in 24 hours ({@code
   *     BILLERY_SIGNUPS_PER_USER_PER_DAY})
   * @param perSourcePerDay how many companies may be created from one source IP in 24 hours ({@code
   *     BILLERY_SIGNUPS_PER_IP})
   * @param perDay how many companies the whole system may create in 24 hours ({@code
   *     BILLERY_SIGNUPS_PER_DAY}); the emergency brake, logged as an error
   */
  public record SignUpLimits(
      int maxCompaniesPerUser, int perUserPerDay, int perSourcePerDay, int perDay) {

    /** Refuses negative values; the start fails then. */
    public SignUpLimits {
      if (maxCompaniesPerUser < 0 || perUserPerDay < 0 || perSourcePerDay < 0 || perDay < 0) {
        throw new IllegalStateException(
            "The sign-up limits (BILLERY_SIGNUPS_*) must not be negative");
      }
    }
  }

  /**
   * @param jdbc the tenant-aware database access
   * @param transactions runs the sign-up as one
   * @param templates copies the default templates into the new tenant
   * @param audit the administration log
   * @param legal requires and records the acceptance of the terms and the AV-Vertrag
   * @param quota counts the sign-ups per user, source and day
   * @param maxCompaniesPerUser see {@link SignUpLimits}
   * @param perUserPerDay see {@link SignUpLimits}
   * @param perSourcePerDay see {@link SignUpLimits}
   * @param perDay see {@link SignUpLimits}
   */
  public TenantProvisioningService(
      JdbcClient jdbc,
      TransactionTemplate transactions,
      InvoiceTemplateRepository templates,
      TenantAuditLog audit,
      LegalAcceptance legal,
      DailyQuota quota,
      @Value("${billery.max-companies-per-user:5}") int maxCompaniesPerUser,
      @Value("${billery.signups-per-user-per-day:3}") int perUserPerDay,
      @Value("${billery.signups-per-ip:10}") int perSourcePerDay,
      @Value("${billery.signups-per-day:100}") int perDay) {
    this.jdbc = jdbc;
    this.transactions = transactions;
    this.templates = templates;
    this.audit = audit;
    this.legal = legal;
    this.quota = quota;
    this.limits = new SignUpLimits(maxCompaniesPerUser, perUserPerDay, perSourcePerDay, perDay);
    quota.declare(SIGNUP_QUOTA, "user", "ip", DailyQuota.SYSTEM);
  }

  /**
   * Creates a tenant for the acting user (who must be signed in; no tenant needs to be active).
   *
   * <p>Sign-up is open to anyone who signs in, so it is limited ({@link SignUpLimits}): companies
   * owned per user, and companies created per user, per source IP and for the whole system in 24
   * hours. The limits are checked and counted in the transaction that creates the tenant: a refused
   * or failed sign-up counts nothing.
   *
   * <p>When the operator configured terms or an AV-Vertrag ({@link LegalAcceptance}), the request
   * must name their current versions, and the acceptance is recorded in the same transaction as the
   * company: no company exists without it.
   *
   * @param name the company's name
   * @param sourceIp the address the request came from
   * @param termsVersion the version of the terms the user accepted, or {@code null}
   * @param dpaVersion the version of the AV-Vertrag the user accepted, or {@code null}
   * @return the id of the new tenant
   * @throws ApiError 400 if the name is empty or longer than 255 characters or the current terms
   *     are not accepted, 409 if the user owns the most companies allowed, 429 if a sign-up limit
   *     of the day is reached
   */
  public int createTenant(String name, String sourceIp, String termsVersion, String dpaVersion) {
    return provision(name, new Signup(sourceIp, termsVersion, dpaVersion), true);
  }

  @Override
  public int currentCompany() {
    return Permissions.tenant();
  }

  @Override
  public boolean requiresNewCompany(boolean empty) {
    return !empty;
  }

  /** Imported templates replace the defaults. Never read seed data on the import connection. */
  @Override
  public int createCompany(String name, Signup signup) {
    int id = provision(name, signup, false);
    switchStorage(id);
    return id;
  }

  @Override
  public void restoreCompany(int id) {
    switchStorage(id);
  }

  /** Match storage to the transaction-local database tenant without losing the acting user. */
  private static void switchStorage(int id) {
    TenantContext.set(id, TenantContext.userId(), TenantContext.userEmail(), TenantContext.role());
  }

  private int provision(String name, Signup signup, boolean copyDefaults) {
    String clean = name == null ? "" : name.trim();
    if (clean.isEmpty() || clean.codePointCount(0, clean.length()) > 255) {
      throw new ApiError(HttpStatus.BAD_REQUEST, SaasErrorCode.TENANT_NAME_LENGTH.with());
    }
    legal.requireAccepted(signup.termsVersion(), signup.dpaVersion());
    UUID user = Permissions.user();
    List<InvoiceTemplate> defaults = copyDefaults ? seedTemplates() : List.of();
    return transactions.execute(
        status -> {
          requireSignUpAllowed(user, signup.sourceIp());
          // Take the id first and act as the new tenant: rows are only visible and writable
          // for the active tenant, and the tenant row has to be visible to be returned.
          long id =
              jdbc.sql("SELECT nextval(pg_get_serial_sequence('tenant', 'id'))")
                  .query(Long.class)
                  .single();
          actAs(id);
          jdbc.sql("INSERT INTO tenant (id, name) VALUES (:id, :name)")
              .param("id", id)
              .param("name", clean)
              .update();
          jdbc.sql(
                  "INSERT INTO tenant_member (tenant_id, user_id, role)"
                      + " VALUES (:tenant, :user, :role)")
              .param("tenant", id)
              .param("user", user)
              .param("role", Role.OWNER.name())
              .update();
          for (InvoiceTemplate seed : defaults) {
            seed.setId(0);
            templates.save(seed);
          }
          audit.record(TenantAuditLog.TENANT_CREATED, clean);
          legal.record();
          return (int) id;
        });
  }

  /**
   * Refuses a sign-up beyond the limits, otherwise counts it (in the caller's transaction).
   *
   * @throws ApiError 409 or 429 with a message for the user
   */
  private void requireSignUpAllowed(UUID user, String sourceIp) {
    if (limits.maxCompaniesPerUser() > 0) {
      // Runs as the user: tenant_member shows a user their own memberships, tenant their tenants.
      int owned =
          jdbc.sql(
                  "SELECT COUNT(*) FROM tenant_member m JOIN tenant t ON t.id = m.tenant_id"
                      + " WHERE m.user_id = :user AND m.role = :role AND t.status <> 'CLOSED'")
              .param("user", user)
              .param("role", Role.OWNER.name())
              .query(Integer.class)
              .single();
      if (owned >= limits.maxCompaniesPerUser()) {
        throw new ApiError(
            HttpStatus.CONFLICT, SaasErrorCode.TOO_MANY_COMPANIES.with("count", owned));
      }
    }
    quota
        .claim(
            SIGNUP_QUOTA,
            List.of(
                new DailyQuota.Limit("user", user.toString(), limits.perUserPerDay()),
                new DailyQuota.Limit("ip", DailyQuota.hash(sourceIp), limits.perSourcePerDay()),
                new DailyQuota.Limit(DailyQuota.SYSTEM, DailyQuota.SYSTEM_KEY, limits.perDay())))
        .ifPresent(
            scope -> {
              throw new ApiError(HttpStatus.TOO_MANY_REQUESTS, signUpRefusal(scope));
            });
  }

  private static UserMessage signUpRefusal(String scope) {
    return switch (scope) {
      case "user" -> SaasErrorCode.SIGNUP_LIMIT_USER.with();
      case "ip" -> SaasErrorCode.SIGNUP_LIMIT_IP.with();
      default -> {
        LOG.error(
            "The system limit of sign-ups is reached: no new companies for up to 24 hours. Check"
                + " for abuse, or raise BILLERY_SIGNUPS_PER_DAY.");
        yield SaasErrorCode.SIGNUP_LIMIT_SYSTEM.with();
      }
    };
  }

  /**
   * Closes the active tenant: it keeps all its data but becomes read-only, so it can be exported.
   * Only an owner may do this; reopening is an operator action.
   *
   * @throws ApiError 403 for anyone but an owner, 409 if the tenant is not active
   */
  public void closeTenant() {
    Permissions.require(Capability.OWNER_ACTIONS);
    transactions.executeWithoutResult(
        status -> {
          int updated =
              jdbc.sql(
                      "UPDATE tenant SET status = 'CLOSED', closed_at = CURRENT_TIMESTAMP"
                          + " WHERE id = :tenant AND status = 'ACTIVE'")
                  .param("tenant", Permissions.tenant())
                  .update();
          if (updated == 0) {
            throw new ApiError(HttpStatus.CONFLICT, SaasErrorCode.TENANT_NOT_ACTIVE.with());
          }
          audit.record(TenantAuditLog.TENANT_CLOSED, null);
        });
  }

  /** Makes {@code tenantId} the active tenant of the current transaction only. */
  private void actAs(long tenantId) {
    jdbc.sql("SELECT set_config('app.tenant_id', :id, true)")
        .param("id", Long.toString(tenantId))
        .query(String.class)
        .single();
  }

  /**
   * The default templates, read as the seed tenant (before the transaction: another connection).
   */
  private List<InvoiceTemplate> seedTemplates() {
    try {
      return TenantContext.runAs(SEED_TENANT_ID, TenantContext.userId(), templates::findAll);
    } catch (RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("Cannot read the default templates", e);
    }
  }
}
