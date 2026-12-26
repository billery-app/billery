package de.billery.portability;

import static de.billery.portability.CompanyArchives.FORMAT_ONE_TABLES;
import static de.billery.portability.CompanyArchives.JSON;
import static de.billery.portability.CompanyArchives.asFormatOne;
import static de.billery.portability.CompanyArchives.relabelled;
import static de.billery.portability.CompanyArchives.sha256;
import static de.billery.portability.CompanyArchives.unzip;
import static de.billery.portability.CompanyArchives.zip;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import de.billery.TestWiring;
import de.billery.api.error.BadRequestException;
import de.billery.db.TestDatabase;
import de.billery.db.TestDatabaseConfig;
import de.billery.storage.LocalFileStorage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The table limit of each format version (#142), kept apart from the checksum check: format 1 holds
 * at most its 19 tables, format 2 one more ({@code customer_price}). An archive of 20 tables, each
 * declared correctly and with a valid checksum, is damaged as format 1 and imports as format 2; a
 * single changed hex digit of the declared invoice checksum in a real 19-table archive of format 1,
 * with all payload and row counts unchanged, is refused on its own.
 */
@TestDatabase
class CompanyFormatTableLimitTest {

  private static final String CUSTOMER_PRICE_FILE = "tables/customer_price.jsonl";

  @TempDir Path uploads;

  private LocalFileStorage storage;

  @BeforeEach
  void company() {
    storage = new LocalFileStorage(uploads);
    CompanyArchives.seedCompany();
  }

  @Test
  void twentyValidTablesAreTooManyForFormatOneButImportAsFormatTwo() throws Exception {
    byte[] archive = twentyTables(CompanyArchives.export(storage));
    TestDatabaseConfig.clearData();
    Map<String, Integer> before = rowCounts();
    List<Path> filesBefore = uploadedFiles();

    BadRequestException refused =
        assertThrows(
            BadRequestException.class,
            () ->
                TestWiring.companyImportService(storage)
                    .importCompany(new ByteArrayInputStream(relabelled(archive, 1)), null),
            "format 1 holds at most " + FORMAT_ONE_TABLES + " tables");
    assertEquals("companyImport.damaged", refused.userMessage().code().code());
    assertEquals(before, rowCounts(), "the refused import wrote no row");
    assertEquals(filesBefore, uploadedFiles(), "the refused import stored no file");

    CompanyImportService.Report report =
        assertDoesNotThrow(
            () ->
                TestWiring.companyImportService(storage)
                    .importCompany(new ByteArrayInputStream(relabelled(archive, 2)), null),
            "the same archive is a complete export of format 2");
    assertEquals(1, report.rows().get("customer"), report.rows().toString());
    assertEquals(1, report.rows().get("invoice"), report.rows().toString());
    assertEquals(0, report.rows().getOrDefault("customer_price", 0), report.rows().toString());
  }

  @Test
  void aDamagedChecksumOfARealFormatOneArchiveIsRefused() throws Exception {
    Map<String, byte[]> entries = unzip(asFormatOne(CompanyArchives.export(storage)));
    ObjectNode manifest = (ObjectNode) JSON.readTree(entries.get("manifest.json"));
    assertDeclaredAndValid(entries, manifest, FORMAT_ONE_TABLES);
    byte[] invoice = entries.get("tables/invoice.jsonl");
    assertNotNull(invoice, "the invoice table");
    ObjectNode invoiceTable = null;
    for (JsonNode table : manifest.get("tables")) {
      if ("invoice".equals(table.get("name").asText())) {
        invoiceTable = (ObjectNode) table;
      }
    }
    assertNotNull(invoiceTable, "the invoice table is declared");
    long declaredRows = invoiceTable.get("rows").asLong();
    String checksum = invoiceTable.get("sha256").asText();
    char first = checksum.charAt(0);
    String damagedChecksum = (first == '0' ? '1' : '0') + checksum.substring(1);
    invoiceTable.put("sha256", damagedChecksum);
    entries.put("manifest.json", JSON.writeValueAsBytes(manifest));
    assertEquals(sha256(invoice), checksum, "the invoice content itself is unchanged");
    assertEquals(checksum.length(), damagedChecksum.length());
    assertEquals(checksum.substring(1), damagedChecksum.substring(1), "only one hex digit differs");
    assertTrue(first != damagedChecksum.charAt(0), "the declared checksum no longer matches");
    assertEquals(declaredRows, invoiceTable.get("rows").asLong(), "row count unchanged");
    assertEquals(
        declaredRows,
        new String(invoice, StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank()).count(),
        "the declared row count still matches the unchanged content");
    byte[] damaged = zip(entries);
    TestDatabaseConfig.clearData();
    Map<String, Integer> before = rowCounts();

    BadRequestException refused =
        assertThrows(
            BadRequestException.class,
            () ->
                TestWiring.companyImportService(storage)
                    .importCompany(new ByteArrayInputStream(damaged), null));
    assertEquals("companyImport.damaged", refused.userMessage().code().code());
    assertEquals(before, rowCounts(), "nothing was written");
  }

  /**
   * The export with exactly 20 tables, every one declared with its file, row count and a valid
   * checksum: the export as it is, with an empty {@code customer_price} table added where the
   * installation does not write one yet.
   */
  private static byte[] twentyTables(byte[] export) throws IOException {
    Map<String, byte[]> entries = unzip(export);
    ObjectNode manifest = (ObjectNode) JSON.readTree(entries.get("manifest.json"));
    ArrayNode tables = (ArrayNode) manifest.get("tables");
    boolean listed = false;
    for (JsonNode table : tables) {
      listed |= "customer_price".equals(table.get("name").asText());
    }
    if (!listed) {
      byte[] empty = new byte[0];
      entries.put(CUSTOMER_PRICE_FILE, empty);
      tables
          .addObject()
          .put("name", "customer_price")
          .put("file", CUSTOMER_PRICE_FILE)
          .put("rows", 0)
          .put("sha256", sha256(empty));
    }
    entries.put("manifest.json", JSON.writeValueAsBytes(manifest));
    assertDeclaredAndValid(entries, manifest, FORMAT_ONE_TABLES + 1);
    return zip(entries);
  }

  /** Every table of the manifest is named once, present, counted right and its checksum valid. */
  private static void assertDeclaredAndValid(
      Map<String, byte[]> entries, JsonNode manifest, int tables) {
    assertEquals(tables, manifest.get("tables").size(), manifest.get("tables").toString());
    Set<String> names = new HashSet<>();
    for (JsonNode table : manifest.get("tables")) {
      String name = table.get("name").asText();
      assertTrue(names.add(name), "declared once: " + name);
      byte[] content = entries.get(table.get("file").asText());
      assertNotNull(content, "the file of " + name);
      assertEquals(sha256(content), table.get("sha256").asText(), "checksum of " + name);
      long rows =
          new String(content, StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank()).count();
      assertEquals(rows, table.get("rows").asLong(), "row count of " + name);
    }
  }

  /** The rows of every table of the company, by table. */
  private static Map<String, Integer> rowCounts() {
    Map<String, Integer> counts = new TreeMap<>();
    for (CompanyFormat.Table table : CompanyFormat.TABLES) {
      counts.put(
          table.name(),
          TestWiring.jdbcClient()
              .sql("SELECT COUNT(*) FROM " + table.name())
              .query(Integer.class)
              .single());
    }
    return counts;
  }

  private List<Path> uploadedFiles() throws IOException {
    try (Stream<Path> files = Files.walk(uploads)) {
      return files.filter(Files::isRegularFile).sorted().toList();
    }
  }
}
