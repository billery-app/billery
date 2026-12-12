package de.billery.api.dto;

import java.time.LocalDate;

/**
 * Body of {@code POST /api/recurring-plans} (all fields but {@code active}) and {@code PUT
 * /api/recurring-plans/{id}} (all but the source and the start, which do not change), #71.
 *
 * @param sourceInvoiceId the invoice to repeat
 * @param intervalMonths 1, 3 or 12
 * @param startDate the date of the first draft
 * @param endDate the last possible date, or null for none
 * @param active false to pause, null to keep
 * @param includeServicePeriod whether generated drafts get a service period (null keeps default /
 *     current value)
 */
public record RecurringPlanRequest(
    Integer sourceInvoiceId,
    Integer intervalMonths,
    LocalDate startDate,
    LocalDate endDate,
    Boolean active,
    Boolean includeServicePeriod) {}
