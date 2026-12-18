package de.billery.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.controller.InvoiceController;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.db.Database;
import de.billery.db.DatabaseMigration;
import de.billery.db.TestDatabase;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Prüfbericht F5: an offer's validity is written through the editor's path and is what list, view
 * and the "Abgelaufen" filter read; a cost calculation has no deadline, an invoice its due date.
 */
@TestDatabase
class OfferValidityTest {

  private static final LocalDate PAST = LocalDate.of(2026, 6, 15);

  private InvoiceController invoices;
  private int customer;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates("[]");
    invoices = TestWiring.invoiceController();
    customer =
        TestWiring.customerController()
            .createCustomer(new CustomerDto(null, "A", "B", "1", "O", "W", 1, "", "", "", "", null))
            .getId();
  }

  private InvoiceDto create(int type, LocalDate due, LocalDate validUntil) {
    return invoices.createInvoice(
        TestFixtures.invoiceDto(customer)
            .documentTypeId(type)
            .dueDate(due)
            .offerValidUntil(validUntil)
            .build());
  }

  private Set<Integer> expiredOffers() {
    return invoices
        .getInvoicePage(
            0, 50, List.of(DocumentType.OFFER), false, false, null, null, null, null, "expired")
        .getBody()
        .items()
        .stream()
        .map(InvoiceDto::id)
        .collect(Collectors.toSet());
  }

  @Test
  void anOfferKeepsItsValidityAndNoDueDate() {
    InvoiceDto offer = create(DocumentType.OFFER, PAST.plusDays(5), PAST);

    InvoiceDto read = invoices.getInvoice(offer.id()).getBody();
    assertEquals(PAST, read.offerValidUntil());
    assertNull(read.dueDate());
  }

  @Test
  void theExpiredFilterFindsASentOfferWhoseValidityPassed() {
    InvoiceDto expired = create(DocumentType.OFFER, null, PAST);
    InvoiceDto valid = create(DocumentType.OFFER, null, LocalDate.now().plusDays(30));
    InvoiceDto none = create(DocumentType.OFFER, null, null);
    for (InvoiceDto offer : List.of(expired, valid, none)) {
      invoices.updateInvoiceStatus(
          offer.id(), new StatusChangeRequest(DocumentStatus.SENT, null, null));
    }

    assertEquals(Set.of(expired.id()), expiredOffers());
  }

  @Test
  void aCostCalculationHasNoDeadlineAndAnInvoiceItsDueDate() {
    InvoiceDto calculation = create(DocumentType.COST_CALCULATION, PAST, PAST);
    InvoiceDto read = invoices.getInvoice(calculation.id()).getBody();
    assertNull(read.dueDate());
    assertNull(read.offerValidUntil());

    InvoiceDto invoice = create(DocumentType.INVOICE, PAST, PAST);
    read = invoices.getInvoice(invoice.id()).getBody();
    assertEquals(PAST, read.dueDate());
    assertNull(read.offerValidUntil());
  }

  @Test
  void anEditedOfferChangesItsValidity() {
    InvoiceDto offer = create(DocumentType.OFFER, null, PAST);
    LocalDate later = PAST.plusMonths(1);

    invoices.updateInvoice(
        offer.id(),
        TestFixtures.update(
            TestFixtures.invoiceDto(customer)
                .documentTypeId(DocumentType.OFFER)
                .offerValidUntil(later)
                .build()));

    assertEquals(later, invoices.getInvoice(offer.id()).getBody().offerValidUntil());
  }

  @Test
  void anInstalledDesktopDatabaseMovesTheOldDateOfAnOffer() throws Exception {
    assumeTrue(Database.getUrl().startsWith("jdbc:h2:"), "the step is H2's (desktop)");
    InvoiceDto offer = create(DocumentType.OFFER, null, null);
    try (Connection c = Database.getConnection();
        Statement s = c.createStatement()) {
      // as the editor stored an offer's "Gültig bis" before 0.5
      s.execute(
          "UPDATE invoice SET due_date = DATE '2026-06-15', offer_valid_until = NULL WHERE id = "
              + offer.id());
    }

    DatabaseMigration.runMigrations();

    assertEquals(PAST, invoices.getInvoice(offer.id()).getBody().offerValidUntil());
    assertTrue(expiredOffers().contains(offer.id()), "the filter finds it now");
  }
}
