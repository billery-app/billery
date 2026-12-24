package de.billery.api.dto;

import de.billery.data.DunningSummary;
import de.billery.tax.VatBreakdown;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * A document as exchanged with the SPA. Amounts are computed by the server; on requests only the
 * editable draft fields are read.
 *
 * @param paidAmount sum of recorded payments (response only; 0 for drafts and non-invoices)
 * @param cancelsInvoiceId on a credit note: the invoice it cancels (response only)
 * @param cancelledByInvoiceId on a cancelled invoice: its credit note (response only)
 * @param taxTreatment STANDARD, SMALL_BUSINESS, REVERSE_CHARGE or TAX_EXEMPT ({@code TaxTreatment})
 * @param taxExemptionReason legal basis printed for TAX_EXEMPT
 * @param vatGroups net and tax per VAT rate (response only; {@code taxAmount} is their sum)
 * @param dunning on an issued invoice with payment reminders: its highest stage and latest deadline
 *     (response only, #70); {@code null} otherwise
 * @param offerValidUntil on an offer: how long it is valid ("Gültig bis"); {@code dueDate} is then
 *     empty, and a cost calculation has neither ({@code DocumentDeadline}, Prüfbericht F5)
 */
public record InvoiceDto(
    Integer id,
    Integer customerId,
    String customerName,
    String invoiceNumber,
    Integer documentStatusId,
    LocalDate invoiceDate,
    LocalDate dueDate,
    BigDecimal netAmount,
    BigDecimal taxRate,
    BigDecimal taxAmount,
    BigDecimal grossAmount,
    LocalDate paidDate,
    String notes,
    Integer documentTypeId,
    List<InvoiceItemDto> items,
    Boolean archived,
    LocalDate workStartDate,
    LocalDate workEndDate,
    Integer templateId,
    BigDecimal paidAmount,
    Integer cancelsInvoiceId,
    Integer cancelledByInvoiceId,
    String taxTreatment,
    String taxExemptionReason,
    List<VatBreakdown.Group> vatGroups,
    DunningSummary dunning,
    LocalDate offerValidUntil,
    Integer billingOfferId,
    de.billery.data.BillingSnapshot.Kind billingKind,
    BigDecimal cashDiscountPercent,
    Integer cashDiscountDays) {

  /** A document without Skonto fields (older clients and tests). */
  public InvoiceDto(
      Integer id,
      Integer customerId,
      String customerName,
      String invoiceNumber,
      Integer documentStatusId,
      LocalDate invoiceDate,
      LocalDate dueDate,
      BigDecimal netAmount,
      BigDecimal taxRate,
      BigDecimal taxAmount,
      BigDecimal grossAmount,
      LocalDate paidDate,
      String notes,
      Integer documentTypeId,
      List<InvoiceItemDto> items,
      Boolean archived,
      LocalDate workStartDate,
      LocalDate workEndDate,
      Integer templateId,
      BigDecimal paidAmount,
      Integer cancelsInvoiceId,
      Integer cancelledByInvoiceId,
      String taxTreatment,
      String taxExemptionReason,
      List<VatBreakdown.Group> vatGroups,
      DunningSummary dunning,
      LocalDate offerValidUntil,
      Integer billingOfferId,
      de.billery.data.BillingSnapshot.Kind billingKind) {
    this(
        id,
        customerId,
        customerName,
        invoiceNumber,
        documentStatusId,
        invoiceDate,
        dueDate,
        netAmount,
        taxRate,
        taxAmount,
        grossAmount,
        paidDate,
        notes,
        documentTypeId,
        items,
        archived,
        workStartDate,
        workEndDate,
        templateId,
        paidAmount,
        cancelsInvoiceId,
        cancelledByInvoiceId,
        taxTreatment,
        taxExemptionReason,
        vatGroups,
        dunning,
        offerValidUntil,
        billingOfferId,
        billingKind,
        null,
        null);
  }

  /**
   * This document's content as the next version of a numbered offer or cost calculation: the number
   * becomes "{@code base/}" (the server appends the version), the status a draft.
   *
   * @param baseNumber the number without its version suffix, e.g. {@code AN-2026-007}
   * @param typeId the type of the version's group
   * @return the copy to create
   */
  public InvoiceDto asNextVersionOf(String baseNumber, int typeId) {
    return new InvoiceDto(
        null,
        customerId,
        customerName,
        baseNumber + "/",
        de.billery.document.DocumentStatus.DRAFT,
        invoiceDate,
        dueDate,
        netAmount,
        taxRate,
        taxAmount,
        grossAmount,
        null,
        notes,
        typeId,
        items,
        archived,
        workStartDate,
        workEndDate,
        templateId,
        paidAmount,
        null,
        null,
        taxTreatment,
        taxExemptionReason,
        vatGroups,
        null,
        offerValidUntil,
        null,
        null);
  }
}
