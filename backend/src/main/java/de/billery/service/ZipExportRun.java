package de.billery.service;

import de.billery.api.error.ErrorCode;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipOutputStream;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.TransactionTimedOutException;

/**
 * One streamed export (from {@link ExportRuns#start}): it holds a slot, a database snapshot and the
 * export lock until {@link #close()}. {@link #writeTo} streams the ZIP the body writes through an
 * {@link ExportSender} (a client that stops reading holds nothing past the deadline) and a {@link
 * CuttableStream} (size and time limit; a failure leaves the ZIP without its central directory).
 */
public final class ZipExportRun implements AutoCloseable {

  private final ExportRuns runs;
  private final int tenant;
  private final TransactionStatus snapshot;
  private final long deadline;
  private final long maxOutputBytes;
  private ExportSender sender;
  private boolean closed;

  ZipExportRun(
      ExportRuns runs, int tenant, TransactionStatus snapshot, long deadline, long maxOutputBytes) {
    this.runs = runs;
    this.tenant = tenant;
    this.snapshot = snapshot;
    this.deadline = deadline;
    this.maxOutputBytes = maxOutputBytes;
  }

  /** The refusal when an export took longer than allowed. */
  static ExportLimitException tooLong() {
    return new ExportLimitException(ErrorCode.EXPORT_TOO_SLOW.with());
  }

  /**
   * Writes the ZIP to {@code out} as the body produces it, then ends the snapshot (everything is
   * read) and waits for the sender. If anything fails on the way, the ZIP is cut off. {@code out}
   * is not closed.
   *
   * @param out where the ZIP goes (the HTTP response, or a file)
   * @param body writes the entries
   * @throws IOException if writing fails (e.g. the client went away)
   * @throws ExportLimitException if the ZIP grows beyond the output limit or takes too long
   */
  public void writeTo(OutputStream out, ZipBody body) throws IOException {
    if (sender != null || closed) {
      throw new IllegalStateException("An export is written once");
    }
    sender = new ExportSender(out, deadline);
    CuttableStream guard = new CuttableStream(sender, maxOutputBytes, deadline);
    // Closing releases the deflater; it does not close out.
    try (ZipOutputStream zip = new ZipOutputStream(guard, StandardCharsets.UTF_8)) {
      boolean complete = false;
      try {
        withinTimeLimit(body, zip);
        complete = true;
      } finally {
        if (!complete) {
          guard.cut(); // before the close: no central directory reaches the client
        }
      }
    }
    runs.endSnapshot(snapshot);
    sender.finish();
  }

  /**
   * Runs the body, presenting the end of the snapshot's time (a query after the deadline) like
   * every other overrun of the time limit.
   */
  private static void withinTimeLimit(ZipBody body, ZipOutputStream zip) throws IOException {
    try {
      body.write(zip);
      zip.finish();
    } catch (TransactionTimedOutException e) {
      ExportLimitException tooLong = tooLong();
      tooLong.initCause(e);
      throw tooLong;
    }
  }

  /**
   * Ends the snapshot, releases the slot and the export lock, then waits until the sender is done
   * with the client's stream (once). Call it on the thread that started the run.
   */
  @Override
  // The sender outlives writeTo on purpose: it is closed only after the snapshot and the slot.
  @SuppressWarnings("PMD.UseTryWithResources")
  public void close() {
    if (!closed) {
      closed = true;
      try {
        runs.end(snapshot, tenant);
      } finally {
        if (sender != null) {
          sender.close();
        }
      }
    }
  }

  /** Writes the entries of the ZIP. */
  @FunctionalInterface
  public interface ZipBody {
    /**
     * @param zip the archive; the run finishes it
     * @throws IOException if writing fails
     */
    void write(ZipOutputStream zip) throws IOException;
  }
}
