package de.billery.pdf;

import java.util.Map;

/**
 * The text blocks of a document as XHTML: payment details, footer and notes (#84, out of {@link
 * TemplateBasedPdfGenerator}). Every field passes through {@link TemplateVariables#substitute}, so
 * it is resolved and escaped once. Mirrors {@code blockRegistry.ts}.
 */
final class TextBlocks {

  private TextBlocks() {}

  static String renderPayment(
      Map<String, Object> data,
      Map<String, Object> config,
      TemplateVariables.VariableContext vars,
      String giroCode) {
    String paymentMethod = BlockConfig.text(data, "paymentMethod", "");
    String bankName = BlockConfig.text(data, "bankName", "");
    String iban = BlockConfig.text(data, "iban", "");
    String bic = BlockConfig.text(data, "bic", "");
    String reference = BlockConfig.text(data, "reference", "");
    Boolean showBic = BlockConfig.flag(config, "showBic", true);

    paymentMethod = TemplateVariables.substitute(paymentMethod, vars);
    bankName = TemplateVariables.substitute(bankName, vars);
    iban = TemplateVariables.substitute(iban, vars);
    bic = TemplateVariables.substitute(bic, vars);
    reference = TemplateVariables.substitute(reference, vars);

    StringBuilder html = new StringBuilder();
    html.append(
        "<div class=\"payment-block\" style=\"margin-top: 40px; padding: 20px; background: #f9fafb; border-radius: 8px;\">");
    if (giroCode != null) {
      html.append(
          "<table style=\"width: 100%; border-collapse: collapse; page-break-inside: avoid;\"><tbody><tr><td style=\"padding: 0;\">");
    }
    double paymentFs = BlockConfig.fontSize(config, 10.5);
    html.append("<h3 style=\"margin: 0 0 15px 0; font-size: ")
        .append(BlockConfig.points(Math.max(6, paymentFs - 2)))
        .append("; font-weight: 700; text-transform: uppercase; color: #6b7280;\">")
        .append("Zahlungsinformationen</h3>");
    html.append("<div style=\"")
        .append(BlockConfig.bodyStyle(config, 10.5, "#1f2937"))
        .append(" line-height: 1.8;\">");

    if (paymentMethod != null && !paymentMethod.isEmpty()) {
      html.append("<div><strong>Zahlungsart:</strong> ").append(paymentMethod).append("</div>");
    }
    if (bankName != null && !bankName.isEmpty()) {
      html.append("<div><strong>Bank:</strong> ").append(bankName).append("</div>");
    }
    if (iban != null && !iban.isEmpty()) {
      html.append("<div><strong>IBAN:</strong> ").append(iban).append("</div>");
    }
    if (showBic && bic != null && !bic.isEmpty()) {
      html.append("<div><strong>BIC:</strong> ").append(bic).append("</div>");
    }
    if (reference != null && !reference.isEmpty()) {
      html.append("<div><strong>Verwendungszweck:</strong> ").append(reference).append("</div>");
    }

    html.append("</div>");
    if (giroCode != null) {
      html.append("</td><td style=\"width: 30mm; padding: 0; vertical-align: middle;\">")
          .append("<img class=\"giro-code\" src=\"")
          .append(giroCode)
          .append(
              "\" alt=\"GiroCode\" style=\"width: 30mm; height: 30mm;\" /></td></tr></tbody></table>");
    }
    html.append("</div>");

    return html.toString();
  }

  static String renderFooter(
      Map<String, Object> data,
      Map<String, Object> config,
      TemplateVariables.VariableContext vars) {
    String text = BlockConfig.text(data, "text", "");
    String website = BlockConfig.text(data, "website", "");
    String registrationNumber = BlockConfig.text(data, "registrationNumber", "");
    String taxNumber = BlockConfig.text(data, "taxNumber", "");
    String layout = BlockConfig.text(config, "layout", "centered");

    text = TemplateVariables.substitute(text, vars);
    website = TemplateVariables.substitute(website, vars);
    registrationNumber = TemplateVariables.substitute(registrationNumber, vars);
    taxNumber = TemplateVariables.substitute(taxNumber, vars);

    StringBuilder html = new StringBuilder();
    html.append(
            "<div class=\"footer\" style=\"margin-top: 60px; padding-top: 20px; border-top: 1px solid #eee; ")
        .append(BlockConfig.bodyStyle(config, 9, "#9ca3af"))
        .append(" text-align: ")
        .append("centered".equals(layout) ? "center" : "left")
        .append(";\">");

    if (text != null && !text.isEmpty()) {
      html.append("<p style=\"margin: 0 0 10px 0;\">").append(text).append("</p>");
    }
    if (website != null && !website.isEmpty()) {
      html.append("<p style=\"margin: 0 0 5px 0;\">").append(website).append("</p>");
    }
    if (registrationNumber != null && !registrationNumber.isEmpty()) {
      html.append("<p style=\"margin: 0 0 5px 0;\">Registernummer: ")
          .append(registrationNumber)
          .append("</p>");
    }
    if (taxNumber != null && !taxNumber.isEmpty()) {
      html.append("<p style=\"margin: 0;\">Steuernummer: ").append(taxNumber).append("</p>");
    }

    html.append("</div>");

    return html.toString();
  }

  static String renderNotesBlock(
      Map<String, Object> data,
      Map<String, Object> config,
      TemplateVariables.VariableContext vars) {
    Boolean showTitle = BlockConfig.flag(config, "showTitle", true);
    Boolean showBox = BlockConfig.flag(config, "showBox", true);
    String title = TemplateVariables.escapeHtml(BlockConfig.text(config, "title", "Notizen"));
    String backgroundColor =
        BlockConfig.safeColor(BlockConfig.text(config, "backgroundColor", ""), "#fef3c7");
    String borderColor =
        BlockConfig.safeColor(BlockConfig.text(config, "borderColor", ""), "#f59e0b");
    double notesFs = BlockConfig.fontSize(config, 9.5);
    double titleSize = Math.max(7, notesFs);

    String content = BlockConfig.text(data, "content", "");
    content = TemplateVariables.replace(content, vars);

    if (content.isEmpty()) {
      return "";
    }

    StringBuilder html = new StringBuilder();
    if (showBox) {
      html.append("<div style=\"margin-top: 30px; padding: 12px 16px; background-color: ")
          .append(backgroundColor)
          .append("; border-left: 4px solid ")
          .append(borderColor)
          .append("; border-radius: 4px;\">");
    } else {
      html.append("<div style=\"margin-top: 30px;\">");
    }
    if (showTitle) {
      html.append("<p style=\"margin: 0; font-size: ")
          .append(BlockConfig.points(titleSize))
          .append("; color: #92400e; font-weight: 600;\">")
          .append(title)
          .append("</p>");
    }
    html.append("<p style=\"margin: 4px 0 0 0; ")
        .append(BlockConfig.bodyStyle(config, 9.5, "#78350f"))
        .append(" white-space: pre-wrap;\">")
        .append(content.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
        .append("</p>");
    html.append("</div>");
    return html.toString();
  }
}
