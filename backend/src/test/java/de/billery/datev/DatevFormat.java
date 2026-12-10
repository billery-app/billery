package de.billery.datev;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The field rules of DATEV's format description ({@code Format_Buchungsstapel.xml}, format version
 * 13, and the EXTF header description) that the export uses, to check written files against DATEV's
 * own patterns rather than against our expectations.
 */
public final class DatevFormat {

  /** Header fields (1-based) and DATEV's pattern for them. */
  static final Map<Integer, Pattern> HEADER =
      Map.ofEntries(
          Map.entry(1, Pattern.compile("^\"EXTF\"$")),
          Map.entry(2, Pattern.compile("^700$")),
          Map.entry(3, Pattern.compile("^21$")),
          Map.entry(4, Pattern.compile("^\"Buchungsstapel\"$")),
          Map.entry(5, Pattern.compile("^13$")),
          Map.entry(6, Pattern.compile("^\\d{17}$")),
          Map.entry(11, Pattern.compile("^\\d{4,7}$")),
          Map.entry(12, Pattern.compile("^\\d{1,5}$")),
          Map.entry(13, Pattern.compile("^\\d{8}$")),
          Map.entry(14, Pattern.compile("^[4-8]$")),
          Map.entry(15, Pattern.compile("^\\d{8}$")),
          Map.entry(16, Pattern.compile("^\\d{8}$")),
          Map.entry(17, Pattern.compile("^\".{0,30}\"$")),
          Map.entry(18, Pattern.compile("^\"[a-zA-Z]{0,2}\"$")),
          Map.entry(19, Pattern.compile("^[12]$")),
          Map.entry(21, Pattern.compile("^[01]$")),
          Map.entry(22, Pattern.compile("^\"[A-Z]{3}\"$")),
          Map.entry(27, Pattern.compile("^\"(03|04)\"$")),
          Map.entry(31, Pattern.compile("^\".{0,16}\"$")));

  /** Booking fields (1-based) the export fills, with DATEV's pattern. */
  static final Map<Integer, Pattern> ROW =
      Map.of(
          1, Pattern.compile("^\\d{1,10},\\d{2}$"),
          2, Pattern.compile("^\"[SH]\"$"),
          7, Pattern.compile("^\\d{1,9}$"),
          8, Pattern.compile("^\\d{1,9}$"),
          10, Pattern.compile("^(0[1-9]|[12]\\d|3[01])(0[1-9]|1[0-2])$"),
          11, Pattern.compile("^\"[\\w$&%*+\\-/]{0,36}\"$"),
          14, Pattern.compile("^\".{0,60}\"$"),
          114, Pattern.compile("^[01]$"),
          118, Pattern.compile("^(\"[01]\")?$"));

  private DatevFormat() {}

  /** Splits a line at semicolons outside quotes (quotes are kept). */
  static List<String> fields(String line) {
    List<String> fields = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean quoted = false;
    for (char c : line.toCharArray()) {
      if (c == '"') {
        quoted = !quoted;
      }
      if (c == ';' && !quoted) {
        fields.add(field.toString());
        field.setLength(0);
      } else {
        field.append(c);
      }
    }
    fields.add(field.toString());
    return fields;
  }

  /** Asserts the header line: 31 fields, each used one matching DATEV's pattern. */
  public static List<String> assertHeader(String line) {
    List<String> fields = fields(line);
    assertEquals(31, fields.size(), line);
    HEADER.forEach(
        (n, p) -> assertTrue(p.matcher(fields.get(n - 1)).matches(), "header " + n + ": " + line));
    return fields;
  }

  /** Asserts a booking line: 125 fields, the required ones set, each matching its pattern. */
  public static List<String> assertRow(String line) {
    List<String> fields = fields(line);
    assertEquals(DatevBatchWriter.FIELDS, fields.size(), line);
    ROW.forEach(
        (n, p) -> assertTrue(p.matcher(fields.get(n - 1)).matches(), "field " + n + ": " + line));
    assertTrue(!"0,00".equals(fields.get(0)), "Umsatz 0,00: " + line);
    return fields;
  }
}
