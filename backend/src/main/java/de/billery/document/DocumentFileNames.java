package de.billery.document;

import de.billery.data.Dunning;
import de.billery.data.Invoice;
import de.billery.repository.DunningRepository;
import org.springframework.stereotype.Component;

/**
 * File names of a document's downloads and mail attachments: {@code <Typ>_<Nummer>.pdf} and {@code
 * XRechnung_<Nummer>.xml}. A dunning (#70) has no number of its own; it is named after its stage,
 * the dunned invoice and its date, e.g. {@code 1_Mahnung_RE-2026-001_2026-12-06.pdf}.
 */
@Component
public class DocumentFileNames {

  private final DocumentStrategyRegistry registry;
  private final DunningRepository dunnings;

  /**
   * Creates the component.
   *
   * @param registry the document names
   * @param dunnings the stage and invoice of a dunning
   */
  public DocumentFileNames(DocumentStrategyRegistry registry, DunningRepository dunnings) {
    this.registry = registry;
    this.dunnings = dunnings;
  }

  /**
   * @param invoice the document
   * @return the file name of its PDF
   */
  public String pdf(Invoice invoice) {
    if (invoice.getDocumentTypeId() == DocumentType.DUNNING) {
      Dunning dunning = dunnings.findById(invoice.getId());
      if (dunning != null) {
        return dunning.stage().fileLabel()
            + "_"
            + safe(dunning.invoiceNumber())
            + "_"
            + dunning.date()
            + ".pdf";
      }
    }
    return registry.getStrategy(invoice.getDocumentTypeId()).getDisplayName()
        + "_"
        + safe(invoice.getFormattedInvoiceNumber())
        + ".pdf";
  }

  /**
   * @param invoice the document
   * @param extension {@code docx} or {@code odt}
   * @return the file name of its word-processor copy: the PDF's name with that extension
   */
  public String withExtension(Invoice invoice, String extension) {
    String pdf = pdf(invoice);
    return pdf.substring(0, pdf.length() - ".pdf".length()) + "." + extension;
  }

  /**
   * @param invoice the invoice or credit note
   * @return the file name of its XRechnung
   */
  public static String xml(Invoice invoice) {
    return "XRechnung_" + safe(invoice.getFormattedInvoiceNumber()) + ".xml";
  }

  /** Keeps letters, digits, dot, underscore and dash; anything else becomes an underscore. */
  static String safe(String number) {
    return (number == null ? "" : number).replaceAll("[^A-Za-z0-9._-]", "_");
  }
}
