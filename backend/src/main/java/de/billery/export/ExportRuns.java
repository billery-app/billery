package de.billery.export;

import de.billery.api.error.ErrorCode;
import de.billery.repository.ExportLockRepository;
import de.billery.tenant.CurrentTenant;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What every streamed export shares (the GoBD export, the company export): one export at a time per
 * tenant and a few per instance (slots), one database snapshot per export, the export lock across
 * instances and the limits of output size and time ({@code export.*}). {@link #start} checks all of
 * them before the first byte, so a refusal still answers with a proper status (413 / 429).
 */
@Component
public class ExportRuns {

  private final ExportLockRepository exportLock;
  private final CurrentTenant currentTenant;
  private final PlatformTransactionManager transactionManager;

  /** The tenants with an export under way; guarded by {@code this}. */
  private final Set<Integer> exportingTenants = new HashSet<>();

  private long maxOutputBytes = 1024L * 1024 * 1024;
  private int maxConcurrentExports = 2;
  private Duration maxDuration = Duration.ofMinutes(30);

  /**
   * @param exportLock takes the export lock across instances
   * @param currentTenant whose export it is
   * @param transactions whose transaction manager holds one snapshot per export
   */
  public ExportRuns(
      ExportLockRepository exportLock,
      CurrentTenant currentTenant,
      TransactionTemplate transactions) {
    this.exportLock = exportLock;
    this.currentTenant = currentTenant;
    this.transactionManager = transactions.getTransactionManager();
  }

  /** Combines document and run limits for the procedure documentation. */
  ExportLimits limits(int documents, int withFiles, int days) {
    return new ExportLimits(
        documents, withFiles, maxOutputBytes, days, maxConcurrentExports, maxDuration.toMinutes());
  }

  /**
   * Sets the shared limits (from {@code export.*}, see {@code GobdExportService#configureLimits}).
   *
   * @param maxOutputBytes largest ZIP one export may send
   * @param maxConcurrentExports exports that may run at the same time on this instance
   * @param maxDuration longest time one export may take, transfer included
   */
  public void configure(long maxOutputBytes, int maxConcurrentExports, Duration maxDuration) {
    this.maxOutputBytes = maxOutputBytes;
    this.maxConcurrentExports = maxConcurrentExports;
    this.maxDuration = maxDuration;
  }

  /**
   * @param maxDuration longest time the next exports may take (tests use seconds)
   */
  public void limitDuration(Duration maxDuration) {
    this.maxDuration = maxDuration;
  }

  /**
   * Takes a slot, opens the export's snapshot (read-only {@code REPEATABLE READ}, timeout = the
   * time limit, so no query outlives the deadline) and the export lock. Start, write and close on
   * the same thread (the transaction is bound to it).
   *
   * @param name the transaction's name (for logs)
   * @return the run; always close it
   * @throws ExportBusyException if this tenant already exports or every slot is taken
   */
  public ZipExportRun start(String name) {
    int tenant = takeSlot();
    long deadline = System.nanoTime() + maxDuration.toNanos();
    TransactionStatus snapshot;
    try {
      snapshot = transactionManager.getTransaction(snapshotDefinition(name));
    } catch (RuntimeException e) {
      releaseSlot(tenant);
      throw e;
    }
    ZipExportRun run = new ZipExportRun(this, tenant, snapshot, deadline, maxOutputBytes);
    try {
      if (!exportLock.tryLockForExport(tenant)) {
        throw new ExportBusyException(ErrorCode.EXPORT_ALREADY_RUNNING.with());
      }
      return run;
    } catch (RuntimeException e) {
      run.close();
      throw e;
    }
  }

  /** Ends a run's snapshot (it only read; this also frees the export lock) and its slot. */
  void end(TransactionStatus snapshot, int tenant) {
    try {
      if (!snapshot.isCompleted()) {
        transactionManager.rollback(snapshot);
      }
    } finally {
      releaseSlot(tenant);
    }
  }

  /** Ends the snapshot as soon as everything is read, before the transfer ends. */
  void endSnapshot(TransactionStatus snapshot) {
    if (!snapshot.isCompleted()) {
      transactionManager.rollback(snapshot);
    }
  }

  private TransactionDefinition snapshotDefinition(String name) {
    DefaultTransactionDefinition definition = new DefaultTransactionDefinition();
    definition.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    definition.setReadOnly(true);
    definition.setTimeout((int) Math.max(1, Math.min(Integer.MAX_VALUE, maxDuration.toSeconds())));
    definition.setName(name);
    return definition;
  }

  private synchronized int takeSlot() {
    int tenant = currentTenant.tenantId();
    if (exportingTenants.contains(tenant)) {
      throw new ExportBusyException(ErrorCode.EXPORT_ALREADY_RUNNING.with());
    }
    if (exportingTenants.size() >= maxConcurrentExports) {
      throw new ExportBusyException(ErrorCode.EXPORT_TOO_MANY.with());
    }
    exportingTenants.add(tenant);
    return tenant;
  }

  private synchronized void releaseSlot(int tenant) {
    exportingTenants.remove(tenant);
  }
}
