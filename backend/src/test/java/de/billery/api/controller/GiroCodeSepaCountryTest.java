package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.DunningScenario;
import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.data.Owner;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentType;
import de.billery.pdf.GiroCodeReader;
import de.billery.repository.OwnerRepository;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RestController;

/**
 * A GiroCode (EPC QR, #141) is a SEPA credit transfer: an IBAN of a country outside the SEPA area
 * gets no code, even when its check digits are valid, the option is on, the invoice has a number
 * and an amount is open.
 */
@TestDatabase
class GiroCodeSepaCountryTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  /** Turkish IBAN with valid check digits (mod 97 = 1); Turkey is not in the SEPA area. */
  private static final String NON_SEPA_IBAN = "TR330006100519786457841326";

  private static final String BLOCKS =
      "[{\"id\":\"m\",\"type\":\"invoice-meta\",\"order\":0,\"data\":{},\"config\":{}},"
          + "{\"id\":\"p\",\"type\":\"payment\",\"order\":1,\"data\":{\"paymentMethod\":"
          + "\"Überweisung\",\"bankName\":\"\",\"iban\":\"{{iban}}\",\"bic\":\"\","
          + "\"reference\":\"{{verwendungszweck}}\"},\"config\":{\"showGiroCode\":true}},"
          + "{\"id\":\"t\",\"type\":\"totals\",\"order\":2,\"data\":{},\"config\":{}}]";

  @Test
  void anIbanOutsideTheSepaAreaGetsNoCodeInPdfOrPreview() throws Exception {
    TestFixtures.saveDefaultTemplate(DocumentType.INVOICE, "Default", BLOCKS);
    OwnerRepository owners = TestWiring.ownerRepository();
    owners.findAll().forEach(o -> owners.delete(o.getId()));
    owners.save(TestFixtures.owner());
    Owner owner = owners.findOwner();
    owner.setIban(NON_SEPA_IBAN);
    owners.update(owner);
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer(), 20);
    assertFalse(invoice.invoiceNumber() == null || invoice.invoiceNumber().isBlank(), "number");

    byte[] pdf =
        TestWiring.invoiceController()
            .downloadInvoicePdf(invoice.id())
            .getBody()
            .getContentAsByteArray();
    assertEquals(List.of(), GiroCodeReader.payloadsOfPdf(pdf), "the invoice PDF");

    JsonNode answer = preview(invoice.id());
    assertTrue(answer.has("image"), "the answer names the image: " + answer);
    assertTrue(answer.get("image").isNull(), "no SEPA account, no preview code: " + answer);
  }

  private static int customer() {
    return TestWiring.customerController()
        .createCustomer(
            new CustomerDto(
                null, "Max", "Müller", "12345", "Ort", "Weg", 1, "", "max@kunde.de", "", "", null))
        .getId();
  }

  /** {@code GET /api/invoices/{id}/girocode} over HTTP, against every controller of the app. */
  private static JsonNode preview(int id) throws Exception {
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
    assertEquals(200, response.getStatus(), "GET /api/invoices/" + id + "/girocode");
    return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
  }
}
