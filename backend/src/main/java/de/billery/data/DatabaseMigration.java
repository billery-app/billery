package de.billery.data;

/**
 * Schema changes of the H2 database of the desktop app after v0.3.0, its first release.
 *
 * <p>A new desktop installation gets {@code scheme-h2.sql}, which always has the current schema; an
 * installed one (v0.3.0 or later) gets the steps here on every start. No installation existed
 * before v0.3.0, so the 22 steps that repaired older development databases were removed: on a
 * database that v0.3.0 created they changed nothing (checked by building the schema with and
 * without them and comparing columns, constraints, indexes and rows).
 *
 * <p>There is no step yet. A schema change after v0.3.0 adds one here (an idempotent method that
 * checks before it changes, e.g. {@code ALTER TABLE ... ADD COLUMN IF NOT EXISTS}; identifiers in
 * the metadata are upper case on H2), the same change to both {@code scheme-h2.sql} files, and a
 * Flyway migration for PostgreSQL. PostgreSQL never runs these steps.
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
    // No schema change since v0.3.0 (see the class comment for how to add one).
  }
}
