package de.billery.api.controller;

import static de.billery.export.ProcedureFixture.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.ApiExceptionHandler;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.audit.NoAuditTrail;
import de.billery.db.TestDatabase;
import de.billery.db.TestDatabaseConfig;
import de.billery.export.GobdExportService;
import de.billery.export.OfficeText;
import de.billery.export.ProcedureFixture;
import de.billery.export.ProcedureText;
import de.billery.numbering.NumberSchemeService.TypeScheme;
import de.billery.repository.DocumentHistoryRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * #75: {@code GET /api/export/procedure-documentation?format=docx|odt} (DOCX without {@code
 * format}): the Verfahrensdokumentation pre-filled from the company's settings, in a self-host
 * installation. Every stored value is checked in the paragraph of its field, in DOCX and ODT; what
 * Billery cannot know stays a marked placeholder; no secret reaches the document. No message names
 * document content.
 */
@TestDatabase
class ProcedureDocumentationTest {

  static final String PATH = "/api/export/procedure-documentation";
  static final List<String> FORMATS = List.of("docx", "odt");

  private MockMvc http;

  @BeforeEach
  void setUp() {
    System.setProperty("billery.app-version", "9.8.7");
    TestFixtures.saveDefaultTemplate(1, "Default", TestFixtures.TOTALS_BLOCKS);
    TestWiring.ownerRepository().save(ProcedureFixture.owner(false));
    http = mvc(TestWiring.exportController());
  }

  @AfterEach
  void resetVersion() {
    System.clearProperty("billery.app-version");
  }

  static MockMvc mvc(Object controller) {
    return MockMvcBuilders.standaloneSetup(controller)
        .setControllerAdvice(new ApiExceptionHandler())
        .build();
  }

  /** The document of one request; {@code format} null leaves the parameter out. */
  static byte[] download(MockMvc http, String format) throws Exception {
    var request = get(PATH);
    if (format != null) {
      request = request.param("format", format);
    }
    MockHttpServletResponse response = http.perform(request).andReturn().getResponse();
    String label = format == null ? "ohne format" : format;
    assertEquals(200, response.getStatus(), "Status Einzel-Download " + label);
    String disposition = String.valueOf(response.getHeader("Content-Disposition"));
    String ending = format == null ? ".docx" : "." + format;
    assertTrue(
        disposition.startsWith("attachment") && disposition.contains(ending + "\""),
        "Dateiname Einzel-Download " + label);
    return response.getContentAsByteArray();
  }

  private List<String> paragraphs(String format) throws Exception {
    return OfficeText.paragraphs(format, download(http, format));
  }

  @Test
  void docxIsTheDefaultAndBothFormatsSayTheSame() throws Exception {
    List<String> standard = OfficeText.docxParagraphs(download(http, null));
    List<String> docx = OfficeText.docxParagraphs(download(http, "docx"));
    List<String> odt = OfficeText.odtParagraphs(download(http, "odt"));
    OfficeText.assertSameParagraphs(docx, standard, "DOCX ohne format gegen format=docx");
    OfficeText.assertSameParagraphs(docx, odt, "DOCX gegen ODT");
    assertTrue(docx.size() > 20, "Dokument mit Inhalt");
  }

  @Test
  void anUnknownFormatIsRefused() throws Exception {
    assertEquals(
        400, http.perform(get(PATH).param("format", "pdf")).andReturn().getResponse().getStatus());
  }

  @Test
  void everyOwnerFieldIsInItsOwnParagraph() throws Exception {
    ProcedureFixture.mailAccount();
    for (String format : FORMATS) {
      List<String> doc = paragraphs(format);
      String f = format + ": ";
      assertTrue(ProcedureText.field(doc, FIRST, FIRST_NAME), f + "Vorname");
      assertTrue(ProcedureText.field(doc, LAST, LAST_NAME), f + "Nachname");
      assertTrue(ProcedureText.field(doc, FIRM, COMPANY), f + "Firmenname");
      assertTrue(ProcedureText.field(doc, LEGAL_FORM, COMPANY_TYPE), f + "Rechtsform");
      assertTrue(ProcedureText.field(doc, ADDRESS, STREET + " " + HOUSE_NUMBER), f + "Straße");
      assertTrue(ProcedureText.field(doc, PLACE, POSTAL_CODE + " " + CITY), f + "PLZ und Ort");
      assertTrue(ProcedureText.field(doc, TELEPHONE, PHONE), f + "Telefon");
      assertTrue(ProcedureText.field(doc, MAIL, EMAIL, SENDER), f + "Inhaber-E-Mail");
      assertTrue(ProcedureText.field(doc, SITE, WEBSITE), f + "Website");
      assertTrue(ProcedureText.field(doc, TAX, TAX_ID), f + "Steuer-ID");
      assertTrue(ProcedureText.field(doc, BANK, IBAN), f + "IBAN");
      assertTrue(
          ProcedureText.field(doc, ProcedureText.label("absender\\w*"), SENDER, EMAIL),
          f + "Absenderkonto getrennt von der Inhaber-E-Mail");
    }
  }

  @Test
  void emptyOptionalFieldsAreMarkedPlaceholders() throws Exception {
    replaceOwner(ProcedureFixture.owner(false, "", ""));
    for (String format : FORMATS) {
      List<String> doc = paragraphs(format);
      assertTrue(ProcedureText.placeholderField(doc, TELEPHONE, PHONE), format + ": Telefon");
      assertTrue(ProcedureText.placeholderField(doc, SITE, WEBSITE), format + ": Website");
      assertTrue(ProcedureText.field(doc, FIRM, COMPANY), format + ": Firmenname bleibt");
    }
  }

  @Test
  void allSixNumberSeriesWithTheirSettings() throws Exception {
    List<TypeScheme> schemes = ProcedureFixture.numberSeries();
    assertEquals(6, schemes.size());
    assertTrue(
        schemes.stream().anyMatch(TypeScheme::yearly)
            && schemes.stream().anyMatch(s -> !s.yearly()),
        "beide Zählermodi im Test");
    for (String format : FORMATS) {
      List<String> doc = paragraphs(format);
      for (TypeScheme s : schemes) {
        assertTrue(
            ProcedureText.series(
                doc,
                TYPES.get(s.documentTypeId()),
                s.prefix(),
                s.pattern(),
                s.yearly(),
                s.nextSequence(),
                s.nextNumber()),
            format + ": Nummernkreis Belegart " + s.documentTypeId());
      }
    }
  }

  @Test
  void theSixExportLimitsAreEachNamed() throws Exception {
    GobdExportService gobd = TestWiring.gobdExportService();
    gobd.configureLimits(4321, 2109, 805_306_368L, 1234, 13, 47);
    MockMvc limited = mvc(new ExportController(gobd, new NoAuditTrail()));
    List<Pattern> values =
        List.of(
            ProcedureText.p("(?<!\\d)4[.\\s]?321(?!\\d)"),
            ProcedureText.p("(?<!\\d)2[.\\s]?109(?!\\d)"),
            ProcedureText.p("(?<!\\d)805[.\\s]?306[.\\s]?368(?!\\d)|(?<!\\d)768\\s*MiB"),
            ProcedureText.p("(?<!\\d)1[.\\s]?234(?!\\d)"),
            ProcedureText.p("(?<!\\d)13(?!\\d)"),
            ProcedureText.p("(?<!\\d)47(?!\\d)"));
    List<Pattern> labels =
        List.of(
            ProcedureText.p("belege"),
            ProcedureText.p(
                "belege[^.!?]*(?:pdf|xrechnung|dateien)|(?:pdf|xrechnung|dateien)[^.!?]*belege"),
            ProcedureText.p("größe|bytes|mib"),
            ProcedureText.p("tage|zeitraum"),
            ProcedureText.p("gleichzeitig|zur\\s+selben\\s+zeit|parallel"),
            ProcedureText.p("minuten|laufzeit"));
    for (String format : FORMATS) {
      List<String> doc = OfficeText.paragraphs(format, download(limited, format));
      for (int i = 0; i < values.size(); i++) {
        boolean alone = false;
        for (String paragraph : doc) {
          boolean match =
              values.get(i).matcher(paragraph).find() && labels.get(i).matcher(paragraph).find();
          for (int j = 0; j < values.size(); j++) {
            match &= j == i || !values.get(j).matcher(paragraph).find();
          }
          alone |= match;
        }
        assertTrue(alone, format + ": Export-Grenze " + (i + 1) + " eigens zugeordnet");
      }
    }
  }

  @Test
  void selfHostVersionDatabaseAndUploadStorage() throws Exception {
    boolean postgres = TestDatabaseConfig.usesPostgres();
    String database = postgres ? "PostgreSQL" : "H2";
    String otherDatabase = postgres ? "H2" : "PostgreSQL";
    Pattern mode = ProcedureText.label("betriebsart|installationsart");
    Pattern selfHost = ProcedureText.p("self-?host|eigene[mn]?\\s+server|selbst\\s+betrieben");
    Pattern storage = ProcedureText.label("[^:]*(?:upload|hochgeladen)[^:]*");
    for (String format : FORMATS) {
      List<String> doc = paragraphs(format);
      String f = format + ": ";
      int modeAt = OfficeText.indexOf(doc, mode, selfHost);
      assertTrue(modeAt >= 0, f + "Betriebsart Self-Host");
      assertFalse(
          ProcedureText.p("desktop|(?<!\\p{L})saas(?!\\p{L})").matcher(doc.get(modeAt)).find(),
          f + "Betriebsart nur Self-Host");
      assertTrue(
          OfficeText.indexOf(doc, ProcedureText.p("version"), ProcedureText.p("9\\.8\\.7")) >= 0,
          f + "Billery-Version");
      assertTrue(
          ProcedureText.field(doc, ProcedureText.label("datenbank\\w*"), database, otherDatabase),
          f + "Datenbanktyp");
      assertTrue(
          ProcedureText.valueAfter(
              doc,
              storage,
              ProcedureText.p("lokal|dateisystem|verzeichnis"),
              ProcedureText.p("(?<!\\p{L})s3(?!\\p{L})|objektspeicher")),
          f + "Upload-Speicherart lokal, eindeutig, als Wert nach dem Doppelpunkt");
    }
  }

  @Test
  void smallBusinessAndRegularTaxationAreTold() throws Exception {
    Pattern taxation = ProcedureText.p("^\\s*besteuerung(?:sart)?\\s*:");
    Pattern section19 = ProcedureText.p("§\\s*19\\s*UStG");
    Pattern regular = ProcedureText.p("regelbesteuerung");
    for (boolean small : new boolean[] {false, true}) {
      replaceOwner(ProcedureFixture.owner(small));
      for (String format : FORMATS) {
        List<String> doc = paragraphs(format);
        String f = format + (small ? ": § 19 UStG" : ": Regelbesteuerung");
        assertTrue(
            OfficeText.indexOf(doc, taxation, small ? section19 : regular) >= 0, f + " genannt");
        assertFalse(
            OfficeText.indexOf(doc, taxation, small ? regular : section19) >= 0,
            f + " ohne die andere Besteuerung");
      }
    }
  }

  @Test
  void importedDocumentsAreMentionedOnlyWhenThereAreSome() throws Exception {
    Pattern imported = ProcedureText.label("übernommene\\s+belege");
    Pattern one = ProcedureText.p(":[^0-9]*(?<!\\d)1(?!\\d)");
    for (String format : FORMATS) {
      List<String> doc = paragraphs(format);
      assertTrue(
          OfficeText.indexOf(doc, imported) < 0,
          format + ": ohne Übernahme kein Feld übernommene Belege, auch nicht mit 0");
    }
    int document = issuedDocument();
    TestWiring.historyRepository()
        .log(document, DocumentHistoryRepository.ACTION_IMPORTED, "Aus Firmen-Export übernommen");
    for (String format : FORMATS) {
      List<String> doc = paragraphs(format);
      assertTrue(OfficeText.indexOf(doc, imported, one) >= 0, format + ": IMPORTED-Hinweis");
    }
  }

  @Test
  void partTwoStaysPlaceholdersToComplete() throws Exception {
    for (String format : FORMATS) {
      ProcedureText.assertPartTwo(paragraphs(format), format);
    }
  }

  @Test
  void noSecretInAnyPartOfEitherFormat() throws Exception {
    ProcedureFixture.mailAccount();
    for (String format : FORMATS) {
      byte[] document = download(http, format);
      OfficeText.paragraphs(format, document);
      OfficeText.assertNoSecrets(
          ProcedureFixture.secrets(),
          OfficeText.deepEntries(document, 3, format),
          "Verfahrensdokumentation." + format);
    }
  }

  private int issuedDocument() {
    InvoiceController invoices = TestWiring.invoiceController();
    int customer =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null, "Max", "Kunde", "1", "Ort", "Weg", 1, "", "max@kunde.de", "", "", ""))
            .getId();
    InvoiceItemDto item =
        TestFixtures.line("Beratung", new BigDecimal("1"), new BigDecimal("100"))
            .unit("Std")
            .taxRate(new BigDecimal("19"))
            .build();
    LocalDate date = LocalDate.of(2026, 3, 1);
    int id =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(customer)
                    .invoiceDate(date)
                    .dueDate(date.plusDays(14))
                    .workStartDate(date)
                    .items(List.of(item))
                    .build())
            .id();
    return invoices.updateInvoiceStatus(id, new StatusChangeRequest(2, null, null)).getBody().id();
  }
}
