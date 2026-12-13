package de.billery.export;

import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * How the tables of the GoBD export are written ({@link GobdExportService}): semicolon-separated
 * records ending in CRLF, every value quoted with quotes doubled, amounts with two decimals and a
 * decimal comma, dates as {@code DD.MM.YYYY}. {@code index.xml} ({@link GobdIndex}) describes the
 * same format to the audit software, so the two change together.
 */
final class GobdCsv {

  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final String SEP = ";";
  private static final String EOL = "\r\n";

  private GobdCsv() {}

  /**
   * Writes one record.
   *
   * @param out the table
   * @param values the values; null is written as an empty value
   * @throws IOException if the table cannot be written
   */
  static void row(Writer out, String... values) throws IOException {
    for (int i = 0; i < values.length; i++) {
      if (i > 0) {
        out.write(SEP);
      }
      String value = values[i] == null ? "" : values[i];
      out.write('"');
      out.write(value.replace("\"", "\"\""));
      out.write('"');
    }
    out.write(EOL);
  }

  /**
   * @param value an amount
   * @return it with two decimals and a decimal comma
   */
  static String decimal(BigDecimal value) {
    return value.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
  }

  /**
   * @param quantity a line's quantity (up to four decimals)
   * @return German notation without rounding and without trailing zeros, e.g. {@code 1,125}
   */
  static String quantity(BigDecimal quantity) {
    return quantity.stripTrailingZeros().toPlainString().replace('.', ',');
  }

  /**
   * @param iso an ISO date, or null / empty
   * @return {@code DD.MM.YYYY}, or empty
   */
  static String date(String iso) {
    return iso == null || iso.isEmpty() ? "" : LocalDate.parse(iso).format(GERMAN_DATE);
  }
}
