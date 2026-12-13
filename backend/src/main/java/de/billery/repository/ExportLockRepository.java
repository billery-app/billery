package de.billery.repository;

import de.billery.db.Database;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** The lock that lets one GoBD export of a tenant run at a time ({@code ExportRuns}). */
@Repository
public class ExportLockRepository extends BaseRepository {

  /**
   * First key of the export lock (arbitrary, app-specific: "bill"); the second is the tenant. The
   * two-key advisory locks are a key space of their own, apart from the single-key locks of {@code
   * SchemaMigrator} and {@code DailyQuota}.
   */
  private static final int EXPORT_LOCK_KIND = 0x62696C6C;

  private final JdbcClient jdbc;

  /**
   * @param jdbc the shared JdbcClient
   */
  public ExportLockRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * Takes the lock "this tenant is exporting" for the rest of the current transaction, if no one
   * else holds it. On PostgreSQL it is a transaction-level advisory lock, so it is shared by every
   * instance on the same database and released automatically when the transaction ends (also when
   * the connection breaks). H2 serves one desktop instance only; there it always succeeds and the
   * caller's in-process slot is the lock.
   *
   * @param tenant whose export it is (the second key of the lock)
   * @return whether the lock was taken; {@code false} if another export of the tenant holds it
   * @throws IllegalStateException on PostgreSQL if no transaction is active (the lock would be
   *     released at once)
   */
  public boolean tryLockForExport(int tenant) {
    if (Database.getUrl().startsWith("jdbc:h2:")) {
      return true;
    }
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("The export lock needs a transaction");
    }
    return run(
        "tryLockForExport",
        () ->
            Boolean.TRUE.equals(
                jdbc.sql("SELECT pg_try_advisory_xact_lock(:kind, :tenant)")
                    .param("kind", EXPORT_LOCK_KIND)
                    .param("tenant", tenant)
                    .query(Boolean.class)
                    .single()));
  }
}
