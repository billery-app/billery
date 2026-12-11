package de.billery.datev;

import de.billery.api.dto.DatevSettingsDto;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

/**
 * Writes a DATEV "Buchungsstapel" (category 21, format version 13; #73): one line of 125 fields per
 * booking after the header and the column labels ({@link ExtfFile}). The field rules are those of
 * DATEV's {@code Format_Buchungsstapel.xml}; see {@code docs/reference/datev-export.md}.
 */
public final class DatevBatchWriter {

  /** Number of fields of a booking line (format version 13). */
  static final int FIELDS = 125;

  /** The charset DATEV reads EXTF files in. */
  public static final Charset CHARSET = ExtfFile.CHARSET;

  static final ExtfFile.Kind KIND =
      ExtfFile.Kind.fromResource(
          21, "Buchungsstapel", 13, "/datev/buchungsstapel-columns.txt", FIELDS);

  private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("ddMM");

  /**
   * One booking: {@code amount} from {@code account} (debit, "S") to {@code contraAccount}, or the
   * other way round ("H").
   *
   * @param amount the amount, positive
   * @param debit {@code true} for "S" ({@code account} is debited), {@code false} for "H"
   * @param account Konto (an invoice: the customer's personal account; a payment: the bank account)
   * @param contraAccount Gegenkonto (an invoice: the revenue account; a payment: the customer)
   * @param date the document or payment date
   * @param documentNumber Belegfeld 1, already checked; a payment carries its invoice's number so
   *     DATEV clears the open item
   * @param text Buchungstext, cut to 60 characters
   * @param reversal Generalumkehr (a credit note reverses the invoice's booking)
   */
  public record Booking(
      BigDecimal amount,
      boolean debit,
      long account,
      long contraAccount,
      LocalDate date,
      String documentNumber,
      String text,
      boolean reversal) {}

  private DatevBatchWriter() {}

  /**
   * The whole file.
   *
   * @param settings the checked settings with consultant and client number
   * @param fiscalYearStart first day of the fiscal year of the period
   * @param from first day of the period
   * @param to last day of the period
   * @param created the creation time (header field 6)
   * @param bookings the bookings, in this order
   * @return the file in {@link #CHARSET}
   */
  public static byte[] write(
      DatevSettingsDto settings,
      LocalDate fiscalYearStart,
      LocalDate from,
      LocalDate to,
      LocalDateTime created,
      List<Booking> bookings) {
    return ExtfFile.write(
        KIND,
        ExtfFile.header(KIND, settings, fiscalYearStart, from, to, created),
        bookings.stream().map(DatevBatchWriter::row).toList());
  }

  /** Booking line: 125 fields, the unused ones empty. */
  static List<String> row(Booking booking) {
    String[] fields = new String[FIELDS];
    Arrays.fill(fields, "");
    fields[0] = ExtfFile.amount(booking.amount());
    fields[1] = ExtfFile.text(booking.debit() ? "S" : "H");
    fields[6] = String.valueOf(booking.account());
    fields[7] = String.valueOf(booking.contraAccount());
    fields[9] = booking.date().format(DAY_MONTH);
    fields[10] = ExtfFile.text(booking.documentNumber());
    fields[13] = ExtfFile.text(booking.text(), 60);
    fields[113] = "0";
    if (booking.reversal()) {
      fields[117] = ExtfFile.text("1");
    }
    return List.of(fields);
  }
}
