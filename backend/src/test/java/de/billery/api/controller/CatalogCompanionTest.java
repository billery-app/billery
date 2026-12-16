package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CompanionDto;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.ApiException;
import de.billery.data.Service;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentStatus;
import de.billery.repository.ItemCompanionRepository;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The reminder of a forgotten line: what at least half of the issued invoices with an item also
 * bill, from three invoices on; drafts do not count.
 */
@TestDatabase
class CatalogCompanionTest {

  private InvoiceController invoices;
  private CatalogCompanionController companions;
  private int customer;
  private int hour;
  private int travel;
  private int rare;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates(
        "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]");
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    invoices = TestWiring.invoiceController();
    companions =
        new CatalogCompanionController(new ItemCompanionRepository(TestWiring.jdbcClient()));
    customer =
        TestWiring.customerController()
            .createCustomer(new CustomerDto(null, "A", "B", "1", "O", "W", 1, "", "", "", "", null))
            .getId();
    hour = service("Arbeitsstunde");
    travel = service("Anfahrt");
    rare = service("Gutachten");
  }

  private static int service(String name) {
    return TestWiring.serviceRepository()
        .save(new Service(0, name, 0, "", new BigDecimal("50.00"), "Std", ""))
        .getId();
  }

  private static InvoiceItemDto line(int service) {
    return TestFixtures.line("L", BigDecimal.ONE, BigDecimal.TEN)
        .itemType("service")
        .itemId(service)
        .build();
  }

  private void invoice(boolean issue, int... services) {
    List<InvoiceItemDto> lines = java.util.Arrays.stream(services).mapToObj(s -> line(s)).toList();
    int id = invoices.createInvoice(TestFixtures.invoiceDto(customer).items(lines).build()).id();
    if (issue) {
      invoices.updateInvoiceStatus(id, new StatusChangeRequest(DocumentStatus.SENT, null, null));
    }
  }

  @Test
  void whatAtLeastHalfOfTheInvoicesAlsoBillIsSuggested() {
    invoice(true, hour, travel);
    invoice(true, hour, travel);
    invoice(true, hour, travel);
    invoice(true, hour);
    invoice(true, hour, rare);
    invoice(false, hour, rare); // a draft does not count

    List<CompanionDto> found = companions.companions(List.of("service:" + hour));

    assertEquals(1, found.size(), "travel is on 3 of 5, the rare one on 1 of 5");
    CompanionDto companion = found.get(0);
    assertEquals("service:" + hour, companion.forKey());
    assertEquals(travel, companion.itemId());
    assertEquals(3, companion.together());
    assertEquals(5, companion.total());
  }

  @Test
  void fewerThanThreeInvoicesAreNoHabitYet() {
    invoice(true, rare, travel);
    invoice(true, rare, travel);

    assertEquals(List.of(), companions.companions(List.of("service:" + rare)));
  }

  @Test
  void aMalformedListIsRefused() {
    assertEquals(
        400,
        assertThrows(ApiException.class, () -> companions.companions(List.of("hour")))
            .status()
            .value());
  }
}
