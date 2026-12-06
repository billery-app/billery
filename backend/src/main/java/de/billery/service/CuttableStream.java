package de.billery.service;

import de.billery.api.error.ErrorCode;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Passes an export's ZIP to the client until {@link #cut()}; from then on it drops every byte, so
 * closing the ZIP after a failure releases its resources without completing the archive (no central
 * directory: a cut-off export never opens as a seemingly complete one). Refuses to send more than
 * the output limit and anything after the deadline. Never closes the client's stream (the container
 * does).
 */
final class CuttableStream extends FilterOutputStream {
  private final long limit;
  private final long deadline;
  private long sent;
  private boolean dropping;

  /**
   * @param out the client's stream (through the {@link ExportSender})
   * @param limit most bytes the export may send
   * @param deadline {@link System#nanoTime()} after which nothing is sent any more
   */
  CuttableStream(OutputStream out, long limit, long deadline) {
    super(out);
    this.limit = limit;
    this.deadline = deadline;
  }

  private void count(long bytes) {
    if (System.nanoTime() - deadline > 0) {
      dropping = true;
      throw ZipExportRun.tooLong();
    }
    sent += bytes;
    if (sent > limit) {
      dropping = true;
      throw new ExportLimitException(ErrorCode.EXPORT_TOO_LARGE.with("max", limit / (1024 * 1024)));
    }
  }

  /** Drops everything from now on. */
  void cut() {
    dropping = true;
  }

  @Override
  public void write(int b) throws IOException {
    if (!dropping) {
      count(1);
      out.write(b);
    }
  }

  @Override
  public void write(byte[] b, int off, int len) throws IOException {
    if (!dropping) {
      count(len);
      out.write(b, off, len);
    }
  }

  @Override
  public void flush() throws IOException {
    if (!dropping) {
      out.flush();
    }
  }

  @Override
  public void close() {
    // the container closes the response stream
  }
}
