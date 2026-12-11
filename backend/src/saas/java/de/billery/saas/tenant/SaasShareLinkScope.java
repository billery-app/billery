package de.billery.saas.tenant;

import de.billery.tenant.ShareLinkScope;
import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * SaaS: the company of a share link (#73). The request has no user and no tenant header, and
 * row-level security hides every link before a company is known, so {@code datev_link_tenant} (a
 * function of the owner, saas V14) returns the company of a link with that token hash that is
 * neither revoked nor expired, only its id. The work then runs in that company's context like a
 * request of it, under row-level security; without a usable link it does not run at all.
 */
@Component
@Profile("saas")
public class SaasShareLinkScope implements ShareLinkScope {

  private final JdbcClient jdbc;

  /**
   * @param jdbc the application's connections (no tenant set while the link is looked up)
   */
  public SaasShareLinkScope(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public <T> T inCompanyOf(String tokenHash, Supplier<T> work) {
    Integer tenant =
        jdbc
            .sql("SELECT datev_link_tenant(:hash)")
            .param("hash", tokenHash)
            .query(Integer.class)
            .list()
            .stream()
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
    if (tenant == null) {
      return null;
    }
    try {
      return TenantContext.runAs(tenant, null, work::get);
    } catch (RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
