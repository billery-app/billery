package de.billery.api.controller;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.DatevSettingsDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.PaymentRequest;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.BadRequestException;
import de.billery.audit.NoAuditTrail;
import de.billery.datev.DatevBatchWriter;
import de.billery.datev.DatevExportService;
import de.billery.datev.DatevFormat;
import de.billery.datev.DatevSettingsService;
import de.billery.db.TestDatabase;
import de.billery.export.ExportLimitException;
import de.billery.tenant.NoManagerAccess;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

/**
 * {@code GET /api/export/datev} (#73): one booking per document and VAT group, in DATEV's format.
 */
@TestDatabase
class DatevExportTest {

  private static final LocalDate JAN_1 = LocalDate.now().withDayOfYear(1);
  private static final LocalDate DEC_31 = JAN_1.plusYears(1).minusDays(1);

  private InvoiceController invoices;
  private DatevController datev;
  private int customerId;

  @BeforeEach
  void freshData() throws Exception {
    TestFixtures.saveDefaultTemplate(1, "Default", TestFixtures.TOTALS_BLOCKS);
    TestWiring.ownerRepository().save(TestFixtures.owner());
    customerId =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null,
                    "Jörg",
                    "Müller",
                    "1",
                    "Köln",
                    "Weg",
                    1,
                    "",
                    "j@m.de",
                    "DE123456789",
                    "",
                    ""))
            .getId();
    invoices = TestWiring.invoiceController();
    DatevSettingsService settings =
        new DatevSettingsService(TestWiring.settingsRepository(), TestWiring.transactions());
    datev =
        new DatevController(
            settings,
            new DatevExportService(
                TestWiring.invoiceRepository(),
                TestWiring.invoiceItemRepository(),
                TestWiring.paymentRepository(),
                TestWiring.customerRepository(),
                settings,
                10_000),
            new NoManagerAccess(),
            new NoAuditTrail());
  }

  @Test
  void refusesUntilConsultantAndClientNumberAreSet() {
    assertCode("datev.settingsMissing", () -> datev.export(JAN_1, DEC_31));
  }

  @Test
  void booksEveryTaxCaseOnItsRevenueAccountAndCreditNotesAsReversal() {
    configure();
    int standard =
        issue(
            JAN_1, "STANDARD", null, line("Beratung", 2, "100", "19"), line("Buch", 1, "50", "7"));
    issue(JAN_1.plusDays(1), "REVERSE_CHARGE", null, line("Bau", 1, "1000", "19"));
    issue(JAN_1.plusDays(2), "TAX_EXEMPT", "§ 4 Nr. 21 UStG", line("Kurs", 1, "80", "19"));
    issue(JAN_1.minusDays(1), "STANDARD", null, line("Vorjahr", 1, "10", "19"));
    draft(JAN_1.plusDays(3), "STANDARD", null, line("Entwurf", 1, "10", "19"));
    String creditNote = invoices.cancelInvoice(standard).invoiceNumber();

    List<List<String>> rows = rows(datev.export(JAN_1, DEC_31));

    String debitor = String.valueOf(10_000 + customerId);
    assertEquals(
        List.of(
            List.of("53,50", "\"S\"", debitor, "8300", "\"\""),
            List.of("238,00", "\"S\"", debitor, "8400", "\"\""),
            List.of("1000,00", "\"S\"", debitor, "8337", "\"\""),
            List.of("80,00", "\"S\"", debitor, "8100", "\"\""),
            List.of("53,50", "\"S\"", debitor, "8300", "\"1\""),
            List.of("238,00", "\"S\"", debitor, "8400", "\"1\"")),
        rows.stream()
            .map(r -> List.of(r.get(0), r.get(1), r.get(6), r.get(7), r.get(117)))
            .toList());
    assertEquals("\"" + creditNote + "\"", rows.get(4).get(10));
    assertEquals("\"Jörg Müller\"", rows.get(0).get(13));
  }

  @Test
  void bookingPaymentsClearsTheInvoiceAndTheCustomersComeAsMasterData() {
    configure();
    int invoice = issue(JAN_1, "STANDARD", null, line("Beratung", 1, "100", "19"));
    String number = TestWiring.invoiceRepository().findById(invoice).getDocumentNumber();
    TestWiring.paymentController()
        .recordPayment(
            invoice,
            new PaymentRequest(JAN_1.plusDays(5), new BigDecimal("119.00"), "Bank", "", ""));
    int company =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null,
                    "Max",
                    "Bauer",
                    "80331",
                    "München",
                    "Weg",
                    3,
                    "089 1",
                    "m@b.de",
                    "123/456/78901",
                    "",
                    "",
                    "COMPANY",
                    "Bauer & Söhne GmbH"))
            .getId();
    int other =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(company)
                    .invoiceDate(JAN_1.plusDays(1))
                    .dueDate(JAN_1.plusDays(15))
                    .workStartDate(JAN_1)
                    .items(List.of(line("Bau", 1, "50", "19")))
                    .build())
            .id();
    invoices.updateInvoiceStatus(other, new StatusChangeRequest(2, null, null));

    ResponseEntity<byte[]> zip = datev.export(JAN_1, DEC_31);

    List<List<String>> payment = rows(zip).stream().filter(r -> "1200".equals(r.get(6))).toList();
    assertEquals(1, payment.size(), "one payment booking on the bank account");
    assertEquals(
        List.of(
            "119,00", "\"S\"", "1200", String.valueOf(10_000 + customerId), "\"" + number + "\""),
        List.of(
            payment.get(0).get(0),
            payment.get(0).get(1),
            payment.get(0).get(6),
            payment.get(0).get(7),
            payment.get(0).get(10)),
        "bank to the customer, by the invoice's number (DATEV clears the open item)");

    List<List<String>> master = masterRows(zip);
    assertEquals(2, master.size());
    List<String> person = master.get(0);
    assertEquals(String.valueOf(10_000 + customerId), person.get(0));
    assertEquals(
        List.of("\"Müller\"", "\"Jörg\"", "\"1\""),
        List.of(person.get(3), person.get(4), person.get(6)));
    assertEquals(List.of("\"DE\"", "\"123456789\""), List.of(person.get(8), person.get(9)));
    List<String> firm = master.get(1);
    assertEquals(
        List.of("\"Bauer & Söhne GmbH\"", "\"2\"", "\"Max Bauer\"", "\"123/456/78901\""),
        List.of(firm.get(1), firm.get(6), firm.get(101), firm.get(99)));
    assertEquals(
        List.of("\"Weg 3\"", "\"80331\"", "\"München\""),
        List.of(firm.get(15), firm.get(17), firm.get(18)));
  }

  @Test
  void aFiscalYearAcrossNewYearGetsOneBookingBatchPerCalendarYear() {
    datev.save(
        new DatevSettingsDto(29098, 55003, 3, 4, "SKR03", null, null, null, null, null, null));
    LocalDate start = LocalDate.of(2025, 3, 1);
    LocalDate end = LocalDate.of(2026, 2, 28);
    issue(LocalDate.of(2025, 4, 1), "STANDARD", null, line("Frühjahr", 1, "100", "19"));
    issue(LocalDate.of(2026, 1, 15), "STANDARD", null, line("Januar", 1, "200", "19"));

    ResponseEntity<byte[]> zip = datev.export(start, end);

    List<String> names = entries(zip);
    assertEquals(
        List.of(
            "EXTF_Buchungsstapel_2025-03-01_2025-12-31.csv",
            "EXTF_Buchungsstapel_2026-01-01_2026-02-28.csv",
            "EXTF_Debitoren_Kreditoren_2025-03-01_2026-02-28.csv"),
        names);
    for (String name : names.subList(0, 2)) {
      String[] lines = file(zip, name).split("\r\n");
      List<String> header = DatevFormat.assertHeader(lines[0]);
      assertEquals(
          header.get(14).substring(0, 4), header.get(15).substring(0, 4), "DatumVon / DatumBis");
      assertEquals("20250301", header.get(12), "fiscal year start");
      assertEquals(3, lines.length, name + ": one booking");
    }
  }

  @Test
  void aCalendarYearWithoutBookingsGetsNoFile() {
    datev.save(
        new DatevSettingsDto(29098, 55003, 3, 4, "SKR03", null, null, null, null, null, null));
    issue(LocalDate.of(2025, 4, 1), "STANDARD", null, line("Frühjahr", 1, "100", "19"));

    assertEquals(
        List.of(
            "EXTF_Buchungsstapel_2025-03-01_2025-12-31.csv",
            "EXTF_Debitoren_Kreditoren_2025-03-01_2026-02-28.csv"),
        entries(datev.export(LocalDate.of(2025, 3, 1), LocalDate.of(2026, 2, 28))));
  }

  /** The names of the files in the export ZIP. */
  private static List<String> entries(ResponseEntity<byte[]> response) {
    List<String> names = new ArrayList<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(response.getBody()))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        names.add(entry.getName());
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return names;
  }

  @Test
  void paymentsCountAgainstTheLimitBeforeTheyAreLoaded() {
    configure();
    int invoice = issue(JAN_1, "STANDARD", null, line("Beratung", 1, "100", "19"));
    TestWiring.paymentController()
        .recordPayment(
            invoice,
            new PaymentRequest(JAN_1.plusDays(1), new BigDecimal("50.00"), "Bank", "", ""));
    DatevExportService limited =
        new DatevExportService(
            TestWiring.invoiceRepository(),
            TestWiring.invoiceItemRepository(),
            TestWiring.paymentRepository(),
            TestWiring.customerRepository(),
            new DatevSettingsService(TestWiring.settingsRepository(), TestWiring.transactions()),
            1);

    ExportLimitException e =
        assertThrows(ExportLimitException.class, () -> limited.export(JAN_1, DEC_31));
    assertEquals(2, e.userMessage().params().get("count"), "one document and one payment");
  }

  @Test
  void refusesAPeriodBeyondOneFiscalYear() {
    configure();
    assertCode("datev.period", () -> datev.export(JAN_1.minusDays(1), JAN_1));
  }

  @Test
  void refusesADocumentNumberDatevWouldNotTake() {
    configure();
    int id = issue(JAN_1, "STANDARD", null, line("Beratung", 1, "100", "19"));
    TestWiring.jdbcClient()
        .sql("UPDATE invoice SET document_number = 'RE 2026.1' WHERE id = :id")
        .param("id", id)
        .update();
    assertCode("datev.documentNumber", () -> datev.export(JAN_1, DEC_31));
  }

  @Test
  void settingsRoundTrip() {
    DatevSettingsDto saved =
        datev.save(
            new DatevSettingsDto(
                29098, 55003, 7, 5, "SKR04", "44000", null, null, null, null, null));
    assertEquals(saved, datev.get());
    assertEquals(7, saved.fiscalYearStartMonth());
    assertEquals("44000", saved.revenueStandard19());
    assertEquals("4300", saved.revenueStandard7());
  }

  private void configure() {
    datev.save(
        new DatevSettingsDto(29098, 55003, 1, 4, "SKR03", null, null, null, null, null, null));
  }

  /** The booking lines, each checked against DATEV's patterns. */
  private static List<List<String>> rows(ResponseEntity<byte[]> response) {
    String[] lines = file(response, "EXTF_Buchungsstapel_").split("\r\n");
    DatevFormat.assertHeader(lines[0]);
    List<List<String>> rows = new ArrayList<>();
    for (String line : Arrays.copyOfRange(lines, 2, lines.length)) {
      rows.add(DatevFormat.assertRow(line));
    }
    return rows;
  }

  /** The master data lines, each checked against DATEV's field types and lengths. */
  private static List<List<String>> masterRows(ResponseEntity<byte[]> response) {
    String[] lines = file(response, "EXTF_Debitoren_Kreditoren_").split("\r\n");
    DatevFormat.assertMasterHeader(lines[0]);
    List<List<String>> rows = new ArrayList<>();
    for (String line : Arrays.copyOfRange(lines, 2, lines.length)) {
      rows.add(DatevFormat.assertMasterRow(line));
    }
    return rows;
  }

  /** One file of the export ZIP, decoded as DATEV reads it. */
  private static String file(ResponseEntity<byte[]> response, String prefix) {
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(response.getBody()))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        if (entry.getName().startsWith(prefix)) {
          return new String(zip.readAllBytes(), DatevBatchWriter.CHARSET);
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    throw new AssertionError("no " + prefix + " in the ZIP");
  }

  private static void assertCode(String code, org.junit.jupiter.api.function.Executable call) {
    BadRequestException e = assertThrows(BadRequestException.class, call);
    assertEquals(code, e.userMessage().code().code());
    assertTrue(!e.getMessage().isBlank());
  }

  private static InvoiceItemDto line(String name, double quantity, String price, String rate) {
    return TestFixtures.line(name, bd(quantity), new BigDecimal(price))
        .taxRate(new BigDecimal(rate))
        .build();
  }

  private int issue(LocalDate date, String treatment, String reason, InvoiceItemDto... items) {
    int id = draft(date, treatment, reason, items);
    return invoices.updateInvoiceStatus(id, new StatusChangeRequest(2, null, null)).getBody().id();
  }

  private int draft(LocalDate date, String treatment, String reason, InvoiceItemDto... items) {
    return invoices
        .createInvoice(
            TestFixtures.invoiceDto(customerId)
                .invoiceDate(date)
                .dueDate(date.plusDays(14))
                .workStartDate(date)
                .taxTreatment(treatment)
                .taxExemptionReason(reason)
                .items(List.of(items))
                .build())
        .id();
  }
}
