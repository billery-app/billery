package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.data.Invoice;
import de.billery.data.Owner;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A Stornorechnung names the parties of the invoice it cancels (#121): when customer and company
 * data change between invoice and cancellation, its PDF and its mail texts still show the old ones,
 * as its XRechnung does (GoBD: the credit note reverses exactly that document).
 */
@TestDatabase
class CreditNotePartiesTest {

  /** Sender and recipient with name and street, then the totals. */
  private static final String PARTIES =
      "[{\"id\":\"s\",\"type\":\"address\",\"order\":0,\"data\":{\"role\":\"sender\","
          + "\"name\":\"{{firma}}\",\"address\":\"{{adresse}}\"},\"config\":{}},"
          + "{\"id\":\"r\",\"type\":\"address\",\"order\":1,\"data\":{\"role\":\"receiver\","
          + "\"name\":\"{{kunde}}\",\"address\":\"{{kunde_strasse}}\"},\"config\":{}},"
          + "{\"id\":\"t\",\"type\":\"totals\",\"order\":2,\"data\":{},\"config\":{}}]";

  @Test
  void theCreditNoteShowsTheBuyerAndSellerOfTheCancelledInvoice() throws Exception {
    TestFixtures.saveDefaultTemplates(PARTIES);
    Owner owner = TestWiring.ownerRepository().save(TestFixtures.owner());
    String oldCompany = owner.getCompanyName();
    CustomerController customers = TestWiring.customerController();
    int customer = customers.createCustomer(person("Max", "Altmann", "Alter Weg")).getId();
    InvoiceController invoices = TestWiring.invoiceController();
    int invoice = issue(invoices, customer);

    customers.updateCustomer(customer, company("Neu GmbH", "Neuer Weg"));
    owner.setCompanyName("Umbenannt AG");
    owner.setStreet("Neue Allee");
    TestWiring.ownerRepository().update(owner);
    int creditNote = invoices.cancelInvoice(invoice).id();

    Invoice stored = TestWiring.invoiceRepository().findById(creditNote);
    String html = stored.getRenderedHtml();
    assertTrue(html.contains("Max Altmann"), "the cancelled invoice's buyer");
    assertTrue(html.contains("Alter Weg 1"), "the cancelled invoice's buyer address");
    assertTrue(html.contains(oldCompany.replace("&", "&amp;")), "the cancelled invoice's seller");
    assertTrue(html.contains("Weg 1, 12345 Ort"), "the cancelled invoice's seller address");
    for (String current : List.of("Neu GmbH", "Neuer Weg", "Umbenannt AG", "Neue Allee")) {
      assertFalse(html.contains(current), "today's data on the credit note: " + current);
    }
    assertEquals(
        "Max Altmann / " + oldCompany,
        TestWiring.pdfGenerator().resolvePlainText("{{kunde}} / {{firma}}", stored));

    Invoice newInvoice = TestWiring.invoiceRepository().findById(issue(invoices, customer));
    assertEquals(
        "Neu GmbH / Umbenannt AG",
        TestWiring.pdfGenerator().resolvePlainText("{{kunde}} / {{firma}}", newInvoice),
        "other documents show today's data");
  }

  private static int issue(InvoiceController invoices, int customer) {
    LocalDate day = LocalDate.of(2026, 3, 1);
    int draft =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(customer)
                    .invoiceDate(day)
                    .dueDate(day.plusDays(14))
                    .workStartDate(day)
                    .items(
                        List.of(
                            TestFixtures.line("Beratung", BigDecimal.ONE, BigDecimal.TEN).build()))
                    .build())
            .id();
    return invoices
        .updateInvoiceStatus(draft, new StatusChangeRequest(2, null, null))
        .getBody()
        .id();
  }

  private static CustomerDto person(String first, String last, String street) {
    return new CustomerDto(
        null,
        first,
        last,
        "10115",
        "Berlin",
        street,
        1,
        "",
        "k@example.de",
        "",
        "",
        "",
        null,
        null);
  }

  private static CustomerDto company(String name, String street) {
    return new CustomerDto(
        null,
        "Max",
        "Altmann",
        "10115",
        "Berlin",
        street,
        1,
        "",
        "k@example.de",
        "",
        "",
        "",
        "COMPANY",
        name);
  }
}
