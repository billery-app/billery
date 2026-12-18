package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentType;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * The dates of a draft through {@code PUT /api/invoices/{id}} as JSON: {@code null} clears an
 * optional date, a missing field keeps it. The form sends {@code null} for a date the user cleared,
 * which used to keep the old one.
 */
@TestDatabase
class DocumentDateUpdateTest {

  private static final LocalDate DATE = LocalDate.of(2026, 12, 1);
  private static final LocalDate DEADLINE = LocalDate.of(2026, 12, 31);
  private static final LocalDate START = LocalDate.of(2026, 11, 2);
  private static final LocalDate END = LocalDate.of(2026, 11, 6);

  private InvoiceController invoices;
  private MockMvc http;
  private int customer;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates("[]");
    invoices = TestWiring.invoiceController();
    http = MockMvcBuilders.standaloneSetup(invoices).build();
    customer =
        TestWiring.customerController()
            .createCustomer(new CustomerDto(null, "A", "B", "1", "O", "W", 1, "", "", "", "", null))
            .getId();
  }

  private int draft(int type) {
    return invoices
        .createInvoice(
            TestFixtures.invoiceDto(customer)
                .documentTypeId(type)
                .invoiceDate(DATE)
                .dueDate(DEADLINE)
                .offerValidUntil(DEADLINE)
                .workStartDate(START)
                .workEndDate(END)
                .notes("alt")
                .build())
        .id();
  }

  private InvoiceDto save(int id, String json) throws Exception {
    http.perform(
            put("/api/invoices/{id}", id).contentType(MediaType.APPLICATION_JSON).content(json))
        .andExpect(status().isOk());
    return invoices.getInvoice(id).getBody();
  }

  @ParameterizedTest
  @ValueSource(ints = {DocumentType.INVOICE, DocumentType.OFFER, DocumentType.COST_CALCULATION})
  void nullClearsEveryOptionalDate(int type) throws Exception {
    InvoiceDto saved =
        save(
            draft(type),
            """
            {"invoiceDate": "2026-12-01", "dueDate": null, "offerValidUntil": null,
             "workStartDate": null, "workEndDate": null}
            """);

    assertEquals(DATE, saved.invoiceDate());
    assertNull(saved.dueDate());
    assertNull(saved.offerValidUntil());
    assertNull(saved.workStartDate());
    assertNull(saved.workEndDate());
  }

  @Test
  void aMissingDateIsKept() throws Exception {
    InvoiceDto invoice = save(draft(DocumentType.INVOICE), "{\"notes\": \"neu\"}");
    assertEquals("neu", invoice.notes());
    assertEquals(DATE, invoice.invoiceDate());
    assertEquals(DEADLINE, invoice.dueDate());
    assertEquals(START, invoice.workStartDate());
    assertEquals(END, invoice.workEndDate());

    InvoiceDto offer = save(draft(DocumentType.OFFER), "{\"notes\": \"neu\"}");
    assertEquals(DEADLINE, offer.offerValidUntil());
  }

  @Test
  void oneClearedDateLeavesTheOthers() throws Exception {
    InvoiceDto saved = save(draft(DocumentType.INVOICE), "{\"workEndDate\": null}");

    assertNull(saved.workEndDate());
    assertEquals(START, saved.workStartDate());
    assertEquals(DEADLINE, saved.dueDate());
  }

  @Test
  void theDeadlineOfAnotherTypeClearsNothing() throws Exception {
    assertEquals(
        DEADLINE, save(draft(DocumentType.INVOICE), "{\"offerValidUntil\": null}").dueDate());
    assertEquals(
        DEADLINE, save(draft(DocumentType.OFFER), "{\"dueDate\": null}").offerValidUntil());
  }

  @Test
  void theRequiredDocumentDateAndOtherFieldsKeepTheirValueOnNull() throws Exception {
    InvoiceDto saved =
        save(
            draft(DocumentType.INVOICE),
            "{\"invoiceDate\": null, \"customerId\": null, \"notes\": null}");

    assertEquals(DATE, saved.invoiceDate());
    assertEquals(customer, saved.customerId());
    assertEquals("alt", saved.notes());
  }

  @ParameterizedTest
  @ValueSource(strings = {"null", "[]", "{\"dueDate\": \"morgen\"}"})
  void anUnreadableBodyIsStillRefused(String body) throws Exception {
    int id = draft(DocumentType.INVOICE);

    http.perform(
            put("/api/invoices/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isBadRequest());

    assertEquals(DEADLINE, invoices.getInvoice(id).getBody().dueDate());
  }
}
