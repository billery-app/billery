package de.billery.pdf;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * How documents print dates and amounts, independent of the JVM locale: "06.12.2026" and "1.234,56
 * €". Shared by the PDF renderer and the dunning variables, so a letter and its mail text agree.
 */
public final class GermanFormat {

  private static final DateTimeFormatter GERMAN_DATE =
      DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN);

  private GermanFormat() {}

  /**
   * Formats an ISO date.
   *
   * @param iso the date as {@code yyyy-MM-dd}, or empty / {@code null}
   * @return the German date, empty for no date, or the input itself if it is no ISO date
   */
  public static String date(String iso) {
    if (iso == null || iso.isEmpty()) {
      return "";
    }
    try {
      return GERMAN_DATE.format(LocalDate.parse(iso));
    } catch (java.time.format.DateTimeParseException e) {
      return iso;
    }
  }

  /**
   * Formats a date.
   *
   * @param date the date, or {@code null}
   * @return the German date, or empty
   */
  public static String date(LocalDate date) {
    return date != null ? GERMAN_DATE.format(date) : "";
  }

  /**
   * Formats an amount in euro.
   *
   * @param amount the amount
   * @return e.g. "1.234,56 €"
   */
  public static String money(BigDecimal amount) {
    return String.format(Locale.GERMANY, "%,.2f", amount) + " €";
  }

  /**
   * Formats a service period ("Leistungszeitraum"); one missing end prints the other date alone.
   *
   * @param startIso the first day, ISO, or empty
   * @param endIso the last day, ISO, or empty
   * @return e.g. "01.01.2027 – 31.01.2027", one date, or empty
   */
  public static String period(String startIso, String endIso) {
    String start = date(startIso);
    String end = date(endIso);
    if (start.isEmpty() || end.isEmpty()) {
      return start + end;
    }
    return start + " – " + end;
  }
}
