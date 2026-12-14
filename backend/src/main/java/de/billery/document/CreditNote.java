package de.billery.document;

import de.billery.data.Invoice;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** The credit note mirrors the original receivable, including any settled advances. */
final class CreditNote {
  private CreditNote() {}

  static Invoice from(Invoice invoice, LocalDate today, String number) {
    Invoice creditNote = new Invoice();
    if (invoice.getBilling() != null) {
      creditNote.setBilling(invoice.getBilling().reversed());
    }
    creditNote.setCustomerId(invoice.getCustomerId());
    creditNote.setInvoiceDate(today.toString());
    creditNote.setTotalPrice(invoice.getTotalPrice());
    // The original rate, even if the owner has since become a Kleinunternehmer.
    creditNote.setTaxRate(invoice.getTaxRate());
    creditNote.setNotes(
        "Stornorechnung zur Rechnung "
            + invoice.getFormattedInvoiceNumber()
            + " vom "
            + LocalDate.parse(invoice.getInvoiceDate())
                .format(DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN)));
    creditNote.setDocumentNumber(number);
    creditNote.setDocumentTypeId(DocumentType.CREDIT_NOTE);
    creditNote.setDocumentStatusId(DocumentStatus.SENT);
    creditNote.setWorkStartDate(invoice.getWorkStartDate());
    creditNote.setWorkEndDate(invoice.getWorkEndDate());
    creditNote.setCancelsInvoiceId(invoice.getId());
    // Same tax treatment as the invoice it reverses.
    creditNote.setTaxTreatment(invoice.getTaxTreatment());
    creditNote.setTaxExemptionReason(invoice.getTaxExemptionReason());
    return creditNote;
  }
}
