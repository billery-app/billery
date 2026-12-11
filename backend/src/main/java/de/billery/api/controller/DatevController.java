package de.billery.api.controller;

import de.billery.api.dto.DatevSettingsDto;
import de.billery.audit.AuditTrail;
import de.billery.datev.DatevExportService;
import de.billery.datev.DatevSettingsService;
import de.billery.tenant.ManagerAccess;
import java.time.LocalDate;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * DATEV for the tax adviser (#73): Settings → Steuerberater (DATEV) and the export of a period as a
 * DATEV Buchungsstapel. Everyone in the company may read the settings and export (as the tax-audit
 * export); changing the settings is for the people who manage the company ({@link ManagerAccess}).
 */
@RestController
public class DatevController {

  private final DatevSettingsService settings;
  private final DatevExportService exports;
  private final ManagerAccess managers;
  private final AuditTrail auditTrail;

  /**
   * @param settings consultant, client, accounts
   * @param exports builds the Buchungsstapel
   * @param managers who may change the settings
   * @param auditTrail records an export (SaaS: the company's administration log)
   */
  public DatevController(
      DatevSettingsService settings,
      DatevExportService exports,
      ManagerAccess managers,
      AuditTrail auditTrail) {
    this.settings = settings;
    this.exports = exports;
    this.managers = managers;
    this.auditTrail = auditTrail;
  }

  /**
   * @return the settings, the SKR03 suggestions where nothing is stored
   */
  @GetMapping("/api/settings/datev")
  public DatevSettingsDto get() {
    return settings.get();
  }

  /**
   * Stores the settings.
   *
   * @param body the settings
   * @return the settings afterwards; 400 for a value DATEV does not accept
   */
  @PutMapping("/api/settings/datev")
  public DatevSettingsDto save(@RequestBody DatevSettingsDto body) {
    managers.requireManager();
    return settings.save(body);
  }

  /**
   * The DATEV export of a period: a ZIP with the Buchungsstapel (issued invoices, credit notes,
   * payments) and the customers' master data, both EXTF CSV in Windows-1252.
   *
   * @param from first document date (default: 1 January of the current year)
   * @param to last document date (default: today)
   * @return the file; 400 without consultant / client number, for a period beyond one fiscal year
   *     or a document DATEV would refuse, 413 for too many documents
   */
  @GetMapping("/api/export/datev")
  public ResponseEntity<byte[]> export(
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to) {
    LocalDate start = from != null ? from : LocalDate.now().withDayOfYear(1);
    LocalDate end = to != null ? to : LocalDate.now();
    DatevExportService.DatevExport file = exports.export(start, end);
    auditTrail.datevExported(start, end, file.documentCount(), false);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType("application/zip"))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(file.filename()).build().toString())
        .body(file.content());
  }
}
