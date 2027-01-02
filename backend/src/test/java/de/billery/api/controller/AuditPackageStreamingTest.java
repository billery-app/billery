package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.ApiExceptionHandler;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.PaymentRequest;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.audit.NoAuditTrail;
import de.billery.data.Invoice;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentPdfService;
import de.billery.export.GobdExportService;
import de.billery.export.OfficeText;
import de.billery.export.ProcedureFixture;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * #75: the audit package ({@code GET /api/export/audit-package}) keeps the streaming rules of the
 * GoBD export: it leaves the server document by document instead of being collected, and its GoBD
 * part and its change log come from one snapshot of the data.
 */
@TestDatabase
class AuditPackageStreamingTest {

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final long BIG = 2L * 1024 * 1024 * 1024;
  private static final int PDF_BYTES = 2 * 1024 * 1024;

  /** What may still sit between the export and the client: sender queue, deflaters, buffers. */
  private static final int BUFFER = 1024 * 1024;

  private int customer;

  @BeforeEach
  void setUp() {
    System.setProperty("billery.app-version", "9.8.7");
    TestFixtures.saveDefaultTemplate(1, "Default", TestFixtures.TOTALS_BLOCKS);
    TestWiring.ownerRepository().save(ProcedureFixture.owner(false));
    customer =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null, "Max", "Kunde", "1", "Ort", "Weg", 1, "", "max@kunde.de", "", "", ""))
            .getId();
  }

  @AfterEach
  void resetVersion() {
    System.clearProperty("billery.app-version");
  }

  private int issue(LocalDate date) {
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

  /** A GoBD export whose PDFs are the given stand-in (as {@code GobdExportTest#serviceWith}). */
  private static GobdExportService serviceWith(DocumentPdfService pdfs) {
    GobdExportService service =
        new GobdExportService(
            TestWiring.invoiceRepository(),
            TestWiring.invoiceItemRepository(),
            TestWiring.paymentRepository(),
            TestWiring.historyRepository(),
            TestWiring.customerRepository(),
            TestWiring.eInvoiceService(),
            pdfs,
            TestWiring.exportRuns());
    service.configureLimits(10_000, 10_000, BIG, 3_660, 1, 30);
    return service;
  }

  private static MockMvc mvc(GobdExportService service, Filter... filters) {
    return MockMvcBuilders.standaloneSetup(new ExportController(service, new NoAuditTrail()))
        .setControllerAdvice(new ApiExceptionHandler())
        .addFilters(filters)
        .build();
  }

  private static long lines(byte[] csv) {
    return new String(csv, StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank()).count();
  }

  @Test
  void thePackageLeavesTheServerDocumentByDocument() throws Exception {
    int count = 5;
    for (int i = 1; i <= count; i++) {
      issue(LocalDate.of(2026, 3, i));
    }
    AtomicReference<ServletResponse> seen = new AtomicReference<>();
    Filter capture =
        (request, response, chain) -> {
          seen.set(response);
          chain.doFilter(request, response);
        };
    List<Long> sentWhenRendering = Collections.synchronizedList(new ArrayList<>());
    DocumentPdfService bigPdfs =
        new DocumentPdfService(TestWiring.pdfGenerator(), TestWiring.eInvoiceService()) {
          @Override
          public byte[] pdf(Invoice invoice) {
            ServletResponse response = seen.get();
            sentWhenRendering.add(
                response == null
                    ? -1L
                    : (long) ((MockHttpServletResponse) response).getContentAsByteArray().length);
            byte[] pdf = new byte[PDF_BYTES];
            RANDOM.nextBytes(pdf); // does not compress
            return pdf;
          }
        };

    byte[] zip = AuditPackageTest.auditPackage(mvc(serviceWith(bigPdfs), capture), true, "docx");

    assertEquals(count, sentWhenRendering.size(), "ein PDF je Beleg gerendert");
    for (int k = 1; k < count; k++) {
      assertTrue(
          sentWhenRendering.get(k) >= (long) k * PDF_BYTES - BUFFER,
          "die PDFs vor Beleg " + k + " sind schon beim Client: " + sentWhenRendering);
    }
    assertTrue(zip.length >= (long) count * PDF_BYTES, "alle PDFs im Paket");
  }

  @Test
  void theGobdPartAndTheChangeLogShareOneSnapshot() throws Exception {
    int paid = issue(LocalDate.of(2026, 3, 1));
    String number = TestWiring.invoiceRepository().findById(paid).getDocumentNumber();
    AtomicBoolean first = new AtomicBoolean(true);
    AtomicBoolean booked = new AtomicBoolean(false);
    AtomicReference<Throwable> failure = new AtomicReference<>();
    DocumentPdfService payingPdfs =
        new DocumentPdfService(TestWiring.pdfGenerator(), TestWiring.eInvoiceService()) {
          @Override
          public byte[] pdf(Invoice invoice) {
            if (first.getAndSet(false)) {
              // someone else records a payment while the export runs (another thread, so it does
              // not join the export's transaction)
              Thread other =
                  new Thread(
                      () -> {
                        try {
                          TestWiring.paymentController()
                              .recordPayment(
                                  paid,
                                  new PaymentRequest(
                                      LocalDate.of(2026, 3, 10),
                                      new BigDecimal("50.00"),
                                      "Bar",
                                      "",
                                      ""));
                          booked.set(true);
                        } catch (RuntimeException | Error e) {
                          failure.set(e);
                        }
                      });
              other.start();
              try {
                other.join(TimeUnit.SECONDS.toMillis(30));
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            }
            return "%PDF-1.4\n%%EOF".getBytes(StandardCharsets.US_ASCII);
          }
        };
    MockMvc http = mvc(serviceWith(payingPdfs));

    AuditPackageTest.Parts during =
        AuditPackageTest.parts(AuditPackageTest.auditPackage(http, true, "docx"), "docx");
    assertFalse(first.get(), "PDF des Belegs während des Exports gerendert");
    assertTrue(failure.get() == null, "Zahlung des anderen Threads ohne Fehler");
    assertTrue(booked.get(), "Zahlung während des Exports gebucht");

    AuditPackageTest.Parts later =
        AuditPackageTest.parts(AuditPackageTest.auditPackage(http, true, "docx"), "docx");

    Map<String, byte[]> gobdDuring = OfficeText.entries(during.gobd(), "GoBD-Export");
    Map<String, byte[]> gobdLater = OfficeText.entries(later.gobd(), "GoBD-Export");
    assertEquals(1, lines(gobdDuring.get("zahlungen.csv")), "GoBD-Teil: Zahlung nicht im Snapshot");
    assertEquals(2, lines(gobdLater.get("zahlungen.csv")), "GoBD-Teil: späterer Export hat sie");

    long logDuring =
        new String(during.log(), StandardCharsets.UTF_8)
            .lines()
            .filter(l -> l.contains(number))
            .count();
    long logLater =
        new String(later.log(), StandardCharsets.UTF_8)
            .lines()
            .filter(l -> l.contains(number))
            .count();
    assertTrue(logDuring >= 1, "Änderungsprotokoll: Beleg enthalten");
    assertTrue(
        logLater > logDuring,
        "Änderungsprotokoll: Zahlung nicht im Snapshot, aber im späteren Export");
  }
}
