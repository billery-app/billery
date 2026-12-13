package de.billery.pdf;

import de.billery.data.Invoice;
import de.billery.document.DocumentDeadline;
import de.billery.document.DocumentStrategyRegistry;
import de.billery.document.DocumentType;
import de.billery.repository.InvoiceRepository;
import de.billery.storage.FileStorage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.imageio.ImageIO;

/**
 * The blocks at the top of a document as XHTML: the header with company name and logo, the sender
 * and recipient address, and the document data (number, date, due date, the invoice a credit note
 * cancels, service date or period). Out of {@link TemplateBasedPdfGenerator} (#84). Mirrors {@code
 * blockRegistry.ts}.
 */
final class HeaderBlocks {

  private static final Logger LOGGER = Logger.getLogger(HeaderBlocks.class.getName());

  /** Largest logo box in the PDF, in CSS pixels. */
  private static final int LOGO_MAX_WIDTH = 200;

  private static final int LOGO_MAX_HEIGHT = 80;

  private final FileStorage files;
  private final InvoiceRepository invoiceRepository;
  private final DocumentStrategyRegistry strategies;

  /**
   * @param files the upload directory, for the logo's size
   * @param invoiceRepository finds the invoice a credit note cancels
   * @param strategies name the document number per type ("Rechnungsnummer", "Angebotsnummer")
   */
  HeaderBlocks(
      FileStorage files, InvoiceRepository invoiceRepository, DocumentStrategyRegistry strategies) {
    this.files = files;
    this.invoiceRepository = invoiceRepository;
    this.strategies = strategies;
  }

  String renderHeader(
      Map<String, Object> data,
      Map<String, Object> config,
      TemplateVariables.VariableContext vars) {
    String companyName = BlockConfig.text(data, "companyName", "");
    String companySlogan = BlockConfig.text(data, "companySlogan", "");
    String logoUrl = BlockConfig.text(data, "logoUrl", "");
    Boolean showSlogan = BlockConfig.flag(config, "showSlogan", true);
    String logoAlignment = BlockConfig.text(config, "logoAlignment", "left");
    double fs = BlockConfig.fontSize(config, 21);
    String fc = BlockConfig.fontColor(config, "#2563eb");
    String ff = BlockConfig.fontFamily(config, "Inter");

    companyName = TemplateVariables.substitute(companyName, vars);
    companySlogan = TemplateVariables.substitute(companySlogan, vars);

    String imgTag = "";
    if (logoUrl != null && !logoUrl.isEmpty()) {
      imgTag =
          "<img src=\""
              + TemplateVariables.escapeHtml(logoUrl)
              + "\" alt=\"Logo\" style=\""
              + logoSizeStyle(logoUrl)
              + "\"/>";
    }

    String h1Style =
        "margin: 0; font-size: "
            + BlockConfig.points(fs)
            + "; color: "
            + fc
            + "; font-family: "
            + ff
            + ", "
            + BlockConfig.genericFontFamily(ff)
            + ";";
    String sloganPt = BlockConfig.points(Math.max(6, fs - 6));

    StringBuilder html = new StringBuilder();
    html.append("<div class=\"header\" style=\"margin-bottom: 40px;\">");

    if ("top".equals(logoAlignment)) {
      if (!imgTag.isEmpty()) {
        html.append("<div style=\"text-align: center; margin-bottom: 10px;\">")
            .append(imgTag)
            .append("</div>");
      }
      html.append("<div class=\"brand\">");
    } else if ("right".equals(logoAlignment)) {
      html.append("<table style=\"width: 100%; border-collapse: collapse; margin: 0;\"><tr>");
      html.append(
          "<td style=\"vertical-align: middle; padding: 0; border: none;\"><div class=\"brand\">");
    } else {
      html.append("<table style=\"width: 100%; border-collapse: collapse; margin: 0;\"><tr>");
      if (!imgTag.isEmpty()) {
        html.append(
                "<td style=\"width: 1%; vertical-align: middle; padding: 0 20px 0 0; border: none;\">")
            .append(imgTag)
            .append("</td>");
      }
      html.append(
          "<td style=\"vertical-align: middle; padding: 0; border: none;\"><div class=\"brand\">");
    }

    html.append("<h1 style=\"").append(h1Style).append("\">").append(companyName).append("</h1>");
    if (showSlogan && companySlogan != null && !companySlogan.isEmpty()) {
      html.append("<p style=\"margin: 5px 0 0 0; color: #6b7280; font-size: ")
          .append(sloganPt)
          .append(";\">")
          .append(companySlogan)
          .append("</p>");
    }
    html.append("</div>");

    if ("right".equals(logoAlignment)) {
      html.append("</td>");
      html.append(
              "<td style=\"width: 1%; text-align: right; vertical-align: middle; padding: 0; border: none;\">")
          .append(imgTag)
          .append("</td>");
      html.append("</tr></table>");
    } else if (!"top".equals(logoAlignment)) {
      html.append("</td></tr></table>");
    }

    html.append("</div>");
    return html.toString();
  }

  String renderAddress(
      Map<String, Object> data,
      Map<String, Object> config,
      TemplateVariables.VariableContext vars) {
    String role = BlockConfig.text(data, "role", "sender");
    Boolean showLabels = BlockConfig.flag(config, "showLabels", true);
    String label =
        TemplateVariables.escapeHtml(
            BlockConfig.text(config, "label", "sender".equals(role) ? "Absender" : "Empfänger"));

    String name = BlockConfig.text(data, "name", "");
    String address = BlockConfig.text(data, "address", "");
    String email = BlockConfig.text(data, "email", "");
    String phone = BlockConfig.text(data, "phone", "");
    String vatId = BlockConfig.text(data, "vatId", "");

    name = TemplateVariables.substitute(name, vars);
    address = TemplateVariables.substitute(address, vars);
    email = TemplateVariables.substitute(email, vars);
    phone = TemplateVariables.substitute(phone, vars);
    vatId = TemplateVariables.substitute(vatId, vars);

    double fs = BlockConfig.fontSize(config, 10.5);
    String bodyStyle = BlockConfig.bodyStyle(config, 10.5, "#1f2937");
    String labelPt = BlockConfig.points(Math.max(6, fs - 2));

    StringBuilder html = new StringBuilder();
    html.append("<div class=\"address-block\" style=\"margin-bottom: 30px;\">");

    if (showLabels) {
      html.append("<span style=\"font-size: ")
          .append(labelPt)
          .append(
              "; font-weight: 700; text-transform: uppercase; color: #6b7280; display: block; margin-bottom: 8px;\">")
          .append(label)
          .append("</span>");
    }

    html.append("<div style=\"").append(bodyStyle).append("; line-height: 1.6;\">");

    if (name != null && !name.isEmpty()) {
      html.append("<strong>").append(name).append("</strong><br/>");
    }
    if (address != null && !address.isEmpty()) {
      html.append(address.replace("\n", "<br/>")).append("<br/>");
    }
    if (email != null && !email.isEmpty()) {
      html.append(email).append("<br/>");
    }
    if (phone != null && !phone.isEmpty()) {
      html.append(phone).append("<br/>");
    }
    if (vatId != null && !vatId.isEmpty()) {
      html.append("UST-ID: ").append(vatId);
    }

    html.append("</div>");
    html.append("</div>");

    return html.toString();
  }

  String renderInvoiceMeta(
      Map<String, Object> data,
      Map<String, Object> config,
      TemplateVariables.VariableContext vars) {
    Invoice invoice = vars.invoice();
    String invoiceTitle = BlockConfig.text(data, "invoiceTitle", "");
    String invoiceId = BlockConfig.text(data, "invoiceId", "");
    String invoiceDate = BlockConfig.text(data, "invoiceDate", "");
    String dueDate = BlockConfig.text(data, "dueDate", "");
    Boolean showOrderNumber = BlockConfig.flag(config, "showOrderNumber", true);
    String orderNumber = BlockConfig.text(data, "orderNumber", "");
    String leistungsdatum = BlockConfig.text(data, "leistungsdatum", "");
    String leistungszeitraum = BlockConfig.text(data, "leistungszeitraum", "");
    String alignment = BlockConfig.text(config, "alignment", "right");
    String textAlign =
        "left".equals(alignment) ? "left" : "center".equals(alignment) ? "center" : "right";
    double bodyFs = BlockConfig.metaBodyFontSize(config);
    double fs = bodyFs * 12 / 7; // title: 18pt at the default 10.5pt body
    String fc = BlockConfig.fontColor(config, "#1f2937");
    String bodyStyle = BlockConfig.bodyStyle(config, bodyFs, 10.5, "#1f2937");

    invoiceTitle = TemplateVariables.substitute(invoiceTitle, vars);
    invoiceId = TemplateVariables.substitute(invoiceId, vars);
    invoiceDate = TemplateVariables.substitute(invoiceDate, vars);
    dueDate = TemplateVariables.substitute(dueDate, vars);
    orderNumber = TemplateVariables.substitute(orderNumber, vars);
    leistungsdatum = TemplateVariables.substitute(leistungsdatum, vars);
    leistungszeitraum = TemplateVariables.substitute(leistungszeitraum, vars);

    if (invoiceId.isEmpty()) {
      invoiceId = TemplateVariables.escapeHtml(invoice.getFormattedInvoiceNumber());
    }
    if (invoiceDate.isEmpty()) {
      invoiceDate = GermanFormat.date(invoice.getInvoiceDate());
    }
    if (dueDate.isEmpty()) {
      dueDate = GermanFormat.date(DocumentDeadline.dueDate(invoice));
    }
    if (leistungsdatum.isEmpty()) {
      leistungsdatum = GermanFormat.date(invoice.getWorkStartDate());
    }
    if (leistungszeitraum.isEmpty()) {
      leistungszeitraum = GermanFormat.period(invoice.getWorkStartDate(), invoice.getWorkEndDate());
    }

    StringBuilder html = new StringBuilder();
    html.append("<div class=\"invoice-meta-section\" style=\"margin-bottom: 30px;\">");

    if (invoiceTitle != null && !invoiceTitle.isEmpty()) {
      html.append("<h2 style=\"margin: 0 0 16px 0; font-size: ")
          .append(BlockConfig.points(fs))
          .append("; font-weight: 600; color: ")
          .append(fc)
          .append("; text-align: ")
          .append(textAlign)
          .append(";\">")
          .append(invoiceTitle)
          .append("</h2>");
    }

    html.append("<div style=\"")
        .append(bodyStyle)
        .append("; text-align: ")
        .append(textAlign)
        .append(";\">");
    metaLine(html, strategies.getStrategy(invoice.getDocumentTypeId()).getNumberLabel(), invoiceId);
    metaLine(html, "Datum", invoiceDate);
    if (invoice.getCancelsInvoiceId() > 0) {
      // §14 UStG: the Stornorechnung must name the invoice it cancels.
      Invoice cancelled = invoiceRepository.findById(invoice.getCancelsInvoiceId());
      if (cancelled != null) {
        metaLine(
            html,
            "Storno zu Rechnung",
            TemplateVariables.escapeHtml(cancelled.getFormattedInvoiceNumber())
                + " vom "
                + GermanFormat.date(cancelled.getInvoiceDate()));
      }
    } else if (invoice.getDocumentTypeId() == DocumentType.OFFER) {
      // An offer's deadline is its validity; the block's due-date field is for invoices (F5).
      String validUntil = GermanFormat.date(DocumentDeadline.validUntil(invoice));
      if (!validUntil.isEmpty()) {
        metaLine(html, "Gültig bis", validUntil);
      }
    } else if (DocumentDeadline.hasDueDate(invoice.getDocumentTypeId())) {
      metaLine(html, "Fällig am", dueDate);
    }
    if (showOrderNumber && orderNumber != null && !orderNumber.isEmpty()) {
      html.append("<div><strong>Bestellnummer:</strong> ").append(orderNumber).append("</div>");
    }
    if (leistungsdatum != null
        && !leistungsdatum.isEmpty()
        && (leistungszeitraum == null || leistungszeitraum.isEmpty())) {
      metaLine(html, "Leistungsdatum", leistungsdatum);
    }
    if (leistungszeitraum != null && !leistungszeitraum.isEmpty()) {
      metaLine(html, "Leistungszeitraum", leistungszeitraum);
    }
    html.append("</div>");
    html.append("</div>");

    return html.toString();
  }

  /**
   * One line of the document data block: {@code <strong>label:</strong> value}, already escaped.
   */
  private static void metaLine(StringBuilder html, String label, String value) {
    html.append("<div style=\"margin-bottom: 8px;\"><strong>")
        .append(label)
        .append(":</strong> ")
        .append(value)
        .append("</div>");
  }

  /**
   * Explicit size of the logo. Flying Saucer ignores {@code max-width} / {@code max-height} on
   * images, so a logo was printed at its pixel size: a large one overflowed onto its own page. The
   * size is computed from the uploaded file (scaled down to fit the box, never enlarged); for files
   * ImageIO cannot read (SVG) only the height is set and the width follows the aspect ratio.
   *
   * @param logoUrl the stored logo URL
   * @return CSS {@code width} and {@code height} declarations
   */
  String logoSizeStyle(String logoUrl) {
    try {
      Optional<byte[]> logo = files.read(logoUrl);
      if (logo.isPresent()) {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(logo.get()));
        if (image != null && image.getWidth() > 0 && image.getHeight() > 0) {
          double scale =
              Math.min(
                  1.0,
                  Math.min(
                      (double) LOGO_MAX_WIDTH / image.getWidth(),
                      (double) LOGO_MAX_HEIGHT / image.getHeight()));
          return "width: "
              + Math.max(1, (int) Math.round(image.getWidth() * scale))
              + "px; height: "
              + Math.max(1, (int) Math.round(image.getHeight() * scale))
              + "px;";
        }
      }
    } catch (IOException e) {
      // Without the query: a SaaS upload URL carries a signature that opens the file.
      LOGGER.log(
          Level.FINE, "Logo size could not be read: " + logoUrl.replaceFirst("[?#].*$", ""), e);
    }
    return "height: 60px;";
  }
}
