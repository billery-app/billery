package de.billery.repository;

import static de.billery.db.DatabaseUtils.emptyToNull;
import static de.billery.repository.BaseRepository.dateOrNull;

import de.billery.data.Invoice;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Named parameters for the document writes in {@link InvoiceRepository}. */
final class InvoiceColumns {
  private InvoiceColumns() {}

  /** Only insertion sets the cancellation link, parent and billing snapshot. */
  static JdbcClient.StatementSpec forInsert(JdbcClient.StatementSpec spec, Invoice invoice) {
    return shared(spec, invoice)
        .param(
            "cancelsInvoiceId",
            invoice.getCancelsInvoiceId() > 0 ? invoice.getCancelsInvoiceId() : null)
        .param("parent", invoice.getParentInvoiceId() > 0 ? invoice.getParentInvoiceId() : null)
        .param("billing", invoice.getBilling() == null ? null : invoice.getBilling().toJson());
  }

  /**
   * Binds the document columns shared by insert and update. Empty strings are stored as NULL (an
   * empty document number would collide on the unique index), the percentage tax rate as a
   * fraction, and the ISO date strings of the entity as typed dates.
   */
  static JdbcClient.StatementSpec shared(JdbcClient.StatementSpec spec, Invoice invoice) {
    return spec.param("customerId", invoice.getCustomerId())
        .param("invoiceDate", dateOrNull(invoice.getInvoiceDate()))
        .param("dueDate", dateOrNull(invoice.getDueDate()))
        .param("totalPrice", invoice.getTotalPrice())
        .param("taxRate", invoice.getTaxRate().movePointLeft(2))
        .param("paidDate", dateOrNull(invoice.getPaidDate()))
        .param("notes", emptyToNull(invoice.getNotes()))
        .param("documentNumber", emptyToNull(invoice.getDocumentNumber()))
        .param("documentTypeId", invoice.getDocumentTypeId())
        .param("documentStatusId", invoice.getDocumentStatusId())
        .param("version", invoice.getVersion())
        .param("isLatest", invoice.getIsLatest())
        .param("versionGroupId", invoice.getVersionGroupId())
        .param("renderedHtml", emptyToNull(invoice.getRenderedHtml()))
        .param("workStartDate", dateOrNull(invoice.getWorkStartDate()))
        .param("workEndDate", dateOrNull(invoice.getWorkEndDate()))
        .param("templateId", invoice.getTemplateId())
        .param("taxTreatment", invoice.getTaxTreatment())
        .param("taxExemptionReason", emptyToNull(invoice.getTaxExemptionReason()))
        .param("offerValidUntil", dateOrNull(invoice.getOfferValidUntil()))
        .param(
            "cashDiscountPercent",
            invoice.getCashDiscount() == null ? null : invoice.getCashDiscount().percent())
        .param(
            "cashDiscountDays",
            invoice.getCashDiscount() == null ? null : invoice.getCashDiscount().days());
  }
}
