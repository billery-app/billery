package de.billery.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The schema of the customer presets (#142) in all three places: the desktop schema ({@code
 * src/main/resources/scheme-h2.sql}), an idempotent H2 step in {@link DatabaseMigration} for an
 * installed desktop database, and a Flyway migration for PostgreSQL.
 */
@TestDatabase
class CustomerPresetsSchemaTest {

  /** New columns per table. */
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
          List.of("cash_discount_percent", "cash_discount_days"));

  private static final List<String> PRICE_COLUMNS =
      List.of("customer_id", "item_type", "article_id", "service_id", "unit_price");

  @Test
  void theDesktopSchemaHasThePresets() throws IOException {
    String schema =
        Files.readString(Path.of("src/main/resources/scheme-h2.sql"), StandardCharsets.UTF_8);
    for (Map.Entry<String, List<String>> table : COLUMNS.entrySet()) {
      String block = createTable(schema, table.getKey());
      for (String column : table.getValue()) {
        assertTrue(block.contains(column), "scheme-h2.sql: " + table.getKey() + "." + column);
      }
    }
    String prices = createTable(schema, "customer_price");
    for (String column : PRICE_COLUMNS) {
      assertTrue(prices.contains(column), "scheme-h2.sql: customer_price." + column);
    }
  }

  @Test
  void aFlywayMigrationAddsThePresets() throws IOException {
    StringBuilder all = new StringBuilder();
    for (Resource file :
        new PathMatchingResourcePatternResolver()
            .getResources("classpath:db/migration/**/V*.sql")) {
      try (InputStream in = file.getInputStream()) {
        String sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        if (sql.contains("customer_price") || sql.contains("cash_discount_percent")) {
          all.append(sql).append('\n');
        }
      }
    }
    String migration = all.toString().toLowerCase(Locale.ROOT);
    assertTrue(
        migration.contains("create table") && migration.contains("customer_price"),
        "no Flyway migration creates customer_price");
    for (List<String> columns : COLUMNS.values()) {
      for (String column : columns) {
        assertTrue(migration.contains(column), "no Flyway migration adds " + column);
      }
    }
    assertTrue(
        migration.contains("tenant_id"),
        "customer_price is a tenant table (tenant_id, composite foreign keys, multi-tenancy.md)");
    assertTrue(!migration.contains("force row level security"), "never FORCE row-level security");
  }

  @Test
  void anInstalledDesktopDatabaseGetsThePresetsOnce() throws SQLException {
    assumeTrue(Database.getUrl().startsWith("jdbc:h2:"), "the step is H2's (desktop)");
    execute("DROP TABLE IF EXISTS customer_price");
    for (Map.Entry<String, List<String>> table : COLUMNS.entrySet()) {
      for (String column : table.getValue()) {
        execute("ALTER TABLE " + table.getKey() + " DROP COLUMN IF EXISTS " + column);
      }
    }
    try {
      DatabaseMigration.runMigrations();
      DatabaseMigration.runMigrations();

      List<String> missing = new ArrayList<>();
      for (Map.Entry<String, List<String>> table : COLUMNS.entrySet()) {
        for (String column : table.getValue()) {
          if (!hasColumn(table.getKey(), column)) {
            missing.add(table.getKey() + "." + column);
          }
        }
      }
      for (String column : PRICE_COLUMNS) {
        if (!hasColumn("customer_price", column)) {
          missing.add("customer_price." + column);
        }
      }
      assertEquals(List.of(), missing, "the H2 migration step adds the presets");
    } finally {
      restore();
    }
  }

  /** Puts the test schema back if the migration step did not, so later tests keep their schema. */
  private static void restore() throws SQLException {
    execute(
        "ALTER TABLE owner ADD COLUMN IF NOT EXISTS payment_term_days INT",
        "ALTER TABLE owner ADD COLUMN IF NOT EXISTS cash_discount_percent DECIMAL(5,2)",
        "ALTER TABLE owner ADD COLUMN IF NOT EXISTS cash_discount_days INT",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS payment_term_days INT",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS cash_discount_percent DECIMAL(5,2)",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS cash_discount_days INT",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS discount_percent DECIMAL(5,2)",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS billing_street VARCHAR(255)",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS billing_house_number INT",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS billing_postal_code VARCHAR(20)",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS billing_city VARCHAR(255)",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS preferred_template_id INT",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS cash_discount_percent DECIMAL(5,2)",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS cash_discount_days INT",
        "CREATE TABLE IF NOT EXISTS customer_price ("
            + " id INT AUTO_INCREMENT PRIMARY KEY,"
            + " customer_id INT NOT NULL,"
            + " item_type VARCHAR(20) NOT NULL CHECK (item_type IN ('ARTICLE', 'SERVICE')),"
            + " article_id INT,"
            + " service_id INT,"
            + " unit_price DECIMAL(10,2) NOT NULL CHECK (unit_price >= 0),"
            + " FOREIGN KEY (customer_id) REFERENCES customer(id) ON DELETE CASCADE,"
            + " FOREIGN KEY (article_id) REFERENCES article(id) ON DELETE CASCADE,"
            + " FOREIGN KEY (service_id) REFERENCES service(id) ON DELETE CASCADE)");
  }

  /** The {@code CREATE TABLE} statement of one table; fails if the schema has none. */
  private static String createTable(String schema, String table) {
    Matcher m =
        Pattern.compile(
                "CREATE TABLE IF NOT EXISTS " + table + " \\((.*?)\\n\\);",
                Pattern.DOTALL | Pattern.CASE_INSENSITIVE)
            .matcher(schema);
    assertTrue(m.find(), "scheme-h2.sql has no table " + table);
    return m.group(1).toLowerCase(Locale.ROOT);
  }

  private static boolean hasColumn(String table, String column) throws SQLException {
    try (Connection c = Database.getConnection();
        ResultSet rs =
            c.getMetaData()
                .getColumns(
                    null, null, table.toUpperCase(Locale.ROOT), column.toUpperCase(Locale.ROOT))) {
      return rs.next();
    }
  }

  private static void execute(String... statements) throws SQLException {
    try (Connection conn = Database.getConnection();
        Statement stmt = conn.createStatement()) {
      for (String sql : statements) {
        stmt.execute(sql);
      }
    }
  }
}
