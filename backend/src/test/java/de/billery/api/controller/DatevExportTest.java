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
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.BadRequestException;
import de.billery.audit.NoAuditTrail;
import de.billery.datev.DatevBatchWriter;
import de.billery.datev.DatevExportService;
import de.billery.datev.DatevFormat;
import de.billery.datev.DatevSettingsService;
import de.billery.db.TestDatabase;
import de.billery.tenant.NoManagerAccess;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
            List.of("53,50", "\"S\"", debitor, "8300", ""),
            List.of("238,00", "\"S\"", debitor, "8400", ""),
            List.of("1000,00", "\"S\"", debitor, "8337", ""),
            List.of("80,00", "\"S\"", debitor, "8100", ""),
            List.of("53,50", "\"S\"", debitor, "8300", "\"1\""),
            List.of("238,00", "\"S\"", debitor, "8400", "\"1\"")),
        rows.stream()
            .map(r -> List.of(r.get(0), r.get(1), r.get(6), r.get(7), r.get(117)))
            .toList());
    assertEquals("\"" + creditNote + "\"", rows.get(4).get(10));
    assertEquals("\"Jörg Müller\"", rows.get(0).get(13));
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
            new DatevSettingsDto(29098, 55003, 7, 5, "SKR04", "44000", null, null, null, null));
    assertEquals(saved, datev.get());
    assertEquals(7, saved.fiscalYearStartMonth());
    assertEquals("44000", saved.revenueStandard19());
    assertEquals("4300", saved.revenueStandard7());
  }

  private void configure() {
    datev.save(new DatevSettingsDto(29098, 55003, 1, 4, "SKR03", null, null, null, null, null));
  }

  /** The booking lines, each checked against DATEV's patterns. */
  private static List<List<String>> rows(ResponseEntity<byte[]> response) {
    String[] lines = new String(response.getBody(), DatevBatchWriter.CHARSET).split("\r\n");
    DatevFormat.assertHeader(lines[0]);
    List<List<String>> rows = new ArrayList<>();
    for (String line : Arrays.copyOfRange(lines, 2, lines.length)) {
      rows.add(DatevFormat.assertRow(line));
    }
    return rows;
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
