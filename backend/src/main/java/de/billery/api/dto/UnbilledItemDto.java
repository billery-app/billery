package de.billery.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Work noted for a customer and not billed yet (offene Posten): hours or material, billed together
 * later. With {@code timerStartedAt} it is a running timer; stopping it sets the hours.
 *
 * @param id the item; null on create
 * @param customerId the customer
 * @param itemType {@code service} or {@code article}
 * @param itemId the catalog item, 0 or null for a free line
 * @param itemName the line's name
 * @param itemDescription its description
 * @param unit its unit
 * @param quantity the hours or the amount
 * @param unitPrice the price per unit
 * @param taxRate the VAT rate in percent
 * @param workDate the day of the work
 * @param timerStartedAt when its running timer started; null when none runs (response only)
 * @param billedInvoiceId the document whose line bills it, null while open (response only)
 * @param billedInvoiceNumber that document's number, null while it is a draft (response only)
 */
public record UnbilledItemDto(
    Integer id,
    Integer customerId,
    String itemType,
    Integer itemId,
    String itemName,
    String itemDescription,
    String unit,
    BigDecimal quantity,
    BigDecimal unitPrice,
    BigDecimal taxRate,
    LocalDate workDate,
    LocalDateTime timerStartedAt,
    Integer billedInvoiceId,
    String billedInvoiceNumber) {}
