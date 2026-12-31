package de.billery.data;

import java.math.BigDecimal;

/**
 * A customer-specific catalog price (#142): the net unit price of one catalog article or service
 * for one customer. A customer has either customer prices or a customer-wide discount, never both.
 *
 * @param itemType {@code "article"} or {@code "service"}
 * @param itemId the catalog article or service id
 * @param unitPrice the customer's net unit price (non-negative)
 */
public record CustomerPrice(String itemType, int itemId, BigDecimal unitPrice) {}
