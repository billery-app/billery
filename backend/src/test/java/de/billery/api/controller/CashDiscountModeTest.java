package de.billery.api.controller;

import static de.billery.api.controller.PresetDocuments.issueInvoice;
import static de.billery.api.controller.PresetDocuments.page;
import static de.billery.api.controller.PresetDocuments.paymentTerms;
import static de.billery.api.controller.PresetJson.empty;
import static de.billery.api.controller.PresetJson.field;
import static de.billery.api.controller.PresetJson.tree;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.error.ApiException;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.UserFacing;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/**
 * The three Skonto choices of a customer (#142): the company default (percent and days empty), an
 * own Skonto (percent and days greater than 0) and none (percent 0, days empty). None wins over the
 * company default on the page of a draft and an issued invoice and in BT-20 of both XMLs. For the
 * company itself 0 is no valid Skonto, and a percent with more than two decimals is refused rather
 * than rounded (0.004 must not turn into none).
 */
@TestDatabase
class CashDiscountModeTest {

  private static final Pattern PRINTED = Pattern.compile("Skonto \\d");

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
  void noneIsStoredAsZeroPercentWithoutDaysAndStaysApartFromTheCompanyDefault() {
    int none = customer(skonto("0", null));
    int company = customer(skonto(null, null));

    JsonNode stored = tree(customers.getCustomer(none).getBody());
    TestMoney.assertAmount(0, field(stored, "cashDiscountPercent").decimalValue(), 0);
    assertTrue(empty(stored, "cashDiscountDays"), "none has no days: " + stored);
    JsonNode inherited = tree(customers.getCustomer(company).getBody());
    assertTrue(empty(inherited, "cashDiscountPercent"), "company default: " + inherited);
  }

  @Test
  void noneWinsOverTheCompanyDefaultOnTheIssuedInvoiceAndInBothXmls() throws Exception {
    companySkonto("2", 10);
    int control = issueInvoice(customer(skonto(null, null)));
    String controlTerms = paymentTerms(control);
    assertTrue(
        controlTerms.contains("#SKONTO#TAGE=10#PROZENT=2.00#"),
        "the company default in BT-20: " + controlTerms);
    String controlPage = page(control);
    assertTrue(PRINTED.matcher(controlPage).find(), "the company default printed: " + controlPage);
    int customer = customer(skonto("0", null));

    int invoice = issueInvoice(customer);

    String terms = paymentTerms(invoice);
    assertFalse(terms.contains("#SKONTO#"), "no Skonto in BT-20: " + terms);
    assertTrue(terms.contains("Zahlbar bis"), "the due date stays in BT-20: " + terms);
    String page = page(invoice);
    assertFalse(PRINTED.matcher(page).find(), "no Skonto on the page: " + page);
  }

  @Test
  void theDraftShowsTheCompanyDefaultOnlyForACustomerWithoutChoice() throws Exception {
    companySkonto("2", 10);
    int inherits = draft(customer(skonto(null, null)));
    int none = draft(customer(skonto("0", null)));

    String inherited = page(inherits);
    assertTrue(PRINTED.matcher(inherited).find(), "the company default: " + inherited);
    String page = page(none);
    assertFalse(PRINTED.matcher(page).find(), "none on the draft: " + page);
  }

  @Test
  void theCompanyCannotSetZeroPercent() {
    assertBadRequest(() -> owners.updateOwner(ownerId, PresetJson.owner(skonto("0", null))));
    assertBadRequest(() -> owners.updateOwner(ownerId, PresetJson.owner(skonto("0", 10))));
  }

  @Test
  void aPercentWithMoreThanTwoDecimalsIsRefusedNotRounded() {
    long before = customers.getCustomerPage(0, 50, null, "id").getBody().total();

    assertBadRequest(() -> customers.createCustomer(withSkonto(skonto("0.004", null))));
    assertBadRequest(() -> customers.createCustomer(withSkonto(skonto("2.005", 10))));
    assertBadRequest(() -> owners.updateOwner(ownerId, PresetJson.owner(skonto("2.125", 10))));

    assertEquals(before, customers.getCustomerPage(0, 50, null, "id").getBody().total());
  }

  @Test
  void aCombinationThatIsNeitherCompanyOwnNorNoneIsRefused() {
    for (Map<String, Object> invalid :
        List.of(skonto("0", 10), skonto("2", null), skonto(null, 10), skonto("2", 0))) {
      assertBadRequest(() -> customers.createCustomer(withSkonto(invalid)));
    }
  }

  private int customer(Map<String, Object> skonto) {
    return customers.createCustomer(withSkonto(skonto)).getId();
  }

  private static de.billery.api.dto.CustomerDto withSkonto(Map<String, Object> skonto) {
    return PresetJson.customer(PresetDocuments.customer(), skonto);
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

  /** A 400 with a code, whichever of the two 400 exceptions carries it. */
  static void assertBadRequest(Executable call) {
    Throwable thrown = assertThrows(Throwable.class, call, "the request is refused with a 400");
    boolean badRequest =
        thrown instanceof BadRequestException
            || thrown instanceof ApiException api && api.status() == HttpStatus.BAD_REQUEST;
    assertTrue(badRequest, "a 400, not " + thrown);
    assertNotNull(((UserFacing) thrown).userMessage().code(), "a coded answer");
  }
}
