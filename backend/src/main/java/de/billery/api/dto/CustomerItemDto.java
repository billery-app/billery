package de.billery.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A line a customer was offered or billed before, to see the last price or take it over into a new
 * document ({@code GET /api/customers/{id}/items}, {@code /last-prices}).
 *
 * @param documentId the document the line is on
 * @param documentNumber its number
 * @param documentTypeId its type (1 invoice, 2 offer, 3 cost calculation, 4/5 progress billing)
 * @param documentDate its date
 * @param itemType {@code ARTICLE} or {@code SERVICE}
 * @param itemId the catalog item, 0 for a free line
 * @param itemName the line's name
 * @param itemDescription its description
 * @param unit its unit
 * @param quantity its quantity
 * @param unitPrice its unit price
 * @param taxRate its VAT rate in percent
 */
public record CustomerItemDto(
    int documentId,
    String documentNumber,
    int documentTypeId,
    LocalDate documentDate,
    String itemType,
    int itemId,
    String itemName,
    String itemDescription,
    String unit,
    BigDecimal quantity,
    BigDecimal unitPrice,
    BigDecimal taxRate) {}
