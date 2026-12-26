package de.billery.db;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.TestWiring;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The schema of the customer presets (#142) as the tests on the database expect it. Tests that
 * write the new columns or {@code customer_price} with plain SQL call {@link #require()} first, so
 * a database without the presets (H2 or PostgreSQL) fails with an assertion that names what is
 * missing instead of an SQL error.
 */
public final class PresetSchema {

  /** New columns per table, {@code customer_price} included. */
  private static final Map<String, List<String>> COLUMNS =
      Map.of(
          "owner",
          List.of("payment_term_days", "cash_discount_percent", "cash_discount_days"),
          "customer",
          List.of(
              "payment_term_days",
              "cash_discount_percent",
              "cash_discount_days",
              "discount_percent",
              "billing_street",
              "billing_house_number",
              "billing_postal_code",
              "billing_city",
              "preferred_template_id"),
          "invoice",
          List.of("cash_discount_percent", "cash_discount_days"),
          "customer_price",
          List.of("customer_id", "item_type", "article_id", "service_id", "unit_price"));

  private PresetSchema() {}

  /** Asserts that every column of the presets exists in the database the test runs on. */
  public static void require() {
    List<String> missing = new ArrayList<>();
    for (Map.Entry<String, List<String>> table : COLUMNS.entrySet()) {
      for (String column : table.getValue()) {
        int found =
            TestWiring.jdbcClient()
                .sql(
                    "SELECT COUNT(*) FROM information_schema.columns"
                        + " WHERE LOWER(table_name) = :table AND LOWER(column_name) = :column")
                .param("table", table.getKey())
                .param("column", column)
                .query(Integer.class)
                .single();
        if (found == 0) {
          missing.add(table.getKey() + "." + column);
        }
      }
    }
    assertEquals(List.of(), missing, "the database lacks the customer presets (#142)");
  }
}
