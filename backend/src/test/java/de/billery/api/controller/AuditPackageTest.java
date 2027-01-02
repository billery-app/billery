package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.PaymentRequest;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.audit.NoAuditTrail;
import de.billery.db.TestDatabase;
import de.billery.export.ExportLimitException;
import de.billery.export.GobdExportService;
import de.billery.export.OfficeText;
import de.billery.export.ProcedureFixture;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletResponse;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * #75: {@code GET /api/export/audit-package?from&to&documents&format} ("Unterlagen für die
 * Betriebsprüfung"): one ZIP with the GoBD export of the period ({@code GoBD-Export_….zip}), the
 * pre-filled Verfahrensdokumentation ({@code Verfahrensdokumentation.docx|.odt}, DOCX without
 * {@code format}) and the change log of the documents ({@code Änderungsprotokoll_….csv}). It
 * streams like the GoBD export: a size break-off leaves a ZIP without its end record.
 */
@TestDatabase
class AuditPackageTest {

  static final String PATH = "/api/export/audit-package";

  private MockMvc http;
  private String inside;
  private String outside;

  @BeforeEach
  void setUp() {
    System.setProperty("billery.app-version", "9.8.7");
    TestFixtures.saveDefaultTemplate(1, "Default", TestFixtures.TOTALS_BLOCKS);
    TestWiring.ownerRepository().save(ProcedureFixture.owner(false));
    http = ProcedureDocumentationTest.mvc(TestWiring.exportController());
    int customer =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null, "Max", "Kunde", "1", "Ort", "Weg", 1, "", "max@kunde.de", "", "", ""))
            .getId();
    int in = issue(customer, LocalDate.of(2026, 3, 1));
    TestWiring.paymentController()
        .recordPayment(
            in,
            new PaymentRequest(LocalDate.of(2026, 3, 10), new BigDecimal("10.00"), "Bar", "", ""));
    int out = issue(customer, LocalDate.of(2025, 12, 31));
    inside = TestWiring.invoiceRepository().findById(in).getDocumentNumber();
    outside = TestWiring.invoiceRepository().findById(out).getDocumentNumber();
  }

  @AfterEach
  void resetVersion() {
    System.clearProperty("billery.app-version");
  }

  private static int issue(int customer, LocalDate date) {
    InvoiceController invoices = TestWiring.invoiceController();
    InvoiceItemDto item =
        TestFixtures.line("Beratung", new BigDecimal("1"), new BigDecimal("100"))
            .unit("Std")
            .taxRate(new BigDecimal("19"))
            .build();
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

  /** The package of 2026; {@code format} null leaves the parameter out. */
  static byte[] auditPackage(MockMvc http, boolean documents, String format) throws Exception {
    var request =
        get(PATH)
            .param("from", "2026-01-01")
            .param("to", "2026-12-31")
            .param("documents", Boolean.toString(documents));
    if (format != null) {
      request = request.param("format", format);
    }
    MockHttpServletResponse response = http.perform(request).andReturn().getResponse();
    String label = format == null ? "ohne format" : format;
    assertEquals(200, response.getStatus(), "Status Paket " + label);
    assertTrue("application/zip".equals(response.getContentType()), "Content-Type Paket " + label);
    String disposition = String.valueOf(response.getHeader("Content-Disposition"));
    assertTrue(
        disposition.startsWith("attachment") && disposition.contains("2026-01-01_2026-12-31.zip\""),
        "Dateiname Paket " + label);
    return response.getContentAsByteArray();
  }

  /** The three parts of a package. */
  record Parts(byte[] gobd, String officeName, byte[] office, String logName, byte[] log) {}

  static Parts parts(byte[] zip, String format) {
    Map<String, byte[]> entries = OfficeText.entries(zip, "Paket");
    assertEquals(3, entries.size(), "Paket mit genau drei Teilen");
    byte[] gobd = null;
    byte[] office = null;
    byte[] log = null;
    String officeName = null;
    String logName = null;
    for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
      String name = entry.getKey();
      if (name.startsWith("GoBD-Export_2026-01-01_2026-12-31") && name.endsWith(".zip")) {
        gobd = entry.getValue();
      } else if (name.startsWith("Verfahrensdokumentation") && name.endsWith("." + format)) {
        office = entry.getValue();
        officeName = name;
      } else if (name.matches("(?iu)(?:ä|ae)nderungsprotokoll.*\\.csv")) {
        log = entry.getValue();
        logName = name;
      }
    }
    assertTrue(gobd != null, "GoBD-Export im Paket");
    assertTrue(office != null, "Verfahrensdokumentation." + format + " im Paket");
    assertTrue(log != null, "Änderungsprotokoll im Paket");
    return new Parts(gobd, officeName, office, logName, log);
  }

  @Test
  void bundlesTheGobdExportTheProcedureAndTheChangeLog() throws Exception {
    Parts parts = parts(auditPackage(http, false, "docx"), "docx");
    Map<String, byte[]> gobd = OfficeText.entries(parts.gobd(), "GoBD-Export");
    assertTrue(gobd.containsKey("index.xml"), "GDPdU-Index im GoBD-Export");
    String belege = new String(gobd.get("belege.csv"), StandardCharsets.UTF_8);
    assertTrue(belege.contains(inside), "Beleg des Zeitraums im GoBD-Export");
    assertFalse(belege.contains(outside), "Beleg außerhalb fehlt im GoBD-Export");
    assertFalse(
        gobd.keySet().stream().anyMatch(n -> n.endsWith(".pdf") || n.endsWith("_xrechnung.xml")),
        "documents=false: keine PDF und XRechnung im GoBD-Export");

    String log = new String(parts.log(), StandardCharsets.UTF_8);
    assertTrue(log.contains(inside), "Beleg des Zeitraums im Änderungsprotokoll");
    assertFalse(log.contains(outside), "Beleg außerhalb fehlt im Änderungsprotokoll");
    assertTrue(
        log.contains("PAYMENT_RECORDED") || log.matches("(?isu).*zahlung.*"),
        "Änderungsereignis (Zahlung) im Protokoll");
    assertTrue(
        log.lines().filter(l -> l.contains(inside)).count() >= 2,
        "Ausstellen und Zahlung des Belegs im Protokoll");
  }

  @Test
  void withDocumentsTheGobdExportCarriesPdfAndXrechnung() throws Exception {
    Parts parts = parts(auditPackage(http, true, "odt"), "odt");
    Map<String, byte[]> gobd = OfficeText.entries(parts.gobd(), "GoBD-Export");
    String base = "dokumente/" + inside.replaceAll("[^A-Za-z0-9._-]", "_");
    byte[] pdf = gobd.get(base + ".pdf");
    assertTrue(pdf != null, "PDF des Belegs im GoBD-Export");
    assertTrue(new String(pdf, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"), "PDF-Signatur");
    byte[] xml = gobd.get(base + "_xrechnung.xml");
    assertTrue(xml != null, "XRechnung des Belegs im GoBD-Export");
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    factory.setNamespaceAware(true);
    String text =
        factory
            .newDocumentBuilder()
            .parse(new ByteArrayInputStream(xml))
            .getDocumentElement()
            .getTextContent();
    assertTrue(text.contains(inside), "Belegnummer in der XRechnung");
    assertFalse(
        gobd.keySet().stream().anyMatch(n -> n.contains(outside)),
        "kein Belegdokument außerhalb des Zeitraums");
  }

  @Test
  void theProcedureInThePackageIsTheSingleDownload() throws Exception {
    for (String format : new String[] {null, "docx", "odt"}) {
      String expected = format == null ? "docx" : format;
      Parts parts = parts(auditPackage(http, false, format), expected);
      List<String> inPackage = OfficeText.paragraphs(expected, parts.office());
      List<String> single =
          OfficeText.paragraphs(expected, ProcedureDocumentationTest.download(http, format));
      OfficeText.assertSameParagraphs(
          single,
          inPackage,
          "Paket gegen Einzel-Download " + (format == null ? "ohne format" : format));
      OfficeText.assertNoSecrets(
          ProcedureFixture.secrets(), OfficeText.deepEntries(parts.office(), 3, expected), "Paket");
    }
  }

  @Test
  void anInvalidPeriodOrFormatIsRefused() throws Exception {
    assertEquals(
        400,
        http.perform(get(PATH).param("from", "2026-12-31").param("to", "2026-01-01"))
            .andReturn()
            .getResponse()
            .getStatus(),
        "umgekehrter Zeitraum");
    assertEquals(
        400,
        http.perform(
                get(PATH)
                    .param("from", "2026-01-01")
                    .param("to", "2026-12-31")
                    .param("documents", "true")
                    .param("format", "pdf"))
            .andReturn()
            .getResponse()
            .getStatus(),
        "unbekanntes Format");
  }

  @Test
  void aSizeBreakOffLeavesAZipWithoutItsEnd() throws Exception {
    GobdExportService gobd = TestWiring.gobdExportService();
    gobd.configureLimits(10_000, 5_000, 2_048L, 3_660, 2, 30);
    AtomicReference<ServletResponse> seen = new AtomicReference<>();
    Filter capture =
        (request, response, chain) -> {
          seen.set(response);
          chain.doFilter(request, response);
        };
    MockMvc limited =
        MockMvcBuilders.standaloneSetup(new ExportController(gobd, new NoAuditTrail()))
            .addFilters(capture)
            .build();
    Exception thrown =
        assertThrows(
            Exception.class,
            () ->
                limited.perform(
                    get(PATH)
                        .param("from", "2026-01-01")
                        .param("to", "2026-12-31")
                        .param("documents", "true")));
    boolean limit = false;
    for (Throwable t = thrown; t != null; t = t.getCause()) {
      limit |= t instanceof ExportLimitException;
    }
    assertTrue(limit, "Abbruch durch ExportLimitException");
    assertTrue(seen.get() != null, "Antwort erfasst");
    byte[] sent = ((MockHttpServletResponse) seen.get()).getContentAsByteArray();
    assertTrue(OfficeText.contains(sent, new byte[] {'P', 'K', 3, 4}), "ZIP begonnen");
    assertFalse(OfficeText.endsWithEndRecord(sent), "kein Ende des Verzeichnisses (PK 5 6)");
  }
}
