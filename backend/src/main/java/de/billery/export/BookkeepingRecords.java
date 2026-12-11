package de.billery.export;

import de.billery.data.Invoice;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.repository.InvoiceRepository;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * The documents a period hands to the tax office or the tax adviser: issued invoices (also partial
 * and final ones) and credit notes whose document date lies in the period, by date and then number.
 * Drafts, offers, cost calculations and dunning letters are no bookkeeping records. The export for
 * the tax audit ({@link GobdExportService}) and the DATEV booking batch take the same documents, so
 * both always show the same set.
 */
public final class BookkeepingRecords {

  private BookkeepingRecords() {}

  /**
   * @param invoices the documents
   * @param from the first document date (inclusive; the period is filtered in SQL)
   * @param to the last document date (inclusive)
   * @return the records of the period, by date and then number
   */
  public static List<Invoice> issuedIn(InvoiceRepository invoices, LocalDate from, LocalDate to) {
    return invoices.findByInvoiceDateBetween(from, to).stream()
        .filter(doc -> DocumentType.isBookkeepingRecord(doc.getDocumentTypeId()))
        .filter(doc -> doc.getDocumentStatusId() != DocumentStatus.DRAFT)
        .sorted(
            Comparator.comparing(Invoice::getInvoiceDate).thenComparing(Invoice::getDocumentNumber))
        .toList();
  }
}
