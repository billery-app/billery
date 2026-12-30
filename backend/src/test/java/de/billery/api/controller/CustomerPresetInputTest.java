package de.billery.api.controller;

import static de.billery.api.controller.CashDiscountModeTest.assertBadRequest;
import static de.billery.api.controller.PresetJson.field;
import static de.billery.api.controller.PresetJson.price;
import static de.billery.api.controller.PresetJson.prices;
import static de.billery.api.controller.PresetJson.tree;
import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.data.Article;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Input the customer presets (#142) refuse with a coded 400 instead of storing it or failing with a
 * 500: a billing address with a field but without postal code and city, and a customer price for a
 * catalog item that does not exist (never existed or was deleted).
 */
@TestDatabase
class CustomerPresetInputTest {

  private CustomerController customers;

  @BeforeEach
  void setUp() {
    customers = TestWiring.customerController();
  }

  @Test
  void aBillingAddressNeedsPostalCodeAndCityOnceOneFieldIsFilled() {
    long before = total();

    assertBadRequest(() -> customers.createCustomer(billing(Map.of("billingStreet", "Weg"))));
    assertBadRequest(
        () -> customers.createCustomer(billing(Map.of("billingCity", "Rechnungsstadt"))));
    assertBadRequest(() -> customers.createCustomer(billing(Map.of("billingPostalCode", "54321"))));
    assertBadRequest(() -> customers.createCustomer(billing(Map.of("billingHouseNumber", 9))));

    assertEquals(before, total(), "nothing is stored");
  }

  @Test
  void anUpdateWithAnIncompleteBillingAddressKeepsTheStoredOne() {
    Map<String, Object> complete = new LinkedHashMap<>();
    complete.put("billingPostalCode", "54321");
    complete.put("billingCity", "Rechnungsstadt");
    int id = customers.createCustomer(billing(complete)).getId();
    assertEquals(
        "Rechnungsstadt",
        field(tree(customers.getCustomer(id).getBody()), "billingCity").stringValue());

    assertBadRequest(
        () ->
            customers.updateCustomer(
                id, billing(Map.of("billingStreet", "Weg", "billingCity", "Rechnungsstadt"))));

    assertEquals(
        "54321",
        field(tree(customers.getCustomer(id).getBody()), "billingPostalCode").stringValue());
  }

  @Test
  void aCustomerPriceForAnUnknownCatalogItemIsACodedBadRequest() {
    long before = total();

    assertBadRequest(() -> customers.createCustomer(withPrice("article", 999_999)));
    assertBadRequest(() -> customers.createCustomer(withPrice("service", 999_999)));

    assertEquals(before, total(), "nothing is stored");
  }

  @Test
  void aCustomerPriceForADeletedArticleIsACodedBadRequest() {
    int article =
        TestWiring.articleRepository()
            .save(
                new Article(
                    "Heizkörper", new BigDecimal("90.00"), new BigDecimal("180.00"), "Stk", "", ""))
            .getId();
    TestWiring.articleRepository().delete(article);

    assertBadRequest(() -> customers.createCustomer(withPrice("article", article)));
  }

  private long total() {
    return customers.getCustomerPage(0, 50, null, "id").getBody().total();
  }

  private static CustomerDto withPrice(String itemType, int itemId) {
    return PresetJson.customer(
        base(), Map.of("itemPrices", prices(price(itemType, itemId, "10.00"))));
  }

  private static CustomerDto billing(Map<String, Object> fields) {
    return PresetJson.customer(base(), fields);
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
