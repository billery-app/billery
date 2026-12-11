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
import java.util.List;
import java.util.Objects;

/**
 * What every file in the DATEV format ("EXTF", header version 700) shares (#73): line 1 the header
 * with 31 fields, line 2 the column labels (unquoted, as in DATEV's sample files), then the data
 * lines. Semicolon separated, text fields in double quotes with inner quotes doubled (an empty text
 * field too), CRLF, Windows-1252 (DATEV's default; a character outside it becomes {@code ?}). The
 * field rules are DATEV's; see {@code docs/reference/datev-export.md}.
 */
final class ExtfFile {

  /** The charset DATEV reads EXTF files in by default. */
  static final Charset CHARSET = Charset.forName("windows-1252");

  private static final DateTimeFormatter CREATED = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
  private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

  private ExtfFile() {}

  /**
   * One kind of file: its header category, name and format version, and its column labels.
   *
   * @param category header field 3 (21 Buchungsstapel, 16 Debitoren/Kreditoren)
   * @param name header field 4
   * @param version header field 5
   * @param labels the column labels, in order
   * @param text whether a column is a text field (written in quotes, even when empty)
   */
  record Kind(int category, String name, int version, List<String> labels, List<Boolean> text) {

    /**
     * Reads the columns from a resource: one per line, the label, a tab and DATEV's field type;
     * lines starting with {@code #} are notes.
     */
    static Kind fromResource(int category, String name, int version, String resource, int fields) {
      try (InputStream in = ExtfFile.class.getResourceAsStream(resource);
          BufferedReader reader =
              new BufferedReader(
                  new InputStreamReader(
                      Objects.requireNonNull(in, resource), StandardCharsets.UTF_8))) {
        List<String[]> columns =
            reader
                .lines()
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .map(line -> line.split("\t", 2))
                .toList();
        if (columns.size() != fields) {
          throw new IllegalStateException(resource + " has " + columns.size() + " columns");
        }
        return new Kind(
            category,
            name,
            version,
            columns.stream().map(c -> c[0]).toList(),
            columns.stream().map(c -> c.length > 1 && "Text".equals(c[1])).toList());
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  /**
   * The whole file.
   *
   * @param kind the kind of file
   * @param header the header line ({@link #header})
   * @param rows the data lines, each with as many fields as {@code kind} has labels
   * @return the file in {@link #CHARSET}
   */
  static byte[] write(Kind kind, List<String> header, List<List<String>> rows) {
    StringBuilder out = new StringBuilder(256 * (rows.size() + 2));
    line(out, header);
    line(out, kind.labels());
    for (List<String> row : rows) {
      line(out, quoteEmptyText(kind, row));
    }
    return encode(out.toString());
  }

  /**
   * Header line (31 fields). A Buchungsstapel names its period and is not festgeschrieben; master
   * data leaves period, Buchungstyp and Festschreibung empty (as DATEV's own sample files do).
   *
   * @param kind the kind of file
   * @param settings consultant, client, account length, chart
   * @param fiscalYearStart first day of the fiscal year
   * @param from first day of the period, or null for master data
   * @param to last day of the period, or null for master data
   * @param created the creation time
   * @return the 31 fields
   */
  static List<String> header(
      Kind kind,
      DatevSettingsDto settings,
      LocalDate fiscalYearStart,
      LocalDate from,
      LocalDate to,
      LocalDateTime created) {
    boolean batch = from != null && to != null;
    return List.of(
        text("EXTF"),
        "700",
        String.valueOf(kind.category()),
        text(kind.name()),
        String.valueOf(kind.version()),
        created.format(CREATED),
        "",
        text("RE"),
        text(""),
        text(""),
        String.valueOf(settings.consultantNumber()),
        String.valueOf(settings.clientNumber()),
        fiscalYearStart.format(DAY),
        String.valueOf(settings.accountLength()),
        batch ? from.format(DAY) : "",
        batch ? to.format(DAY) : "",
        text(batch ? cut("Billery " + from.format(DAY) + "-" + to.format(DAY), 30) : ""),
        text(""),
        batch ? "1" : "",
        batch ? "0" : "",
        batch ? "0" : "",
        text(batch ? "EUR" : ""),
        "",
        text(""),
        "",
        "",
        text(settings.chartOfAccounts().substring(3)),
        "",
        "",
        text(""),
        text(batch ? "Billery" : ""));
  }

  /** An empty text field is {@code ""} (DATEV's checker warns about a bare empty one, code 110). */
  private static List<String> quoteEmptyText(Kind kind, List<String> row) {
    List<String> fields = new java.util.ArrayList<>(row);
    for (int i = 0; i < fields.size(); i++) {
      if (fields.get(i).isEmpty() && kind.text().get(i)) {
        fields.set(i, "\"\"");
      }
    }
    return fields;
  }

  /** Amount with a decimal comma and two places, without sign ({@code 1234,50}). */
  static String amount(BigDecimal value) {
    return value.abs().setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
  }

  /** A text field: in double quotes, inner quotes doubled, line breaks and tabs as spaces. */
  static String text(String value) {
    String clean = value == null ? "" : value.replaceAll("[\\r\\n\\t]+", " ").strip();
    return '"' + clean.replace("\"", "\"\"") + '"';
  }

  /** A text field cut to DATEV's length for it. */
  static String text(String value, int length) {
    return text(cut(value, length));
  }

  static String cut(String value, int length) {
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
}
