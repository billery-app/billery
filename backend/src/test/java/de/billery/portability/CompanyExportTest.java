package de.billery.portability;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Owner;
import de.billery.db.TestDatabase;
import de.billery.export.ExportBusyException;
import de.billery.export.ExportRuns;
import de.billery.export.ZipExportRun;
import de.billery.storage.LocalFileStorage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The company export (#17, #76): what it contains, what it leaves out, and its checksums. */
@TestDatabase
class CompanyExportTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  @TempDir Path uploads;

  private ExportRuns runs;
  private CompanyExportService service;
  private String logo;

  @BeforeEach
  void company() throws Exception {
    LocalFileStorage storage = new LocalFileStorage(uploads);
    logo = "http://127.0.0.1:8080" + storage.save(new byte[] {1, 2, 3}, "png");
    runs = TestWiring.exportRuns();
    service = TestWiring.companyExportService(storage, runs);

    InvoiceTemplate template = new InvoiceTemplate();
    template.setName("Rechnung");
    template.setDocumentTypeId(1);
    template.setDefault(true);
    template.setBlocks(
        "[{\"id\":\"h\",\"type\":\"header\",\"order\":0,\"data\":{\"logoUrl\":\""
            + logo
            + "\"},\"config\":{}},"
            + "{\"id\":\"t\",\"type\":\"totals\",\"order\":1,\"data\":{},\"config\":{}}]");
    TestWiring.templateRepository().save(template);
    Owner owner = TestFixtures.owner();
    owner.setLogoUrl(logo);
    TestWiring.ownerRepository().save(owner);
    int customer = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    var invoices = TestWiring.invoiceController();
    int id =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(customer)
                    .items(List.of(TestFixtures.line("Beratung", bd(2), bd(100.5)).build()))
                    .build())
            .id();
    invoices.updateInvoiceStatus(id, new StatusChangeRequest(2, null, null));
    TestWiring.settingsRepository().updateSetting("prefix_invoice", "RE");
    TestWiring.settingsRepository().updateSetting("backup_on_exit", "true");
    TestWiring.settingsRepository().updateSetting("ui_language", "en");
  }

  @Test
  void containsEveryTableAndTheReferencedFilesWithTheirChecksums() throws Exception {
    Map<String, byte[]> zip = export();
    JsonNode manifest = JSON.readTree(zip.get("manifest.json"));
    assertEquals("billery-company", manifest.get("format").asText());
    assertEquals(1, manifest.get("formatVersion").asInt());
    assertEquals("1.2.3", manifest.get("appVersion").asText());

    List<String> tables = new ArrayList<>();
    for (JsonNode table : manifest.get("tables")) {
      tables.add(table.get("name").asText());
      byte[] content = zip.get(table.get("file").asText());
      assertEquals(table.get("sha256").asText(), sha256(content), table.toString());
      assertEquals(table.get("rows").asInt(), lines(content).size());
    }
    assertEquals(CompanyFormat.TABLES.stream().map(CompanyFormat.Table::name).toList(), tables);

    JsonNode file = manifest.get("files").get(0);
    assertArrayEquals(new byte[] {1, 2, 3}, zip.get(file.get("file").asText()));
    assertEquals(sha256(new byte[] {1, 2, 3}), file.get("sha256").asText());
    assertTrue(file.get("addresses").toString().contains(logo), "the address the import rewrites");
  }

  @Test
  void issuedDocumentsKeepTheirNumberSnapshotAndExactAmounts() throws Exception {
    Map<String, byte[]> zip = export();
    JsonNode invoice = lines(zip.get("tables/invoice.jsonl")).get(0);
    assertTrue(invoice.get("document_number").asText().startsWith("RE-"));
    assertFalse(invoice.get("rendered_html").asText().isEmpty(), "the frozen snapshot");
    JsonNode item = lines(zip.get("tables/invoice_item.jsonl")).get(0);
    assertEquals("100.50", item.get("unit_price").asText(), "decimals as text, no rounding");
    assertFalse(lines(zip.get("tables/document_history.jsonl")).isEmpty(), "the history");
  }

  @Test
  void leavesOutTheTenantThePasswordsAndTheInstallationsSettings() throws Exception {
    TestWiring.jdbcClient()
        .sql(
            "INSERT INTO mail_account (name, host, port, security, username, password_encrypted,"
                + " from_address) VALUES ('Büro', 'smtp.example.com', 587, 'STARTTLS', 'u',"
                + " 'geheim', 'buero@example.com')")
        .update();
    Map<String, byte[]> zip = export();
    String all = new String(zip.get("tables/mail_account.jsonl"), StandardCharsets.UTF_8);
    assertTrue(all.contains("smtp.example.com"));
    assertFalse(all.contains("password_encrypted") || all.contains("geheim"));
    for (String table : zip.keySet()) {
      assertFalse(new String(zip.get(table), StandardCharsets.UTF_8).contains("\"tenant_id\""));
    }
    String settings = new String(zip.get("tables/user_settings.jsonl"), StandardCharsets.UTF_8);
    assertTrue(settings.contains("prefix_invoice"));
    assertFalse(settings.contains("backup_on_exit") || settings.contains("ui_language"));
  }

  @Test
  void aFileTheStorageLostIsListedAsMissingInsteadOfBreakingTheExport() throws Exception {
    try (var files = Files.list(uploads)) {
      for (Path file : files.toList()) {
        Files.delete(file);
      }
    }
    JsonNode file = JSON.readTree(export().get("manifest.json")).get("files").get(0);
    assertTrue(file.get("missing").asBoolean());
  }

  /**
   * A new table of the company must be exported (or knowingly left out here): otherwise a move to
   * another installation would lose it without anyone noticing.
   */
  @Test
  void everyTableOfTheSchemaIsExportedOrKnowinglyLeftOut() {
    Set<String> referenceData = Set.of("document_type", "document_status");
    Set<String> migrationHistory = Set.of("flyway_schema_history", "flyway_schema_history_saas");
    // access grants of this installation (hashed tokens), meaningless elsewhere (#73)
    Set<String> installationOnly = Set.of("datev_share_link");
    List<String> schema =
        TestWiring.jdbcClient()
            .sql(
                "SELECT LOWER(table_name) FROM information_schema.tables"
                    + " WHERE LOWER(table_schema) = 'public' AND table_type IN ('BASE TABLE', 'TABLE')")
            .query(String.class)
            .list();
    Set<String> exported =
        CompanyFormat.TABLES.stream()
            .map(CompanyFormat.Table::name)
            .collect(java.util.stream.Collectors.toSet());
    List<String> forgotten =
        schema.stream()
            .filter(t -> !exported.contains(t))
            .filter(t -> !referenceData.contains(t) && !migrationHistory.contains(t))
            .filter(t -> !installationOnly.contains(t))
            .filter(t -> !SAAS_ONLY.contains(t))
            .sorted()
            .toList();
    assertEquals(List.of(), forgotten, "add them to CompanyFormat.TABLES or name them here");
  }

  /** The SaaS team, log and quota tables: they stay with the operator (company-export.md). */
  private static final Set<String> SAAS_ONLY =
      Set.of(
          "tenant",
          "app_user",
          "user_identity",
          "tenant_member",
          "tenant_invitation",
          "tenant_audit",
          "daily_quota",
          "sign_in_log",
          "invitation_mail_quota");

  @Test
  void oneExportAtATimePerCompanySharedWithTheGobdExport() throws Exception {
    try (ZipExportRun first = service.prepare()) {
      assertThrows(ExportBusyException.class, service::prepare);
      assertTrue(first != null);
    }
    try (ZipExportRun again = service.prepare()) {
      assertTrue(again != null, "the slot is free again");
    }
  }

  private Map<String, byte[]> export() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipExportRun run = service.prepare()) {
      service.writeTo(run, out);
    }
    Map<String, byte[]> entries = new LinkedHashMap<>();
    try (ZipInputStream zip =
        new ZipInputStream(new java.io.ByteArrayInputStream(out.toByteArray()))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        entries.put(entry.getName(), zip.readAllBytes());
      }
    }
    return entries;
  }

  private static List<JsonNode> lines(byte[] content) throws IOException {
    List<JsonNode> rows = new ArrayList<>();
    for (String line : new String(content, StandardCharsets.UTF_8).split("\n")) {
      if (!line.isBlank()) {
        rows.add(JSON.readTree(line));
      }
    }
    return rows;
  }

  private static String sha256(byte[] content) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
  }
}
