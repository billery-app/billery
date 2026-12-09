package de.billery.portability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.api.error.BadRequestException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/**
 * An export someone wrote by hand, with a correct manifest and checksums: the import still reads it
 * within limits and keeps amounts exact (#76).
 */
class ImportArchiveTest {

  /** A one-table export whose manifest names the table with its real checksum. */
  private static byte[] export(String invoiceLines) throws Exception {
    return export(invoiceLines, "[]");
  }

  private static byte[] export(String invoiceLines, String files) throws Exception {
    return export(invoiceLines, files, Map.of());
  }

  private static byte[] export(String invoiceLines, String files, Map<String, byte[]> entries)
      throws Exception {
    byte[] table = invoiceLines.getBytes(StandardCharsets.UTF_8);
    String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(table));
    String manifest =
        "{\"format\":\"billery-company\",\"formatVersion\":1,\"tables\":[{\"name\":\"invoice\","
            + "\"file\":\"tables/invoice.jsonl\",\"rows\":1,\"sha256\":\""
            + sha
            + "\"}],\"files\":"
            + files
            + "}";
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      zip.putNextEntry(new ZipEntry("tables/invoice.jsonl"));
      zip.write(table);
      zip.closeEntry();
      for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
        zip.putNextEntry(new ZipEntry(entry.getKey()));
        zip.write(entry.getValue());
        zip.closeEntry();
      }
      zip.putNextEntry(new ZipEntry("manifest.json"));
      zip.write(manifest.getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    return bytes.toByteArray();
  }

  private static List<Map<String, Object>> rows(byte[] export) throws IOException {
    return rows(export, 50_000_000);
  }

  private static List<Map<String, Object>> rows(byte[] export, long maxBytes) throws IOException {
    List<Map<String, Object>> rows = new ArrayList<>();
    try (ImportArchive archive =
        ImportArchive.receive(new ByteArrayInputStream(export), new char[0], maxBytes)) {
      archive.eachRow("invoice", rows::add);
    }
    return rows;
  }

  @Test
  void decimalsWrittenAsJsonNumbersStayExact() throws Exception {
    Map<String, Object> row =
        rows(export("{\"id\":1,\"tax_rate\":0.1900000000000000001}\n")).get(0);
    assertEquals(new BigDecimal("0.1900000000000000001"), row.get("tax_rate"));
  }

  @Test
  void aRowLongerThanTheLimitIsRefusedNotBuffered() throws Exception {
    String huge = "{\"notes\":\"" + "x".repeat(ImportArchive.MAX_LINE + 10) + "\"}\n";
    BadRequestException refused = assertThrows(BadRequestException.class, () -> rows(export(huge)));
    assertEquals("companyImport.damaged", refused.userMessage().code().code());
  }

  @Test
  void anAddressThatIsNoUploadIsRefused() throws Exception {
    // an empty address would otherwise be "replaced" between every character of a text
    for (String address : new String[] {"", "/etc/passwd", "https://example.com/x.png"}) {
      String files = "[{\"name\":\"a.png\",\"addresses\":[\"" + address + "\"],\"missing\":true}]";
      BadRequestException refused =
          assertThrows(BadRequestException.class, () -> rows(export("{\"id\":1}\n", files)));
      assertEquals("companyImport.damaged", refused.userMessage().code().code(), address);
    }
  }

  @Test
  void anExportListingMoreFilesThanAllowedIsRefused() throws Exception {
    StringBuilder files = new StringBuilder("[");
    for (int i = 0; i <= ImportArchive.MAX_FILES; i++) {
      files
          .append(i == 0 ? "" : ",")
          .append("{\"name\":\"f")
          .append(i)
          .append(".png\",\"missing\":true}");
    }
    String list = files.append(']').toString();
    assertThrows(BadRequestException.class, () -> rows(export("{\"id\":1}\n", list)));
  }

  @Test
  void filesThatUnpackBeyondTheUploadLimitAreRefused() throws Exception {
    byte[] zeros = new byte[1024 * 1024]; // compresses to a few kilobytes
    String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(zeros));
    StringBuilder files = new StringBuilder("[");
    Map<String, byte[]> entries = new java.util.HashMap<>();
    for (int i = 0; i < 3; i++) {
      files
          .append(i == 0 ? "" : ",")
          .append("{\"name\":\"f")
          .append(i)
          .append(".png\",\"addresses\":[\"/uploads/f")
          .append(i)
          .append(".png\"],\"file\":\"files/f")
          .append(i)
          .append("\",\"sha256\":\"")
          .append(sha)
          .append("\"}");
      entries.put("files/f" + i, zeros);
    }
    byte[] export = export("{\"id\":1}\n", files.append(']').toString(), entries);
    assertEquals(1, rows(export, 4 * 1024 * 1024).size(), "within the limit");
    BadRequestException refused =
        assertThrows(BadRequestException.class, () -> rows(export, 2 * 1024 * 1024));
    assertEquals("companyImport.damaged", refused.userMessage().code().code());
  }
}
