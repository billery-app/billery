package de.billery.api.controller;

import static de.billery.api.controller.PresetDocuments.CII_TERMS;
import static de.billery.api.controller.PresetDocuments.UBL_TERMS;
import static de.billery.api.controller.PresetDocuments.cii;
import static de.billery.api.controller.PresetDocuments.issueInvoice;
import static de.billery.api.controller.PresetDocuments.ubl;
import static de.billery.api.controller.PresetDocuments.values;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * BT-20 payment terms with Skonto (#142) in the XRechnung syntax: XRechnung 3.0 rule BR-DE-18
 * requires an XML line break after a complete Skonto statement, so the text ends with {@code
 * #SKONTO#TAGE=…#PROZENT=…#} followed by {@code \n}, in the UBL ({@code cbc:Note}) and in the CII
 * ({@code ram:Description} of {@code SpecifiedTradePaymentTerms}). Without Skonto the text is the
 * plain due-date sentence, unchanged.
 */
@de.billery.db.TestDatabase
class PaymentTermsTest {

  private static final String SEGMENT = "#SKONTO#TAGE=10#PROZENT=2.00#";

  private CustomerController customers;

  @BeforeEach
  void setUp() {
    TestFixtures.saveDefaultTemplates(PresetDocuments.BLOCKS);
    customers = TestWiring.customerController();
    VatAndEInvoiceTest.saveOwner(false, "030 123456");
  }

  @Test
  void theSkontoSegmentEndsWithALineBreakInUblAndCii() throws Exception {
    Map<String, Object> skonto = new LinkedHashMap<>();
    skonto.put("cashDiscountPercent", new BigDecimal("2"));
    skonto.put("cashDiscountDays", 10);
    int customer =
        customers.createCustomer(PresetJson.customer(PresetDocuments.customer(), skonto)).getId();

    int invoice = issueInvoice(customer);

    String ubl = single(values(ubl(invoice), UBL_TERMS), "UBL cbc:Note");
    String cii = single(values(cii(invoice), CII_TERMS), "CII ram:Description");
    assertTrue(ubl.endsWith(SEGMENT + "\n"), "BR-DE-18 (UBL): " + visible(ubl));
    assertTrue(cii.endsWith(SEGMENT + "\n"), "BR-DE-18 (CII): " + visible(cii));
  }

  @Test
  void withoutSkontoThePaymentTermsStayUnchanged() throws Exception {
    int customer = customers.createCustomer(PresetDocuments.customer()).getId();

    int invoice = issueInvoice(customer);

    String expected = "Zahlbar bis " + PresetDocuments.DAY.plusDays(30) + " ohne Abzug.";
    assertEquals(expected, single(values(ubl(invoice), UBL_TERMS), "UBL cbc:Note"));
    assertEquals(expected, single(values(cii(invoice), CII_TERMS), "CII ram:Description"));
  }

  private static String single(List<String> texts, String where) {
    assertEquals(1, texts.size(), where + ": " + texts);
    return texts.get(0);
  }

  private static String visible(String text) {
    return "[" + text.replace("\r", "\\r").replace("\n", "\\n") + "]";
  }
}
