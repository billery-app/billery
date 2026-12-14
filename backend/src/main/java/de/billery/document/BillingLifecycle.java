package de.billery.document;

import de.billery.api.error.RequestErrorCode;
import de.billery.data.BillingSnapshot.Kind;
import de.billery.data.Invoice;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.InvoiceRepository;

/** Rules shared by ordinary document writes and the billing workflow, under the offer lock. */
final class BillingLifecycle {
  private BillingLifecycle() {}

  /** Never replace the lines whose positions a stage references or convert the whole job twice. */
  static void requireIndependent(InvoiceRepository invoices, Invoice source) {
    if (source.getBilling() != null
        || source.getDocumentTypeId() == DocumentType.OFFER
            && !invoices.stages(source.getId()).isEmpty()) {
      throw new DocumentStateException(RequestErrorCode.BILLING_LOCKED.with());
    }
  }

  /**
   * A final draft already quotes the exact advances. Changes require deleting or cancelling it
   * first.
   */
  static void beforeCorrection(InvoiceRepository invoices, Invoice invoice, boolean paymentOnly) {
    if (invoice.getBilling() == null
        || invoice.getParentInvoiceId() == 0
        || invoice.getDocumentTypeId() == DocumentType.FINAL_INVOICE
        || invoice.getDocumentStatusId() == DocumentStatus.CANCELLED
        || paymentOnly && invoice.getBilling().kind() == Kind.PARTIAL) {
      return;
    }
    for (Invoice stage : invoices.stages(invoice.getParentInvoiceId())) {
      if (stage.getDocumentStatusId() == DocumentStatus.CANCELLED) {
        continue;
      }
      if (stage.getDocumentTypeId() == DocumentType.FINAL_INVOICE) {
        throw new DocumentStateException(RequestErrorCode.BILLING_CLOSED.with());
      }
      if (!paymentOnly && stage.getDocumentStatusId() == DocumentStatus.DRAFT) {
        throw new DocumentStateException(RequestErrorCode.BILLING_DRAFT.with());
      }
    }
  }

  /**
   * Close on issue and reopen on cancellation. A fully prepaid settlement needs no fake payment.
   */
  static void settle(
      InvoiceRepository invoices,
      DocumentHistoryRepository history,
      Invoice invoice,
      boolean issue,
      boolean fullyPaid) {
    if (invoice.getBilling() == null || invoice.getBilling().kind() != Kind.FINAL) {
      return;
    }
    int offer = invoice.getParentInvoiceId();
    if (issue) {
      invoices.setConvertedToInvoiceId(offer, invoice.getId());
      if (fullyPaid) {
        invoices.updateStatus(invoice.getId(), DocumentStatus.PAID, invoice.getInvoiceDate());
        invoice.setDocumentStatusId(DocumentStatus.PAID);
        invoice.setPaidDate(invoice.getInvoiceDate());
      }
    } else {
      invoices.clearConvertedLink(offer);
    }
    int status = issue ? DocumentStatus.CONVERTED : DocumentStatus.ACCEPTED;
    invoices.updateStatus(offer, status, null);
    history.log(
        offer,
        DocumentHistoryRepository.ACTION_STATUS_CHANGED,
        (issue ? "Schlussrechnung " : "Storno der Schlussrechnung ") + invoice.getDocumentNumber());
  }
}
