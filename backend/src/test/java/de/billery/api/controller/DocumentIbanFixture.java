package de.billery.api.controller;

import static de.billery.api.controller.VatAndEInvoiceTest.BLOCKS;
import static de.billery.api.controller.VatAndEInvoiceTest.item;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Owner;
import de.billery.pdf.FacturXEmbedder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * Test data and readers of the document IBAN tests (one IBAN per document): templates with a
 * payment block and a footer naming {@code {{iban}}}, invoices with a document-specific layout, and
 * the IBAN as the page, the attached CII and the XRechnung state it.
 */
final class DocumentIbanFixture {

  /** The IBAN of the company profile ({@link TestFixtures#owner()}). */
  static final String PROFILE = "DE02120300000000202051";

  /** Another valid IBAN, entered in a payment block. */
  static final String OTHER = "DE89370400440532013000";

  /** A third valid IBAN, for changes after issuing. */
  static final String THIRD = "DE44500105175407324931";

  /** Label the payment block prints before its IBAN. */
  static final String PAYMENT = "IBAN: ";

  /** Text of the footer before {@code {{iban}}}: never confused with the payment block. */
  static final String FOOTER = "Bankverbindung ";

  static final int INVOICE = 1;
  private static final int SENT = 2;

  private DocumentIbanFixture() {}

  /**
   * Blocks with lines, totals, the given payment blocks and a footer naming {@code {{iban}}}.
   *
   * @param paymentIbans the IBAN field of each payment block (none: no payment block)
   * @return the blocks as JSON
   */
  static String blocks(String... paymentIbans) {
    StringBuilder json = new StringBuilder(BLOCKS.substring(0, BLOCKS.length() - 1));
    int order = 10;
    for (String iban : paymentIbans) {
      json.append(",{\"id\":\"p")
          .append(order)
          .append("\",\"type\":\"payment\",\"order\":")
          .append(order++)
          .append(",\"data\":{\"paymentMethod\":\"Überweisung\",\"bankName\":\"Bank\",")
          .append("\"iban\":\"")
          .append(iban)
          .append("\",\"bic\":\"\",\"reference\":\"\"},\"config\":{\"showBic\":false}}");
    }
    json.append(",{\"id\":\"f\",\"type\":\"footer\",\"order\":99,\"data\":{\"text\":\"")
        .append(FOOTER)
        .append("{{iban}}\",\"website\":\"\",\"registrationNumber\":\"\",\"taxNumber\":\"\"},")
        .append("\"config\":{\"layout\":\"centered\"}}]");
    return json.toString();
  }

  /**
   * Stores a document's own layout (a document-specific template).
   *
   * @param blocks its blocks
   * @return the stored template
   */
  static InvoiceTemplate ownLayout(String blocks) {
    InvoiceTemplate template = new InvoiceTemplate();
    template.setName("Eigenes Layout");
    template.setDocumentTypeId(INVOICE);
    template.setBlocks(blocks);
    template.setDocumentSpecific(true);
    return TestWiring.templateRepository().save(template);
  }

  /**
   * Creates an invoice draft with one line, due 20 days ago (a dunning letter may follow).
   *
   * @param customerId the customer
   * @param templateId its own layout, or {@code null} for the company template
   * @return the draft
   */
  static InvoiceDto draft(int customerId, Integer templateId) {
    LocalDate today = LocalDate.now();
    return TestWiring.invoiceController()
        .createInvoice(
            TestFixtures.invoiceDto(customerId)
                .documentTypeId(INVOICE)
                .invoiceDate(today.minusDays(30))
                .workStartDate(today.minusDays(30))
                .dueDate(today.minusDays(20))
                .templateId(templateId)
                .items(List.of(item("Beratung", 1, 100, "Std", 19)))
                .build());
  }

  static InvoiceDto issue(int id) {
    return TestWiring.invoiceController()
        .updateInvoiceStatus(id, new StatusChangeRequest(SENT, null, null))
        .getBody();
  }

  /**
   * Changes the IBAN of the company profile.
   *
   * @param iban the new IBAN
   */
  static void profileIban(String iban) {
    Owner owner = TestWiring.ownerRepository().findOwner();
    owner.setIban(iban);
    TestWiring.ownerRepository().update(owner);
  }

  static byte[] pdf(int id) throws Exception {
    return TestWiring.invoiceController().downloadInvoicePdf(id).getBody().getContentAsByteArray();
  }

  static String page(byte[] pdf) throws IOException {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(document);
    }
  }

  /** The IBANs (BT-84) of the CII attached to the PDF; empty without attachment. */
  static List<String> ciiIbans(byte[] pdf) throws IOException {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      var names = document.getDocumentCatalog().getNames();
      if (names == null || names.getEmbeddedFiles() == null) {
        return List.of();
      }
      String xml =
          new String(
              names
                  .getEmbeddedFiles()
                  .getNames()
                  .get(FacturXEmbedder.FILE_NAME)
                  .getEmbeddedFile()
                  .toByteArray(),
              StandardCharsets.UTF_8);
      return all(xml, "<ram:IBANID>([^<]*)</ram:IBANID>");
    }
  }

  /** The IBANs (BT-84) of the XRechnung download. */
  static List<String> ublIbans(int id) {
    String xml =
        new String(
            TestWiring.invoiceController().downloadXRechnung(id).getBody(), StandardCharsets.UTF_8);
    return all(xml, "<cac:PayeeFinancialAccount>\\s*<cbc:ID>([^<]*)</cbc:ID>");
  }

  /**
   * The IBANs the payment block prints ({@code IBAN: …} lines of the page), without spaces and in
   * upper case, so a grouped or lower-case print still names the account it stands for.
   */
  static List<String> paymentIbans(String page) {
    return all(page, "(?m)^\\s*IBAN:[ \\t]*(\\S[^\\r\\n]*)$").stream()
        .map(iban -> iban.replaceAll("\\s", "").toUpperCase(java.util.Locale.ROOT))
        .toList();
  }

  private static List<String> all(String text, String regex) {
    Matcher matcher = Pattern.compile(regex).matcher(text);
    List<String> found = new java.util.ArrayList<>();
    while (matcher.find()) {
      found.add(matcher.group(1).trim());
    }
    return found;
  }
}
