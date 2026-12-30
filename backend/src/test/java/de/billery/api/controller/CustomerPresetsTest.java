package de.billery.api.controller;

import static de.billery.api.controller.PresetJson.empty;
import static de.billery.api.controller.PresetJson.field;
import static de.billery.api.controller.PresetJson.price;
import static de.billery.api.controller.PresetJson.prices;
import static de.billery.api.controller.PresetJson.tree;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.UserFacing;
import de.billery.data.Article;
import de.billery.data.Service;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/**
 * Customer presets (#142): payment term, Skonto, a different billing address and a preferred
 * template per customer, the company defaults, and the two pricing modes. A customer has either
 * prices per catalog item or a customer-wide discount, never both: the server refuses the
 * combination whichever of the two was there first, with no precedence or stacking rule.
 */
@TestDatabase
class CustomerPresetsTest {

  private static final String CONFLICT = "customer.pricingModeConflict";

  private CustomerController customers;
  private int article;
  private int service;
  private int template;

  @BeforeEach
  void setUp() {
    customers = TestWiring.customerController();
    template =
        TestFixtures.saveDefaultTemplate(1, "Stammkunde", TestFixtures.TOTALS_BLOCKS).getId();
    article =
        TestWiring.articleRepository()
            .save(
                new Article(
                    "Heizkörper", new BigDecimal("90.00"), new BigDecimal("180.00"), "Stk", "", ""))
            .getId();
    service =
        TestWiring.serviceRepository()
            .save(new Service(0, "Wartung", 0, "", new BigDecimal("70.00"), "Std", ""))
            .getId();
  }

  // --- storing the presets ----------------------------------------------------------------------

  @Test
  void aCustomerStoresPaymentTermSkontoBillingAddressAndPreferredTemplate() {
    Map<String, Object> presets = new LinkedHashMap<>();
    presets.put("paymentTermDays", 21);
    presets.put("cashDiscountPercent", new BigDecimal("2.50"));
    presets.put("cashDiscountDays", 10);
    presets.put("billingStreet", "Rechnungsweg");
    presets.put("billingHouseNumber", 9);
    presets.put("billingPostalCode", "54321");
    presets.put("billingCity", "Rechnungsstadt");
    presets.put("preferredTemplateId", template);

    int id = customers.createCustomer(PresetJson.customer(base(), presets)).getId();
    JsonNode stored = tree(customers.getCustomer(id).getBody());

    assertEquals(21, field(stored, "paymentTermDays").intValue());
    TestMoney.assertAmount(2.5, field(stored, "cashDiscountPercent").decimalValue(), 0);
    assertEquals(10, field(stored, "cashDiscountDays").intValue());
    assertEquals("Rechnungsweg", field(stored, "billingStreet").stringValue());
    assertEquals(9, field(stored, "billingHouseNumber").intValue());
    assertEquals("54321", field(stored, "billingPostalCode").stringValue());
    assertEquals("Rechnungsstadt", field(stored, "billingCity").stringValue());
    assertEquals(template, field(stored, "preferredTemplateId").intValue());
  }

  @Test
  void presetsAreOptionalAndAnUpdateCanClearThem() {
    Map<String, Object> presets = new LinkedHashMap<>();
    presets.put("paymentTermDays", 21);
    presets.put("cashDiscountPercent", new BigDecimal("2"));
    presets.put("cashDiscountDays", 10);
    presets.put("preferredTemplateId", template);
    int id = customers.createCustomer(PresetJson.customer(base(), presets)).getId();
    assertEquals(
        21, field(tree(customers.getCustomer(id).getBody()), "paymentTermDays").intValue());

    customers.updateCustomer(id, base());
    JsonNode cleared = tree(customers.getCustomer(id).getBody());

    for (String name :
        List.of(
            "paymentTermDays",
            "cashDiscountPercent",
            "cashDiscountDays",
            "discountPercent",
            "preferredTemplateId")) {
      assertTrue(empty(cleared, name), name + " falls back to the company default: " + cleared);
    }
    assertEquals(0, field(cleared, "itemPrices").size(), "no customer prices");
  }

  @Test
  void theCompanyDataStoreTheDefaultPaymentTermAndSkonto() {
    OwnerController owners = TestWiring.ownerController();
    Map<String, Object> defaults = new LinkedHashMap<>();
    defaults.put("paymentTermDays", 14);
    defaults.put("cashDiscountPercent", new BigDecimal("2"));
    defaults.put("cashDiscountDays", 7);
    int id = owners.createOwner(PresetJson.owner(defaults)).getId();

    JsonNode stored = tree(owners.getPrimaryOwner().getBody());
    assertEquals(14, field(stored, "paymentTermDays").intValue());
    TestMoney.assertAmount(2, field(stored, "cashDiscountPercent").decimalValue(), 0);
    assertEquals(7, field(stored, "cashDiscountDays").intValue());

    defaults.put("paymentTermDays", 30);
    defaults.put("cashDiscountPercent", null);
    defaults.put("cashDiscountDays", null);
    owners.updateOwner(id, PresetJson.owner(defaults));
    JsonNode updated = tree(owners.getPrimaryOwner().getBody());
    assertEquals(30, field(updated, "paymentTermDays").intValue());
    assertTrue(empty(updated, "cashDiscountPercent"), "no Skonto by default: " + updated);
    assertTrue(empty(updated, "cashDiscountDays"), "no Skonto by default: " + updated);
  }

  // --- the two pricing modes --------------------------------------------------------------------

  @Test
  void aCustomerStoresPricesPerCatalogItem() {
    int id =
        customers
            .createCustomer(
                PresetJson.customer(
                    base(),
                    Map.of(
                        "itemPrices",
                        prices(
                            price("article", article, "150.00"),
                            price("service", service, "60.00")))))
            .getId();

    JsonNode stored = field(tree(customers.getCustomer(id).getBody()), "itemPrices");
    assertEquals(2, stored.size(), stored.toString());
    assertEquals(new BigDecimal("150.00"), priceOf(stored, "article", article).setScale(2));
    assertEquals(new BigDecimal("60.00"), priceOf(stored, "service", service).setScale(2));
    assertTrue(empty(tree(customers.getCustomer(id).getBody()), "discountPercent"));
  }

  @Test
  void aCustomerStoresACustomerWideDiscount() {
    int id =
        customers
            .createCustomer(
                PresetJson.customer(base(), Map.of("discountPercent", new BigDecimal("10"))))
            .getId();

    JsonNode stored = tree(customers.getCustomer(id).getBody());
    TestMoney.assertAmount(10, field(stored, "discountPercent").decimalValue(), 0);
    assertEquals(0, field(stored, "itemPrices").size());
  }

  @Test
  void pricesAndADiscountTogetherAreRefusedOnCreate() {
    long before = customers.getCustomerPage(0, 50, null, "id").getBody().total();

    assertCode(
        () ->
            customers.createCustomer(
                PresetJson.customer(
                    base(),
                    Map.of(
                        "discountPercent",
                        new BigDecimal("10"),
                        "itemPrices",
                        prices(price("article", article, "150.00"))))));

    assertEquals(before, customers.getCustomerPage(0, 50, null, "id").getBody().total());
  }

  @Test
  void aDiscountIsRefusedForACustomerWithPrices() {
    List<Map<String, Object>> itemPrices = prices(price("article", article, "150.00"));
    int id =
        customers
            .createCustomer(PresetJson.customer(base(), Map.of("itemPrices", itemPrices)))
            .getId();

    assertCode(
        () ->
            customers.updateCustomer(
                id,
                PresetJson.customer(
                    base(),
                    Map.of("itemPrices", itemPrices, "discountPercent", new BigDecimal("10")))));

    JsonNode stored = tree(customers.getCustomer(id).getBody());
    assertTrue(empty(stored, "discountPercent"), "the refused discount is not stored");
    assertEquals(1, field(stored, "itemPrices").size(), "the prices are kept");
  }

  @Test
  void pricesAreRefusedForACustomerWithADiscount() {
    int id =
        customers
            .createCustomer(
                PresetJson.customer(base(), Map.of("discountPercent", new BigDecimal("10"))))
            .getId();

    assertCode(
        () ->
            customers.updateCustomer(
                id,
                PresetJson.customer(
                    base(),
                    Map.of(
                        "discountPercent",
                        new BigDecimal("10"),
                        "itemPrices",
                        prices(price("service", service, "60.00"))))));

    JsonNode stored = tree(customers.getCustomer(id).getBody());
    TestMoney.assertAmount(10, field(stored, "discountPercent").decimalValue(), 0);
    assertEquals(0, field(stored, "itemPrices").size(), "the refused prices are not stored");
  }

  @Test
  void aCustomerCanSwitchFromPricesToADiscountAndBack() {
    List<Map<String, Object>> itemPrices = prices(price("article", article, "150.00"));
    int id =
        customers
            .createCustomer(PresetJson.customer(base(), Map.of("itemPrices", itemPrices)))
            .getId();

    customers.updateCustomer(
        id,
        PresetJson.customer(
            base(), Map.of("discountPercent", new BigDecimal("5"), "itemPrices", List.of())));
    JsonNode discount = tree(customers.getCustomer(id).getBody());
    TestMoney.assertAmount(5, field(discount, "discountPercent").decimalValue(), 0);
    assertEquals(0, field(discount, "itemPrices").size());

    customers.updateCustomer(id, PresetJson.customer(base(), Map.of("itemPrices", itemPrices)));
    JsonNode back = tree(customers.getCustomer(id).getBody());
    assertTrue(empty(back, "discountPercent"));
    assertEquals(1, field(back, "itemPrices").size());
  }

  // --- helpers ----------------------------------------------------------------------------------

  private static BigDecimal priceOf(JsonNode prices, String itemType, int itemId) {
    for (JsonNode price : prices) {
      if (itemType.equals(price.get("itemType").stringValue())
          && price.get("itemId").intValue() == itemId) {
        return price.get("unitPrice").decimalValue();
      }
    }
    throw new AssertionError("no price for " + itemType + ":" + itemId + " in " + prices);
  }

  /** A 400 with the code of the conflict, whichever of the two 400 exceptions carries it. */
  private static void assertCode(Executable call) {
    RuntimeException e = assertThrows(RuntimeException.class, call);
    boolean badRequest =
        e instanceof BadRequestException
            || e instanceof ApiException api && api.status() == HttpStatus.BAD_REQUEST;
    assertTrue(badRequest, "a 400, not " + e);
    assertEquals(CONFLICT, ((UserFacing) e).userMessage().code().code());
  }

  private static CustomerDto base() {
    return new CustomerDto(
        null,
        "Max",
        "Müller",
        "10115",
        "Berlin",
        "Lieferstraße",
        5,
        "",
        "k@example.de",
        "",
        "",
        "");
  }
}
