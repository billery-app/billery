package de.billery.api.controller;

import static de.billery.api.controller.PresetDocuments.cii;
import static de.billery.api.controller.PresetDocuments.issueInvoice;
import static de.billery.api.controller.PresetDocuments.page;
import static de.billery.api.controller.PresetDocuments.ubl;
import static de.billery.api.controller.PresetDocuments.values;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.PartySnapshot;
import de.billery.db.TestDatabase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A different billing address per customer (#142): an invoice is addressed to it, on the page
 * ({@code {{kunde_strasse}}}, {@code {{kunde_plz_ort}}}), in the buyer frozen at issue and in the
 * buyer address of both XMLs (BT-50, BT-52, BT-53). Without one the customer's address is used.
 */
@TestDatabase
class CustomerBillingAddressTest {

  private static final String UBL_STREET =
      "//*[local-name()='AccountingCustomerParty']//*[local-name()='StreetName']";
  private static final String CII_STREET =
      "//*[local-name()='BuyerTradeParty']//*[local-name()='LineOne']";

  private CustomerController customers;

  @BeforeEach
  void setUp() {
    TestFixtures.saveDefaultTemplates(PresetDocuments.BLOCKS);
    customers = TestWiring.customerController();
    VatAndEInvoiceTest.saveOwner(false, "030 123456");
  }

  @Test
  void anInvoiceIsAddressedToTheBillingAddress() throws Exception {
    Map<String, Object> billing = new LinkedHashMap<>();
    billing.put("billingStreet", "Rechnungsweg");
    billing.put("billingHouseNumber", 9);
    billing.put("billingPostalCode", "54321");
    billing.put("billingCity", "Rechnungsstadt");
    int customer =
        customers.createCustomer(PresetJson.customer(PresetDocuments.customer(), billing)).getId();

    int invoice = issueInvoice(customer);

    PartySnapshot.Party buyer =
        PartySnapshot.fromJson(TestWiring.invoiceRepository().findById(invoice).getPartySnapshot())
            .buyer();
    assertEquals("Rechnungsweg 9", buyer.street());
    assertEquals("54321", buyer.postalCode());
    assertEquals("Rechnungsstadt", buyer.city());
    assertEquals(List.of("Rechnungsweg 9"), values(ubl(invoice), UBL_STREET));
    assertEquals(List.of("Rechnungsweg 9"), values(cii(invoice), CII_STREET));
    String page = page(invoice);
    assertTrue(page.contains("Rechnungsweg 9"), page);
    assertTrue(page.contains("54321 Rechnungsstadt"), page);
    assertFalse(page.contains("Lieferstraße"), "not the customer's address: " + page);
  }

  @Test
  void withoutBillingAddressTheCustomersAddressIsUsed() throws Exception {
    int customer = customers.createCustomer(PresetDocuments.customer()).getId();

    int invoice = issueInvoice(customer);

    assertEquals(List.of("Lieferstraße 5"), values(ubl(invoice), UBL_STREET));
    assertEquals(List.of("Lieferstraße 5"), values(cii(invoice), CII_STREET));
    assertTrue(page(invoice).contains("10115 Berlin"));
  }
}
