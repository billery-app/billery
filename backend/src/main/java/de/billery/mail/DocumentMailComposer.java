package de.billery.mail;

import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.data.Invoice;
import de.billery.data.MailAccount;
import de.billery.document.DocumentFileNames;
import de.billery.document.DocumentPdfService;
import de.billery.einvoice.EInvoiceService;
import de.billery.pdf.TemplateBasedPdfGenerator;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Resolves the send dialog's variables and builds the outgoing message with its attachments. */
final class DocumentMailComposer {
  /** Variables that a draft invoice cannot fill yet: its number comes with issuing. */
  private static final List<String> NUMBER_VARIABLES =
      List.of("rechnungsnummer", "invoice_number", "verwendungszweck");

  private final TemplateBasedPdfGenerator generator;
  private final DocumentPdfService pdfs;
  private final EInvoiceService eInvoices;
  private final DocumentFileNames fileNames;

  DocumentMailComposer(
      TemplateBasedPdfGenerator generator,
      DocumentPdfService pdfs,
      EInvoiceService eInvoices,
      DocumentFileNames fileNames) {
    this.generator = generator;
    this.pdfs = pdfs;
    this.eInvoices = eInvoices;
    this.fileNames = fileNames;
  }

  /** Builds the message after any issuing step so the final number is available. */
  MailMessage message(
      Invoice invoice,
      MailAccount account,
      List<String> to,
      List<String> cc,
      MailTemplateService.Template content,
      DocumentMailService.Request request) {
    MailMessage message = new MailMessage();
    message.setToAll(to);
    message.setCc(cc);
    if (request.wantsCopy()) {
      message.setBcc(List.of(account.fromAddress()));
    }
    String subject = generator.resolvePlainText(content.subject(), invoice).trim();
    if (subject.isEmpty() || MailAddresses.hasControlCharacters(subject)) {
      throw new BadRequestException(ErrorCode.SEND_SUBJECT_EMPTY.with());
    }
    message.setSubject(subject);
    message.setText(generator.resolvePlainText(content.text(), invoice));
    try {
      message.addAttachment(
          new MailAttachment(fileNames.pdf(invoice), pdfs.pdf(invoice), "application/pdf"));
    } catch (RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("The PDF of document " + invoice.getId() + " failed", e);
    }
    if (request.wantsXRechnung()) {
      message.addAttachment(
          new MailAttachment(
              DocumentFileNames.xml(invoice),
              eInvoices.xrechnung(invoice.getId()).getBytes(StandardCharsets.UTF_8),
              "application/xml"));
    }
    return message;
  }

  /**
   * Resolves the variables; for an invoice draft the number variables stay, so they are filled with
   * the number it gets when it is issued.
   */
  String resolve(String text, Invoice invoice, boolean keepNumber) {
    if (!keepNumber) {
      return generator.resolvePlainText(text, invoice);
    }
    String protectedText = text;
    Map<String, String> markers = new java.util.LinkedHashMap<>();
    for (String variable : NUMBER_VARIABLES) {
      String marker = "\u0000" + variable + "\u0000";
      markers.put(marker, "{{" + variable + "}}");
      protectedText = protectedText.replaceAll("\\{\\{\\s*" + variable + "\\s*}}", marker);
    }
    String resolved = generator.resolvePlainText(protectedText, invoice);
    for (Map.Entry<String, String> entry : markers.entrySet()) {
      resolved = resolved.replace(entry.getKey(), entry.getValue());
    }
    return resolved;
  }
}
