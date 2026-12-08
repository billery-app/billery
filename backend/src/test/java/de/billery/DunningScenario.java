package de.billery;

import static de.billery.TestMoney.bd;

import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.DunningRequest;
import de.billery.api.dto.InvoiceDto;
import de.billery.data.DatabaseMigration;
import de.billery.data.InvoiceTemplate;
import de.billery.document.DocumentType;
import de.billery.repository.OwnerRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Test data of the dunning tests (#70): the templates (one per invoice type and the seeded dunning
 * template), complete company data, a customer and an issued invoice that is overdue.
 */
public final class DunningScenario {

  /** Simple blocks for the non-dunning templates: header, meta, lines, totals. */
  private static final String BLOCKS =
      "[{\"id\":\"h\",\"type\":\"header\",\"order\":0,\"data\":{\"companyName\":\"{{firma}}\"},"
          + "\"config\":{}},"
          + "{\"id\":\"m\",\"type\":\"invoice-meta\",\"order\":1,\"data\":{},\"config\":{}},"
          + "{\"id\":\"i\",\"type\":\"line-items\",\"order\":2,\"data\":{\"columns\":["
          + "{\"key\":\"description\",\"label\":\"Beschreibung\",\"show\":true},"
          + "{\"key\":\"amount\",\"label\":\"Gesamt\",\"show\":true}]},\"config\":{}},"
          + "{\"id\":\"t\",\"type\":\"totals\",\"order\":3,\"data\":{},\"config\":{}}]";

  private DunningScenario() {}

  /**
   * Stores the templates ({@code clearData} empties the table), the company data and a customer.
   *
   * @param email the customer's mail address
   * @return the customer's id
   */
  public static int setUp(String email) {
    for (int type : new int[] {1, 2, 3, 4, DocumentType.DUNNING}) {
      InvoiceTemplate template = new InvoiceTemplate();
      template.setName("Default " + type);
      template.setDocumentTypeId(type);
      template.setDefault(true);
      template.setBlocks(
          type == DocumentType.DUNNING ? DatabaseMigration.DUNNING_TEMPLATE_BLOCKS : BLOCKS);
      TestWiring.templateRepository().save(template);
    }
    OwnerRepository owners = TestWiring.ownerRepository();
    owners.findAll().forEach(o -> owners.delete(o.getId()));
    owners.save(TestFixtures.owner());
    return TestWiring.customerController()
        .createCustomer(
            new CustomerDto(
                null, "Max", "Müller", "12345", "Ort", "Weg", 1, "", email, "", "", null))
        .getId();
  }

  /**
   * An issued invoice of 100 € net (119 € gross) dated 30 days ago, due {@code dueDaysAgo} days
   * ago.
   *
   * @param customerId the customer
   * @param dueDaysAgo days since the due date (negative: due in the future)
   * @return the issued invoice
   */
  public static InvoiceDto issuedInvoice(int customerId, int dueDaysAgo) {
    LocalDate today = LocalDate.now();
    InvoiceDto draft =
        TestWiring.invoiceController()
            .createInvoice(
                TestFixtures.invoiceDto(customerId)
                    .invoiceDate(today.minusDays(30))
                    .workStartDate(today.minusDays(30))
                    .dueDate(today.minusDays(dueDaysAgo))
                    .items(List.of(TestFixtures.line("Position", bd(1), bd(100)).build()))
                    .build());
    TestWiring.lifecycleService().issue(draft.id());
    return TestWiring.invoiceController().getInvoice(draft.id()).getBody();
  }

  /**
   * A request for a stage, due in a week, with a letter text naming the invoice.
   *
   * @param stage the stage
   * @param fee the fee, or {@code null}
   * @return the request
   */
  public static DunningRequest request(int stage, String fee) {
    return new DunningRequest(
        stage,
        fee == null ? null : new BigDecimal(fee),
        LocalDate.now().plusDays(7),
        "Rechnung {{bezug_rechnungsnummer}}: bitte {{mahnbetrag}} bis {{faelligkeitsdatum}}.");
  }
}
