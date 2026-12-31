package de.billery.api.controller;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.StatusChangeRequest;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.text.PDFTextStripper;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * Invoices of a customer with presets (#142), issued like the app does it, and what their PDF, the
 * attached ZUGFeRD XML (CII) and the XRechnung (UBL) say.
 */
public final class PresetDocuments {

  /** The invoice date of every document here; Skonto and due dates count from it. */
  public static final LocalDate DAY = LocalDate.of(2026, 3, 1);

  /** BT-20 payment terms: UBL. */
  public static final String UBL_TERMS = "/*/*[local-name()='PaymentTerms']/*[local-name()='Note']";

  /** BT-20 payment terms: CII. */
  public static final String CII_TERMS =
      "//*[local-name()='SpecifiedTradePaymentTerms']/*[local-name()='Description']";

  /**
   * Receiver address, invoice data, lines, totals, and a footer with the Skonto variables: {@code
   * Skonto {{skonto_prozent}} % bis {{skonto_frist}} ({{skonto_tage}} Tage)}.
   */
  public static final String BLOCKS =
      "[{\"id\":\"a\",\"type\":\"address\",\"order\":1,\"data\":{\"role\":\"receiver\","
          + "\"name\":\"{{kunde}}\",\"address\":\"{{kunde_strasse}}, {{kunde_plz_ort}}\"},"
          + "\"config\":{}},"
          + "{\"id\":\"m\",\"type\":\"invoice-meta\",\"order\":2,\"data\":{},\"config\":{}},"
          + "{\"id\":\"i\",\"type\":\"line-items\",\"order\":3,\"data\":{\"columns\":["
          + "{\"key\":\"description\",\"label\":\"Beschreibung\",\"show\":true},"
          + "{\"key\":\"quantity\",\"label\":\"Menge\",\"show\":true},"
          + "{\"key\":\"rate\",\"label\":\"Preis\",\"show\":true},"
          + "{\"key\":\"amount\",\"label\":\"Gesamt\",\"show\":true}]},\"config\":{}},"
          + "{\"id\":\"t\",\"type\":\"totals\",\"order\":4,\"data\":{},\"config\":{}},"
          + "{\"id\":\"f\",\"type\":\"footer\",\"order\":5,\"data\":{\"text\":"
          + "\"Skonto {{skonto_prozent}} % bis {{skonto_frist}} ({{skonto_tage}} Tage)\"},"
          + "\"config\":{}}]";

  private PresetDocuments() {}

  /**
   * A customer with complete e-invoice data (e-mail, VAT id, Leitweg-ID) at Lieferstraße 5, 10115
   * Berlin: neither street nor town occurs in the company data.
   *
   * @return the DTO without presets
   */
  public static CustomerDto customer() {
    return new CustomerDto(
        null,
        "Max",
        "Kunde",
        "10115",
        "Berlin",
        "Lieferstraße",
        5,
        "",
        "max@kunde.de",
        "DE987654321",
        "",
        "04011000-12345-67");
  }

  /**
   * Creates and issues an invoice dated {@link #DAY}, due 30 days later, with one line.
   *
   * @param customerId the customer
   * @return the issued invoice
   */
  public static int issueInvoice(int customerId) {
    InvoiceController invoices = TestWiring.invoiceController();
    int draft =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(customerId)
                    .invoiceDate(DAY)
                    .dueDate(DAY.plusDays(30))
                    .workStartDate(DAY)
                    .documentTypeId(1)
                    .items(
                        List.of(
                            TestFixtures.line("Wartung", BigDecimal.ONE, new BigDecimal("100"))
                                .unit("Std")
                                .taxRate(BigDecimal.valueOf(19))
                                .build()))
                    .build())
            .id();
    InvoiceDto issued =
        invoices.updateInvoiceStatus(draft, new StatusChangeRequest(2, null, null)).getBody();
    return issued.id();
  }

  /**
   * @param id the document
   * @return the text of its PDF
   */
  public static String page(int id) throws Exception {
    try (PDDocument document = Loader.loadPDF(pdf(id))) {
      return new PDFTextStripper().getText(document);
    }
  }

  /**
   * @param id the document
   * @return the XRechnung (UBL) as downloaded
   */
  public static Document ubl(int id) throws Exception {
    return parse(
        new String(
            TestWiring.invoiceController().downloadXRechnung(id).getBody(),
            StandardCharsets.UTF_8));
  }

  /**
   * @param id the document
   * @return the ZUGFeRD XML (CII) attached to its PDF; fails if there is none
   */
  public static Document cii(int id) throws Exception {
    try (PDDocument document = Loader.loadPDF(pdf(id))) {
      var names = document.getDocumentCatalog().getNames();
      if (names == null || names.getEmbeddedFiles() == null) {
        throw new AssertionError("the PDF of " + id + " has no ZUGFeRD XML");
      }
      PDComplexFileSpecification spec =
          names.getEmbeddedFiles().getNames().get(de.billery.pdf.FacturXEmbedder.FILE_NAME);
      return parse(new String(spec.getEmbeddedFile().toByteArray(), StandardCharsets.UTF_8));
    }
  }

  /**
   * The text of every node the expression selects, in document order.
   *
   * @param xml the document
   * @param expression an XPath
   * @return the texts
   */
  public static List<String> values(Document xml, String expression) throws Exception {
    NodeList nodes =
        (NodeList)
            XPathFactory.newInstance().newXPath().evaluate(expression, xml, XPathConstants.NODESET);
    List<String> values = new ArrayList<>();
    for (int i = 0; i < nodes.getLength(); i++) {
      values.add(nodes.item(i).getTextContent());
    }
    return values;
  }

  /**
   * BT-20 of both syntaxes; fails if they differ.
   *
   * @param id the issued invoice
   * @return the payment terms text
   */
  public static String paymentTerms(int id) throws Exception {
    List<String> ubl = values(ubl(id), UBL_TERMS);
    List<String> cii = values(cii(id), CII_TERMS);
    if (!ubl.equals(cii)) {
      throw new AssertionError("BT-20 differs: UBL " + ubl + ", CII " + cii);
    }
    return String.join("\n", ubl);
  }

  private static byte[] pdf(int id) throws Exception {
    return TestWiring.invoiceController().downloadInvoicePdf(id).getBody().getContentAsByteArray();
  }

  private static Document parse(String xml) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    return factory
        .newDocumentBuilder()
        .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
  }
}
