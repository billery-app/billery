package de.billery.api.controller;

import static de.billery.api.controller.PresetJson.field;
import static de.billery.api.controller.PresetJson.price;
import static de.billery.api.controller.PresetJson.prices;
import static de.billery.api.controller.PresetJson.tree;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.UserFacing;
import de.billery.data.Article;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/**
 * Customer prices (#142) fit {@code customer_price.unit_price DECIMAL(10,2)}: more than two
 * significant decimals or 100000000 and more is a 400 {@code customer.presetInvalid}, never a
 * rounded or failed write.
 */
@TestDatabase
class CustomerPriceValidationTest {

  private static final String INVALID = "customer.presetInvalid";
  private static final String[] VALID = {"0", "12.34", "12.340", "99999999.99"};

  private CustomerController customers;
  private final List<Integer> articles = new ArrayList<>();

  @BeforeEach
  void setUp() {
    customers = TestWiring.customerController();
    for (int i = 0; i < VALID.length; i++) {
      articles.add(
          TestWiring.articleRepository()
              .save(
                  new Article(
                      "Artikel " + i,
                      new BigDecimal("90.00"),
                      new BigDecimal("180.00"),
                      "Stk",
                      "",
                      ""))
              .getId());
    }
  }

  @ParameterizedTest(name = "create with {0}")
  @ValueSource(strings = {"12.345", "0.001", "100000000"})
  void aCreateWithAnInvalidPriceIsRefusedAndStoresNothing(String unitPrice) {
    long before = total();

    assertInvalid(
        () ->
            customers.createCustomer(
                withPrices(base("Müller"), prices(price("article", articles.get(0), unitPrice)))));

    assertEquals(before, total(), "no customer is created");
  }

  @ParameterizedTest(name = "update with {0}")
  @ValueSource(strings = {"12.345", "0.001", "100000000"})
  void anUpdateWithAnInvalidPriceKeepsTheStoredCustomer(String unitPrice) {
    int article = articles.get(0);
    int id =
        customers
            .createCustomer(withPrices(base("Müller"), prices(price("article", article, "5.00"))))
            .getId();

    assertInvalid(
        () ->
            customers.updateCustomer(
                id, withPrices(base("Schmidt"), prices(price("article", article, unitPrice)))));

    JsonNode stored = tree(customers.getCustomer(id).getBody());
    assertEquals("Müller", field(stored, "lastName").stringValue(), "master data unchanged");
    TestMoney.assertAmount(
        new BigDecimal("5.00"), priceOf(field(stored, "itemPrices"), article), 0.0);
  }

  @Test
  void aCreateStoresTheBoundaryPricesUnchanged() {
    int id = customers.createCustomer(withPrices(base("Müller"), validPrices())).getId();

    assertValidPricesStored(id);
  }

  @Test
  void anUpdateStoresTheBoundaryPricesUnchanged() {
    List<Map<String, Object>> old = new ArrayList<>();
    for (int article : articles) {
      old.add(price("article", article, "7.77"));
    }
    int id = customers.createCustomer(withPrices(base("Müller"), old)).getId();

    customers.updateCustomer(id, withPrices(base("Müller"), validPrices()));

    assertValidPricesStored(id);
  }

  private void assertValidPricesStored(int id) {
    JsonNode stored = field(tree(customers.getCustomer(id).getBody()), "itemPrices");
    assertEquals(VALID.length, stored.size());
    for (int i = 0; i < VALID.length; i++) {
      TestMoney.assertAmount(new BigDecimal(VALID[i]), priceOf(stored, articles.get(i)), 0.0);
    }
  }

  private List<Map<String, Object>> validPrices() {
    List<Map<String, Object>> result = new ArrayList<>();
    for (int i = 0; i < VALID.length; i++) {
      result.add(price("article", articles.get(i), VALID[i]));
    }
    return result;
  }

  private long total() {
    return customers.getCustomerPage(0, 50, null, "id").getBody().total();
  }

  private static BigDecimal priceOf(JsonNode prices, int itemId) {
    for (JsonNode price : prices) {
      if ("article".equals(price.get("itemType").stringValue())
          && price.get("itemId").intValue() == itemId) {
        return price.get("unitPrice").decimalValue();
      }
    }
    throw new AssertionError("no price for article:" + itemId + " in " + prices);
  }

  /** A 400 with {@code customer.presetInvalid}, whichever 400 exception carries it. */
  private static void assertInvalid(Executable call) {
    Throwable e = assertThrows(Throwable.class, call, "the request is refused");
    boolean badRequest =
        e instanceof BadRequestException
            || e instanceof ApiException api && api.status() == HttpStatus.BAD_REQUEST;
    assertTrue(badRequest, "a 400, not " + e);
    assertEquals(INVALID, ((UserFacing) e).userMessage().code().code());
  }

  private static CustomerDto withPrices(CustomerDto base, List<Map<String, Object>> prices) {
    return PresetJson.customer(base, Map.of("itemPrices", prices));
  }

  private static CustomerDto base(String lastName) {
    return new CustomerDto(
        null,
        "Max",
        lastName,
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
