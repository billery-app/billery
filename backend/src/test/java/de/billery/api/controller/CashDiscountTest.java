package de.billery.api.controller;

import static de.billery.api.controller.PresetDocuments.issueInvoice;
import static de.billery.api.controller.PresetDocuments.page;
import static de.billery.api.controller.PresetDocuments.paymentTerms;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Skonto (#142): percent and days in the company data as default, overridden per customer, printed
 * through the variables {@code skonto_prozent}, {@code skonto_tage} and {@code skonto_frist}, and
 * written into the payment terms (BT-20) of the XRechnung and the ZUGFeRD XML in the XRechnung
 * syntax {@code #SKONTO#TAGE=10#PROZENT=2.00#}. An issued invoice keeps the Skonto it was issued
 * with; without Skonto nothing is printed or exported (no fallback).
 */
@de.billery.db.TestDatabase
class CashDiscountTest {

  private CustomerController customers;
  private OwnerController owners;
  private int ownerId;

  @BeforeEach
  void setUp() {
    TestFixtures.saveDefaultTemplates(PresetDocuments.BLOCKS);
    customers = TestWiring.customerController();
    owners = TestWiring.ownerController();
    VatAndEInvoiceTest.saveOwner(false, "030 123456");
    ownerId = owners.getPrimaryOwner().getBody().getId();
  }

  @Test
  void theCompanyDefaultIsPrintedAndExportedForACustomerWithoutOwnSkonto() throws Exception {
    companySkonto("2", 10);
    int customer = customers.createCustomer(PresetDocuments.customer()).getId();

    int invoice = issueInvoice(customer);

    String terms = paymentTerms(invoice);
    assertTrue(terms.contains("#SKONTO#TAGE=10#PROZENT=2.00#"), "BT-20: " + terms);
    assertPrints(invoice, "Skonto 2(,0{1,2})? % bis 11\\.03\\.2026 \\(10 Tage\\)");
  }

  @Test
  void theCustomersSkontoOverridesTheCompanyDefault() throws Exception {
    companySkonto("2", 10);
    int customer = customerWithSkonto("3", 14);

    int invoice = issueInvoice(customer);

    String terms = paymentTerms(invoice);
    assertTrue(terms.contains("#SKONTO#TAGE=14#PROZENT=3.00#"), "BT-20: " + terms);
    assertFalse(terms.contains("TAGE=10"), "not the company default: " + terms);
    assertPrints(invoice, "Skonto 3(,0{1,2})? % bis 15\\.03\\.2026 \\(14 Tage\\)");
  }

  @Test
  void aCustomerSkontoAppliesWithoutCompanyDefault() throws Exception {
    int customer = customerWithSkonto("2.5", 7);

    int invoice = issueInvoice(customer);

    String terms = paymentTerms(invoice);
    assertTrue(terms.contains("#SKONTO#TAGE=7#PROZENT=2.50#"), "BT-20: " + terms);
    assertPrints(invoice, "Skonto 2,50? % bis 08\\.03\\.2026 \\(7 Tage\\)");
  }

  @Test
  void withoutSkontoNothingIsPrintedOrExported() throws Exception {
    int customer = customers.createCustomer(PresetDocuments.customer()).getId();

    int invoice = issueInvoice(customer);

    String terms = paymentTerms(invoice);
    assertFalse(terms.contains("#SKONTO#"), "BT-20: " + terms);
    assertTrue(terms.contains("Zahlbar bis"), "the due date stays in BT-20: " + terms);
    String page = page(invoice);
    assertFalse(Pattern.compile("Skonto \\d").matcher(page).find(), page);
    assertFalse(Pattern.compile("\\(\\d+ Tage\\)").matcher(page).find(), page);
  }

  @Test
  void anIssuedInvoiceKeepsTheSkontoItWasIssuedWith() throws Exception {
    companySkonto("2", 10);
    int customer = customerWithSkonto("3", 14);
    int invoice = issueInvoice(customer);
    assertTrue(paymentTerms(invoice).contains("#SKONTO#TAGE=14#PROZENT=3.00#"));

    customers.updateCustomer(
        customer, PresetJson.customer(PresetDocuments.customer(), skonto("5", 30)));
    companySkonto("4", 20);

    String terms = paymentTerms(invoice);
    assertTrue(terms.contains("#SKONTO#TAGE=14#PROZENT=3.00#"), "frozen at issue: " + terms);
    assertPrints(invoice, "Skonto 3(,0{1,2})? % bis 15\\.03\\.2026 \\(14 Tage\\)");
  }

  @Test
  void aTemplateWithoutSkontoVariablesPrintsNoSkontoText() throws Exception {
    TestFixtures.saveDefaultTemplates(
        PresetDocuments.BLOCKS.replace(
            "Skonto {{skonto_prozent}} % bis {{skonto_frist}} ({{skonto_tage}} Tage)",
            "Vielen Dank"));
    companySkonto("2", 10);
    int customer = customerWithSkonto("3", 14);

    int invoice = issueInvoice(customer);

    assertTrue(
        paymentTerms(invoice).contains("#SKONTO#TAGE=14#PROZENT=3.00#"),
        "the e-invoice still carries the Skonto");
    String page = page(invoice);
    assertTrue(page.contains("Vielen Dank"), page);
    assertFalse(page.contains("Skonto"), "no text outside the template: " + page);
    assertFalse(Pattern.compile("\\(\\d+ Tage\\)").matcher(page).find(), page);
  }

  @Test
  void aCreditNoteHasNoSkonto() throws Exception {
    companySkonto("2", 10);
    int customer = customers.createCustomer(PresetDocuments.customer()).getId();
    int invoice = issueInvoice(customer);

    int creditNote = TestWiring.invoiceController().cancelInvoice(invoice).id();

    String terms = paymentTerms(creditNote);
    assertFalse(terms.contains("#SKONTO#"), "a credit note asks for no payment: " + terms);
  }

  private void companySkonto(String percent, int days) {
    Map<String, Object> defaults = new LinkedHashMap<>();
    defaults.put("cashDiscountPercent", new BigDecimal(percent));
    defaults.put("cashDiscountDays", days);
    owners.updateOwner(ownerId, PresetJson.owner(defaults));
  }

  private int customerWithSkonto(String percent, int days) {
    return customers
        .createCustomer(PresetJson.customer(PresetDocuments.customer(), skonto(percent, days)))
        .getId();
  }

  private static Map<String, Object> skonto(String percent, int days) {
    Map<String, Object> presets = new LinkedHashMap<>();
    presets.put("cashDiscountPercent", new BigDecimal(percent));
    presets.put("cashDiscountDays", days);
    return presets;
  }

  private static void assertPrints(int invoice, String regex) throws Exception {
    String page = page(invoice);
    assertTrue(
        Pattern.compile(regex).matcher(page.replaceAll("\\s+", " ")).find(),
        "the PDF does not print /" + regex + "/:\n" + page);
  }
}
