package de.billery.statistics;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Current job position in net amounts. A null margin means no billed articles or an incomplete
 * purchase basis. The period view omits lines and returns the same totals as the document view.
 */
public record PostCalculation(
    int planId,
    String planNumber,
    String customer,
    LocalDate lastInvoiceDate,
    int invoiceCount,
    boolean settled,
    BigDecimal planned,
    BigDecimal invoiced,
    BigDecimal difference,
    BigDecimal purchase,
    BigDecimal articleMargin,
    int missingCosts,
    List<ComparisonLine> lines) {

  /** A missing side means added or omitted work. Advances have no matching planned item. */
  public record ComparisonLine(
      String position,
      String name,
      String unit,
      String invoiceNumber,
      BigDecimal plannedQuantity,
      BigDecimal invoicedQuantity,
      BigDecimal planned,
      BigDecimal invoiced,
      BigDecimal difference,
      BigDecimal purchase,
      BigDecimal articleMargin,
      boolean missingCost,
      boolean advance) {}

  /** Fetch one extra job rather than counting the entire history. */
  public record PostCalculationPage(List<PostCalculation> items, boolean hasMore) {}
}
