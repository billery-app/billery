package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestFixtures;
import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.CustomerSummaryDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.InvoicePageDto;
import de.billery.api.dto.PaymentRequest;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.ApiException;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Prüfbericht F7: the customer card pages its documents on the server and gets its figures summed
 * there, instead of loading every document of the customer.
 */
@TestDatabase
class CustomerDocumentsTest {

  private InvoiceController invoices;
  private CustomerDocumentsController card;
  private int anna;
  private int other;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates(
        "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]");
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    invoices = TestWiring.invoiceController();
    card = TestWiring.customerDocumentsController();
    anna = customer("Anna");
    other = customer("Otto");
  }

  private static int customer(String name) {
    return TestWiring.customerController()
        .createCustomer(new CustomerDto(null, name, "T", "1", "O", "W", 1, "", "", "", "", null))
        .getId();
  }

  /** A document of 100 € net (119 € gross under STANDARD). */
  private int document(int customer, int type) {
    return invoices
        .createInvoice(
            TestFixtures.invoiceDto(customer)
                .documentTypeId(type)
                .items(
                    List.of(
                        TestFixtures.line("Arbeit", BigDecimal.ONE, new BigDecimal("100")).build()))
                .build())
        .id();
  }

  private int status(int id, int... steps) {
    for (int step : steps) {
      invoices.updateInvoiceStatus(id, new StatusChangeRequest(step, null, null));
    }
    return id;
  }

  private static void pay(int id, String amount) {
    TestWiring.paymentController()
        .recordPayment(
            id, new PaymentRequest(LocalDate.now(), new BigDecimal(amount), "Überweisung", "", ""));
  }

  private Set<Integer> tab(String tab) {
    return card.documents(anna, tab, 0, 50).items().stream()
        .map(InvoiceDto::id)
        .collect(Collectors.toSet());
  }

  @Test
  void theTabsShowIssuedInvoicesAndTheOffersAndCalculationsStillInPlay() {
    int paid = status(document(anna, DocumentType.INVOICE), DocumentStatus.SENT);
    pay(paid, "119.00");
    int sent = status(document(anna, DocumentType.INVOICE), DocumentStatus.SENT);
    int partly = status(document(anna, DocumentType.INVOICE), DocumentStatus.SENT);
    pay(partly, "50.00");
    document(anna, DocumentType.INVOICE); // a draft: not counted
    int cancelled = status(document(anna, DocumentType.INVOICE), DocumentStatus.SENT);
    invoices.cancelInvoice(cancelled);
    int accepted =
        status(document(anna, DocumentType.OFFER), DocumentStatus.SENT, DocumentStatus.ACCEPTED);
    int draftOffer = document(anna, DocumentType.OFFER);
    status(document(anna, DocumentType.OFFER), DocumentStatus.SENT, DocumentStatus.REJECTED);
    int calculation =
        status(
            document(anna, DocumentType.COST_CALCULATION),
            DocumentStatus.SENT,
            DocumentStatus.ACCEPTED);
    status(document(other, DocumentType.INVOICE), DocumentStatus.SENT); // another customer

    assertEquals(Set.of(paid, sent, partly), tab("invoices"));
    assertEquals(Set.of(accepted, draftOffer), tab("offers"));
    assertEquals(Set.of(calculation), tab("calculations"));

    CustomerSummaryDto summary = card.summary(anna);
    TestMoney.assertAmount(169.00, summary.received(), 0); // 119 + 50
    TestMoney.assertAmount(188.00, summary.open(), 0); // 119 sent + 69 still open
    assertEquals(3, summary.invoices());
    assertEquals(2, summary.offers());
    assertEquals(1, summary.calculations());
  }

  @Test
  void aTabComesAPageAtATimeWithTheTotal() {
    for (int i = 0; i < 5; i++) {
      document(anna, DocumentType.OFFER);
    }
    InvoicePageDto first = card.documents(anna, "offers", 0, 2);
    InvoicePageDto last = card.documents(anna, "offers", 2, 2);

    assertEquals(2, first.items().size());
    assertEquals(5, first.total());
    assertEquals(1, last.items().size());
  }

  @Test
  void anUnknownCustomerOrTabIsRefused() {
    assertEquals(
        404, assertThrows(ApiException.class, () -> card.summary(999_999)).status().value());
    assertEquals(
        404,
        assertThrows(ApiException.class, () -> card.documents(999_999, "offers", 0, 20))
            .status()
            .value());
    assertEquals(
        400,
        assertThrows(ApiException.class, () -> card.documents(anna, "letters", 0, 20))
            .status()
            .value());
    assertEquals(
        400,
        assertThrows(ApiException.class, () -> card.documents(anna, "offers", 0, 0))
            .status()
            .value());
  }
}
