package de.billery.data;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Schema changes of the H2 database of the desktop app after v0.3.0, its first release.
 *
 * <p>A new desktop installation gets {@code scheme-h2.sql}, which always has the current schema; an
 * installed one (v0.3.0 or later) gets the steps here on every start. No installation existed
 * before v0.3.0, so the 22 steps that repaired older development databases were removed: on a
 * database that v0.3.0 created they changed nothing (checked by building the schema with and
 * without them and comparing columns, constraints, indexes and rows).
 *
 * <p>A schema change after v0.3.0 adds a step here (an idempotent method that checks before it
 * changes, e.g. {@code ALTER TABLE ... ADD COLUMN IF NOT EXISTS}; identifiers in the metadata are
 * upper case on H2), the same change to both {@code scheme-h2.sql} files, and a Flyway migration
 * for PostgreSQL. PostgreSQL never runs these steps.
 */
public final class DatabaseMigration {

  private DatabaseMigration() {}

  /**
   * Brings an installed H2 database to the current schema. Runs on every start (after {@code
   * scheme-h2.sql} on a new database), so every step must be a no-op when already applied.
   *
   * @throws DatabaseException if a step fails; the application must not start on a half-migrated
   *     schema
   */
  public static void runMigrations() {
    addOwnerLogo();
    addRecurringPlans();
    addNumberOrder();
  }

  /** The company logo with the company data (#94; PostgreSQL: {@code V4__owner_logo.sql}). */
  static void addOwnerLogo() {
    execute(
        "add owner.logo_url", "ALTER TABLE owner ADD COLUMN IF NOT EXISTS logo_url VARCHAR(2048)");
  }

  /** Recurring invoices (#71; PostgreSQL: {@code V5__recurring_plans.sql}). */
  static void addRecurringPlans() {
    execute(
        "create recurring_plan",
        """
        CREATE TABLE IF NOT EXISTS recurring_plan (
            id INT AUTO_INCREMENT PRIMARY KEY,
            source_invoice_id INT NOT NULL,
            interval_months SMALLINT NOT NULL,
            start_date DATE NOT NULL,
            end_date DATE,
            next_date DATE NOT NULL,
            active SMALLINT NOT NULL DEFAULT 1,
            unseen_drafts INT NOT NULL DEFAULT 0,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            FOREIGN KEY (source_invoice_id) REFERENCES invoice(id) ON DELETE CASCADE
        )""");
  }

  /** The order of document numbers (#82; PostgreSQL: {@code V6__number_order.sql}). */
  static void addNumberOrder() {
    execute(
        "add invoice.number_year", "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS number_year INT");
    execute(
        "add invoice.number_sequence",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS number_sequence INT");
    try (Connection connection = Database.getConnection()) {
      NumberOrderBackfill.run(connection);
    } catch (SQLException e) {
      throw new DatabaseException("H2 migration failed: number order", e);
    }
  }

  /** Runs one idempotent statement; a failure stops the start. */
  private static void execute(String step, String sql) {
    try (Connection connection = Database.getConnection();
        Statement statement = connection.createStatement()) {
      statement.execute(sql);
    } catch (SQLException e) {
      throw new DatabaseException("H2 migration failed: " + step, e);
    }
  }
}
