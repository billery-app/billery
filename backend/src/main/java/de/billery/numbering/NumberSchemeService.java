package de.billery.numbering;

import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.repository.DocumentNumberSeriesRepository;
import de.billery.repository.UserSettingsRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Einstellungen → Dokumentvorlagen → Nummernkreise (#82): per document type the prefix ({@code
 * RE}), the structure of its numbers ({@link NumberPattern}), whether the counter starts again
 * every year, and the next counter. A change only affects numbers handed out afterwards; issued
 * documents keep theirs.
 *
 * <p>No number may ever be given twice (GoBD, § 14 UStG), so a change is refused when:
 *
 * <ul>
 *   <li>a prefix is not 1 to 10 letters, digits, {@code -} or {@code _}, two types share one, or
 *       documents of another type already carry it;
 *   <li>a pattern is not valid, or two types would have the same structure (separate counters would
 *       give the same number);
 *   <li>a yearly counter has a pattern without the year;
 *   <li>the next counter is lower than the current one ("only increasable");
 *   <li>the new structure would give a number a document already carries.
 * </ul>
 *
 * Handing out a number skips a number that is taken anyway ({@code DocumentNumberService}), so
 * these checks keep the numbers without gaps rather than unique.
 *
 * <p>Check and store run in one transaction that first takes the numbering lock ({@link
 * UserSettingsRepository#lockNumbering}), which {@code DocumentNumberService} takes too: a change
 * waits for a document being numbered and the other way round, and two administrators changing at
 * once run one after the other.
 */
@Service
public class NumberSchemeService {

  /**
   * The document types that are numbered: invoice, offer, cost calculation, partial, final, credit
   * note.
   */
  static final List<Integer> TYPES = List.of(1, 2, 3, 4, 5, 6);

  private static final Pattern VALID_PREFIX = Pattern.compile("[A-Za-z0-9_-]{1,10}");

  private final UserSettingsRepository settings;
  private final DocumentNumberSeriesRepository series;
  private final TransactionTemplate transactions;

  /**
   * @param settings where prefixes and structures are stored
   * @param series the counters, and the numbers documents carry
   * @param transactions check and store in one transaction
   */
  public NumberSchemeService(
      UserSettingsRepository settings,
      DocumentNumberSeriesRepository series,
      TransactionTemplate transactions) {
    this.settings = settings;
    this.series = series;
    this.transactions = transactions;
  }

  /**
   * One numbered document type.
   *
   * @param documentTypeId the type
   * @param prefix its prefix
   * @param pattern the structure of its numbers
   * @param yearly whether the counter starts again every year
   * @param year the current year
   * @param nextSequence the counter the next document gets
   * @param nextNumber the next number, e.g. {@code RE-2026-008}
   */
  public record TypeScheme(
      int documentTypeId,
      String prefix,
      String pattern,
      boolean yearly,
      int year,
      int nextSequence,
      String nextNumber) {}

  /**
   * A wanted change of one type; a field left out (null) keeps its value.
   *
   * @param documentTypeId the type
   * @param prefix the new prefix
   * @param pattern the new structure
   * @param yearly whether the counter starts again every year
   * @param nextSequence the counter the next document gets (only higher than now)
   */
  public record SchemeChange(
      Integer documentTypeId,
      String prefix,
      String pattern,
      Boolean yearly,
      Integer nextSequence) {}

  /** What a type will have after a change. */
  private record Wanted(String prefix, NumberPattern pattern, boolean yearly, int next) {}

  /**
   * @return the scheme and the next number of every numbered type, in type order
   */
  public List<TypeScheme> schemes() {
    LocalDate today = LocalDate.now();
    List<TypeScheme> result = new ArrayList<>();
    for (int type : TYPES) {
      String prefix = settings.getPrefixForDocumentType(type);
      String source = settings.getNumberPattern(type);
      NumberPattern pattern = parseOrDefault(source);
      boolean yearly = settings.isYearlyCounter(type) && pattern.hasYear();
      int next = series.getLastNumber(type, yearly ? today.getYear() : 0) + 1;
      result.add(
          new TypeScheme(
              type,
              prefix,
              pattern.source(),
              yearly,
              today.getYear(),
              next,
              pattern.format(prefix, today, next)));
    }
    return result;
  }

  /**
   * Checks and stores changes. Types not named keep everything; the checks cover the result.
   *
   * @param changes the changes
   * @return every type afterwards
   * @throws BadRequestException when a rule above is broken; nothing is stored then
   */
  public List<TypeScheme> update(List<SchemeChange> changes) {
    transactions.executeWithoutResult(
        status -> {
          settings.lockNumbering(); // waits for other changes and for numbering under way
          store(check(changes));
        });
    return schemes();
  }

  private Map<Integer, Wanted> check(List<SchemeChange> changes) {
    Map<Integer, SchemeChange> byType = new HashMap<>();
    for (SchemeChange change : changes) {
      if (change != null && change.documentTypeId() != null) {
        byType.put(change.documentTypeId(), change);
      }
    }
    int year = LocalDate.now().getYear();
    Map<Integer, Wanted> wanted = new HashMap<>();
    Map<String, Integer> prefixes = new HashMap<>();
    Map<String, Integer> structures = new HashMap<>();
    for (int type : TYPES) {
      Wanted one = wanted(type, byType.get(type), year);
      if (prefixes.put(one.prefix().toLowerCase(Locale.ROOT), type) != null) {
        throw new BadRequestException(
            ErrorCode.NUMBER_PREFIX_DUPLICATE.with("prefix", one.prefix()));
      }
      String structure = one.pattern().format(one.prefix(), LocalDate.of(2000, 1, 1), 0);
      if (structures.put(signature(one), type) != null) {
        throw new BadRequestException(
            NumberingErrorCode.NUMBERING_SAME_STRUCTURE.with("pattern", structure));
      }
      if (!one.prefix().equals(settings.getPrefixForDocumentType(type))
          && series.isPrefixUsedByOtherType(one.prefix(), type)) {
        throw new BadRequestException(ErrorCode.NUMBER_PREFIX_IN_USE.with("prefix", one.prefix()));
      }
      wanted.put(type, one);
    }
    for (Map.Entry<Integer, String> taken : series.takenNumbers()) {
      for (Map.Entry<Integer, Wanted> entry : wanted.entrySet()) {
        Wanted one = entry.getValue();
        NumberPattern.Match match = one.pattern().match(one.prefix(), taken.getValue());
        boolean ahead =
            match != null
                && match.sequence() >= one.next()
                && (!one.yearly() || match.year() == null || match.year() == year);
        if (ahead) {
          throw new BadRequestException(
              NumberingErrorCode.NUMBERING_NUMBER_TAKEN.with("number", taken.getValue()));
        }
      }
    }
    return wanted;
  }

  /** What a type will have: the change over the stored values, checked one by one. */
  private Wanted wanted(int type, SchemeChange change, int year) {
    String prefix =
        change == null || change.prefix() == null
            ? settings.getPrefixForDocumentType(type)
            : change.prefix().strip();
    if (!VALID_PREFIX.matcher(prefix).matches()) {
      throw new BadRequestException(ErrorCode.NUMBER_PREFIX_INVALID.with("prefix", prefix));
    }
    String source =
        change == null || change.pattern() == null
            ? settings.getNumberPattern(type)
            : change.pattern().strip();
    NumberPattern pattern;
    try {
      pattern = NumberPattern.parse(source);
    } catch (IllegalArgumentException e) {
      throw new BadRequestException(
          NumberingErrorCode.NUMBERING_PATTERN_INVALID.with("pattern", source), e);
    }
    boolean yearly =
        change == null || change.yearly() == null
            ? settings.isYearlyCounter(type)
            : change.yearly();
    if (yearly && !pattern.hasYear()) {
      throw new BadRequestException(NumberingErrorCode.NUMBERING_YEARLY_NEEDS_YEAR.with());
    }
    // a counter that runs on for good continues from this year's, or it could repeat its numbers
    int current =
        yearly
            ? series.getLastNumber(type, year) + 1
            : Math.max(series.getLastNumber(type, 0), series.getLastNumber(type, year)) + 1;
    int next = change == null || change.nextSequence() == null ? current : change.nextSequence();
    if (next < current) {
      throw new BadRequestException(NumberingErrorCode.NUMBERING_NEXT_LOWER.with("min", current));
    }
    return new Wanted(prefix, pattern, yearly, next);
  }

  /** The structure with the counter, year and month left open: equal means the same numbers. */
  private static String signature(Wanted one) {
    String numbers = one.pattern().format(one.prefix(), LocalDate.of(2000, 1, 1), 0);
    String other = one.pattern().format(one.prefix(), LocalDate.of(2011, 11, 1), 1);
    StringBuilder signature = new StringBuilder();
    for (int i = 0; i < Math.min(numbers.length(), other.length()); i++) {
      signature.append(numbers.charAt(i) == other.charAt(i) ? numbers.charAt(i) : '#');
    }
    return signature.toString().toLowerCase(Locale.ROOT);
  }

  private void store(Map<Integer, Wanted> wanted) {
    int year = LocalDate.now().getYear();
    Map<Integer, String> prefixes = new HashMap<>();
    wanted.forEach(
        (type, one) -> {
          prefixes.put(type, one.prefix());
          settings.updateNumberScheme(type, one.pattern().source(), one.yearly());
          series.raiseLastNumber(type, one.yearly() ? year : 0, one.next() - 1);
        });
    settings.updateDocumentPrefixes(prefixes);
  }

  private static NumberPattern parseOrDefault(String source) {
    try {
      return NumberPattern.parse(source);
    } catch (IllegalArgumentException e) {
      return NumberPattern.parse(NumberPattern.DEFAULT);
    }
  }
}
