package de.billery.pdf;

import de.billery.data.Customer;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Owner;
import de.billery.document.DocumentType;
import de.billery.repository.OwnerRepository;
import de.billery.storage.FileStorage;
import java.util.List;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.xhtmlrenderer.pdf.ITextRenderer;

/**
 * Lays out a template for the DOCX / ODT export the way its PDF preview is laid out: same blocks,
 * same CSS, the preview's sample line items and totals. The caller hands in a template whose text
 * fields are already marked and whose {@code {{variables}}} are masked ({@code
 * template.export.ExportMarkers}), so the renderer prints the placeholders instead of sample data
 * and the export can find each field again. The company data is not needed: every variable is
 * masked, and a missing company only means no logo from it.
 */
@Component
public class TemplateExportRenderer {

  private final TemplateBasedPdfGenerator generator;
  private final OwnerRepository owners;
  private final XhtmlToPdf xhtml;

  /**
   * @param generator the PDF generator whose block rendering the export reuses
   * @param owners the company, when there is one (logo settings)
   * @param files the upload directory, the only source of images (logos)
   */
  public TemplateExportRenderer(
      TemplateBasedPdfGenerator generator, OwnerRepository owners, FileStorage files) {
    this.generator = generator;
    this.owners = owners;
    this.xhtml = new XhtmlToPdf(files);
  }

  /**
   * The laid-out template.
   *
   * @param renderer the renderer after layout: its root box carries the computed styles and widths
   * @param document the XHTML the boxes belong to
   */
  public record Layout(ITextRenderer renderer, Document document) {}

  /**
   * Renders and lays out a template with the preview's sample data.
   *
   * @param marked the template, its fields marked and its variables masked
   * @return the layout
   * @throws Exception if the template cannot be rendered or laid out
   */
  public Layout layout(InvoiceTemplate marked) throws Exception {
    List<InvoiceItem> items = PreviewSamples.items();
    Invoice invoice = PreviewSamples.invoice(marked.getDocumentTypeId(), items);
    Customer customer = PreviewSamples.customer();
    InvoiceTemplate template =
        marked.getDocumentTypeId() == DocumentType.DUNNING
            ? DunningRendering.withSampleValues(marked)
            : marked;
    List<Owner> all = owners.findAll();
    // every variable is masked, so the company only matters if a renderer reads it directly
    Owner owner = all.isEmpty() ? null : all.get(0);
    String html = generator.generateHtmlFromBlocks(template, invoice, customer, owner, items, true);
    return layout(html);
  }

  /**
   * Lays out a rendered document (the XHTML its PDF shows) for the DOCX / ODT export.
   *
   * @param html the document's XHTML
   * @return the layout
   * @throws Exception if it cannot be laid out
   */
  public Layout layout(String html) throws Exception {
    ITextRenderer renderer = xhtml.laidOut(XhtmlToPdf.fixSelfClosingTags(html), false);
    return new Layout(renderer, renderer.getDocument());
  }
}
