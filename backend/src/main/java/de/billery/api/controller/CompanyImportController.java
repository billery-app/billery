package de.billery.api.controller;

import de.billery.api.error.ErrorCode;
import de.billery.audit.AuditTrail;
import de.billery.portability.CompanyImportService;
import de.billery.service.BadRequestException;
import de.billery.tenant.ManagerAccess;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Takes a company export over into the active company (#17, #76), which must be empty: a new
 * desktop installation, a fresh self-hosted server, a company just created in SaaS. The body is the
 * export itself (not a multipart form, whose limit is the 2 MB of the logos); its size is limited
 * by {@code company-import.max-bytes}. The password of an encrypted export comes Base64-encoded in
 * {@code X-Billery-Password} (UTF-8), never in the address. In SaaS only the owner may import, and
 * the import is recorded in the administration log.
 */
@RestController
public class CompanyImportController {

  /** Header with the password of an encrypted export, Base64 of its UTF-8 bytes. */
  public static final String PASSWORD_HEADER = "X-Billery-Password";

  private final CompanyImportService imports;
  private final AuditTrail auditTrail;
  private final ManagerAccess access;

  /**
   * @param imports reads and writes the export
   * @param auditTrail records the import (outside SaaS a no-op)
   * @param access lets only the owner import (SaaS)
   */
  public CompanyImportController(
      CompanyImportService imports, AuditTrail auditTrail, ManagerAccess access) {
    this.imports = imports;
    this.auditTrail = auditTrail;
    this.access = access;
  }

  /**
   * Imports the export in the body.
   *
   * @param password the Base64 password header, when the export is encrypted
   * @param request its body is the export
   * @return what was imported: rows per table, missing files, skipped columns; 400 for a damaged,
   *     foreign or wrongly unlocked file, 409 when the company holds data, 413 when too large
   * @throws IOException if the upload breaks off
   */
  @PostMapping("/api/company/import")
  public CompanyImportService.Report importCompany(
      @RequestHeader(value = PASSWORD_HEADER, required = false) String password,
      HttpServletRequest request)
      throws IOException {
    access.requireOwner();
    CompanyImportService.Report report =
        imports.importCompany(request.getInputStream(), decode(password));
    auditTrail.companyImported(summary(report.rows()));
    return report;
  }

  private static char[] decode(String header) {
    if (header == null || header.isBlank()) {
      return new char[0]; // no password: an unencrypted export
    }
    try {
      return new String(Base64.getDecoder().decode(header.strip()), StandardCharsets.UTF_8)
          .toCharArray();
    } catch (IllegalArgumentException e) {
      throw new BadRequestException(ErrorCode.COMPANY_IMPORT_WRONG_PASSWORD.with(), e);
    }
  }

  private static String summary(Map<String, Integer> rows) {
    return rows.entrySet().stream()
        .filter(e -> e.getValue() > 0)
        .map(e -> e.getKey() + " " + e.getValue())
        .collect(Collectors.joining(", "));
  }
}
