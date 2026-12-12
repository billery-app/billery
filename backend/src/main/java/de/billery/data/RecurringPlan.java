package de.billery.data;

import java.time.LocalDate;

/**
 * A recurring invoice (#71, table {@code recurring_plan}): every {@code intervalMonths} months from
 * {@code startDate}, the source invoice is copied into a draft dated on the plan's next date, until
 * {@code endDate} (inclusive) if there is one.
 *
 * @param id the plan
 * @param sourceInvoiceId the invoice that is copied
 * @param intervalMonths 1 (monthly), 3 (quarterly) or 12 (yearly)
 * @param startDate the first date
 * @param endDate the last possible date, or null for none
 * @param nextDate the date of the next draft
 * @param active false while paused
 * @param includeServicePeriod true to set each draft's service period to the interval (false for
 *     recurring single-day services without a billing period)
 * @param unseenDrafts drafts created since the user last acknowledged them
 * @param sourceNumber the source's document number (empty for a draft), from the list query only
 * @param sourceDate the source's date (ISO), from the list query only
 * @param customerName the source's customer ("First Last"), from the list query only
 */
public record RecurringPlan(
    int id,
    int sourceInvoiceId,
    int intervalMonths,
    LocalDate startDate,
    LocalDate endDate,
    LocalDate nextDate,
    boolean active,
    boolean includeServicePeriod,
    int unseenDrafts,
    String sourceNumber,
    String sourceDate,
    String customerName) {

  /** The intervals a plan may have, in months. */
  public static final java.util.Set<Integer> INTERVALS = java.util.Set.of(1, 3, 12);

  /**
   * @param today the current date
   * @return whether a draft is due on {@code today}
   */
  public boolean isDue(LocalDate today) {
    return active && !nextDate.isAfter(today) && (endDate == null || !nextDate.isAfter(endDate));
  }

  /**
   * The plan's date one interval after {@code date}, counted from the start so that a plan starting
   * on the 31st returns to the 31st after a shorter month (31 Jan, 28 Feb, 31 Mar).
   *
   * @param date a date of the plan
   * @return the next date of the plan
   */
  public LocalDate after(LocalDate date) {
    long months =
        (date.getYear() * 12L + date.getMonthValue())
            - (startDate.getYear() * 12L + startDate.getMonthValue());
    long steps = Math.floorDiv(months, intervalMonths) + 1;
    return startDate.plusMonths(steps * intervalMonths);
  }
}
