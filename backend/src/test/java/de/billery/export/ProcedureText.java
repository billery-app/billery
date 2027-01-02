package de.billery.export;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What the pre-filled Verfahrensdokumentation of #75 must say, as checks on its paragraphs ({@link
 * OfficeText#docxParagraphs} / {@link OfficeText#odtParagraphs}).
 *
 * <p>Conventions the generated document follows:
 *
 * <ul>
 *   <li>A value filled in from Billery's settings stands in a paragraph {@code "<Bezeichnung>:
 *       <Wert>"} (e.g. {@code "Rechtsform: GmbH"}); a yes/no setting reads {@code ja} or {@code
 *       nein} after the colon.
 *   <li>What Billery cannot know is a clearly marked placeholder {@code [Bitte ergänzen: …]}
 *       ({@link #PLACEHOLDER}), also for an empty optional company field; nothing is made up.
 * </ul>
 *
 * Every pattern is {@code (?iu)} (German, case-insensitive with umlauts). No check reports a
 * paragraph; failures name the check and the format only.
 */
public final class ProcedureText {

  /** A placeholder the user completes. */
  public static final Pattern PLACEHOLDER = Pattern.compile("(?iu)\\[\\s*bitte\\s+ergänzen");

  /** (f) a stated place, not a period: "Aufbewahrungsdauer" alone is not enough. */
  static final Pattern STORAGE_PLACE =
      p(
          "aufbewahrungsort|ablageort|speicherort|aufbewahrt\\s+(?:in|auf|bei|im|unter)"
              + "|wo[^.!?]*aufbewahrt");

  /** (g) the explicit ban of direct database changes. */
  static final Pattern DATABASE_BAN =
      p(
          "direkte[^.!?]*änderungen[^.!?]*datenbank[^.!?]*"
              + "(?:nicht\\s+zulässig|unzulässig|verboten)");

  /** (h) regular GoBD exports: the regularity in the same paragraph. */
  static final Pattern REGULAR =
      p("regelmäßig|jährlich|monatlich|quartalsweise|turnusmäßig|in\\s+festen\\s+abständen");

  /** Teil 2 of the template: each entry must be one placeholder paragraph matching all patterns. */
  public static final Map<String, List<Pattern>> PART_TWO = partTwo();

  private ProcedureText() {}

  /**
   * A case-insensitive German pattern.
   *
   * @param regex the expression without flags
   * @return the pattern with {@code (?iu)}
   */
  public static Pattern p(String regex) {
    return Pattern.compile("(?iu)" + regex);
  }

  private static Map<String, List<Pattern>> partTwo() {
    Map<String, List<Pattern>> checks = new LinkedHashMap<>();
    checks.put("(a) Bedienung", List.of(p("bedien"), p("rechnungen\\s+ausstellen")));
    checks.put("(b) Rechner", List.of(p("rechner"), p("server"), p("standort")));
    checks.put(
        "(c) Datensicherung",
        List.of(p("datensicherung"), p("umfang"), p("häufigkeit"), p("ziel")));
    checks.put("(d) Passwort", List.of(p("passwort"), p("(?:daten)?sicherung"), p("verwahrt")));
    checks.put(
        "(e) Wiederherstellungstest",
        List.of(
            p(
                "wiederherstellungs?test|wiederherstellung(?:en)?[^.!?]*(?:geprüft|getestet)"
                    + "|(?:prüfung|test)[^.!?]*wiederherstellung(?:en)?")));
    checks.put(
        "(f) Sicherheitskopien",
        List.of(
            p("sicherheitskopien"),
            p("vor\\s+wiederherstellung(?:en)?"),
            p("wiederherstellungen\\.log"),
            STORAGE_PLACE));
    checks.put("(g1) Rechnerzugang", List.of(p("zugang[^.!?]*(?:rechner|server)")));
    checks.put("(g2) Datenbankzugang", List.of(p("zugang[^.!?]*datenbank|datenbankzugang")));
    checks.put(
        "(h) Aufbewahrung",
        List.of(
            p("(?<!\\d)8\\s+jahre\\b"),
            p("§\\s*147\\s*Abs\\.\\s*3\\s*AO"),
            p("gobd-export"),
            REGULAR,
            STORAGE_PLACE));
    checks.put(
        "(i) Versand",
        List.of(
            p("versand|anderem\\s+weg|sonstige"),
            p(
                "(?:ablage(?:ort)?[^.!?]*gesendete[rn]?\\s+e-rechnungen"
                    + "|gesendete[rn]?\\s+e-rechnungen[^.!?]*abgelegt)")));
    checks.put(
        "(j) Updates",
        List.of(
            p("update"),
            p("datum"),
            p("version"),
            p("ergebnis[^.!?]*funktionstest|funktionstest[^.!?]*ergebnis")));
    checks.put("(k) Unterschrift", List.of(p("unterschrift")));
    return checks;
  }

  /**
   * Whether one placeholder paragraph matches every pattern.
   *
   * @param paragraphs the document
   * @param patterns what the placeholder paragraph must say
   * @return true if there is one
   */
  public static boolean placeholder(List<String> paragraphs, List<Pattern> patterns) {
    for (String paragraph : paragraphs) {
      boolean all = PLACEHOLDER.matcher(paragraph).find();
      for (Pattern pattern : patterns) {
        all &= pattern.matcher(paragraph).find();
      }
      if (all) {
        return true;
      }
    }
    return false;
  }

  /**
   * Fails unless the document carries every placeholder of Teil 2, each in its own check, and the
   * explicit ban of direct database changes.
   *
   * @param paragraphs the document
   * @param format names the format in a failure
   * @param skip ids of checks that do not apply (e.g. "(c) Datensicherung" outside self-host)
   */
  public static void assertPartTwo(List<String> paragraphs, String format, String... skip) {
    for (Map.Entry<String, List<Pattern>> check : PART_TWO.entrySet()) {
      if (List.of(skip).contains(check.getKey())) {
        continue;
      }
      assertTrue(
          placeholder(paragraphs, check.getValue()),
          format + ": Platzhalter " + check.getKey() + " fehlt");
    }
    assertTrue(
        OfficeText.anyMatches(paragraphs, DATABASE_BAN),
        format + ": ausdrückliches Verbot direkter Datenbankänderungen fehlt");
  }

  /**
   * A field label at the start of a paragraph, up to its colon.
   *
   * @param label the label words (an alternation is fine)
   * @return a pattern for {@code "<label> …:"}
   */
  public static Pattern label(String label) {
    return p("^\\s*(?:" + label + ")[^:]{0,40}:");
  }

  /**
   * Whether a paragraph with the label carries the value after its colon (also with the spaces left
   * out, as IBANs are grouped) and none of the excluded values.
   *
   * @param paragraphs the document
   * @param label from {@link #label}
   * @param value the stored value
   * @param excluded values that must not be in the same paragraph
   * @return true if there is such a paragraph
   */
  public static boolean field(
      List<String> paragraphs, Pattern label, String value, String... excluded) {
    for (String paragraph : paragraphs) {
      var m = label.matcher(paragraph);
      if (!m.find()) {
        continue;
      }
      String after = paragraph.substring(m.end());
      boolean has = after.contains(value) || compact(after).contains(compact(value));
      for (String other : excluded) {
        has &= !paragraph.contains(other);
      }
      if (has && !PLACEHOLDER.matcher(after).find()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether a paragraph with the label states the value after its colon: the text behind the label
   * matches {@code value}, none of {@code excluded} and no placeholder. A label with nothing (or
   * only other words) after its colon does not count, even if the label itself names the value.
   *
   * @param paragraphs the document
   * @param label from {@link #label}
   * @param value what the text after the colon must say
   * @param excluded what neither the label nor the text after it may say
   * @return true if there is such a paragraph
   */
  public static boolean valueAfter(
      List<String> paragraphs, Pattern label, Pattern value, Pattern excluded) {
    for (String paragraph : paragraphs) {
      var m = label.matcher(paragraph);
      if (!m.find()) {
        continue;
      }
      String after = paragraph.substring(m.end());
      if (value.matcher(after).find()
          && !excluded.matcher(paragraph).find()
          && !PLACEHOLDER.matcher(paragraph).find()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether a paragraph with the label is a placeholder and does not carry an old value.
   *
   * @param paragraphs the document
   * @param label from {@link #label}
   * @param old a value that must be gone
   * @return true if there is such a paragraph
   */
  public static boolean placeholderField(List<String> paragraphs, Pattern label, String old) {
    return paragraphs.stream()
        .anyMatch(
            p ->
                label.matcher(p).find()
                    && PLACEHOLDER.matcher(p).find()
                    && !p.contains(old)
                    && !compact(p).contains(compact(old)));
  }

  /**
   * Whether a paragraph with the label answers a yes/no setting with the given value.
   *
   * @param paragraphs the document
   * @param label from {@link #label}
   * @param yes the expected state
   * @return true if one paragraph says so and none says the opposite
   */
  public static boolean yesNo(List<String> paragraphs, Pattern label, boolean yes) {
    Pattern wanted = p(yes ? ":\\s*ja\\b" : ":\\s*nein\\b");
    Pattern other = p(yes ? ":\\s*nein\\b" : ":\\s*ja\\b");
    boolean found = false;
    for (String paragraph : paragraphs) {
      if (label.matcher(paragraph).find()) {
        if (other.matcher(paragraph).find()) {
          return false;
        }
        found |= wanted.matcher(paragraph).find();
      }
    }
    return found;
  }

  /**
   * Whether one number series is described: the paragraph that carries its next number names the
   * type, and, with that number taken out, the prefix (after the word "Präfix"), the pattern, the
   * next counter and the counter mode (yearly or running on).
   *
   * @param paragraphs the document
   * @param type the type's name
   * @param prefix its prefix
   * @param pattern its number pattern
   * @param yearly whether its counter starts again every year
   * @param nextSequence the next counter
   * @param nextNumber the next number
   * @return true if one paragraph says all of it
   */
  public static boolean series(
      List<String> paragraphs,
      Pattern type,
      String prefix,
      String pattern,
      boolean yearly,
      int nextSequence,
      String nextNumber) {
    for (String paragraph : paragraphs) {
      if (!paragraph.contains(nextNumber) || !type.matcher(paragraph).find()) {
        continue;
      }
      String rest = paragraph.replace(nextNumber, " ");
      boolean ok = prefixStated(rest, prefix);
      ok &= rest.contains(pattern);
      rest = rest.replace(pattern, " ");
      ok &= p("zähler[^.!?]*(?<!\\d)" + nextSequence + "(?!\\d)").matcher(rest).find();
      ok &= counterMode(rest, yearly);
      if (ok) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether the text names the prefix after the word "Präfix" (the next number taken out first).
   *
   * @param text a paragraph without its next number
   * @param prefix the prefix
   * @return true if stated
   */
  static boolean prefixStated(String text, String prefix) {
    return p("präfix[^.!?]*" + Pattern.quote(prefix)).matcher(text).find();
  }

  /**
   * Whether the text names the counter mode, and only that one.
   *
   * @param text the paragraph
   * @param yearly yearly ({@code jährlich}) or running on ({@code fortlaufend})
   * @return true if it says so
   */
  static boolean counterMode(String text, boolean yearly) {
    boolean saysYearly = p("jährlich").matcher(text).find();
    boolean saysRunning = p("fortlaufend|über\\s+die\\s+jahre").matcher(text).find();
    return yearly ? saysYearly && !saysRunning : saysRunning && !saysYearly;
  }

  private static String compact(String text) {
    return text.replaceAll("\\s+", "");
  }
}
