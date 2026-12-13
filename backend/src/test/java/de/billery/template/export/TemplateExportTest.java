package de.billery.template.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.TestWiring;
import de.billery.data.InvoiceTemplate;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentDeadline;
import de.billery.pdf.TemplateExportRenderer;
import de.billery.storage.FileStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The template export with the default templates of the baseline migration, in both formats: the
 * file carries the template and a bookmark per text field, shows the placeholders and the logo, and
 * imports again, also after the text was edited in a word processor.
 */
@TestDatabase
class TemplateExportTest {

  /** The text fields per block type, as the SPA's block registry sends them. */
  static final Map<String, List<String>> TEXT_FIELDS =
      Map.of(
          "header", List.of("companyName", "companySlogan"),
          "address", List.of("name", "address", "email", "phone", "vatId"),
          "invoice-meta",
              List.of("invoiceTitle", "invoiceId", "invoiceDate", "dueDate", "orderNumber"),
          "payment", List.of("paymentMethod", "bankName", "iban", "bic", "reference"),
          "notes", List.of("content"),
          "footer", List.of("text", "website", "registrationNumber", "taxNumber"));

  /** A 1×1 PNG, served for every image the template names. */
  private static final byte[] PNG =
      Base64.getDecoder()
          .decode(
              "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");

  private static final FileStorage LOGO =
      new FileStorage() {
        @Override
        public String save(byte[] content, String extension) {
          return "/uploads/x.png";
        }

        @Override
        public Optional<byte[]> read(String uri) {
          return Optional.of(PNG);
        }

        @Override
        public void delete(String uri) {
          // nothing is stored
        }
      };

  private static final ObjectMapper JSON = new ObjectMapper();

  static List<InvoiceTemplate> defaults() throws Exception {
    String sql = Files.readString(Path.of("src/main/resources/db/migration/0.3/V1__baseline.sql"));
    Matcher m =
        Pattern.compile("\\('([^']+)', (\\d+), '[^']*', 1,\\n'(.*?)'\\)", Pattern.DOTALL)
            .matcher(sql);
    List<InvoiceTemplate> out = new ArrayList<>();
    while (m.find()) {
      InvoiceTemplate t = new InvoiceTemplate();
      t.setName(m.group(1));
      t.setDocumentTypeId(Integer.parseInt(m.group(2)));
      t.setBlocks(m.group(3).replace("''", "'"));
      t.setMarginTopMm(20);
      t.setMarginRightMm(20);
      t.setMarginBottomMm(20);
      t.setMarginLeftMm(20);
      out.add(t);
    }
    assertEquals(4, out.size(), "the four default templates of the baseline");
    return out;
  }

  private static byte[] export(InvoiceTemplate t, TemplateExporter.Format format) throws Exception {
    TemplateExporter exporter =
        new TemplateExporter(
            new TemplateExportRenderer(
                TestWiring.pdfGenerator(), TestWiring.ownerRepository(), LOGO),
            LOGO);
    return exporter.export(t, format, TEXT_FIELDS);
  }

  /**
   * The text fields of the template with a non-empty value, as the import names them. The due-date
   * field of the document-data block is not on an offer or a cost calculation (their deadline is a
   * validity or none, {@code DocumentDeadline}, Prüfbericht F5); it still travels in the stored
   * blocks.
   */
  @SuppressWarnings("unchecked")
  private static Map<String, String> expectedFields(InvoiceTemplate t) throws Exception {
    Map<String, String> out = new LinkedHashMap<>();
    List<Map<String, Object>> blocks = ExportMarkers.inPageOrder(t.getBlocks());
    for (int i = 0; i < blocks.size(); i++) {
      Map<String, Object> data = (Map<String, Object>) blocks.get(i).get("data");
      for (String key : TEXT_FIELDS.getOrDefault((String) blocks.get(i).get("type"), List.of())) {
        boolean shown =
            !("invoice-meta".equals(blocks.get(i).get("type")) && "dueDate".equals(key))
                || DocumentDeadline.hasDueDate(t.getDocumentTypeId());
        if (shown && data != null && data.get(key) instanceof String v && !v.isBlank()) {
          out.put(i + "." + key, v);
        }
      }
    }
    return out;
  }

  static List<Object[]> cases() throws Exception {
    List<Object[]> out = new ArrayList<>();
    for (InvoiceTemplate t : defaults()) {
      out.add(new Object[] {t, TemplateExporter.Format.DOCX, "docx"});
      out.add(new Object[] {t, TemplateExporter.Format.ODT, "odt"});
    }
    return out;
  }

  @ParameterizedTest(name = "{0} as {2}")
  @MethodSource("cases")
  void everyTextFieldComesBackAndTheTemplateTravelsAlong(
      InvoiceTemplate t, TemplateExporter.Format format, String extension) throws Exception {
    TemplateImport.TemplateFile file = TemplateImport.read(export(t, format), extension);

    assertNotNull(file, "recognised as a template export");
    assertEquals(t.getDocumentTypeId(), file.stored().documentTypeId());
    assertEquals(
        JSON.writeValueAsString(ExportMarkers.inPageOrder(t.getBlocks())), file.stored().blocks());
    assertEquals(expectedFields(t), file.fields());
  }

  @ParameterizedTest(name = "{0} as {2}")
  @MethodSource("cases")
  void theFileShowsPlaceholdersAndTheLogoAndNoMarkers(
      InvoiceTemplate t, TemplateExporter.Format format, String extension) throws Exception {
    InvoiceTemplate withLogo = new InvoiceTemplate();
    withLogo.setName(t.getName());
    withLogo.setDocumentTypeId(t.getDocumentTypeId());
    withLogo.setBlocks(
        t.getBlocks().replace("\"logoUrl\":\"\"", "\"logoUrl\":\"/uploads/logo.png\""));
    Map<String, byte[]> parts = unzip(export(withLogo, format));
    String text =
        new String(
            parts.get("docx".equals(extension) ? "word/document.xml" : "content.xml"),
            StandardCharsets.UTF_8);

    assertTrue(text.contains("{{firma}}"), "variables are placeholders, not sample data");
    assertFalse(text.contains("Muster"), "no sample company");
    assertFalse(text.matches("(?s).*[\\uE000-\\uE003].*"), "no marker left");
    assertTrue(
        parts.keySet().stream().anyMatch(n -> n.endsWith(".png")), "the logo: " + parts.keySet());
  }

  @ParameterizedTest(name = "{0} as {2}")
  @MethodSource("cases")
  void textEditedInTheWordProcessorIsImported(
      InvoiceTemplate t, TemplateExporter.Format format, String extension) throws Exception {
    String part = "docx".equals(extension) ? "word/document.xml" : "content.xml";
    byte[] edited =
        replaceIn(
            export(t, format), part, "{{iban}}", "DE02 1203 0000 0000 2020 51 &amp; {{iban}}");

    TemplateImport.TemplateFile file = TemplateImport.read(edited, extension);

    String iban =
        file.fields().entrySet().stream()
            .filter(e -> e.getKey().endsWith(".iban"))
            .map(Map.Entry::getValue)
            .findFirst()
            .orElseThrow();
    assertEquals("DE02 1203 0000 0000 2020 51 & {{iban}}", iban);
  }

  @ParameterizedTest(name = "{0} as {2}")
  @MethodSource("cases")
  void aFileWithoutTheTemplateDataIsNoTemplateExport(
      InvoiceTemplate t, TemplateExporter.Format format, String extension) throws Exception {
    String part = "docx".equals(extension) ? "docProps/custom.xml" : "meta.xml";
    byte[] stripped = replaceIn(export(t, format), part, "Billery-Vorlage", "Fremd-Vorlage");

    assertNull(TemplateImport.read(stripped, extension));
  }

  @ParameterizedTest(name = "{0} as {2}")
  @MethodSource("cases")
  void textTheTemplateHidesIsNotInTheFile(
      InvoiceTemplate t, TemplateExporter.Format format, String extension) throws Exception {
    InvoiceTemplate hiding = new InvoiceTemplate();
    hiding.setName(t.getName());
    hiding.setDocumentTypeId(t.getDocumentTypeId());
    hiding.setBlocks(t.getBlocks());
    // visibility keeps the box, so the layout has it; the PDF shows nothing there
    hiding.setCssContent(".invoice-box .footer { visibility: hidden; }");
    Map<String, byte[]> parts = unzip(export(hiding, format));
    String text =
        new String(
            parts.get("docx".equals(extension) ? "word/document.xml" : "content.xml"),
            StandardCharsets.UTF_8);

    assertFalse(text.contains("Vielen Dank"), "hidden footer text");
    assertTrue(text.contains("{{firma}}"), "the rest is there");
  }

  static Map<String, byte[]> unzip(byte[] archive) throws Exception {
    Map<String, byte[]> parts = new LinkedHashMap<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
      for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
        parts.put(e.getName(), zip.readAllBytes());
      }
    }
    return parts;
  }

  /** The archive with one replacement in one part, as an edit in a word processor would be. */
  static byte[] replaceIn(byte[] archive, String part, String from, String to) throws Exception {
    Map<String, byte[]> parts = unzip(archive);
    String xml = new String(parts.get(part), StandardCharsets.UTF_8);
    assertTrue(xml.contains(from), from + " in " + part);
    parts.put(part, xml.replace(from, to).getBytes(StandardCharsets.UTF_8));
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      for (Map.Entry<String, byte[]> e : parts.entrySet()) {
        zip.putNextEntry(new ZipEntry(e.getKey()));
        zip.write(e.getValue());
        zip.closeEntry();
      }
    }
    return out.toByteArray();
  }

  static Map<String, List<String>> fields(String json) throws Exception {
    return JSON.readValue(json, new TypeReference<>() {});
  }
}
