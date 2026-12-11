package de.billery.datev;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.api.dto.DatevSettingsDto;
import de.billery.api.error.BadRequestException;
import de.billery.tax.TaxTreatment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The EXTF file ({@link DatevBatchWriter}) and the settings checks ({@link DatevSettingsService}).
 */
class DatevBatchWriterTest {

  private static final DatevSettingsDto SETTINGS =
      DatevSettingsService.check(
          new DatevSettingsDto(29098, 55003, 1, 4, "SKR04", null, null, null, null, null, null));

  @Test
  void writesHeaderColumnLineAndBookingsInWindows1252WithCrlf() {
    byte[] file =
        DatevBatchWriter.write(
            SETTINGS,
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 3, 31),
            LocalDateTime.of(2026, 4, 2, 9, 30, 15, 123_000_000),
            List.of(
                new DatevBatchWriter.Booking(
                    new BigDecimal("1190.00"),
                    true,
                    10_042,
                    4400,
                    LocalDate.of(2026, 3, 5),
                    "RE-2026/001",
                    "Müller \"Bau\" GmbH; Köln\r\nNord",
                    false),
                new DatevBatchWriter.Booking(
                    new BigDecimal("50"),
                    false,
                    10_042,
                    4400,
                    LocalDate.of(2026, 3, 6),
                    "ST-1",
                    "Kunde ✓",
                    true)));
    String text = new String(file, DatevBatchWriter.CHARSET);
    assertEquals(0xFC, file[text.indexOf('ü')] & 0xFF, "ü is one Windows-1252 byte");
    String[] lines = text.split("\r\n", -1);
    assertEquals(5, lines.length, text);
    assertEquals("", lines[4], "the file ends with CRLF");

    List<String> header = DatevFormat.assertHeader(lines[0]);
    assertEquals("20260402093015123", header.get(5));
    assertEquals(List.of("29098", "55003", "20260101", "4"), header.subList(10, 14));
    assertEquals(List.of("20260101", "20260331"), header.subList(14, 16));
    assertEquals("0", header.get(20), "not festgeschrieben");
    assertEquals("\"04\"", header.get(26));

    List<String> columns = DatevFormat.fields(lines[1]);
    assertEquals(DatevBatchWriter.FIELDS, columns.size());
    assertEquals(
        "Umsatz (ohne Soll/Haben-Kz)", columns.get(0), "labels unquoted, as in DATEV's samples");
    assertEquals("Generalumkehr (GU)", columns.get(117));

    List<String> first = DatevFormat.assertRow(lines[2]);
    assertEquals(
        List.of("1190,00", "\"S\"", "10042", "4400", "0503", "\"RE-2026/001\""),
        List.of(
            first.get(0), first.get(1), first.get(6), first.get(7), first.get(9), first.get(10)));
    assertEquals("\"Müller \"\"Bau\"\" GmbH; Köln Nord\"", first.get(13));
    assertEquals("\"\"", first.get(117), "an empty text field is quoted");

    List<String> second = DatevFormat.assertRow(lines[3]);
    assertEquals("50,00", second.get(0));
    assertEquals("\"H\"", second.get(1));
    assertEquals("\"Kunde ?\"", second.get(13), "a character outside Windows-1252");
    assertEquals("\"1\"", second.get(117), "Generalumkehr");
  }

  @Test
  void cutsTheBookingTextToSixtyCharacters() {
    List<String> row =
        DatevBatchWriter.row(
            new DatevBatchWriter.Booking(
                BigDecimal.ONE,
                true,
                10_001,
                8400,
                LocalDate.of(2026, 1, 2),
                "1",
                "x".repeat(80),
                false));
    assertEquals('"' + "x".repeat(60) + '"', row.get(13));
  }

  @Test
  void settingsDefaultToTheSuggestionsOfTheChart() {
    assertEquals(
        List.of("4400", "4300", "4337", "4100", "4184", "1800"),
        List.of(
            SETTINGS.revenueStandard19(),
            SETTINGS.revenueStandard7(),
            SETTINGS.revenueReverseCharge(),
            SETTINGS.revenueTaxExempt(),
            SETTINGS.revenueSmallBusiness(),
            SETTINGS.bankAccount()));
    DatevSettingsDto skr03 =
        DatevSettingsService.check(
            new DatevSettingsDto(
                null, null, null, null, null, " 8401 ", "", null, null, null, null));
    assertEquals("SKR03", skr03.chartOfAccounts());
    assertEquals("8401", skr03.revenueStandard19());
    assertEquals("8300", skr03.revenueStandard7());
  }

  @Test
  void settingsOutsideDatevsRangesAreRefused() {
    assertRefused(
        new DatevSettingsDto(1000, 1, 1, 4, "SKR03", null, null, null, null, null, null),
        "datev.consultantNumber");
    assertRefused(
        new DatevSettingsDto(10_000_000, 1, 1, 4, "SKR03", null, null, null, null, null, null),
        "datev.consultantNumber");
    assertRefused(
        new DatevSettingsDto(1001, 0, 1, 4, "SKR03", null, null, null, null, null, null),
        "datev.clientNumber");
    assertRefused(
        new DatevSettingsDto(1001, 100_000, 1, 4, "SKR03", null, null, null, null, null, null),
        "datev.clientNumber");
    assertRefused(
        new DatevSettingsDto(1001, 1, 13, 4, "SKR03", null, null, null, null, null, null),
        "datev.fiscalYear");
    assertRefused(
        new DatevSettingsDto(1001, 1, 1, 9, "SKR03", null, null, null, null, null, null),
        "datev.accountLength");
    assertRefused(
        new DatevSettingsDto(1001, 1, 1, 4, "SKR49", null, null, null, null, null, null),
        "datev.chart");
    assertRefused(
        new DatevSettingsDto(1001, 1, 1, 4, "SKR03", "84000", null, null, null, null, null),
        "datev.account");
    assertRefused(
        new DatevSettingsDto(1001, 1, 1, 4, "SKR03", null, "84a", null, null, null, null),
        "datev.account");
    assertRefused(
        new DatevSettingsDto(1001, 1, 1, 4, "SKR03", null, null, "0000", null, null, null),
        "datev.account");
  }

  @Test
  void theFiscalYearStartsInTheConfiguredMonthBeforeTheDate() {
    assertEquals(
        LocalDate.of(2026, 1, 1),
        DatevExportService.fiscalYearStart(LocalDate.of(2026, 12, 31), 1));
    assertEquals(
        LocalDate.of(2025, 7, 1), DatevExportService.fiscalYearStart(LocalDate.of(2026, 6, 30), 7));
    assertEquals(
        LocalDate.of(2026, 7, 1), DatevExportService.fiscalYearStart(LocalDate.of(2026, 7, 1), 7));
  }

  @Test
  void everyTaxCaseHasItsRevenueAccountAndAnUnknownRateIsRefused() {
    assertEquals("4184", account(TaxTreatment.SMALL_BUSINESS, "0"));
    assertEquals("4337", account(TaxTreatment.REVERSE_CHARGE, "0"));
    assertEquals("4100", account(TaxTreatment.TAX_EXEMPT, "0"));
    assertEquals("4400", account(TaxTreatment.STANDARD, "19.00"));
    assertEquals("4300", account(TaxTreatment.STANDARD, "7"));
    BadRequestException e =
        assertThrows(BadRequestException.class, () -> account(TaxTreatment.STANDARD, "16"));
    assertEquals("datev.taxRate", e.userMessage().code().code());
  }

  private static String account(TaxTreatment treatment, String rate) {
    return DatevBookings.revenueAccount(SETTINGS, treatment, new BigDecimal(rate), "RE-1");
  }

  private static void assertRefused(DatevSettingsDto dto, String code) {
    BadRequestException e =
        assertThrows(BadRequestException.class, () -> DatevSettingsService.check(dto));
    assertEquals(code, e.userMessage().code().code());
  }
}
