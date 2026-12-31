package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Owner;
import de.billery.data.Payment;
import de.billery.document.DocumentType;
import de.billery.repository.OwnerRepository;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RestController;

/**
 * The entry points the GiroCode regression tests (#141) go through: the downloaded PDF, the live
 * answer of {@code GET /api/invoices/{id}/girocode} over HTTP, payments and the company account.
 */
final class GiroCodeApi {

  private static final ObjectMapper JSON = new ObjectMapper();

  private GiroCodeApi() {}

  /** One company with the fixture's account and a customer; returns the customer's id. */
  static int companyAndCustomer() {
    OwnerRepository owners = TestWiring.ownerRepository();
    owners.findAll().forEach(o -> owners.delete(o.getId()));
    owners.save(TestFixtures.owner());
    return TestWiring.customerController()
        .createCustomer(
            new CustomerDto(
                null, "Max", "Müller", "12345", "Ort", "Weg", 1, "", "max@kunde.de", "", "", null))
        .getId();
  }

  /**
   * Template blocks: document data, letter text, payment block with GiroCode, totals.
   *
   * @param ibanField the IBAN field of the payment block ({@code {{iban}}}, empty or a literal)
   * @return the blocks as stored JSON
   */
  static String blocks(String ibanField) {
    return "[{\"id\":\"m\",\"type\":\"invoice-meta\",\"order\":0,\"data\":{},\"config\":{}},"
        + "{\"id\":\"n\",\"type\":\"notes\",\"order\":1,\"data\":{\"content\":\"{{notizen}}\"},"
        + "\"config\":{}},"
        + "{\"id\":\"p\",\"type\":\"payment\",\"order\":2,\"data\":{\"paymentMethod\":\"Überweisung\","
        + "\"bankName\":\"\",\"iban\":\""
        + ibanField
        + "\",\"bic\":\"\",\"reference\":\"{{verwendungszweck}}\"},"
        + "\"config\":{\"showGiroCode\":true}},"
        + "{\"id\":\"t\",\"type\":\"totals\",\"order\":3,\"data\":{},\"config\":{}}]";
  }

  /** Stores the default template of a document type with the given payment IBAN field. */
  static void template(int documentTypeId, String ibanField) {
    InvoiceTemplate stored =
        TestWiring.templateRepository().findDefaultByDocumentTypeId(documentTypeId);
    if (stored == null) {
      TestFixtures.saveDefaultTemplate(
          documentTypeId, "Default " + documentTypeId, blocks(ibanField));
      return;
    }
    stored.setBlocks(blocks(ibanField));
    TestWiring.templateRepository().update(stored);
  }

  /** Stores invoice and dunning templates whose payment blocks inherit the company account. */
  static void inheritingTemplates() {
    template(DocumentType.INVOICE, "{{iban}}");
    template(DocumentType.DUNNING, "{{iban}}");
  }

  static void setIban(String iban) {
    Owner owner = TestWiring.ownerRepository().findOwner();
    owner.setIban(iban);
    TestWiring.ownerRepository().update(owner);
  }

  static Payment pay(int invoice, String amount) {
    return TestWiring.lifecycleService()
        .recordPayment(invoice, LocalDate.now(), new BigDecimal(amount), "Bank", "", "");
  }

  static byte[] pdf(int id) throws Exception {
    return TestWiring.invoiceController().downloadInvoicePdf(id).getBody().getContentAsByteArray();
  }

  /** The PDF's text without whitespace. */
  static String pdfText(byte[] pdf) throws Exception {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(document).replaceAll("\\s+", "");
    }
  }

  /** {@code GET /api/invoices/{id}/girocode} over HTTP, against every controller of the app. */
  static JsonNode live(int id) throws Exception {
    List<Object> controllers = new ArrayList<>();
    for (Method factory : TestWiring.class.getMethods()) {
      if (Modifier.isStatic(factory.getModifiers())
          && factory.getParameterCount() == 0
          && factory.getReturnType().isAnnotationPresent(RestController.class)) {
        controllers.add(factory.invoke(null));
      }
    }
    MockMvc api = MockMvcBuilders.standaloneSetup(controllers.toArray()).build();
    MockHttpServletResponse response =
        api.perform(get("/api/invoices/{id}/girocode", id)).andReturn().getResponse();
    assertEquals(
        200,
        response.getStatus(),
        "GET /api/invoices/" + id + "/girocode: " + response.getContentAsString());
    return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
  }

  /** Asserts that the live answer names the image and carries none. */
  static void assertNoLiveCode(JsonNode answer, String why) {
    assertTrue(answer.has("image"), "the answer names the image: " + answer);
    assertTrue(answer.get("image").isNull(), why + ": " + answer);
  }
}
