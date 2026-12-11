package de.billery.desktop;

import de.billery.api.error.ErrorBody;
import de.billery.api.error.ErrorCode;
import de.billery.audit.AuditTrail;
import de.billery.datev.DatevExportService;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The DATEV export of the desktop app into a folder the user picked (#73): the same file as {@code
 * GET /api/export/datev}, written through {@link ExportFolder} because the app window has no
 * download folder. Desktop only, with the window's per-launch secret ({@link DesktopUiToken}).
 */
@RestController
@Profile("desktop")
public class DesktopDatevExportController {

  private final DatevExportService exports;
  private final AuditTrail auditTrail;
  private final DesktopUiToken uiToken;

  /**
   * @param exports the DATEV export
   * @param auditTrail records the export (outside SaaS a no-op)
   */
  @Autowired
  public DesktopDatevExportController(DatevExportService exports, AuditTrail auditTrail) {
    this(exports, auditTrail, DesktopUiToken.fromEnvironment());
  }

  DesktopDatevExportController(
      DatevExportService exports, AuditTrail auditTrail, DesktopUiToken uiToken) {
    this.exports = exports;
    this.auditTrail = auditTrail;
    this.uiToken = uiToken;
  }

  /**
   * Body of the export request.
   *
   * @param from the first document date (default: 1 January of this year)
   * @param to the last document date (default: today)
   * @param directory the absolute folder the file is written into
   */
  public record FolderExportRequest(LocalDate from, LocalDate to, String directory) {}

  /**
   * Writes the Buchungsstapel into the folder.
   *
   * @param token the window's secret ({@code X-Desktop-Token}); 403 without it
   * @param request period and target folder
   * @return {@code {"path": ...}} of the written file; 400 for an unusable folder, settings or
   *     period as for the download
   * @throws IOException if the file cannot be written
   */
  @PostMapping("/api/desktop/export/datev")
  public ResponseEntity<Map<String, Object>> exportToFolder(
      @RequestHeader(value = DesktopUiToken.HEADER, required = false) String token,
      @RequestBody FolderExportRequest request)
      throws IOException {
    if (!uiToken.matches(token)) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }
    LocalDate start = request.from() != null ? request.from() : LocalDate.now().withDayOfYear(1);
    LocalDate end = request.to() != null ? request.to() : LocalDate.now();
    Path folder = ExportFolder.folder(request.directory());
    if (folder == null) {
      return ResponseEntity.badRequest()
          .body(
              ErrorBody.from(
                  ErrorCode.EXPORT_FOLDER_INVALID.with(
                      "folder", request.directory() == null ? "" : request.directory())));
    }
    DatevExportService.DatevExport file = exports.export(start, end);
    auditTrail.datevExported(start, end, file.documentCount(), false);
    String name = file.filename().substring(0, file.filename().length() - ".zip".length());
    Path target = ExportFolder.write(folder, name, ".zip", out -> out.write(file.content()));
    return ResponseEntity.ok(Map.of("path", target.toString()));
  }
}
