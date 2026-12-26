package de.billery.api.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.ApiExceptionHandler;
import de.billery.audit.NoAuditTrail;
import de.billery.db.TestDatabase;
import de.billery.export.ZipExportRun;
import de.billery.portability.CompanyExportService;
import de.billery.storage.LocalFileStorage;
import de.billery.tenant.NoManagerAccess;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Self-host and desktop keep one company (#172): {@code POST /api/company/import} into a company
 * that already holds data is still refused with 409 {@code companyImport.notEmpty}; only SaaS
 * creates a new company for the import.
 */
@TestDatabase
class CompanyImportControllerTest {

  @TempDir Path uploads;

  @Test
  void aFilledCompanyStillRefusesTheImportOutsideSaas172() throws Exception {
    TestWiring.customerRepository().save(TestFixtures.customer());
    LocalFileStorage storage = new LocalFileStorage(uploads);
    CompanyExportService exports =
        TestWiring.companyExportService(storage, TestWiring.exportRuns());
    ByteArrayOutputStream export = new ByteArrayOutputStream();
    try (ZipExportRun run = exports.prepare()) {
      exports.writeTo(run, export, null);
    }
    MockMvc http =
        MockMvcBuilders.standaloneSetup(
                new CompanyImportController(
                    TestWiring.companyImportService(storage),
                    new NoAuditTrail(),
                    new NoManagerAccess()))
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    http.perform(
            post("/api/company/import")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(export.toByteArray()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("companyImport.notEmpty"));
  }
}
