package de.billery.document;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The service period in the text of a line (#71): the drafts of a recurring plan replace {@code
 * {{leistungszeitraum}}} in their line names and descriptions with the period they bill, written as
 * the PDF writes it ({@code 01.01.2027 – 31.01.2027}). Spaces inside the braces are ignored, as in
 * the template variables. Only the drafts are changed; the plan's source keeps the placeholder.
 */
public final class ServicePeriod {

  /** {@code {{leistungszeitraum}}}, with or without spaces inside the braces. */
  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*leistungszeitraum\\s*}}");

  private static final DateTimeFormatter GERMAN = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private ServicePeriod() {}

  /**
   * @param start the first day
   * @param end the last day
   * @return {@code TT.MM.JJJJ – TT.MM.JJJJ}
   */
  public static String format(LocalDate start, LocalDate end) {
    if (start == null || end == null) {
      return null;
    }
    return GERMAN.format(start) + " – " + GERMAN.format(end);
  }

  /**
   * @param text a line's name or description
   * @param period the formatted period
   * @return the text with every placeholder replaced
   */
  public static String fill(String text, String period) {
    if (text == null || period == null || !text.contains("{{")) {
      return text;
    }
    return PLACEHOLDER.matcher(text).replaceAll(Matcher.quoteReplacement(period));
  }
}
