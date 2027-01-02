package de.billery.api.controller;

import de.billery.api.error.ApiException;
import de.billery.api.error.ErrorCode;
import de.billery.audit.AuditTrail;
import de.billery.export.ExportLimitException;
import de.billery.export.GobdExportService;
import de.billery.export.ProcedureDocument;
import de.billery.export.ProcedureDocumentation;
import de.billery.tenant.ManagerAccess;
import de.billery.tenant.NoManagerAccess;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Data exports for third parties (tax audit). */
@RestController
@RequestMapping("/api/export")
public class ExportController {

  private static final Logger LOGGER = Logger.getLogger(ExportController.class.getName());

  private final GobdExportService gobdExportService;
  private final AuditTrail auditTrail;
  private final ManagerAccess managers;
  private final ProcedureDocumentation procedures;

  /**
   * Creates the controller.
   *
   * @param gobdExportService checks and streams the export
   * @param auditTrail where a requested export and its outcome are recorded (SaaS: the company's
   *     administration log)
   */
  public ExportController(GobdExportService gobdExportService, AuditTrail auditTrail) {
    this(gobdExportService, auditTrail, new NoManagerAccess(), ProcedureDocumentation.local(false));
  }

  /** Injects the active company's access policy and documentation sources. */
  @Autowired
  public ExportController(
      GobdExportService gobdExportService,
      AuditTrail auditTrail,
      ManagerAccess managers,
      ProcedureDocumentation procedures) {
    this.managers = managers;
    this.procedures = procedures;
    this.gobdExportService = gobdExportService;
    this.auditTrail = auditTrail;
  }

  /**
   * GoBD data export (§147 Abs. 6 AO) of the issued invoices and credit notes of a period as a ZIP:
   * CSV tables, a GDPdU {@code index.xml} and, unless disabled, the PDF and XRechnung of each
   * document.
   *
   * <p>The ZIP is streamed into the response while it is produced, on the request thread (not as an
   * asynchronous {@code StreamingResponseBody}: the SaaS tenant of the database connections is
   * bound to this thread). Period, document count and the export slot are checked before the first
   * byte, so a refusal still answers 413 or 429 with a JSON message through {@code
   * ApiExceptionHandler}. A failure after the first byte cannot change the status any more; the ZIP
   * then ends without its central directory and cannot be opened (the SPA checks this).
   *
   * @param from first document date (default: 1 January of the current year)
   * @param to last document date (default: today)
   * @param documents whether to include PDFs and XRechnungs (default {@code true})
   * @param response receives the ZIP, or 400 when {@code from} is after {@code to}
   * @throws IOException if the client goes away while the ZIP is written
   */
  @GetMapping("/gobd")
  public void gobdExport(
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(required = false, defaultValue = "true") boolean documents,
      HttpServletResponse response)
      throws IOException {
    managers.requireGobdExport();
    stream(from, to, documents, null, response);
  }

  /**
   * Streams the package on the tenant-bound request thread. The single prepared export keeps the
   * snapshot open across the nested GoBD ZIP, settings and history. The size and time guards cut
   * off the outer archive on failure, so no partial package looks complete.
   */
  @GetMapping("/audit-package")
  public void auditPackage(
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(defaultValue = "true") boolean documents,
      @RequestParam(required = false) String format,
      HttpServletResponse response)
      throws IOException {
    managers.requireAuditPackage();
    stream(from, to, documents, ProcedureDocument.format(format), response);
  }

  /** Downloads the current editable working copy independently of a reporting period. */
  @GetMapping("/procedure-documentation")
  public void procedure(@RequestParam(required = false) String format, HttpServletResponse response)
      throws IOException {
    managers.requireManager();
    ProcedureDocument doc = procedures.generate(format, gobdExportService.limits());
    response.setContentType(doc.mediaType());
    response.setHeader(
        HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + doc.filename() + "\"");
    response.getOutputStream().write(doc.content());
  }

  private void stream(
      LocalDate from, LocalDate to, boolean documents, String format, HttpServletResponse response)
      throws IOException {
    LocalDate start = from != null ? from : LocalDate.now().withDayOfYear(1);
    LocalDate end = to != null ? to : LocalDate.now();
    if (start.isAfter(end)) {
      throw ApiException.badRequest(ErrorCode.EXPORT_PERIOD_INVALID);
    }
    // Write-ahead: the request is recorded before anything is read or sent. If that fails, the
    // exception goes through and there is no export (no data out without a trace).
    auditTrail.gobdExportRequested(start, end, documents);
    GobdExportService.PreparedExport export;
    try {
      export = gobdExportService.prepare(start, end, documents);
    } catch (RuntimeException e) {
      // a limit, another export running, or a failure before the first byte: nothing left
      outcome(() -> auditTrail.gobdExportRefused(start, end, documents, e.getMessage()));
      throw e;
    }
    int count = export.documentCount();
    boolean complete = false;
    String problem = "abgebrochen";
    try (export) {
      String filename =
          (format == null ? "GoBD-Export_" : "Betriebspruefung_") + start + "_" + end + ".zip";
      response.setContentType("application/zip");
      response.setHeader(
          HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"");
      if (format == null) {
        export.writeTo(response.getOutputStream());
      } else {
        export.writePackage(
            response.getOutputStream(), procedures.generate(format, gobdExportService.limits()));
      }
      complete = true;
    } catch (ExportLimitException e) {
      problem = e.getMessage();
      throw e;
    } catch (IOException e) {
      problem = "Verbindung abgebrochen";
      throw e;
    } finally {
      // After close(): the export's read-only snapshot has ended, the entry has its own commit.
      String why = complete ? null : problem;
      outcome(() -> auditTrail.gobdExportFinished(start, end, documents, count, why));
    }
  }

  /**
   * Records an outcome. The request is already in the trail, so a failure here is logged and never
   * hides the export's own result.
   */
  private static void outcome(Runnable entry) {
    try {
      entry.run();
    } catch (RuntimeException e) {
      LOGGER.log(Level.SEVERE, "The outcome of a GoBD export could not be recorded", e);
    }
  }
}
