package de.billery.api.controller;

import de.billery.audit.AuditTrail;
import de.billery.portability.CompanyExportService;
import de.billery.service.ExportLimitException;
import de.billery.service.ZipExportRun;
import de.billery.tenant.ManagerAccess;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The complete export of the company (#17, #76): all data and the uploaded files in the documented
 * company format ({@link CompanyExportService}, {@code docs/reference/company-export.md}), streamed
 * on the request thread like the GoBD export. In SaaS only the owner may download it, and every
 * export is recorded in the administration log before any data leaves (write-ahead).
 */
@RestController
public class CompanyExportController {

  private static final Logger LOGGER = Logger.getLogger(CompanyExportController.class.getName());

  private final CompanyExportService exports;
  private final AuditTrail auditTrail;
  private final ManagerAccess access;

  /**
   * @param exports writes the export
   * @param auditTrail records it (outside SaaS a no-op)
   * @param access lets only the owner export (SaaS; self-host and desktop: the one user)
   */
  public CompanyExportController(
      CompanyExportService exports, AuditTrail auditTrail, ManagerAccess access) {
    this.exports = exports;
    this.auditTrail = auditTrail;
    this.access = access;
  }

  /**
   * Streams the company export as {@code Billery-Firmenexport_<date>.zip}. A refusal (another
   * export running, every slot taken) answers 429 before the first byte; a failure later leaves the
   * ZIP without its central directory.
   *
   * @param response receives the ZIP
   * @throws IOException if the client goes away
   */
  @GetMapping("/api/company/export")
  public void export(HttpServletResponse response) throws IOException {
    access.requireOwner();
    auditTrail.companyExportRequested();
    ZipExportRun run;
    try {
      run = exports.prepare();
    } catch (RuntimeException e) {
      outcome(() -> auditTrail.companyExportRefused(e.getMessage()));
      throw e;
    }
    boolean complete = false;
    String problem = "abgebrochen";
    try (run) {
      response.setContentType("application/zip");
      response.setHeader(
          HttpHeaders.CONTENT_DISPOSITION,
          "attachment; filename=\"Billery-Firmenexport_" + LocalDate.now() + ".zip\"");
      exports.writeTo(run, response.getOutputStream());
      complete = true;
    } catch (ExportLimitException e) {
      problem = e.getMessage();
      throw e;
    } catch (IOException e) {
      problem = "Verbindung abgebrochen";
      throw e;
    } finally {
      String why = complete ? null : problem;
      outcome(() -> auditTrail.companyExportFinished(why));
    }
  }

  /** Records an outcome; a failure here is logged and never hides the export's own result. */
  private static void outcome(Runnable entry) {
    try {
      entry.run();
    } catch (RuntimeException e) {
      LOGGER.log(Level.SEVERE, "The outcome of a company export could not be recorded", e);
    }
  }
}
