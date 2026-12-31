package de.billery.api.controller;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.DunningScenario;
import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.data.Dunning;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Owner;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentType;
import de.billery.pdf.GiroCodeReader;
import de.billery.repository.OwnerRepository;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RestController;

/**
 * GiroCode (EPC QR code, #141) on the documents as they are downloaded, and the image the editor
 * preview gets from {@code GET /api/invoices/{id}/girocode}.
 *
 * <p>Every template here has the option {@code showGiroCode} on its payment block. The code is read
 * back out of the PDF (or the PNG of the endpoint) and decoded ({@link GiroCodeReader}): owner
 * name, IBAN, the BIC only when the block has one, the open amount in EUR (a dunning letter: open
 * amount plus fee) and the invoice number as reference. Offers, cost calculations and credit notes,
 * a company without IBAN and a paid invoice get no code; an issued PDF keeps the code it was issued
 * with.
 */
@TestDatabase
class GiroCodeTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String IBAN = "DE02120300000000202051";
  private static final String NAME = "Muster & Söhne GmbH";

  private int customer;

  @BeforeEach
  void companyCustomerAndTemplates() {
    for (int type :
        new int[] {
          DocumentType.INVOICE,
          DocumentType.OFFER,
          DocumentType.COST_CALCULATION,
          DocumentType.CREDIT_NOTE,
          DocumentType.DUNNING
        }) {
      TestFixtures.saveDefaultTemplate(type, "Default " + type, blocks("", true));
    }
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
  void anIssuedInvoiceCarriesItsTransferAsGiroCode() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);

    GiroCodeReader.assertTransfer(
        GiroCodeReader.payloadOfPdf(pdf(invoice.id())),
        "",
        NAME,
        IBAN,
        "119.00",
        invoice.invoiceNumber());
  }

  @Test
  void aBicOfTheBlockIsEncoded() throws Exception {
    useInvoiceTemplate(blocks("COBADEFFXXX", true));
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);

    GiroCodeReader.assertTransfer(
        GiroCodeReader.payloadOfPdf(pdf(invoice.id())),
        "COBADEFFXXX",
        NAME,
        IBAN,
        "119.00",
        invoice.invoiceNumber());
  }

  @Test
  void theDownloadedPdfKeepsTheCodeItWasIssuedWith() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    setIban("DE89370400440532013000");
    pay(invoice.id(), "19.00");

    String payload = GiroCodeReader.payloadOfPdf(pdf(invoice.id()));

    GiroCodeReader.assertTransfer(payload, "", NAME, IBAN, "119.00", invoice.invoiceNumber());
  }

  @Test
  void aDunningLetterAsksForTheOpenAmountPlusItsFee() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    pay(invoice.id(), "19.00");
    Dunning dunning =
        TestWiring.dunningService().create(invoice.id(), DunningScenario.request(1, "5.00"));

    String payload = GiroCodeReader.payloadOfPdf(pdf(dunning.id()));

    // 100 € open + 5 € fee, not the gross amount plus fee (124 €)
    GiroCodeReader.assertTransfer(payload, "", NAME, IBAN, "105.00", invoice.invoiceNumber());
  }

  @Test
  void noCodeWithoutTheCompanysIban() throws Exception {
    setIban("");
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);

    assertEquals(List.of(), GiroCodeReader.payloadsOfPdf(pdf(invoice.id())));
  }

  @Test
  void noCodeOnOffersCostCalculationsAndCreditNotes() throws Exception {
    int offer = draft(DocumentType.OFFER);
    int costCalculation = draft(DocumentType.COST_CALCULATION);
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    int creditNote = TestWiring.invoiceController().cancelInvoice(invoice.id()).id();

    assertEquals(List.of(), GiroCodeReader.payloadsOfPdf(pdf(offer)), "offer");
    assertEquals(List.of(), GiroCodeReader.payloadsOfPdf(pdf(costCalculation)), "calculation");
    assertEquals(List.of(), GiroCodeReader.payloadsOfPdf(pdf(creditNote)), "credit note");
  }

  @Test
  void theOptionIsOffUnlessChosen() throws Exception {
    useInvoiceTemplate(blocks("", null));
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);

    assertEquals(List.of(), GiroCodeReader.payloadsOfPdf(pdf(invoice.id())));
  }

  @Test
  void thePreviewImageIsTheCurrentTransfer() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    pay(invoice.id(), "19.00");

    JsonNode answer = preview(invoice.id());

    GiroCodeReader.assertTransfer(
        GiroCodeReader.payloadOfDataUri(answer.path("image").asText(null)),
        "",
        NAME,
        IBAN,
        "100.00",
        invoice.invoiceNumber());
  }

  @Test
  void aPaidInvoiceGetsNoPreviewCode() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    pay(invoice.id(), "119.00");

    JsonNode answer = preview(invoice.id());

    assertTrue(answer.has("image"), "the answer names the image: " + answer);
    assertTrue(answer.get("image").isNull(), "nothing open, no code: " + answer);
  }

  @Test
  void noPreviewCodeWithoutIbanOrForAnOffer() throws Exception {
    int offer = draft(DocumentType.OFFER);
    assertTrue(preview(offer).get("image").isNull(), "an offer");

    setIban("");
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    assertTrue(preview(invoice.id()).get("image").isNull(), "no IBAN");
  }

  // ---- helpers ---------------------------------------------------------------------------------

  /**
   * Template blocks: header, meta, payment block, totals.
   *
   * @param bic the BIC field of the payment block
   * @param giroCode the option {@code showGiroCode}, or {@code null} to leave it out (a template
   *     stored before #141)
   * @return the blocks as stored JSON
   */
  private static String blocks(String bic, Boolean giroCode) {
    String config = giroCode == null ? "{\"showBic\":true}" : "{\"showGiroCode\":" + giroCode + "}";
    return "[{\"id\":\"h\",\"type\":\"header\",\"order\":0,\"data\":{\"companyName\":\"{{firma}}\"},"
        + "\"config\":{}},"
        + "{\"id\":\"m\",\"type\":\"invoice-meta\",\"order\":1,\"data\":{},\"config\":{}},"
        + "{\"id\":\"n\",\"type\":\"notes\",\"order\":2,\"data\":{\"content\":\"{{notizen}}\"},"
        + "\"config\":{}},"
        + "{\"id\":\"p\",\"type\":\"payment\",\"order\":3,\"data\":{\"paymentMethod\":\"Überweisung\","
        + "\"bankName\":\"\",\"iban\":\"{{iban}}\",\"bic\":\""
        + bic
        + "\",\"reference\":\"{{verwendungszweck}}\"},\"config\":"
        + config
        + "},"
        + "{\"id\":\"t\",\"type\":\"totals\",\"order\":4,\"data\":{},\"config\":{}}]";
  }

  private static void useInvoiceTemplate(String blocks) {
    InvoiceTemplate template =
        TestWiring.templateRepository().findDefaultByDocumentTypeId(DocumentType.INVOICE);
    template.setBlocks(blocks);
    TestWiring.templateRepository().update(template);
  }

  private static void setIban(String iban) {
    Owner owner = TestWiring.ownerRepository().findOwner();
    owner.setIban(iban);
    TestWiring.ownerRepository().update(owner);
  }

  private static void pay(int invoice, String amount) {
    TestWiring.lifecycleService()
        .recordPayment(invoice, LocalDate.now(), new BigDecimal(amount), "Bank", "", "");
  }

  private int draft(int type) {
    return TestWiring.invoiceController()
        .createInvoice(
            TestFixtures.invoiceDto(customer)
                .documentTypeId(type)
                .invoiceDate(LocalDate.now())
                .offerValidUntil(LocalDate.now().plusDays(30))
                .items(List.of(TestFixtures.line("Position", bd(1), bd(100)).build()))
                .build())
        .id();
  }

  private static byte[] pdf(int id) throws Exception {
    return TestWiring.invoiceController().downloadInvoicePdf(id).getBody().getContentAsByteArray();
  }

  /** {@code GET /api/invoices/{id}/girocode} over HTTP, against every controller of the app. */
  private static JsonNode preview(int id) throws Exception {
    MockHttpServletResponse response =
        api().perform(get("/api/invoices/{id}/girocode", id)).andReturn().getResponse();
    assertEquals(
        200,
        response.getStatus(),
        "GET /api/invoices/" + id + "/girocode: " + response.getContentAsString());
    return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
  }

  /** Every REST controller {@link TestWiring} builds, so the endpoint may live in any of them. */
  private static MockMvc api() throws Exception {
    List<Object> controllers = new ArrayList<>();
    for (Method factory : TestWiring.class.getMethods()) {
      if (Modifier.isStatic(factory.getModifiers())
          && factory.getParameterCount() == 0
          && factory.getReturnType().isAnnotationPresent(RestController.class)) {
        controllers.add(factory.invoke(null));
      }
    }
    return MockMvcBuilders.standaloneSetup(controllers.toArray()).build();
  }
}
