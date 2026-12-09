package de.billery.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;

/**
 * The schema of payment reminders and dunning letters (#70): the default template's blocks are the
 * same in all four places that seed them, the H2 migration step is idempotent, and the dunning
 * CHECK constraint and unique index refuse what they should.
 */
@TestDatabase
class DunningSchemaTest {

  /** Seeds on the test classpath: the PostgreSQL migration and the test H2 schema. */
  private static final String[] SEEDS = {"/db/migration/0.5/V7__dunning.sql", "/scheme-h2.sql"};

  @Test
  void templateBlocksAreTheSameEverywhereAndParse() throws IOException {
    String blocks = DatabaseMigration.DUNNING_TEMPLATE_BLOCKS;
    for (String seed : SEEDS) {
      assertTrue(read(seed).contains("'" + blocks + "'"), seed + " has other dunning blocks");
    }
    // the desktop schema (main resources) is shadowed on the test classpath by the test one
    assertTrue(
        Files.readString(Path.of("src/main/resources/scheme-h2.sql"), StandardCharsets.UTF_8)
            .contains("'" + blocks + "'"),
        "main scheme-h2.sql has other dunning blocks");
    JsonNode tree = new ObjectMapper().readTree(blocks);
    assertEquals(8, tree.size());
    assertEquals("{{mahnstufe}}", tree.get(3).get("data").get("invoiceTitle").asText());
  }

  @Test
  void migrationStepIsIdempotentAndSeedsTheTemplateOnce() throws SQLException {
    assumeTrue(Database.getUrl().startsWith("jdbc:h2:"), "the step is H2's (desktop)");
    DatabaseMigration.runMigrations();
    DatabaseMigration.runMigrations();
    assertEquals(1, count("SELECT COUNT(*) FROM invoice_template WHERE document_type_id = 7"));
    assertEquals(1, count("SELECT COUNT(*) FROM document_type WHERE id = 7"));
  }

  @Test
  void checkAndUniqueIndexGuardTheDunningColumns() throws SQLException {
    execute(
        "INSERT INTO customer (id, first_name, last_name) VALUES (1, 'Test', 'Customer')",
        "INSERT INTO invoice (id, customer_id, invoice_date, total_price, tax_rate,"
            + " document_type_id, document_status_id) VALUES (1, 1, '2026-01-01', 100, 0.19, 1, 2)",
        dunning(2, 0, "5.00"));
    assertThrows(SQLException.class, () -> execute(dunning(3, 0, "0.00")), "same stage twice");
    assertThrows(SQLException.class, () -> execute(dunning(4, 3, "0.00")), "stage above 2");
    assertThrows(SQLException.class, () -> execute(dunning(5, 1, "-1.00")), "negative fee");
    execute(dunning(6, 1, "0.00"));
    assertEquals(2, count("SELECT COUNT(*) FROM invoice WHERE dunned_invoice_id = 1"));
  }

  private static String dunning(int id, int stage, String fee) {
    return "INSERT INTO invoice (id, customer_id, invoice_date, total_price, tax_rate,"
        + " document_type_id, document_status_id, dunned_invoice_id, dunning_stage, dunning_fee,"
        + " dunning_open_amount) VALUES ("
        + id
        + ", 1, '2026-02-01', 0, 0.19, 7, 2, 1, "
        + stage
        + ", "
        + fee
        + ", 119.00)";
  }

  private static String read(String resource) throws IOException {
    try (InputStream in = DunningSchemaTest.class.getResourceAsStream(resource)) {
      assertTrue(in != null, resource + " not found");
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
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

  private static int count(String sql) throws SQLException {
    try (Connection conn = Database.getConnection();
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery(sql)) {
      rs.next();
      return rs.getInt(1);
    }
  }
}
