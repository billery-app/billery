package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.SearchResult;
import de.billery.api.error.BadRequestException;
import de.billery.data.Customer;
import de.billery.data.CustomerType;
import de.billery.data.PartySnapshot;
import de.billery.db.TestDatabase;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * Customers as person or company (#119): the required fields per type, the display name in the
 * customer list, the search, the document list and the frozen buyer of an issued document.
 */
@TestDatabase
class CustomerTypeTest {

  private CustomerController customers;

  @BeforeEach
  void setUp() throws Exception {
    customers = TestWiring.customerController();
    TestFixtures.saveDefaultTemplate(1, "Default", TestFixtures.TOTALS_BLOCKS);
    TestWiring.ownerRepository().save(TestFixtures.owner());
  }

  @Test
  void aPersonNeedsFirstAndLastName() {
    assertCode("customer.nameRequired", () -> customers.createCustomer(person("", "Müller")));
    assertCode("customer.nameRequired", () -> customers.createCustomer(person("Max", " ")));
    assertCode("customer.nameRequired", () -> customers.createCustomer(person(null, "Müller")));
  }

  @Test
  void aCompanyNeedsItsNameButNoContactPerson() {
    assertCode("customer.companyRequired", () -> customers.createCustomer(company(" ", "", "")));

    Customer saved = customers.createCustomer(company(" Müller Bau GmbH ", "", ""));
    Customer stored = customers.getCustomer(saved.getId()).getBody();

    assertEquals(CustomerType.COMPANY, stored.getCustomerType());
    assertEquals("Müller Bau GmbH", stored.getDisplayName());
    assertEquals("", stored.getContactName());
  }

  @Test
  void anUnknownTypeIsRefused() {
    assertCode(
        "customer.typeInvalid", () -> customers.createCustomer(dto("SUPPLIER", "X", "A", "B")));
  }

  @Test
  void aCompanyIsShownByItsNameAndItsContactPersonIsKept() {
    int id = customers.createCustomer(company("Müller Bau GmbH", "Max", "Müller")).getId();
    Customer stored = customers.getCustomer(id).getBody();

    assertEquals("Müller Bau GmbH", stored.getDisplayName());
    assertEquals("Max Müller", stored.getContactName());
    assertEquals("Müller Bau GmbH", stored.toString());
  }

  @Test
  void aPersonCanBecomeACompanyAndBack() {
    int id = customers.createCustomer(person("Max", "Müller")).getId();

    customers.updateCustomer(id, company("Müller Bau GmbH", "Max", "Müller"));
    assertEquals("Müller Bau GmbH", customers.getCustomer(id).getBody().getDisplayName());

    customers.updateCustomer(id, person("Max", "Müller"));
    Customer back = customers.getCustomer(id).getBody();
    assertEquals(CustomerType.PERSON, back.getCustomerType());
    assertEquals("Max Müller", back.getDisplayName());
    assertEquals("", back.getCompanyName(), "a person keeps no company name");
  }

  @Test
  void theCustomerListSearchesAndSortsByTheDisplayName() {
    int zimmer = customers.createCustomer(person("Anna", "Zimmer")).getId();
    int bau = customers.createCustomer(company("Bau AG", "Zoe", "Zander")).getId();
    int muller = customers.createCustomer(person("Max", "Müller")).getId();

    List<Integer> byName =
        customers.getCustomerPage(0, 50, null, "name").getBody().items().stream()
            .map(Customer::getId)
            .toList();
    assertEquals(List.of(bau, muller, zimmer), byName);
    assertEquals(
        List.of(bau),
        customers.getCustomerPage(0, 50, "bau a", "id").getBody().items().stream()
            .map(Customer::getId)
            .toList());

    List<SearchResult.SearchCustomer> found =
        TestWiring.searchController().search("Bau").getBody().customers();
    assertEquals(
        List.of("Bau AG"), found.stream().map(SearchResult.SearchCustomer::displayName).toList());
    assertEquals("COMPANY", found.get(0).customerType());
  }

  @Test
  void documentsShowAndFreezeTheCompanyWithItsContactPerson() {
    int id = customers.createCustomer(company("Müller Bau GmbH", "Max", "Müller")).getId();
    InvoiceController invoices = TestWiring.invoiceController();
    LocalDate day = LocalDate.of(2026, 3, 1);
    int draft =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(id)
                    .invoiceDate(day)
                    .dueDate(day.plusDays(14))
                    .workStartDate(day)
                    .items(
                        List.of(
                            TestFixtures.line(
                                    "Beratung", java.math.BigDecimal.ONE, java.math.BigDecimal.TEN)
                                .build()))
                    .build())
            .id();
    invoices.updateInvoiceStatus(draft, new de.billery.api.dto.StatusChangeRequest(2, null, null));

    assertEquals(
        "Müller Bau GmbH",
        invoices
            .getInvoicePage(0, 20, null, false, false, null, null, null, "bau gmbh", null)
            .getBody()
            .items()
            .get(0)
            .customerName());
    PartySnapshot.Party buyer =
        PartySnapshot.fromJson(TestWiring.invoiceRepository().findById(draft).getPartySnapshot())
            .buyer();
    assertEquals("Müller Bau GmbH", buyer.name());
    assertEquals("Max Müller", buyer.contactName());
  }

  private static void assertCode(String code, Executable call) {
    BadRequestException e = assertThrows(BadRequestException.class, call);
    assertEquals(code, e.userMessage().code().code());
  }

  private static CustomerDto person(String first, String last) {
    return dto(null, null, first, last);
  }

  private static CustomerDto company(String name, String first, String last) {
    return dto("COMPANY", name, first, last);
  }

  private static CustomerDto dto(String type, String companyName, String first, String last) {
    return new CustomerDto(
        null,
        first,
        last,
        "10115",
        "Berlin",
        "Weg",
        1,
        "",
        "k@example.de",
        "",
        "",
        "",
        type,
        companyName);
  }
}
