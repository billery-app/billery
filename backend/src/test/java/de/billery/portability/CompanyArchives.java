package de.billery.portability;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.data.InvoiceTemplate;
import de.billery.export.ZipExportRun;
import de.billery.storage.LocalFileStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Company archives for the format version tests (#142): a small company to export, the export
 * itself, and the rewriting of an export into one of format 1 as Billery wrote it before the
 * customer presets.
 */
final class CompanyArchives {

  static final ObjectMapper JSON = new ObjectMapper();

  /** The columns format 2 added (#142); a format 1 export has none of them. */
  static final Set<String> PRESET_COLUMNS =
      Set.of(
          "payment_term_days",
          "cash_discount_percent",
          "cash_discount_days",
          "discount_percent",
          "billing_street",
          "billing_house_number",
          "billing_postal_code",
          "billing_city",
          "preferred_template_id");

  /** The tables of format 1: {@link CompanyFormat#TABLES} before {@code customer_price}. */
  static final int FORMAT_ONE_TABLES = 19;

  private CompanyArchives() {}

  /**
   * Writes a company with a default template, a customer and one issued invoice.
   *
   * @return the number of the issued invoice
   */
  static String seedCompany() {
    InvoiceTemplate template = new InvoiceTemplate();
    template.setName("Rechnung");
    template.setDocumentTypeId(1);
    template.setDefault(true);
    template.setBlocks(
        "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]");
    TestWiring.templateRepository().save(template);
    TestWiring.ownerRepository().save(TestFixtures.owner());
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
    return TestWiring.invoiceRepository().findById(id).getDocumentNumber();
  }

  /** The company export as the running installation writes it. */
  static byte[] export(LocalFileStorage storage) throws IOException {
    CompanyExportService service =
        TestWiring.companyExportService(storage, TestWiring.exportRuns());
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipExportRun run = service.prepare()) {
      service.writeTo(run, out);
    }
    return out.toByteArray();
  }

  /**
   * Turns an export into one of format 1, as Billery wrote it before #142: without {@code
   * customer_price}, without the preset columns, with checksums and row counts that match.
   */
  static byte[] asFormatOne(byte[] export) throws IOException {
    Map<String, byte[]> entries = unzip(export);
    ObjectNode manifest = (ObjectNode) JSON.readTree(entries.get("manifest.json"));
    ArrayNode tables = JSON.createArrayNode();
    for (JsonNode table : manifest.get("tables")) {
      if ("customer_price".equals(table.get("name").asText())) {
        entries.remove(table.get("file").asText());
        continue;
      }
      String file = table.get("file").asText();
      StringBuilder rows = new StringBuilder();
      int count = 0;
      for (String line : new String(entries.get(file), StandardCharsets.UTF_8).split("\n")) {
        if (line.isBlank()) {
          continue;
        }
        ObjectNode row = (ObjectNode) JSON.readTree(line);
        row.remove(PRESET_COLUMNS);
        rows.append(JSON.writeValueAsString(row)).append('\n');
        count++;
      }
      byte[] content = rows.toString().getBytes(StandardCharsets.UTF_8);
      entries.put(file, content);
      ObjectNode entry = ((ObjectNode) table).deepCopy();
      entry.put("rows", count);
      entry.put("sha256", sha256(content));
      tables.add(entry);
    }
    manifest.set("tables", tables);
    manifest.put("formatVersion", 1);
    for (String file : entries.keySet()) {
      assertFalse(file.contains("customer_price"), file);
    }
    entries.put("manifest.json", JSON.writeValueAsBytes(manifest));
    return zip(entries);
  }

  /** The archive with another {@code formatVersion} in its manifest; nothing else changes. */
  static byte[] relabelled(byte[] archive, int version) throws IOException {
    Map<String, byte[]> entries = unzip(archive);
    ObjectNode manifest = (ObjectNode) JSON.readTree(entries.get("manifest.json"));
    manifest.put("formatVersion", version);
    entries.put("manifest.json", JSON.writeValueAsBytes(manifest));
    return zip(entries);
  }

  static Map<String, byte[]> unzip(byte[] export) throws IOException {
    Map<String, byte[]> entries = new LinkedHashMap<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(export))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        entries.put(entry.getName(), zip.readAllBytes());
      }
    }
    return entries;
  }

  static byte[] zip(Map<String, byte[]> entries) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
        zip.putNextEntry(new ZipEntry(entry.getKey()));
        zip.write(entry.getValue());
        zip.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  static String sha256(byte[] content) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
