package de.billery;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.data.Database;
import de.billery.data.DatabaseException;
import de.billery.data.Owner;
import de.billery.data.TestDatabaseConfig;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the real startup sequence ({@link MainApp#prepareDatabase()}) against an H2 file database
 * with the same URL shape the desktop shell uses. Migrations abort the start on failure, so they
 * must succeed on a fresh database and again on every later start.
 */
class MainAppDatabaseTest {

  @TempDir Path tempDir;

  @BeforeEach
  void useFreshFileDatabase() {
    System.clearProperty("LOAD_DEMO_DATA");
    Database.setDbPath("jdbc:h2:file:" + tempDir.resolve("database") + ";MODE=MariaDB");
  }

  @AfterEach
  void restoreTestDatabase() {
    System.clearProperty("LOAD_DEMO_DATA");
    TestDatabaseConfig.resetDatabaseConfig();
  }

  @Test
  void freshDatabaseStartsEmptyAndRestartIsIdempotent() throws Exception {
    MainApp.prepareDatabase();
    MainApp.prepareDatabase(); // second start: schema exists, migrations must be no-ops

    assertEquals(0, count("customer"), "no demo customers without LOAD_DEMO_DATA");
    assertEquals(0, count("invoice"));
    assertEquals(0, count("document_number_series"), "numbering must start at 1");
    assertEquals(4, count("invoice_template"), "seed templates are part of the schema");
  }

  @Test
  void ownerWithUrlAndIbanCanBeSaved() throws Exception {
    MainApp.prepareDatabase();

    TestWiring.ownerRepository().save(owner());

    Owner saved = TestWiring.ownerRepository().findOwner();
    assertNotNull(saved);
    assertEquals("DE02120300000000202051", saved.getIban());
    assertEquals("https://example.de", saved.getUrl());
  }

  @Test
  void anInstalledDatabaseFromV030GetsTheCompanyLogoColumn() throws Exception {
    MainApp.prepareDatabase();
    // the schema of v0.3.0: owner without logo_url
    try (Connection db = Database.getConnection();
        Statement statement = db.createStatement()) {
      statement.execute("ALTER TABLE owner DROP COLUMN logo_url");
    }

    MainApp.prepareDatabase(); // the next start of the new version migrates
    MainApp.prepareDatabase(); // and the one after that changes nothing

    Owner owner = owner();
    owner.setLogoUrl("/uploads/logo.png");
    TestWiring.ownerRepository().save(owner);
    assertEquals("/uploads/logo.png", TestWiring.ownerRepository().findOwner().getLogoUrl());
  }

  @Test
  void demoDataIsLoadedOnlyWhenRequested() throws Exception {
    System.setProperty("LOAD_DEMO_DATA", "true");

    MainApp.prepareDatabase();

    // The test classpath's dummies.sql seeds the number series and the prefixes.
    assertTrue(count("document_number_series") > 0);
  }

  @Test
  void unreachableDatabaseAbortsStartInsteadOfInitializing() {
    Database.setDbPath("jdbc:h2:file:" + tempDir.resolve("db") + ";IFEXISTS=TRUE");

    assertThrows(DatabaseException.class, MainApp::prepareDatabase);
  }

  private static Owner owner() {
    return new Owner(
        0,
        "Erika",
        "Muster",
        "Muster & Söhne GmbH",
        "GmbH",
        "12345",
        "Ort",
        "Weg",
        1,
        "",
        "info@example.de",
        "https://example.de",
        "DE123456789",
        "DE02120300000000202051",
        false);
  }

  private static int count(String table) throws SQLException {
    try (Connection conn = Database.getConnection();
        Statement stmt = conn.createStatement();
        // nosemgrep: java.lang.security.audit.formatted-sql-string.formatted-sql-string
        ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table)) { // test constants
      rs.next();
      return rs.getInt(1);
    }
  }
}
