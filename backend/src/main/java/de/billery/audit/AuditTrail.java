package de.billery.audit;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Records accesses that let data leave the application, for the investigation of a security
 * incident: the GoBD export (the whole bookkeeping of a period in one file) and the company export
 * (#17, #76: all data and files of the company).
 *
 * <p>Write-ahead: {@link #gobdExportRequested} is written <em>before</em> any data goes out and
 * must succeed, or there is no export; the outcome follows as a second entry ({@link
 * #gobdExportRefused} or {@link #gobdExportFinished}). A crash in the middle therefore leaves at
 * least the request.
 *
 * <p>The core only calls it; what happens depends on the mode: the SaaS profile writes the entries
 * to the administration log of the active company ({@code tenant_audit}, readable by its owners and
 * administrators), self-host and desktop have one user and record nothing ({@link NoAuditTrail}).
 */
public interface AuditTrail {

  /**
   * A GoBD export was requested. Called before its checks and before the first byte; a failure here
   * must stop the export (the caller lets the exception through).
   *
   * @param from first document date of the period
   * @param to last document date of the period
   * @param withFiles whether the PDFs and XRechnungs are to be included
   */
  void gobdExportRequested(LocalDate from, LocalDate to, boolean withFiles);

  /**
   * The requested export was refused before any data left (a limit, another export running).
   *
   * @param from first document date of the period
   * @param to last document date of the period
   * @param withFiles whether the PDFs and XRechnungs were to be included
   * @param reason why
   */
  void gobdExportRefused(LocalDate from, LocalDate to, boolean withFiles, String reason);

  /**
   * The export was sent, completely or in part. Called after it has ended, outside its read-only
   * database snapshot.
   *
   * @param from first document date of the period
   * @param to last document date of the period
   * @param withFiles whether the PDFs and XRechnungs were included
   * @param documents how many documents the export contained
   * @param problem null when the export was complete, otherwise why it broke off
   */
  void gobdExportFinished(
      LocalDate from, LocalDate to, boolean withFiles, int documents, String problem);

  /**
   * A company export (all data and files) was requested. Called before anything is read; a failure
   * here must stop the export.
   */
  void companyExportRequested();

  /**
   * The requested company export was refused before any data left (another export running).
   *
   * @param reason why
   */
  void companyExportRefused(String reason);

  /**
   * The company export was sent, completely or in part, after it has ended.
   *
   * @param problem null when it was complete, otherwise why it broke off
   */
  void companyExportFinished(String problem);

  /**
   * A company export was taken over into the (empty) active company (#76).
   *
   * @param summary what was imported (rows per table)
   */
  void companyImported(String summary);

  /**
   * A DATEV Buchungsstapel (#73) is about to be sent. Called after the file was built and before
   * the first byte goes out; a failure here must stop the export.
   *
   * @param from first document date
   * @param to last document date
   * @param documents how many documents it books
   * @param viaLink whether the tax adviser downloaded it through a share link (no user)
   */
  void datevExported(LocalDate from, LocalDate to, int documents, boolean viaLink);

  /**
   * A share link for the tax adviser's DATEV export was created (#73).
   *
   * @param expiresAt when it stops working
   * @param periodFrom first date it releases, or null for any
   * @param periodTo last date it releases, or null for any
   * @param withPin whether it needs a PIN
   */
  void datevLinkCreated(
      LocalDateTime expiresAt, LocalDate periodFrom, LocalDate periodTo, boolean withPin);

  /**
   * A share link was revoked.
   *
   * @param id the link
   */
  void datevLinkRevoked(int id);

  /**
   * A share link was locked after too many wrong PINs.
   *
   * @param id the link
   */
  void datevLinkLocked(int id);
}
