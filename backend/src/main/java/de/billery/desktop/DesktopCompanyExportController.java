package de.billery.desktop;

import de.billery.api.error.ApiException;
import de.billery.api.error.ErrorBody;
import de.billery.api.error.ErrorCode;
import de.billery.api.error.RequestErrorCode;
import de.billery.audit.AuditTrail;
import de.billery.export.ZipExportRun;
import de.billery.portability.CompanyExportService;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The company export of the desktop app (#17, #76) into a folder the user picked: the same export
 * as {@code GET /api/company/export}, written through {@link ExportFolder} because the app window
 * has no download folder. Desktop only, with the window's per-launch secret ({@link
 * DesktopUiToken}).
 */
@RestController
@Profile("desktop")
public class DesktopCompanyExportController {

  private final CompanyExportService exports;
  private final AuditTrail auditTrail;
  private final DesktopUiToken uiToken;

  /**
   * @param exports the company export
   * @param auditTrail records it (outside SaaS a no-op)
   */
  @Autowired
  public DesktopCompanyExportController(CompanyExportService exports, AuditTrail auditTrail) {
    this(exports, auditTrail, DesktopUiToken.fromEnvironment());
  }

  DesktopCompanyExportController(
      CompanyExportService exports, AuditTrail auditTrail, DesktopUiToken uiToken) {
    this.exports = exports;
    this.auditTrail = auditTrail;
    this.uiToken = uiToken;
  }

  /**
   * Body of the request.
   *
   * @param directory the absolute folder the ZIP is written into
   * @param password the password the export is encrypted with (empty or null: none)
   */
  public record FolderRequest(String directory, String password) {

    /**
     * @param directory the absolute folder the ZIP is written into
     */
    public FolderRequest(String directory) {
      this(directory, null);
    }
  }

  /**
   * Writes the company export into the folder.
   *
   * @param token the window's secret ({@code X-Desktop-Token}); 403 without it
   * @param request the target folder
   * @return {@code {"path": ...}} of the written ZIP; 400 for an unusable folder, 429 when another
   *     export runs
   * @throws IOException if the file cannot be written
   */
  @PostMapping("/api/desktop/export/company")
  public ResponseEntity<Object> exportToFolder(
      @RequestHeader(value = DesktopUiToken.HEADER, required = false) String token,
      @RequestBody FolderRequest request)
      throws IOException {
    if (!uiToken.matches(token)) {
      throw ApiException.forbidden(RequestErrorCode.APP_WINDOW_ONLY);
    }
    Path folder = ExportFolder.folder(request.directory());
    if (folder == null) {
      String named = request.directory() == null ? "" : request.directory();
      return ResponseEntity.badRequest()
          .body(ErrorBody.from(ErrorCode.EXPORT_FOLDER_INVALID.with("folder", named)));
    }
    auditTrail.companyExportRequested();
    ZipExportRun run;
    try {
      run = exports.prepare();
    } catch (RuntimeException e) {
      auditTrail.companyExportRefused(e.getMessage());
      throw e;
    }
    char[] password =
        request.password() == null || request.password().isEmpty()
            ? null
            : request.password().toCharArray();
    String name = "Billery-Firmenexport_" + LocalDate.now();
    Path target;
    boolean complete = false;
    try (run) {
      target =
          ExportFolder.write(
              folder,
              name,
              password == null ? ".zip" : ".zip.enc",
              out -> exports.writeTo(run, out, password));
      complete = true;
    } finally {
      auditTrail.companyExportFinished(complete ? null : "abgebrochen");
    }
    return ResponseEntity.ok(Map.of("path", target.toString()));
  }
}
