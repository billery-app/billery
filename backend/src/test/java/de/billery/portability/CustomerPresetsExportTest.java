package de.billery.portability;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.TestFixtures;
import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.data.Article;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Service;
import de.billery.db.PresetSchema;
import de.billery.db.TestDatabase;
import de.billery.db.TestDatabaseConfig;
import de.billery.export.ZipExportRun;
import de.billery.storage.LocalFileStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The customer presets (#142) move with the company (#17, #76): the company defaults, the presets
 * of a customer and its prices per catalog item are in the export, and after an import into an
 * empty installation the prices and the preferred template point at the moved rows.
 */
@TestDatabase
class CustomerPresetsExportTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  @TempDir Path uploads;

  private LocalFileStorage storage;

  @BeforeEach
  void company() {
    PresetSchema.require();
    storage = new LocalFileStorage(uploads);
    InvoiceTemplate template = new InvoiceTemplate();
    template.setName("Stammkunde");
    template.setDocumentTypeId(1);
    template.setDefault(true);
    template.setBlocks(
        "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]");
    int templateId = TestWiring.templateRepository().save(template).getId();
    TestWiring.ownerRepository().save(TestFixtures.owner());
    int prices = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    int discount = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    int article =
        TestWiring.articleRepository()
            .save(new Article("Heizkörper", bd(90), bd(180), "Stk", "", ""))
            .getId();
    int service =
        TestWiring.serviceRepository()
            .save(new Service("Wartung", 0, "", bd(70), "Std", ""))
            .getId();
    sql(
        "UPDATE owner SET payment_term_days = 14, cash_discount_percent = 2.00,"
            + " cash_discount_days = 7");
    sql(
        "UPDATE customer SET payment_term_days = 21, cash_discount_percent = 3.00,"
            + " cash_discount_days = 10, billing_street = 'Rechnungsweg', billing_house_number = 9,"
            + " billing_postal_code = '54321', billing_city = 'Rechnungsstadt',"
            + " preferred_template_id = "
            + templateId
            + " WHERE id = "
            + prices);
    sql("UPDATE customer SET discount_percent = 10.00 WHERE id = " + discount);
    sql(
        "INSERT INTO customer_price (customer_id, item_type, article_id, unit_price) VALUES ("
            + prices
            + ", 'ARTICLE', "
            + article
            + ", 150.00)");
    sql(
        "INSERT INTO customer_price (customer_id, item_type, service_id, unit_price) VALUES ("
            + prices
            + ", 'SERVICE', "
            + service
            + ", 60.00)");
  }

  @Test
  void theExportContainsTheDefaultsThePresetsAndTheCustomerPrices() throws Exception {
    Map<String, byte[]> zip = unzip(export());

    List<String> tables = new ArrayList<>();
    for (JsonNode table : JSON.readTree(zip.get("manifest.json")).get("tables")) {
      tables.add(table.get("name").asText());
    }
    assertTrue(tables.contains("customer_price"), "customer_price is exported: " + tables);
    assertTrue(
        tables.indexOf("customer_price") > tables.indexOf("customer")
            && tables.indexOf("customer_price") > tables.indexOf("article")
            && tables.indexOf("customer_price") > tables.indexOf("service"),
        "parents before children: " + tables);

    JsonNode owner = lines(zip.get("tables/owner.jsonl")).getFirst();
    assertEquals(14, owner.get("payment_term_days").asInt(), owner.toString());
    assertDecimal(2, owner.get("cash_discount_percent"));
    assertEquals(7, owner.get("cash_discount_days").asInt());

    List<JsonNode> customers = lines(zip.get("tables/customer.jsonl"));
    JsonNode customer = row(customers, "billing_city", "Rechnungsstadt");
    assertEquals(21, customer.get("payment_term_days").asInt(), customer.toString());
    assertDecimal(3, customer.get("cash_discount_percent"));
    assertEquals(10, customer.get("cash_discount_days").asInt());
    assertEquals("Rechnungsweg", customer.get("billing_street").asText());
    assertEquals(9, customer.get("billing_house_number").asInt());
    assertEquals("54321", customer.get("billing_postal_code").asText());
    assertTrue(customer.hasNonNull("preferred_template_id"), "the preferred template: " + customer);
    assertTrue(
        customer.get("discount_percent") == null || customer.get("discount_percent").isNull(),
        "a customer with prices has no discount: " + customer);
    JsonNode discounted = null;
    for (JsonNode candidate : customers) {
      if (candidate.hasNonNull("discount_percent")) {
        discounted = candidate;
      }
    }
    assertNotNull(discounted, "the customer with a discount: " + customers);
    assertDecimal(10, discounted.get("discount_percent"));

    assertNotNull(zip.get("tables/customer_price.jsonl"), "the customer prices file");
    List<JsonNode> prices = lines(zip.get("tables/customer_price.jsonl"));
    assertEquals(2, prices.size(), prices.toString());
    assertDecimal(150, row(prices, "item_type", "ARTICLE").get("unit_price"));
    assertDecimal(60, row(prices, "item_type", "SERVICE").get("unit_price"));
  }

  @Test
  void afterAMoveThePricesAndThePreferredTemplatePointAtTheMovedRows() throws Exception {
    byte[] export = export();
    TestDatabaseConfig.clearData();

    TestWiring.companyImportService(storage).importCompany(new ByteArrayInputStream(export), null);

    var db = TestWiring.jdbcClient();
    assertEquals(14, db.sql("SELECT payment_term_days FROM owner").query(Integer.class).single());
    TestMoney.assertAmount(
        2, db.sql("SELECT cash_discount_percent FROM owner").query(BigDecimal.class).single(), 0);
    String moved =
        " FROM customer_price p JOIN customer c ON c.id = p.customer_id"
            + " WHERE c.billing_city = 'Rechnungsstadt'";
    assertEquals(
        List.of("Heizkörper"),
        db.sql(
                "SELECT a.article_name FROM article a WHERE a.id IN (SELECT p.article_id"
                    + moved
                    + ")")
            .query(String.class)
            .list(),
        "the article price points at the moved article");
    assertEquals(
        List.of("Wartung"),
        db.sql(
                "SELECT s.servicename FROM service s WHERE s.id IN (SELECT p.service_id"
                    + moved
                    + ")")
            .query(String.class)
            .list(),
        "the service price points at the moved service");
    TestMoney.assertAmount(
        150,
        db.sql("SELECT p.unit_price" + moved + " AND p.item_type = 'ARTICLE'")
            .query(BigDecimal.class)
            .single(),
        0);
    TestMoney.assertAmount(
        60,
        db.sql("SELECT p.unit_price" + moved + " AND p.item_type = 'SERVICE'")
            .query(BigDecimal.class)
            .single(),
        0);
    assertEquals(
        "Stammkunde",
        db.sql(
                "SELECT t.name FROM customer c JOIN invoice_template t"
                    + " ON t.id = c.preferred_template_id WHERE c.billing_city = 'Rechnungsstadt'")
            .query(String.class)
            .single(),
        "the preferred template moved along");
    TestMoney.assertAmount(
        10,
        db.sql("SELECT discount_percent FROM customer WHERE discount_percent IS NOT NULL")
            .query(BigDecimal.class)
            .single(),
        0);
  }

  private byte[] export() throws IOException {
    CompanyExportService service =
        TestWiring.companyExportService(storage, TestWiring.exportRuns());
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipExportRun run = service.prepare()) {
      service.writeTo(run, out);
    }
    return out.toByteArray();
  }

  private static void sql(String statement) {
    TestWiring.jdbcClient().sql(statement).update();
  }

  private static Map<String, byte[]> unzip(byte[] export) throws IOException {
    Map<String, byte[]> entries = new LinkedHashMap<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(export))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        entries.put(entry.getName(), zip.readAllBytes());
      }
    }
    return entries;
  }

  /** A decimal column is exported as plain text without rounding (RowJson). */
  private static void assertDecimal(double expected, JsonNode value) {
    assertNotNull(value, "the column is exported");
    assertTrue(value.isTextual(), "decimals as text: " + value);
    assertFalse(value.asText().contains("E"), "plain notation: " + value);
    TestMoney.assertAmount(expected, new BigDecimal(value.asText()), 0);
  }

  private static JsonNode row(List<JsonNode> rows, String column, String value) {
    for (JsonNode candidate : rows) {
      if (value.equals(candidate.path(column).asText(null))) {
        return candidate;
      }
    }
    throw new AssertionError("no row with " + column + " = " + value + ": " + rows);
  }

  private static List<JsonNode> lines(byte[] content) throws IOException {
    List<JsonNode> rows = new ArrayList<>();
    for (String line : new String(content, StandardCharsets.UTF_8).split("\n")) {
      if (!line.isBlank()) {
        rows.add(JSON.readTree(line));
      }
    }
    return rows;
  }
}
