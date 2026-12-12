package de.billery.api.dto;

import de.billery.data.RecurringPlan;
import java.time.LocalDate;

/**
 * A recurring invoice as the SPA sees it (#71).
 *
 * @param id the plan
 * @param sourceInvoiceId the invoice that is repeated
 * @param sourceNumber its number (empty while it is a draft)
 * @param sourceDate its date (ISO, may be empty)
 * @param customerName its customer ("First Last")
 * @param intervalMonths 1, 3 or 12
 * @param startDate the first date
 * @param endDate the last possible date, or null
 * @param nextDate the date of the next draft
 * @param active false while paused
 * @param includeServicePeriod whether generated drafts get a service period
 * @param unseenDrafts drafts created since the notice was last dismissed
 */
public record RecurringPlanDto(
    int id,
    int sourceInvoiceId,
    String sourceNumber,
    String sourceDate,
    String customerName,
    int intervalMonths,
    LocalDate startDate,
    LocalDate endDate,
    LocalDate nextDate,
    boolean active,
    boolean includeServicePeriod,
    int unseenDrafts) {

  /**
   * @param plan a stored plan
   * @return its DTO
   */
  public static RecurringPlanDto from(RecurringPlan plan) {
    return new RecurringPlanDto(
        plan.id(),
        plan.sourceInvoiceId(),
        plan.sourceNumber(),
        plan.sourceDate(),
        plan.customerName(),
        plan.intervalMonths(),
        plan.startDate(),
        plan.endDate(),
        plan.nextDate(),
        plan.active(),
        plan.includeServicePeriod(),
        plan.unseenDrafts());
  }
}
