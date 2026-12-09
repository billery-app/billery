package de.billery.api.dto;

import de.billery.data.Dunning;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A payment reminder or dunning letter of an invoice (#70). Its PDF, mail and history are those of
 * the document {@code id}.
 *
 * @param id the dunning's document id
 * @param invoiceId the dunned invoice
 * @param stage 0 Zahlungserinnerung, 1 = 1. Mahnung, 2 = 2. Mahnung
 * @param dunningDate the date of the letter
 * @param dueDate the new payment deadline
 * @param openAmount the invoice's open amount when the letter was created
 * @param fee the fee of this letter
 * @param previousFees the fees of the earlier letters, asked for again
 * @param totalAmount open amount plus both
 * @param lastSentAt when it was last mailed, or {@code null}
 */
public record DunningDto(
    int id,
    int invoiceId,
    int stage,
    LocalDate dunningDate,
    LocalDate dueDate,
    BigDecimal openAmount,
    BigDecimal fee,
    BigDecimal previousFees,
    BigDecimal totalAmount,
    LocalDateTime lastSentAt) {

  /**
   * @param d the dunning
   * @return its DTO
   */
  public static DunningDto from(Dunning d) {
    return new DunningDto(
        d.id(),
        d.invoiceId(),
        d.stage().level(),
        d.date(),
        d.dueDate(),
        d.openAmount(),
        d.fee(),
        d.previousFees(),
        d.total(),
        d.lastSentAt());
  }
}
