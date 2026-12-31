package de.billery.pdf;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import de.billery.DunningScenario;
import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentType;
import de.billery.repository.OwnerRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Where the GiroCode (#141) lands on a real page: the standard invoice template of a fresh company
 * (the seed of {@code V1__baseline.sql}) with the option {@code showGiroCode} on its payment block,
 * a complete company, a customer and one line of 100 € net. The payment data and the readable code
 * must share one page; the code must not be pushed alone onto the next page.
 */
@TestDatabase
class GiroCodeLayoutTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String IBAN = "DE02120300000000202051";

  private int customer;

  @BeforeEach
  void companyAndCustomer() {
    OwnerRepository owners = TestWiring.ownerRepository();
    owners.findAll().forEach(o -> owners.delete(o.getId()));
    owners.save(TestFixtures.owner());
    customer =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null,
                    "Max",
                    "Müller",
                    "12345",
                    "Ort",
                    "Weg",
                    1,
                    "",
                    "max@kunde.de",
                    "",
                    "",
                    null))
            .getId();
  }

  @Test
  void theStandardInvoiceShowsPaymentDataAndCodeOnOnePage() throws Exception {
    TestFixtures.saveDefaultTemplate(
        DocumentType.INVOICE, "Rechnung", standardInvoiceBlocks(true, null));

    assertPaymentDataAndCodeShareAPage(issuedPdf());
  }

  @Test
  void aHalfWidthPaymentBlockKeepsItsCodeOnTheSamePage() throws Exception {
    TestFixtures.saveDefaultTemplate(
        DocumentType.INVOICE, "Rechnung", standardInvoiceBlocks(true, "half"));

    assertPaymentDataAndCodeShareAPage(issuedPdf());
  }

  // ---- helpers ---------------------------------------------------------------------------------

  /**
   * The blocks of the standard invoice template as seeded for a fresh company.
   *
   * @param giroCode the option {@code showGiroCode} of the payment block
   * @param width the payment block's {@code config.width}, or {@code null} to leave it as seeded
   * @return the blocks as stored JSON
   * @throws Exception if the seed cannot be read
   */
  static String standardInvoiceBlocks(boolean giroCode, String width) throws Exception {
    String sql = Files.readString(Path.of("src/main/resources/db/migration/0.3/V1__baseline.sql"));
    Matcher m =
        Pattern.compile("\\('([^']+)', (\\d+), '[^']*', 1,\\n'(.*?)'\\)", Pattern.DOTALL)
            .matcher(sql);
    String blocks = null;
    while (m.find() && blocks == null) {
      if (Integer.parseInt(m.group(2)) == DocumentType.INVOICE) {
        blocks = m.group(3).replace("''", "'");
      }
    }
    assertNotNull(blocks, "the seeded standard invoice template");
    JsonNode tree = JSON.readTree(blocks);
    boolean found = false;
    for (JsonNode block : tree) {
      if ("payment".equals(block.path("type").asText())) {
        ObjectNode config = (ObjectNode) block.get("config");
        config.put("showGiroCode", giroCode);
        if (width != null) {
          config.put("width", width);
        }
        found = true;
      }
    }
    assertTrue(found, "the standard invoice template has a payment block");
    return JSON.writeValueAsString(tree);
  }

  private byte[] issuedPdf() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, -14);
    return TestWiring.invoiceController()
        .downloadInvoicePdf(invoice.id())
        .getBody()
        .getContentAsByteArray();
  }

  private static void assertPaymentDataAndCodeShareAPage(byte[] pdf) throws Exception {
    List<Integer> withIban = pagesWithText(pdf, IBAN);
    assertEquals(1, withIban.size(), "the payment data (IBAN) is printed once: " + withIban);
    List<Integer> withCode = GiroCodeReader.pagesWithCode(pdf);
    assertEquals(
        withIban,
        withCode,
        "the GiroCode stands on the page of the payment data (IBAN on page "
            + withIban
            + ", readable code on page "
            + withCode
            + ")");
  }

  /** The pages (from 1) whose text, without whitespace, contains {@code needle}. */
  private static List<Integer> pagesWithText(byte[] pdf, String needle) throws Exception {
    List<Integer> pages = new ArrayList<>();
    try (PDDocument document = Loader.loadPDF(pdf)) {
      PDFTextStripper stripper = new PDFTextStripper();
      for (int page = 1; page <= document.getNumberOfPages(); page++) {
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        if (stripper.getText(document).replaceAll("\\s+", "").contains(needle)) {
          pages.add(page);
        }
      }
    }
    return pages;
  }
}
