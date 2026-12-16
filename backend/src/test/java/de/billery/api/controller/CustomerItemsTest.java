package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestFixtures;
import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.CustomerItemDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.ApiException;
import de.billery.data.Service;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The price history and the earlier lines of a customer: what was offered or billed (not drafts,
 * not cancelled documents, not notes, not other customers), newest first.
 */
@TestDatabase
class CustomerItemsTest {

  private InvoiceController invoices;
  private CustomerItemsController history;
  private int anna;
  private int other;
  private int hour;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates(
        "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]");
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    invoices = TestWiring.invoiceController();
    history =
        new CustomerItemsController(
            TestWiring.customerRepository(),
            new de.billery.repository.CustomerItemRepository(TestWiring.jdbcClient()));
    anna = customer("Anna");
    other = customer("Otto");
    hour =
        TestWiring.serviceRepository()
            .save(new Service(0, "Arbeitsstunde", 0, "", new BigDecimal("75.00"), "h", ""))
            .getId();
  }

  private static int customer(String name) {
    return TestWiring.customerController()
        .createCustomer(new CustomerDto(null, name, "T", "1", "O", "W", 1, "", "", "", "", null))
        .getId();
  }

  private static InvoiceItemDto hourAt(int service, String price) {
    return TestFixtures.line("Arbeitsstunde", new BigDecimal("2"), new BigDecimal(price))
        .itemType("service")
        .itemId(service)
        .build();
  }

  private InvoiceDto document(int customer, int type, List<InvoiceItemDto> items, int... steps) {
    InvoiceDto doc =
        invoices.createInvoice(
            TestFixtures.invoiceDto(customer).documentTypeId(type).items(items).build());
    for (int step : steps) {
      invoices.updateInvoiceStatus(doc.id(), new StatusChangeRequest(step, null, null));
    }
    return doc;
  }

  @Test
  void theLastPriceIsTheNewestOfferedOrBilledOneOfThisCustomer() {
    document(anna, DocumentType.OFFER, List.of(hourAt(hour, "75")), DocumentStatus.SENT);
    InvoiceDto billed =
        document(anna, DocumentType.INVOICE, List.of(hourAt(hour, "65")), DocumentStatus.SENT);
    document(anna, DocumentType.INVOICE, List.of(hourAt(hour, "99"))); // a draft: not counted
    InvoiceDto cancelled =
        document(anna, DocumentType.INVOICE, List.of(hourAt(hour, "50")), DocumentStatus.SENT);
    invoices.cancelInvoice(cancelled.id()); // cancelled: not counted
    document(other, DocumentType.INVOICE, List.of(hourAt(hour, "40")), DocumentStatus.SENT);

    List<CustomerItemDto> last = history.lastPrices(anna, List.of("service:" + hour));

    assertEquals(1, last.size());
    TestMoney.assertAmount(65.00, last.get(0).unitPrice(), 0);
    assertEquals(billed.id(), last.get(0).documentId());
    assertEquals("service", last.get(0).itemType());
    assertEquals(List.of(), history.lastPrices(anna, List.of("article:" + hour)), "type kept");
  }

  @Test
  void earlierLinesComeAPageAtATimeNewestFirstSearchableAndWithoutNotes() {
    InvoiceItemDto note =
        TestFixtures.line("Hinweis", BigDecimal.ONE, BigDecimal.ZERO).itemType("custom").build();
    document(anna, DocumentType.OFFER, List.of(hourAt(hour, "75")), DocumentStatus.SENT);
    document(
        anna,
        DocumentType.INVOICE,
        List.of(
            TestFixtures.line("Kabel", BigDecimal.TEN, new BigDecimal("2.50"))
                .children(List.of(note))
                .build(),
            hourAt(hour, "65")),
        DocumentStatus.SENT);

    var page = history.items(anna, null, 0, 2);
    assertEquals(3, page.total(), "two lines of the invoice and one of the offer, no note");
    assertEquals(2, page.items().size());
    TestMoney.assertAmount(2.50, page.items().get(0).unitPrice(), 0); // the invoice is newer
    assertEquals(1, history.items(anna, null, 1, 2).items().size());
    assertEquals(1, history.items(anna, "kab", 0, 20).total(), "search in name or description");
  }

  @Test
  void anUnknownCustomerOrAMalformedListIsRefused() {
    assertEquals(
        404,
        assertThrows(ApiException.class, () -> history.items(999_999, null, 0, 20))
            .status()
            .value());
    assertEquals(
        400,
        assertThrows(ApiException.class, () -> history.lastPrices(anna, List.of("hour:7")))
            .status()
            .value());
    assertEquals(
        400,
        assertThrows(ApiException.class, () -> history.items(anna, null, 0, 500)).status().value());
  }
}
