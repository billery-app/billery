package de.billery.saas;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.db.Database;
import de.billery.db.SchemaMigrator;
import de.billery.db.TestDatabaseConfig;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * {@code purge_tenant}: the operator's way to remove a tenant's data after the retention period. It
 * must cope with the circular references between documents, periods and payments, remove everything
 * of the tenant, and touch nothing of any other tenant. Only the operator can run it.
 */
@EnabledIfEnvironmentVariable(named = "POSTGRES_TEST_URL", matches = ".+")
class TenantPurgeTest {

  private static final String ADMIN_URL = System.getenv("POSTGRES_TEST_URL");

  /**
   * Every table of schema public with a {@code tenant_id} column, read from the catalog: a new
   * tenant table is covered without being added here. Without FORCE (V10, #38) the session tenant
   * that {@code purge_tenant} sets is no second safety net for the owner any more, so a table the
   * purge misses must fail this test ({@link #theFixtureFillsEveryTenantTable} makes sure every
   * table has rows to purge).
   */
  private static List<String> tenantTables() throws SQLException {
    List<String> tables = new java.util.ArrayList<>();
    try (Connection conn = DriverManager.getConnection(ADMIN_URL);
        Statement stmt = conn.createStatement();
        ResultSet rs =
            stmt.executeQuery(
                "SELECT c.table_name FROM information_schema.columns c"
                    + " JOIN information_schema.tables t ON t.table_schema = c.table_schema"
                    + "   AND t.table_name = c.table_name AND t.table_type = 'BASE TABLE'"
                    + " WHERE c.table_schema = 'public' AND c.column_name = 'tenant_id'"
                    + " ORDER BY c.table_name")) {
      while (rs.next()) {
        tables.add(rs.getString(1));
      }
    }
    return tables;
  }

  @BeforeAll
  static void prepare() throws SQLException {
    Database.setDbPath(ADMIN_URL);
    admin("DROP SCHEMA public CASCADE", "CREATE SCHEMA public");
    SchemaMigrator.migrate();
    SaasTestSupport.ensureLoginRole(ADMIN_URL);
    admin(
        "INSERT INTO app_user (id, email) VALUES ('00000000-0000-0000-0000-00000000000a', 'a@x.de')");
    populate(5);
    populate(6);
  }

  @AfterAll
  static void restore() {
    TestDatabaseConfig.resetDatabaseConfig();
  }

  private static void admin(String... statements) throws SQLException {
    try (Connection conn = DriverManager.getConnection(ADMIN_URL);
        Statement stmt = conn.createStatement()) {
      for (String sql : statements) {
        stmt.execute(sql);
      }
    }
  }

  private static int count(String sql) throws SQLException {
    try (Connection conn = DriverManager.getConnection(ADMIN_URL);
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery(sql)) {
      rs.next();
      return rs.getInt(1);
    }
  }

  /** One of everything for a tenant, with the circular references the purge has to break. */
  private static void populate(int t) throws SQLException {
    String user = "'00000000-0000-0000-0000-00000000000a'";
    admin(
        "INSERT INTO tenant (id, name) VALUES (" + t + ", 'T" + t + "')",
        "INSERT INTO tenant_member (tenant_id, user_id, role) VALUES ("
            + t
            + ", "
            + user
            + ", 'OWNER')",
        "INSERT INTO tenant_invitation (tenant_id, email, role, invited_by)"
            + " VALUES ("
            + t
            + ", 'i@x.de', 'READER', "
            + user
            + ")",
        "INSERT INTO tenant_audit (tenant_id, action) VALUES (" + t + ", 'TENANT_CREATED')",
        "INSERT INTO sign_in_log (tenant_id, user_id, session_hash) VALUES ("
            + t
            + ", "
            + user
            + ", repeat('a', 64))",
        "INSERT INTO owner (tenant_id, first_name, last_name, company_name)"
            + " VALUES ("
            + t
            + ", 'A', 'B', 'C')",
        "INSERT INTO user_settings (tenant_id, setting_key, setting_value) VALUES ("
            + t
            + ", 'k', 'v')",
        "INSERT INTO mail_account (tenant_id, name, host, port, security, from_address,"
            + " password_encrypted, is_default) VALUES ("
            + t
            + ", 'Konto', 'smtp.example.com', 587, 'STARTTLS', 'a@x.de', 'v1:x', 1)",
        "INSERT INTO document_number_series (tenant_id, document_type_id, doc_year, last_number)"
            + " VALUES ("
            + t
            + ", 1, 2026, 1)",
        "INSERT INTO invoice_template (tenant_id, name, document_type_id) VALUES ("
            + t
            + ", 'T', 1)",
        "INSERT INTO customer (id, tenant_id, first_name, last_name)"
            + " VALUES ("
            + (t * 100)
            + ", "
            + t
            + ", 'K', 'L')",
        "INSERT INTO article (id, tenant_id, article_name, sales_value)"
            + " VALUES ("
            + (t * 100)
            + ", "
            + t
            + ", 'Art', 1)",
        "INSERT INTO equipment (id, tenant_id, name) VALUES (" + (t * 100) + ", " + t + ", 'Eq')",
        "INSERT INTO service (tenant_id, servicename, sales_value, article_id, equipment_id)"
            + " VALUES ("
            + t
            + ", 'S', 1, "
            + (t * 100)
            + ", "
            + (t * 100)
            + ")",
        // invoice 1 is cancelled by invoice 2 (self reference) and belongs to a period
        "INSERT INTO invoice (id, tenant_id, customer_id, invoice_date, total_price, tax_rate)"
            + " VALUES ("
            + (t * 100 + 1)
            + ", "
            + t
            + ", "
            + (t * 100)
            + ", '2026-01-01', 1, 0.19)",
        "INSERT INTO recurring_plan (tenant_id, source_invoice_id, interval_months, start_date,"
            + " next_date) VALUES ("
            + t
            + ", "
            + (t * 100 + 1)
            + ", 1, '2026-01-01', '2026-02-01')",
        "INSERT INTO invoice_period (id, tenant_id, parent_invoice_id, period_start_date,"
            + " period_end_date) VALUES ("
            + (t * 100 + 1)
            + ", "
            + t
            + ", "
            + (t * 100 + 1)
            + ", '2026-01-01', '2026-01-31')",
        "INSERT INTO invoice_period (id, tenant_id, parent_invoice_id, period_start_date,"
            + " period_end_date, previous_period_id) VALUES ("
            + (t * 100 + 2)
            + ", "
            + t
            + ", "
            + (t * 100 + 1)
            + ", '2026-02-01', '2026-02-28', "
            + (t * 100 + 1)
            + ")",
        "UPDATE invoice SET period_id = " + (t * 100 + 1) + " WHERE id = " + (t * 100 + 1),
        "INSERT INTO invoice (id, tenant_id, customer_id, invoice_date, total_price, tax_rate,"
            + " cancels_invoice_id, parent_invoice_id) VALUES ("
            + (t * 100 + 2)
            + ", "
            + t
            + ", "
            + (t * 100)
            + ", '2026-01-02', 1, 0.19, "
            + (t * 100 + 1)
            + ", "
            + (t * 100 + 1)
            + ")",
        // invoice 3 is a dunning letter of invoice 1 (self reference, #70)
        "INSERT INTO invoice (id, tenant_id, customer_id, invoice_date, total_price, tax_rate,"
            + " document_type_id, dunned_invoice_id, dunning_stage, dunning_fee,"
            + " dunning_open_amount) VALUES ("
            + (t * 100 + 3)
            + ", "
            + t
            + ", "
            + (t * 100)
            + ", '2026-02-01', 0, 0.19, 7, "
            + (t * 100 + 1)
            + ", 0, 0, 1)",
        "INSERT INTO text_snippet (tenant_id, name, body, mail) VALUES (" + t + ", 'N', 'T', 1)",
        // a service package with a line on the article and a note below it (self reference)
        "INSERT INTO service_package (id, tenant_id, name) VALUES ("
            + (t * 100)
            + ", "
            + t
            + ", 'P')",
        "INSERT INTO service_package_line (id, tenant_id, package_id, item_type, article_id)"
            + " VALUES ("
            + (t * 100)
            + ", "
            + t
            + ", "
            + (t * 100)
            + ", 'ARTICLE', "
            + (t * 100)
            + ")",
        "INSERT INTO service_package_line (tenant_id, package_id, parent_line_id, item_type, note)"
            + " VALUES ("
            + t
            + ", "
            + (t * 100)
            + ", "
            + (t * 100)
            + ", 'CUSTOM', 'N')",
        // unbilled work, billed by the first line (reference into the invoice items)
        "INSERT INTO unbilled_item (id, tenant_id, customer_id, item_name, quantity, work_date)"
            + " VALUES ("
            + (t * 100)
            + ", "
            + t
            + ", "
            + (t * 100)
            + ", 'U', 1, '2026-01-01')",
        "INSERT INTO invoice_item (id, tenant_id, invoice_id, item_type, item_id, quantity,"
            + " unit_price, total_price, unbilled_item_id) VALUES ("
            + (t * 100 + 1)
            + ", "
            + t
            + ", "
            + (t * 100 + 1)
            + ", 'ARTICLE', 1, 1, 1, 1, "
            + (t * 100)
            + ")",
        "INSERT INTO invoice_item (tenant_id, invoice_id, item_type, item_id, quantity, unit_price,"
            + " total_price, parent_item_id) VALUES ("
            + t
            + ", "
            + (t * 100 + 1)
            + ", 'CUSTOM', 0, 1,"
            + " 0, 0, "
            + (t * 100 + 1)
            + ")",
        "INSERT INTO document_history (tenant_id, invoice_id, action) VALUES ("
            + t
            + ", "
            + (t * 100 + 1)
            + ", 'CREATED')",
        // a payment and its reversal (self reference)
        "INSERT INTO payment (id, tenant_id, invoice_id, payment_date, amount)"
            + " VALUES ("
            + (t * 100 + 1)
            + ", "
            + t
            + ", "
            + (t * 100 + 1)
            + ", '2026-01-05', 1)",
        "INSERT INTO payment (tenant_id, invoice_id, payment_date, amount, reverses_payment_id)"
            + " VALUES ("
            + t
            + ", "
            + (t * 100 + 1)
            + ", '2026-01-06', -1, "
            + (t * 100 + 1)
            + ")");
    // Only once the schema has the customer prices: without them the fixture still loads, and
    // customerPricesAreATenantTable fails with an assertion instead of prepare() with an error.
    if (hasCustomerPrices()) {
      admin(
          // customer prices (#142): one on the article, one on the service
          "INSERT INTO customer_price (tenant_id, customer_id, item_type, article_id, unit_price)"
              + " VALUES ("
              + t
              + ", "
              + (t * 100)
              + ", 'ARTICLE', "
              + (t * 100)
              + ", 0.80)",
          "INSERT INTO customer_price (tenant_id, customer_id, item_type, service_id, unit_price)"
              + " SELECT "
              + t
              + ", "
              + (t * 100)
              + ", 'SERVICE', id, 0.90 FROM service WHERE tenant_id = "
              + t);
    }
  }

  /** Whether the schema has {@code customer_price} with its tenant column (#142). */
  private static boolean hasCustomerPrices() throws SQLException {
    return count(
            "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = 'public'"
                + " AND table_name = 'customer_price' AND column_name = 'tenant_id'")
        > 0;
  }

  private static int rows(int tenant) throws SQLException {
    int total = count("SELECT COUNT(*) FROM tenant WHERE id = " + tenant);
    for (String table : tenantTables()) {
      total += count("SELECT COUNT(*) FROM " + table + " WHERE tenant_id = " + tenant);
    }
    return total;
  }

  @Test
  void purgeRemovesTheWholeTenantAndLeavesTheOthersAlone() throws SQLException {
    int bystanderBefore = rows(6);
    assertTrue(rows(5) > 15, "the fixture is populated: " + rows(5));

    admin("SELECT purge_tenant(5)");

    assertEquals(0, rows(5), "nothing of the tenant is left");
    assertEquals(bystanderBefore, rows(6), "the other tenant is untouched");
    assertEquals(
        1, count("SELECT COUNT(*) FROM app_user"), "users stay: they may be members elsewhere");
    assertEquals(
        1, count("SELECT COUNT(*) FROM customer WHERE tenant_id = 6"), "bystander data readable");
  }

  @Test
  void theFixtureFillsEveryTenantTable() throws SQLException {
    List<String> empty = new java.util.ArrayList<>();
    for (String table : tenantTables()) {
      if (count("SELECT COUNT(*) FROM " + table + " WHERE tenant_id = 6") == 0) {
        empty.add(table);
      }
    }
    assertEquals(
        List.of(), empty, "tenant tables without fixture rows (add them to populate()): " + empty);
  }

  @Test
  void customerPricesAreATenantTable() throws SQLException {
    assertTrue(
        tenantTables().contains("customer_price"),
        "customer_price (#142) is a tenant table with tenant_id: " + tenantTables());
    assertTrue(
        count("SELECT COUNT(*) FROM customer_price WHERE tenant_id = 6") >= 2,
        "the fixture has customer prices to purge");
  }

  @Test
  void theSeedTenantIsNeverPurged() {
    assertThrows(SQLException.class, () -> admin("SELECT purge_tenant(1)"));
  }

  @Test
  void theApplicationRoleCannotPurgeNorDeleteTenants() throws SQLException {
    var source = SaasTestSupport.appRoleDataSource(ADMIN_URL);
    try (Connection conn = source.getConnection();
        Statement stmt = conn.createStatement()) {
      assertThrows(SQLException.class, () -> stmt.execute("SELECT purge_tenant(6)"));
      assertThrows(SQLException.class, () -> stmt.execute("DELETE FROM tenant WHERE id = 6"));
    }
    assertEquals(1, count("SELECT COUNT(*) FROM tenant WHERE id = 6"));
  }
}
