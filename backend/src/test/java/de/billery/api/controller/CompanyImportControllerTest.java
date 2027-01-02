package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.ApiExceptionHandler;
import de.billery.audit.NoAuditTrail;
import de.billery.data.Owner;
import de.billery.db.TestDatabase;
import de.billery.db.TestDatabaseConfig;
import de.billery.export.ZipExportRun;
import de.billery.portability.CompanyExportService;
import de.billery.storage.LocalFileStorage;
import de.billery.tenant.NoManagerAccess;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Self-host and desktop keep one company (#172): {@code POST /api/company/import} into a company
 * that already holds data is still refused with 409 {@code companyImport.notEmpty}; only SaaS
 * creates a new company for the import.
 */
@TestDatabase
class CompanyImportControllerTest {

  @TempDir Path uploads;

  private LocalFileStorage storage;
  private MockMvc http;

  @BeforeEach
  void company() {
    storage = new LocalFileStorage(uploads);
    http =
        MockMvcBuilders.standaloneSetup(
                new CompanyImportController(
                    TestWiring.companyImportService(storage),
                    new NoAuditTrail(),
                    new NoManagerAccess()))
            .setControllerAdvice(new ApiExceptionHandler())
            .build();
    TestWiring.customerRepository().save(TestFixtures.customer());
  }

  @Test
  void aFilledCompanyStillRefusesTheImportOutsideSaas172() throws Exception {
    refused(export());
  }

  /** The same export twice: the empty company takes it, the now filled one refuses it. */
  @Test
  void aRepeatedImportIsRefusedAndChangesNothingOutsideSaas172() throws Exception {
    Owner owner = TestFixtures.owner();
    owner.setLogoUrl("http://127.0.0.1:8080" + storage.save(new byte[] {7, 7, 7}, "png"));
    TestWiring.ownerRepository().save(owner);
    byte[] export = export();
    TestDatabaseConfig.clearData();

    MockHttpServletResponse first = post(export);

    assertEquals(200, first.getStatus(), first.getContentAsString());
    assertEquals(1, TestWiring.customerRepository().findAll().size());
    Map<String, String> imported = tables(export());
    Set<String> files = files();

    refused(export);

    assertEquals(imported, tables(export()), "every table is as the first import left it");
    assertEquals(files, files(), "no file was added or removed");
  }

  private void refused(byte[] export) throws Exception {
    MockHttpServletResponse response = post(export);
    assertEquals(409, response.getStatus(), response.getContentAsString());
    assertEquals(
        "companyImport.notEmpty",
        new ObjectMapper().readTree(response.getContentAsString()).path("code").asText());
  }

  private MockHttpServletResponse post(byte[] export) throws Exception {
    return http.perform(
            MockMvcRequestBuilders.post("/api/company/import")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(export))
        .andReturn()
        .getResponse();
  }

  private byte[] export() throws Exception {
    CompanyExportService exports =
        TestWiring.companyExportService(storage, TestWiring.exportRuns());
    ByteArrayOutputStream export = new ByteArrayOutputStream();
    try (ZipExportRun run = exports.prepare()) {
      exports.writeTo(run, export, null);
    }
    return export.toByteArray();
  }

  /** The rows of every exported table; the manifest carries the time of the export. */
  private static Map<String, String> tables(byte[] export) throws IOException {
    Map<String, String> tables = new TreeMap<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(export))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        if (entry.getName().startsWith("tables/")) {
          tables.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        }
      }
    }
    assertTrue(tables.get("tables/customer.jsonl").contains("{"), "the export holds the customer");
    return tables;
  }

  private Set<String> files() throws IOException {
    try (Stream<Path> files = Files.walk(uploads)) {
      return files
          .filter(Files::isRegularFile)
          .map(file -> uploads.relativize(file).toString())
          .collect(Collectors.toCollection(TreeSet::new));
    }
  }
}
