package de.billery.export;

import de.billery.data.DocumentHistoryEntry;
import de.billery.data.Invoice;
import de.billery.repository.DocumentHistoryRepository;
import java.io.IOException;
import java.io.Writer;
import java.time.LocalDate;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.util.StreamUtils;

/** Writes one audit package directly into the guarded export stream. */
record AuditPackage(LocalDate from, LocalDate to, ProcedureDocument procedure) {
  /** The inner archive is already compressed. Closing it must leave the outer archive open. */
  void write(ZipOutputStream zip, ZipExportRun.ZipBody gobd) throws IOException {
    String period = from + "_" + to;
    zip.setLevel(Deflater.NO_COMPRESSION);
    zip.putNextEntry(new ZipEntry("GoBD-Export_" + period + ".zip"));
    try (ZipOutputStream inner = new ZipOutputStream(StreamUtils.nonClosing(zip))) {
      gobd.write(inner);
    }
    zip.closeEntry();
    zip.putNextEntry(new ZipEntry(procedure.filename()));
    zip.write(procedure.content());
    zip.closeEntry();
    zip.setLevel(Deflater.DEFAULT_COMPRESSION);
  }

  /** Both copies use the same selected documents and column order as the GDPdU index. */
  static void rows(Writer out, List<Invoice> documents, DocumentHistoryRepository repository)
      throws IOException {
    for (Invoice doc : documents) {
      for (DocumentHistoryEntry entry : repository.findByInvoiceId(doc.getId())) {
        GobdCsv.row(
            out,
            String.valueOf(entry.id()),
            doc.getDocumentNumber(),
            entry.actionDate(),
            entry.action(),
            entry.notes());
      }
    }
  }
}
