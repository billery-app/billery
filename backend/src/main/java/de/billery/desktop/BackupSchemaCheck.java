package de.billery.desktop;

import de.billery.api.error.ErrorCode;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * Refuses a backup whose database predates v0.3.0, the first release, before anything is restored.
 * The H2 migrations that repaired such databases were removed (no installation existed before
 * 0.3.0, #84), so a restored older database would start with a schema the app no longer brings up
 * to date. The check asks for what the last of those migrations added; a database from v0.3.0 on
 * has all of it.
 */
final class BackupSchemaCheck {

  /** Queries that only a database from v0.3.0 on answers. */
  private static final List<String> PROBES =
      List.of(
          "SELECT COUNT(*) FROM mail_account",
          "SELECT url, iban FROM owner WHERE 1 = 0",
          "SELECT tax_rate_percent, item_name, parent_item_id FROM invoice_item WHERE 1 = 0",
          "SELECT reverses_payment_id FROM payment WHERE 1 = 0",
          "SELECT cancels_invoice_id, tax_treatment FROM invoice WHERE 1 = 0");

  private BackupSchemaCheck() {}

  /**
   * Checks the backup's database (opened read-only by the caller).
   *
   * @param stmt a statement on the backup's database
   * @throws SQLException if it is no Billery database at all (no customer table)
   * @throws BackupRefusedException if it is one from before v0.3.0
   */
  static void requireSupported(Statement stmt) throws SQLException {
    stmt.executeQuery("SELECT COUNT(*) FROM customer").close();
    for (String probe : PROBES) {
      try {
        stmt.executeQuery(probe).close();
      } catch (SQLException missing) {
        throw new BackupRefusedException(ErrorCode.BACKUP_FROM_BEFORE_030.with(), missing);
      }
    }
  }
}
