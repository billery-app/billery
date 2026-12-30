package de.billery.portability;

import static de.billery.portability.CompanyArchives.JSON;
import static de.billery.portability.CompanyArchives.asFormatOne;
import static de.billery.portability.CompanyArchives.relabelled;
import static de.billery.portability.CompanyArchives.sha256;
import static de.billery.portability.CompanyArchives.unzip;
import static de.billery.portability.CompanyArchives.zip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import de.billery.TestWiring;
import de.billery.api.error.BadRequestException;
import de.billery.db.PresetSchema;
import de.billery.db.TestDatabase;
import de.billery.db.TestDatabaseConfig;
import de.billery.storage.LocalFileStorage;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The format versions of the company export (#142): a new export is format 2 (with {@code
 * customer_price}); an export of format 1, written before the customer presets, without that table
 * and without the preset columns, still imports completely; any other version is refused before a
 * row is written. The table limits of each version are in {@link CompanyFormatTableLimitTest}.
 */
@TestDatabase
class CompanyFormatVersionTest {

  @TempDir Path uploads;

  private LocalFileStorage storage;
  private String invoiceNumber;

  @BeforeEach
  void company() {
    PresetSchema.require();
    storage = new LocalFileStorage(uploads);
    invoiceNumber = CompanyArchives.seedCompany();
  }

  @Test
  void aNewExportIsFormatTwoAndListsTheCustomerPrices() throws Exception {
    JsonNode manifest = JSON.readTree(unzip(CompanyArchives.export(storage)).get("manifest.json"));
    assertEquals(2, manifest.get("formatVersion").asInt(), manifest.toString());
    boolean listed = false;
    for (JsonNode table : manifest.get("tables")) {
      listed |= "customer_price".equals(table.get("name").asText());
    }
    assertTrue(listed, "customer_price is part of format 2: " + manifest.get("tables"));
  }

  @Test
  void anExportOfFormatOneWithoutTheNewTableAndColumnsStillImports() throws Exception {
    byte[] formatOne = asFormatOne(CompanyArchives.export(storage));
    TestDatabaseConfig.clearData();

    CompanyImportService.Report report =
        TestWiring.companyImportService(storage)
            .importCompany(new ByteArrayInputStream(formatOne), null);

    assertEquals(List.of(), report.skippedColumns(), "format 1 names only known columns");
    assertEquals(1, report.rows().get("customer"), report.rows().toString());
    assertEquals(1, report.rows().get("invoice"), report.rows().toString());
    var db = TestWiring.jdbcClient();
    assertEquals(
        invoiceNumber,
        db.sql("SELECT document_number FROM invoice").query(String.class).single(),
        "the issued invoice keeps its number");
    assertEquals(
        0, db.sql("SELECT COUNT(*) FROM customer_price").query(Integer.class).single().intValue());
    assertEquals(
        0,
        db.sql(
                "SELECT COUNT(*) FROM customer WHERE payment_term_days IS NOT NULL"
                    + " OR discount_percent IS NOT NULL OR preferred_template_id IS NOT NULL"
                    + " OR billing_city IS NOT NULL")
            .query(Integer.class)
            .single()
            .intValue(),
        "a customer of format 1 has no presets");
    assertEquals(
        0,
        db.sql("SELECT COUNT(*) FROM owner WHERE payment_term_days IS NOT NULL")
            .query(Integer.class)
            .single()
            .intValue(),
        "the company of format 1 has no default payment term");
  }

  @Test
  void anUnknownFormatVersionIsRefusedBeforeAnythingIsWritten() throws Exception {
    byte[] formatOne = asFormatOne(CompanyArchives.export(storage));
    TestDatabaseConfig.clearData();
    for (int version : new int[] {0, 3, 99}) {
      byte[] foreign = relabelled(formatOne, version);
      BadRequestException refused =
          assertThrows(
              BadRequestException.class,
              () ->
                  TestWiring.companyImportService(storage)
                      .importCompany(new ByteArrayInputStream(foreign), null));
      assertEquals(
          "companyImport.unknownVersion", refused.userMessage().code().code(), "v" + version);
    }
    assertTrue(TestWiring.invoiceRepository().findAll().isEmpty(), "nothing was written");
  }

  @Test
  void aFormatOneManifestThatListsCustomerPricesIsRefused() throws Exception {
    Map<String, byte[]> entries = unzip(asFormatOne(CompanyArchives.export(storage)));
    ObjectNode manifest = (ObjectNode) JSON.readTree(entries.get("manifest.json"));
    ArrayNode tables = JSON.createArrayNode();
    boolean swapped = false;
    for (JsonNode table : manifest.get("tables")) {
      if (!swapped && table.get("rows").asInt() == 0) {
        entries.remove(table.get("file").asText());
        swapped = true;
      } else {
        tables.add(table);
      }
    }
    assertTrue(swapped, "the company has an empty table to swap: " + manifest.get("tables"));
    byte[] empty = new byte[0];
    entries.put("tables/customer_price.jsonl", empty);
    tables
        .addObject()
        .put("name", "customer_price")
        .put("file", "tables/customer_price.jsonl")
        .put("rows", 0)
        .put("sha256", sha256(empty));
    manifest.set("tables", tables);
    entries.put("manifest.json", JSON.writeValueAsBytes(manifest));
    assertEquals(
        unzip(asFormatOne(CompanyArchives.export(storage))).size(),
        entries.size(),
        "as many tables as a format 1 export, only customer_price is foreign to it");
    byte[] foreign = zip(entries);
    TestDatabaseConfig.clearData();

    BadRequestException refused =
        assertThrows(
            BadRequestException.class,
            () ->
                TestWiring.companyImportService(storage)
                    .importCompany(new ByteArrayInputStream(foreign), null),
            "format 1 has no customer_price");
    assertEquals("companyImport.damaged", refused.userMessage().code().code());
    assertTrue(TestWiring.customerRepository().findAll().isEmpty(), "nothing was written");
  }
}
