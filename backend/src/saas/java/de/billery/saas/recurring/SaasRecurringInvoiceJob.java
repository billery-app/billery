package de.billery.saas.recurring;

import de.billery.recurring.RecurringInvoiceService;
import de.billery.saas.tenant.TenantContext;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Creates the due drafts of recurring invoices (#71) in SaaS, every hour. The application role
 * cannot read other companies' plans, so {@code recurring_due_tenants} (a function of the owner,
 * {@code V13__recurring_plans.sql}) names the active companies with a due plan; the job then works
 * in each company's context, under row-level security like a request of that company, without a
 * user (the history rows of the drafts name nobody). A failing company does not stop the others.
 */
@Component
@Profile("saas")
public class SaasRecurringInvoiceJob {

  private static final Logger LOG = LoggerFactory.getLogger(SaasRecurringInvoiceJob.class);

  private final JdbcClient jdbc;
  private final RecurringInvoiceService service;

  /**
   * @param jdbc the application's connection (no company needed for the function)
   * @param service creates the drafts of one company
   */
  public SaasRecurringInvoiceJob(JdbcClient jdbc, RecurringInvoiceService service) {
    this.jdbc = jdbc;
    this.service = service;
  }

  /** The scheduled run. */
  @Scheduled(initialDelayString = "PT3M", fixedDelayString = "PT1H")
  public void scheduled() {
    try {
      int created = run(LocalDate.now());
      if (created > 0) {
        LOG.info("Recurring invoices: {} new drafts", created);
      }
    } catch (RuntimeException e) {
      LOG.warn("Recurring invoices: run failed: {}", e.getMessage());
    }
  }

  /**
   * Creates the drafts due on {@code today} in every company that has some.
   *
   * @param today the current date
   * @return how many drafts were created
   */
  public int run(LocalDate today) {
    List<Integer> tenants =
        jdbc.sql("SELECT recurring_due_tenants(:today)")
            .param("today", today)
            .query(Integer.class)
            .list();
    int created = 0;
    for (int tenant : tenants) {
      try {
        created += TenantContext.runAs(tenant, null, () -> service.createDueDrafts(today));
      } catch (Exception e) {
        LOG.warn("Recurring invoices of company {} failed: {}", tenant, e.getMessage());
      }
    }
    return created;
  }
}
