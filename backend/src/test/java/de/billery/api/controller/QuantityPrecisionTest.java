package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import de.billery.TestFixtures;
import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.error.BadRequestException;
import de.billery.db.Database;
import de.billery.db.DatabaseMigration;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Prüfbericht F4: a quantity is stored as entered, up to four decimals, and its line total is
 * computed from exactly that quantity; a fifth decimal is refused instead of rounded away.
 */
@TestDatabase
class QuantityPrecisionTest {

  private int customer;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates("[]");
    customer =
        TestWiring.customerController()
            .createCustomer(new CustomerDto(null, "A", "B", "1", "O", "W", 1, "", "", "", "", null))
            .getId();
  }

  private InvoiceDto draft(String quantity) {
    return TestFixtures.invoiceDto(customer)
        .items(
            List.of(
                TestFixtures.line("Kabel", new BigDecimal(quantity), new BigDecimal("10.00"))
                    .build()))
        .build();
  }

  @Test
  void fourDecimalsAreStoredAsEnteredAndMatchTheTotal() {
    InvoiceDto saved = TestWiring.invoiceController().createInvoice(draft("0.125"));

    var item = TestWiring.invoiceController().getInvoice(saved.id()).getBody().items().get(0);
    assertEquals(0, new BigDecimal("0.125").compareTo(item.quantity()), "not rounded to 0.13");
    TestMoney.assertAmount(1.25, item.totalPrice(), 0);
  }

  @Test
  void aFifthDecimalIsRefusedWithACode() {
    BadRequestException refused =
        assertThrows(
            BadRequestException.class,
            () -> TestWiring.invoiceController().createInvoice(draft("0.12345")));
    assertEquals("request.quantityInvalid", refused.userMessage().code().code());
  }

  @Test
  void anInstalledDesktopDatabaseGetsFourDecimals() throws Exception {
    assumeTrue(Database.getUrl().startsWith("jdbc:h2:"), "the step is H2's (desktop)");
    try (Connection c = Database.getConnection();
        Statement s = c.createStatement()) {
      s.execute("ALTER TABLE invoice_item ALTER COLUMN quantity SET DATA TYPE DECIMAL(10,2)");
    }
    assertEquals(2, quantityScale());

    DatabaseMigration.runMigrations();
    DatabaseMigration.runMigrations();

    assertEquals(4, quantityScale());
  }

  private static int quantityScale() throws Exception {
    try (Connection c = Database.getConnection();
        ResultSet rs = c.getMetaData().getColumns(null, null, "INVOICE_ITEM", "QUANTITY")) {
      rs.next();
      return rs.getInt("DECIMAL_DIGITS");
    }
  }
}
