package de.billery.data;

import de.billery.document.DunningStage;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A payment reminder or dunning letter (#70) together with the data of the invoice it reminds of.
 * Stored as an {@code invoice} row of type 7 ({@code DunningRepository}).
 *
 * @param id the dunning's own document id (PDF, mail and history use it)
 * @param invoiceId the dunned invoice
 * @param stage the stage
 * @param date the date of the letter
 * @param dueDate the new payment deadline
 * @param fee the fee of this letter (never part of the invoice's open amount)
 * @param previousFees the fees of the earlier letters of the same invoice, asked for again
 * @param openAmount the invoice's open amount when the letter was created
 * @param invoiceNumber the number of the dunned invoice
 * @param invoiceDate the date of the dunned invoice
 * @param invoiceDueDate the original due date of the dunned invoice
 * @param lastSentAt when the letter was last mailed, or {@code null}
 */
public record Dunning(
    int id,
    int invoiceId,
    DunningStage stage,
    LocalDate date,
    LocalDate dueDate,
    BigDecimal fee,
    BigDecimal previousFees,
    BigDecimal openAmount,
    String invoiceNumber,
    LocalDate invoiceDate,
    LocalDate invoiceDueDate,
    LocalDateTime lastSentAt) {

  /**
   * @return what the customer is asked to pay: the open amount plus the fees of this and of the
   *     earlier letters
   */
  public BigDecimal total() {
    return openAmount.add(previousFees).add(fee);
  }
}
