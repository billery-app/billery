package de.billery.pdf;

import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import java.util.List;
import java.util.logging.Logger;

/** Page layout and XHTML envelope shared by the snapshot and template preview. */
final class DocumentPage {
  private static final Logger LOGGER = Logger.getLogger(DocumentPage.class.getName());

  private DocumentPage() {}

  /** Wrap the rendered rows with document margins, styles and an escaped title. */
  static String wrap(InvoiceTemplate template, Invoice invoice, String bodyContent) {
    String cssContent = template.getCssContent() != null ? template.getCssContent() : "";
    StringBuilder html = new StringBuilder();
    html.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    html.append(
        "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd\">\n");
    html.append("<html xmlns=\"http://www.w3.org/1999/xhtml\">\n");
    html.append("<head>\n");
    html.append("<meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\"/>\n");
    html.append("<title>")
        .append(TemplateVariables.escapeHtml(invoice.getFormattedInvoiceNumber()))
        .append("</title>\n");

    html.append("<style type=\"text/css\">\n");
    html.append(DocumentCss.BASE);
    html.append(DocumentCss.forStyleElement(cssContent));
    html.append("</style>\n");

    html.append("</head>\n<body>\n");
    html.append("<div class=\"invoice-box\" style=\"padding: ")
        .append(template.getMarginTopMm())
        .append("mm ")
        .append(template.getMarginRightMm())
        .append("mm ")
        .append(template.getMarginBottomMm())
        .append("mm ")
        .append(template.getMarginLeftMm())
        .append("mm;\">\n");
    html.append(bodyContent);
    html.append("</div>\n");
    html.append("</body>\n</html>");

    String htmlString = html.toString();
    htmlString = XhtmlToPdf.fixSelfClosingTags(htmlString);
    LOGGER.fine("PDF Generator: Generated HTML, length: " + htmlString.length());

    return htmlString;
  }

  /**
   * Arranges rendered blocks on the page. Blocks are full width by default; two consecutive blocks
   * with {@code config.width = "half"} share one row (e.g. recipient left, document data right), a
   * half-width block without a partner takes the left half. Rows are tables because Flying Saucer
   * has no flexbox. The editor preview groups blocks the same way ({@code blockModel.ts >
   * layoutRows}).
   *
   * @param rendered HTML of each block, in order
   * @param halfWidth whether each block is half width
   * @return the page body HTML
   */
  static String layoutBlocks(List<String> rendered, List<Boolean> halfWidth) {
    StringBuilder body = new StringBuilder();
    int i = 0;
    while (i < rendered.size()) {
      if (!halfWidth.get(i)) {
        body.append(rendered.get(i));
        i++;
        continue;
      }
      boolean paired = i + 1 < rendered.size() && halfWidth.get(i + 1);
      body.append(
              "<table class=\"block-row\" style=\"width: 100%; border-collapse: collapse; margin: 0;\">")
          .append(
              "<tr><td style=\"width: 50%; vertical-align: top; padding: 0 12px 0 0; border: none;\">")
          .append(rendered.get(i))
          .append(
              "</td><td style=\"width: 50%; vertical-align: top; padding: 0 0 0 12px; border: none;\">")
          .append(paired ? rendered.get(i + 1) : "")
          .append("</td></tr></table>");
      i += paired ? 2 : 1;
    }
    return body.toString();
  }
}
