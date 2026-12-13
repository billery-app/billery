package de.billery.api.dto;

import java.math.BigDecimal;

/**
 * The figures on top of a customer card ({@code GET /api/customers/{id}/summary}), summed on the
 * server so the card never loads every document of the customer (Prüfbericht F7).
 *
 * @param received the payments recorded on the customer's issued invoices, partial ones included
 * @param open what is still open on the sent and partly paid invoices (gross less payments)
 * @param invoices issued invoices that are not cancelled (sent, partly paid, paid)
 * @param offers offers still in play (draft, sent, accepted)
 * @param calculations cost calculations still in play (draft, sent, accepted)
 */
public record CustomerSummaryDto(
    BigDecimal received, BigDecimal open, long invoices, long offers, long calculations) {}
