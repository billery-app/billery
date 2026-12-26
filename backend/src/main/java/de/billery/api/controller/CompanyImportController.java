package de.billery.api.controller;

import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.audit.AuditTrail;
import de.billery.portability.CompanyImportService;
import de.billery.portability.ImportDestination;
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
 * Imports into the empty active company or provisions a new one in SaaS (#172). The body is the
 * export itself (not a multipart form, whose limit is the 2 MB of the logos); its size is limited
 * by {@code company-import.max-bytes}. The password of an encrypted export comes Base64-encoded in
 * {@code X-Billery-Password} (UTF-8), never in the address. In SaaS only the owner may import, and
 * the import is recorded in the administration log.
 */
@RestController
public class CompanyImportController {

  /** Header with the password of an encrypted export, Base64 of its UTF-8 bytes. */
  public static final String UNLOCK_HEADER = "X-Billery-Password";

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
   * @param termsVersion accepted terms for a new company
   * @param dpaVersion accepted processing agreement for a new company
   * @param request its body is the export
   * @return what was imported: rows per table, missing files, skipped columns; 400 for a damaged,
   *     foreign or wrongly unlocked file, 409 when the company holds data, 413 when too large
   * @throws IOException if the upload breaks off
   */
  @PostMapping("/api/company/import")
  public CompanyImportService.Report importCompany(
      @RequestHeader(value = UNLOCK_HEADER, required = false) String password,
      @RequestHeader(value = "X-Billery-Terms-Version", required = false) String termsVersion,
      @RequestHeader(value = "X-Billery-Dpa-Version", required = false) String dpaVersion,
      HttpServletRequest request)
      throws IOException {
    access.requireOwner();
    return imports.importCompany(
        request.getInputStream(),
        decode(password),
        new ImportDestination.Signup(request.getRemoteAddr(), termsVersion, dpaVersion),
        report -> auditTrail.companyImported(summary(report.rows())));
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
