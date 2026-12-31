package de.billery.api.controller;

import static de.billery.api.controller.PresetDocuments.issueInvoice;
import static de.billery.api.controller.PresetDocuments.page;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The variable {@code skonto_hinweis} (#142): like {@code kleinunternehmer_hinweis} a complete
 * German sentence or empty, {@code Bei Zahlung bis 11.03.2026 gewähren wir 2 % Skonto.} with the
 * deadline of {@code skonto_frist} and the percent of {@code skonto_prozent}. A draft prints the
 * Skonto in effect (company default, own Skonto of the customer, or none), an issued invoice the
 * Skonto it was issued with. Without Skonto the notice is empty, so no incomplete line is printed.
 */
@TestDatabase
class SkontoNoticeTest {

  /** A footer with the notice between two fixed markers, so an empty notice is visible. */
  private static final String NOTICE_BLOCKS =
      PresetDocuments.BLOCKS.replace(
          "Skonto {{skonto_prozent}} % bis {{skonto_frist}} ({{skonto_tage}} Tage)",
          "Hinweis: {{skonto_hinweis}} Ende");

  private static final String COMPANY = "Bei Zahlung bis 11.03.2026 gewähren wir 2 % Skonto.";
  private static final String OWN = "Bei Zahlung bis 15.03.2026 gewähren wir 3 % Skonto.";

  private CustomerController customers;
  private OwnerController owners;
  private int ownerId;

  @BeforeEach
  void setUp() {
    TestFixtures.saveDefaultTemplates(NOTICE_BLOCKS);
    customers = TestWiring.customerController();
    owners = TestWiring.ownerController();
    VatAndEInvoiceTest.saveOwner(false, "030 123456");
    ownerId = owners.getPrimaryOwner().getBody().getId();
    companySkonto("2", 10);
  }

  @Test
  void aDraftPrintsTheCompanyDefaultAsASentence() throws Exception {
    int invoice = draft(customer(skonto(null, null)));

    assertPrints(invoice, "Hinweis: " + COMPANY + " Ende");
  }

  @Test
  void aDraftPrintsTheOwnSkontoOfTheCustomerAsASentence() throws Exception {
    int invoice = draft(customer(skonto("3", 14)));

    assertPrints(invoice, "Hinweis: " + OWN + " Ende");
  }

  @Test
  void aDraftPrintsNoNoticeForACustomerWithNone() throws Exception {
    int invoice = draft(customer(skonto("0", null)));

    assertPrintsNoNotice(invoice);
  }

  @Test
  void anIssuedInvoicePrintsTheCompanyDefaultAsASentence() throws Exception {
    int invoice = issueInvoice(customer(skonto(null, null)));

    assertPrints(invoice, "Hinweis: " + COMPANY + " Ende");
  }

  @Test
  void anIssuedInvoicePrintsTheOwnSkontoOfTheCustomerAsASentence() throws Exception {
    int invoice = issueInvoice(customer(skonto("3", 14)));

    assertPrints(invoice, "Hinweis: " + OWN + " Ende");
  }

  @Test
  void anIssuedInvoicePrintsNoNoticeForACustomerWithNone() throws Exception {
    int invoice = issueInvoice(customer(skonto("0", null)));

    assertPrintsNoNotice(invoice);
  }

  @Test
  void anIssuedInvoicePrintsTheNoticeFromTheSkontoItWasIssuedWith() throws Exception {
    int customer = customer(skonto("3", 14));
    int invoice = issueInvoice(customer);

    customers.updateCustomer(
        customer, PresetJson.customer(PresetDocuments.customer(), skonto("0", null)));
    companySkonto("4", 20);

    assertPrints(invoice, "Hinweis: " + OWN + " Ende");
  }

  private int customer(Map<String, Object> skonto) {
    return customers
        .createCustomer(PresetJson.customer(PresetDocuments.customer(), skonto))
        .getId();
  }

  private static int draft(int customerId) {
    return TestWiring.invoiceController()
        .createInvoice(
            TestFixtures.invoiceDto(customerId)
                .invoiceDate(PresetDocuments.DAY)
                .dueDate(PresetDocuments.DAY.plusDays(30))
                .workStartDate(PresetDocuments.DAY)
                .documentTypeId(1)
                .items(
                    List.of(
                        TestFixtures.line("Wartung", BigDecimal.ONE, new BigDecimal("100"))
                            .unit("Std")
                            .taxRate(BigDecimal.valueOf(19))
                            .build()))
                .build())
        .id();
  }

  private void companySkonto(String percent, int days) {
    owners.updateOwner(ownerId, PresetJson.owner(skonto(percent, days)));
  }

  private static Map<String, Object> skonto(String percent, Integer days) {
    Map<String, Object> presets = new LinkedHashMap<>();
    presets.put("cashDiscountPercent", percent == null ? null : new BigDecimal(percent));
    presets.put("cashDiscountDays", days);
    return presets;
  }

  private static String text(int invoice) throws Exception {
    return page(invoice).replaceAll("\\s+", " ");
  }

  private static void assertPrints(int invoice, String expected) throws Exception {
    String page = text(invoice);
    assertTrue(page.contains(expected), "the PDF does not print \"" + expected + "\":\n" + page);
  }

  private static void assertPrintsNoNotice(int invoice) throws Exception {
    String page = text(invoice);
    assertTrue(page.contains("Hinweis: Ende"), "an empty notice between the markers:\n" + page);
    assertFalse(page.contains("Skonto"), "no Skonto text:\n" + page);
    assertFalse(page.contains("skonto_hinweis"), "no unresolved variable:\n" + page);
  }
}
