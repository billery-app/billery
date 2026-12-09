package de.billery.data;

import java.time.LocalDate;

/**
 * Where an invoice stands in dunning (#70), shown in the document list: its highest stage so far
 * and the latest deadline of its dunnings. The next stage is due once that deadline has passed.
 *
 * @param stage the highest stage (0 Zahlungserinnerung, 1, 2)
 * @param dueDate the latest payment deadline of the invoice's dunnings
 */
public record DunningSummary(int stage, LocalDate dueDate) {}
