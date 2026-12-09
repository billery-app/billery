package de.billery.document;

import de.billery.data.Invoice;
import de.billery.data.PartySnapshot;
import de.billery.pdf.TemplateBasedPdfGenerator;
import de.billery.repository.InvoiceRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.stereotype.Component;

/**
 * Freezes what an issued document shows (GoBD): its rendered HTML, which the PDF download serves
 * from then on, and the seller and buyer data. Used when an invoice is issued or cancelled ({@link
 * InvoiceLifecycleService}) and when a dunning is created ({@link DunningService}); both run inside
 * the caller's transaction, so a rendering problem rolls the whole step back.
 */
@Component
public class DocumentSnapshots {

  private final InvoiceRepository invoiceRepository;
  private final TemplateBasedPdfGenerator pdfGenerator;

  /**
   * Creates the component.
   *
   * @param invoiceRepository stores the snapshots
   * @param pdfGenerator renders the HTML
   */
  public DocumentSnapshots(
      InvoiceRepository invoiceRepository, TemplateBasedPdfGenerator pdfGenerator) {
    this.invoiceRepository = invoiceRepository;
    this.pdfGenerator = pdfGenerator;
  }

  /**
   * Renders and stores the snapshot that the PDF download serves from now on. Unlike drafts, an
   * issued document must have one, so a rendering problem aborts the transaction.
   *
   * @param invoice the issued document; its rendered HTML is set too
   * @throws UncheckedIOException if rendering fails
   */
  public void freezeSnapshot(Invoice invoice) {
    try {
      String html = pdfGenerator.generateInvoiceHtml(invoice);
      invoice.setRenderedHtml(html);
      invoiceRepository.updateRenderedHtml(invoice.getId(), html);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Stores the frozen seller and buyer data of an issued document.
   *
   * @param invoice the issued document; its party snapshot is set too
   * @param parties the data to freeze
   */
  public void freezeParties(Invoice invoice, PartySnapshot parties) {
    String json = parties.toJson();
    invoice.setPartySnapshot(json);
    invoiceRepository.updatePartySnapshot(invoice.getId(), json);
  }
}
