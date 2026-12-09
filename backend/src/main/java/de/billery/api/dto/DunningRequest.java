package de.billery.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Creates a payment reminder or dunning letter for an overdue invoice (#70).
 *
 * @param stage 0 Zahlungserinnerung, 1 = 1. Mahnung, 2 = 2. Mahnung; higher than any stage the
 *     invoice already has
 * @param fee the fee printed on the letter, 0 or more, at most two decimals ({@code null} = none)
 * @param dueDate the new payment deadline, after today
 * @param text the letter text with {@code {{variables}}}, resolved once when it is created
 */
public record DunningRequest(Integer stage, BigDecimal fee, LocalDate dueDate, String text) {}
