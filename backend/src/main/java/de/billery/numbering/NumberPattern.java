package de.billery.numbering;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The structure of a document number (#82, step 2): free text with placeholders, chosen per
 * document type, e.g. {@code {präfix}-{jahr}-{nr:3}} (the default, {@code RE-2026-007}), {@code
 * {jahr}-{nr:4}} ({@code 2026-0815}) or {@code R{jahr2}-{nr}} ({@code R26-15}).
 *
 * <p>Placeholders: {@code {präfix}} (also {@code {praefix}}) the type's prefix, {@code {jahr}} the
 * year with four digits, {@code {jahr2}} with two, {@code {monat}} the month with two, {@code {nr}}
 * the counter and {@code {nr:N}} the counter with at least {@code N} digits (1 to 9). The counter
 * must appear exactly once; § 14 UStG asks for a consecutive number given only once. The text
 * around may hold any visible characters except {@code /} (which marks the versions of offers,
 * {@code AN-2026-005/2}) and braces, at most {@link #MAX_LENGTH} characters in all.
 *
 * <p>The SPA formats its preview with the same rules ({@code utils/documents/numberPattern.ts});
 * both are checked against {@code number-pattern/cases.json}.
 */
public final class NumberPattern {

  /** The structure every type had before #82 step 2, and still has unless changed. */
  public static final String DEFAULT = "{präfix}-{jahr}-{nr:3}";

  /** The longest pattern accepted. */
  static final int MAX_LENGTH = 40;

  private static final Pattern TOKEN = Pattern.compile("\\{([^{}]*)}");
  private static final Pattern COUNTER = Pattern.compile("nr(?::([1-9]))?");
  private static final Pattern LITERAL = Pattern.compile("[^/{}\\s\\p{Cntrl}]*");

  private final String text;
  private final List<Part> parts;

  /** The placeholders that capture a group in {@link #regex}, in order. */
  private final List<String> groups;

  private final java.util.Map<String, Pattern> regexes =
      new java.util.concurrent.ConcurrentHashMap<>();

  /** One part of the pattern: literal text or a placeholder. */
  private record Part(String literal, String token, int width) {}

  private NumberPattern(String source, List<Part> parts) {
    this.text = source;
    this.parts = parts;
    this.groups =
        parts.stream()
            .map(Part::token)
            .filter(t -> t != null && !"präfix".equals(t) && !"monat".equals(t))
            .toList();
  }

  /**
   * Reads a pattern.
   *
   * @param pattern the pattern as the user wrote it
   * @return the pattern
   * @throws IllegalArgumentException with a short reason when it is not a valid pattern
   */
  public static NumberPattern parse(String pattern) {
    if (pattern == null || pattern.isBlank() || pattern.length() > MAX_LENGTH) {
      throw new IllegalArgumentException("length");
    }
    List<Part> parts = new ArrayList<>();
    Matcher matcher = TOKEN.matcher(pattern);
    int at = 0;
    int counters = 0;
    while (matcher.find()) {
      addLiteral(pattern.substring(at, matcher.start()), parts);
      String token = matcher.group(1).toLowerCase(Locale.ROOT);
      Matcher counter = COUNTER.matcher(token);
      if (counter.matches()) {
        counters++;
        int width = counter.group(1) == null ? 1 : Integer.parseInt(counter.group(1));
        parts.add(new Part(null, "nr", width));
      } else if ("präfix".equals(token) || "praefix".equals(token)) {
        parts.add(new Part(null, "präfix", 0));
      } else if ("jahr".equals(token) || "jahr2".equals(token) || "monat".equals(token)) {
        parts.add(new Part(null, token, 0));
      } else {
        throw new IllegalArgumentException("placeholder");
      }
      at = matcher.end();
    }
    addLiteral(pattern.substring(at), parts);
    if (counters != 1) {
      throw new IllegalArgumentException("counter");
    }
    return new NumberPattern(pattern, List.copyOf(parts));
  }

  private static void addLiteral(String text, List<Part> parts) {
    if (text.isEmpty()) {
      return;
    }
    if (!LITERAL.matcher(text).matches()) {
      throw new IllegalArgumentException("character");
    }
    parts.add(new Part(text, null, 0));
  }

  /**
   * @return the pattern as written
   */
  public String source() {
    return text;
  }

  /**
   * @return whether the number names the year ({@code {jahr}} or {@code {jahr2}}); a counter that
   *     starts again every year needs it, or every year would repeat the numbers of the last
   */
  public boolean hasYear() {
    return parts.stream().anyMatch(p -> "jahr".equals(p.token()) || "jahr2".equals(p.token()));
  }

  /**
   * Builds a number.
   *
   * @param prefix the type's prefix
   * @param date the date the number belongs to (its year and month)
   * @param sequence the counter
   * @return the number
   */
  public String format(String prefix, LocalDate date, int sequence) {
    StringBuilder number = new StringBuilder();
    for (Part part : parts) {
      if (part.literal() != null) {
        number.append(part.literal());
        continue;
      }
      switch (part.token()) {
        case "präfix" -> number.append(prefix);
        case "jahr" -> number.append(date.getYear());
        case "jahr2" -> number.append(String.format(Locale.ROOT, "%02d", date.getYear() % 100));
        case "monat" -> number.append(String.format(Locale.ROOT, "%02d", date.getMonthValue()));
        default -> number.append(String.format(Locale.ROOT, "%0" + part.width() + "d", sequence));
      }
    }
    return number.toString();
  }

  /**
   * What an existing number tells about this pattern: the year it names (if any) and its counter.
   *
   * @param year the year of the number, or null when the pattern has none
   * @param sequence its counter
   */
  public record Match(Integer year, long sequence) {}

  /**
   * Reads a number that this pattern (with this prefix) could have produced.
   *
   * @param prefix the type's prefix
   * @param number an existing document number (without a version suffix)
   * @return what it names, or null if this pattern cannot produce it
   */
  public Match match(String prefix, String number) {
    Matcher matcher = regexes.computeIfAbsent(prefix, this::regex).matcher(number);
    if (!matcher.matches()) {
      return null;
    }
    Integer year = null;
    long sequence = 0;
    for (int i = 0; i < groups.size(); i++) {
      String value = matcher.group(i + 1);
      String group = groups.get(i);
      if ("jahr".equals(group)) {
        year = Integer.parseInt(value);
      } else if ("jahr2".equals(group)) {
        year = 2000 + Integer.parseInt(value);
      } else {
        sequence = Long.parseLong(value);
      }
    }
    return new Match(year, sequence);
  }

  /** The regular expression of the numbers this pattern gives with a prefix. */
  private Pattern regex(String prefix) {
    StringBuilder regex = new StringBuilder("(?i)");
    for (Part part : parts) {
      if (part.literal() != null) {
        regex.append(Pattern.quote(part.literal()));
        continue;
      }
      switch (part.token()) {
        case "präfix" -> regex.append(Pattern.quote(prefix));
        case "jahr" -> regex.append("(\\d{4})");
        case "jahr2" -> regex.append("(\\d{2})");
        case "monat" -> regex.append("(?:0[1-9]|1[0-2])");
        default -> regex.append("(\\d{").append(part.width()).append(",18})");
      }
    }
    return Pattern.compile(regex.toString());
  }
}
