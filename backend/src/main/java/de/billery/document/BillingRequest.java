package de.billery.document;

import de.billery.data.BillingSnapshot.Kind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One draft from an accepted offer. Advances take either a net amount or a percentage of the agreed
 * net. Partial invoices select complete root positions. Final invoices may drop unperformed work
 * and add separately priced extras. IDs from the editor are never used as catalogue IDs.
 */
public record BillingRequest(
    UUID requestId,
    Kind kind,
    LocalDate invoiceDate,
    LocalDate dueDate,
    LocalDate workStartDate,
    LocalDate workEndDate,
    BigDecimal amount,
    BigDecimal percent,
    List<Integer> positions,
    List<Extra> extras,
    String revision) {
  /** A change to the agreed scope, net, in the offer's tax treatment. */
  public record Extra(String name, BigDecimal net, BigDecimal rate) {}
}
