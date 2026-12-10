package de.billery.datev;

import de.billery.api.dto.DatevSettingsDto;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

/**
 * Writes a DATEV "Buchungsstapel" in the EXTF format, version 700, format version 13 (#73): line 1
 * the header (31 fields), line 2 the 125 column labels, then one line of 125 fields per booking.
 * Semicolon separated, text fields in double quotes (inner quotes doubled), CRLF, Windows-1252
 * (characters outside it become {@code ?}). The field rules are those of DATEV's {@code
 * Format_Buchungsstapel.xml}; see {@code docs/reference/datev-export.md}.
 */
public final class DatevBatchWriter {

  /** Number of fields of a booking line (format version 13). */
  static final int FIELDS = 125;

  /** The charset DATEV reads EXTF files in. */
  public static final Charset CHARSET = Charset.forName("windows-1252");

  private static final List<String> COLUMN_LABELS = columnLabels();
  private static final DateTimeFormatter CREATED = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
  private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
  private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("ddMM");

  /**
   * One booking: debit the customer's personal account, credit the revenue account.
   *
   * @param amount the gross amount, positive
   * @param debit {@code true} for "S" (the customer's account is debited), {@code false} for "H"
   * @param account the customer's personal account (Konto)
   * @param contraAccount the revenue account (Gegenkonto)
   * @param date the document date
   * @param documentNumber Belegfeld 1, already checked
   * @param text Buchungstext, cut to 60 characters
   * @param reversal Generalumkehr (a credit note reverses the invoice's booking)
   */
  public record Booking(
      BigDecimal amount,
      boolean debit,
      long account,
      String contraAccount,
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
    StringBuilder out = new StringBuilder(256 * (bookings.size() + 2));
    line(out, header(settings, fiscalYearStart, from, to, created));
    line(out, COLUMN_LABELS.stream().map(DatevBatchWriter::text).toList());
    for (Booking booking : bookings) {
      line(out, row(booking));
    }
    return encode(out.toString());
  }

  /** Header line (31 fields) of a Buchungsstapel. */
  static List<String> header(
      DatevSettingsDto settings,
      LocalDate fiscalYearStart,
      LocalDate from,
      LocalDate to,
      LocalDateTime created) {
    return List.of(
        text("EXTF"),
        "700",
        "21",
        text("Buchungsstapel"),
        "13",
        created.format(CREATED),
        "",
        text("RE"),
        text(""),
        text(""),
        String.valueOf(settings.consultantNumber()),
        String.valueOf(settings.clientNumber()),
        fiscalYearStart.format(DAY),
        String.valueOf(settings.accountLength()),
        from.format(DAY),
        to.format(DAY),
        text(cut("Billery " + from.format(DAY) + "-" + to.format(DAY), 30)),
        text(""),
        "1",
        "0",
        "0",
        text("EUR"),
        "",
        text(""),
        "",
        "",
        text(settings.chartOfAccounts().substring(3)),
        "",
        "",
        text(""),
        text("Billery"));
  }

  /** Booking line: 125 fields, the unused ones empty. */
  static List<String> row(Booking booking) {
    String[] fields = new String[FIELDS];
    Arrays.fill(fields, "");
    fields[0] = amount(booking.amount());
    fields[1] = text(booking.debit() ? "S" : "H");
    fields[6] = String.valueOf(booking.account());
    fields[7] = booking.contraAccount();
    fields[9] = booking.date().format(DAY_MONTH);
    fields[10] = text(booking.documentNumber());
    fields[13] = text(cut(booking.text(), 60));
    fields[113] = "0";
    if (booking.reversal()) {
      fields[117] = text("1");
    }
    return List.of(fields);
  }

  /** Amount with a decimal comma and two places, without sign ({@code 1234,50}). */
  static String amount(BigDecimal value) {
    return value.abs().setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
  }

  /** A text field: in double quotes, inner quotes doubled, line breaks as spaces. */
  static String text(String value) {
    String clean = value == null ? "" : value.replaceAll("[\\r\\n\\t]+", " ").strip();
    return '"' + clean.replace("\"", "\"\"") + '"';
  }

  private static String cut(String value, int length) {
    String clean = value == null ? "" : value.strip();
    return clean.length() <= length ? clean : clean.substring(0, length).strip();
  }

  private static void line(StringBuilder out, List<String> fields) {
    out.append(String.join(";", fields)).append("\r\n");
  }

  /** Windows-1252; a character it lacks becomes {@code ?} (DATEV would refuse the file). */
  private static byte[] encode(String content) {
    CharsetEncoder encoder = CHARSET.newEncoder();
    StringBuilder safe = new StringBuilder(content.length());
    content
        .codePoints()
        .forEach(
            cp -> {
              String ch = Character.toString(cp);
              safe.append(encoder.canEncode(ch) ? ch : "?");
            });
    return safe.toString().getBytes(CHARSET);
  }

  private static List<String> columnLabels() {
    try (InputStream in =
            DatevBatchWriter.class.getResourceAsStream("/datev/buchungsstapel-columns.txt");
        BufferedReader reader =
            new BufferedReader(
                new InputStreamReader(
                    java.util.Objects.requireNonNull(in, "buchungsstapel-columns.txt"),
                    StandardCharsets.UTF_8))) {
      List<String> labels =
          reader.lines().filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
      if (labels.size() != FIELDS) {
        throw new IllegalStateException("DATEV column list has " + labels.size() + " labels");
      }
      return List.copyOf(labels);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
