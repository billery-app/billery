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
          118, Pattern.compile("^\"[01]?\"$"));

  private DatevFormat() {}

  /** Splits a line at semicolons outside quotes (quotes are kept). */
  public static List<String> fields(String line) {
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
    assertEmptyTextQuoted(DatevBatchWriter.KIND, fields, line);
    return fields;
  }

  /** Header fields of master data "Debitoren/Kreditoren" (as in DATEV's sample file). */
  static final Map<Integer, Pattern> MASTER_HEADER =
      Map.ofEntries(
          Map.entry(1, Pattern.compile("^\"EXTF\"$")),
          Map.entry(2, Pattern.compile("^700$")),
          Map.entry(3, Pattern.compile("^16$")),
          Map.entry(4, Pattern.compile("^\"Debitoren/Kreditoren\"$")),
          Map.entry(5, Pattern.compile("^5$")),
          Map.entry(6, Pattern.compile("^\\d{17}$")),
          Map.entry(11, Pattern.compile("^\\d{4,7}$")),
          Map.entry(12, Pattern.compile("^\\d{1,5}$")),
          Map.entry(13, Pattern.compile("^\\d{8}$")),
          Map.entry(14, Pattern.compile("^[4-8]$")),
          Map.entry(15, Pattern.compile("^$")),
          Map.entry(16, Pattern.compile("^$")),
          Map.entry(27, Pattern.compile("^\"(03|04)\"$")));

  /**
   * Master data fields (1-based) the export fills: DATEV's type and length (Konto: 9 digits; text:
   * at most the given characters).
   */
  static final Map<Integer, Pattern> MASTER_ROW =
      Map.ofEntries(
          Map.entry(1, Pattern.compile("^\\d{1,9}$")),
          Map.entry(2, text(50)),
          Map.entry(4, text(30)),
          Map.entry(5, text(30)),
          Map.entry(7, Pattern.compile("^\"[12]\"$")),
          Map.entry(9, Pattern.compile("^(\"[A-Z]{0,2}\")?$")),
          Map.entry(10, text(13)),
          Map.entry(15, Pattern.compile("^\"STR\"$")),
          Map.entry(16, text(36)),
          Map.entry(18, text(10)),
          Map.entry(19, text(30)),
          Map.entry(26, Pattern.compile("^1$")),
          Map.entry(29, text(60)),
          Map.entry(33, text(60)),
          Map.entry(100, text(20)),
          Map.entry(102, text(40)));

  /** An empty field or a quoted text of at most {@code length} characters (quotes doubled). */
  private static Pattern text(int length) {
    return Pattern.compile("^(\"(?:[^\"]|\"\"){0," + length + "}\")?$");
  }

  /** Asserts the master data header: 31 fields, each used one matching DATEV's sample. */
  public static List<String> assertMasterHeader(String line) {
    List<String> fields = fields(line);
    assertEquals(31, fields.size(), line);
    MASTER_HEADER.forEach(
        (n, p) -> assertTrue(p.matcher(fields.get(n - 1)).matches(), "header " + n + ": " + line));
    return fields;
  }

  /** Asserts a master data line: 254 fields, each filled one within DATEV's type and length. */
  public static List<String> assertMasterRow(String line) {
    List<String> fields = fields(line);
    assertEquals(DatevMasterDataWriter.FIELDS, fields.size(), line);
    MASTER_ROW.forEach(
        (n, p) -> assertTrue(p.matcher(fields.get(n - 1)).matches(), "field " + n + ": " + line));
    assertEmptyTextQuoted(DatevMasterDataWriter.KIND, fields, line);
    return fields;
  }

  /** A text field is never bare empty: DATEV's checker warns (110) unless it is {@code ""}. */
  private static void assertEmptyTextQuoted(ExtfFile.Kind kind, List<String> fields, String line) {
    for (int i = 0; i < fields.size(); i++) {
      if (kind.text().get(i)) {
        assertTrue(fields.get(i).startsWith("\""), "text field " + (i + 1) + " unquoted: " + line);
      } else {
        assertTrue(
            !fields.get(i).startsWith("\""), "non-text field " + (i + 1) + " quoted: " + line);
      }
    }
  }
}
