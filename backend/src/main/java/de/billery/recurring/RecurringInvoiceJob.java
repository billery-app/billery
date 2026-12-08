package de.billery.recurring;

import java.time.LocalDate;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Creates the due drafts of recurring invoices (#71) in self-host and on the desktop: one minute
 * after the start, then every hour. A desktop app that was closed on a due date catches up at its
 * next start. SaaS has its own job ({@code SaasRecurringInvoiceJob}), which works company by
 * company.
 */
@Component
@Profile("!saas")
public class RecurringInvoiceJob {

  private static final Logger LOG = Logger.getLogger(RecurringInvoiceJob.class.getName());

  private final RecurringInvoiceService service;

  /**
   * @param service creates the drafts
   */
  public RecurringInvoiceJob(RecurringInvoiceService service) {
    this.service = service;
  }

  /** The scheduled run; a failure is logged and the next run tries again. */
  @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
  public void run() {
    try {
      int created = service.createDueDrafts(LocalDate.now());
      if (created > 0) {
        LOG.info(() -> "Recurring invoices: " + created + " new drafts");
      }
    } catch (RuntimeException e) {
      LOG.log(Level.WARNING, "Recurring invoices: run failed", e);
    }
  }
}
