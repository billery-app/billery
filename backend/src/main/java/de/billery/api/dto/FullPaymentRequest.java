package de.billery.api.dto;

import java.time.LocalDate;

/**
 * Body of {@code POST /api/invoices/{id}/payments/full}: the whole open amount was received.
 *
 * @param paymentDate the day the money arrived, in the user's time zone (the SPA sends today)
 */
public record FullPaymentRequest(LocalDate paymentDate) {}
