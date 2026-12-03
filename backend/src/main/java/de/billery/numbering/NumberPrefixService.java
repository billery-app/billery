package de.billery.numbering;

import de.billery.api.error.ErrorCode;
import de.billery.repository.DocumentNumberSeriesRepository;
import de.billery.repository.UserSettingsRepository;
import de.billery.service.BadRequestException;
import java.time.Year;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The number prefixes of the document types ({@code RE} in {@code RE-2026-007}), chosen by the user
 * (#82, step 1). Changing a prefix only affects numbers handed out afterwards; issued documents
 * keep theirs (GoBD), and the counter of each type and year simply continues.
 *
 * <p>Because no number may ever be given twice, a prefix is refused when another type has it too
 * (separate counters would produce the same number; compared without case, as people read them) or
 * when documents of another type already carry it. Allowed are 1 to 10 letters, digits, {@code -}
 * and {@code _}; never {@code /}, which marks the versions of offers.
 *
 * <p>Check and store run in one transaction that first writes the {@link #LOCK_KEY} setting: its
 * row lock makes two changes at the same time (two administrators) run one after the other, so the
 * second one checks against what the first stored and two types never end up with the same prefix.
 * (Only the very first change of an installation has no row to wait on; a simultaneous second one
 * then fails on the key's uniqueness and stores nothing.)
 */
@Service
public class NumberPrefixService {

  /**
   * The document types that are numbered: invoice, offer, cost calculation, partial, final, credit
   * note.
   */
  static final List<Integer> TYPES = List.of(1, 2, 3, 4, 5, 6);

  private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-]{1,10}");

  /** The setting whose row lock serialises prefix changes; it holds the time of the last one. */
  static final String LOCK_KEY = "number_prefixes_changed";

  private final UserSettingsRepository settings;
  private final DocumentNumberSeriesRepository series;
  private final TransactionTemplate transactions;

  /**
   * Creates the service.
   *
   * @param settings where the prefixes are stored
   * @param series the counters, and which prefixes documents already carry
   * @param transactions check and store in one transaction
   */
  public NumberPrefixService(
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
   * @param year the current year
   * @param nextSequence the counter the next document of this year gets
   * @param nextNumber the next number, e.g. {@code RE-2026-008}
   */
  public record TypePrefix(
      int documentTypeId, String prefix, int year, int nextSequence, String nextNumber) {}

  /**
   * The prefix and the next number of every numbered type.
   *
   * @return one entry per type, in type order
   */
  public List<TypePrefix> prefixes() {
    int year = Year.now().getValue();
    List<TypePrefix> result = new ArrayList<>();
    for (int type : TYPES) {
      String prefix = settings.getPrefixForDocumentType(type);
      int next = series.getLastNumber(type, year) + 1;
      result.add(new TypePrefix(type, prefix, year, next, format(prefix, year, next)));
    }
    return result;
  }

  /**
   * Checks and stores new prefixes. Types not named keep theirs; the check covers the result.
   *
   * @param changes the new prefix per document type (surrounding spaces are removed)
   * @return every type afterwards
   * @throws BadRequestException for an invalid, duplicate or foreign prefix; nothing is stored then
   */
  public List<TypePrefix> update(Map<Integer, String> changes) {
    transactions.executeWithoutResult(
        status -> {
          settings.updateSetting(LOCK_KEY, java.time.Instant.now().toString()); // waits for others
          checkAndStore(changes);
        });
    return prefixes();
  }

  private void checkAndStore(Map<Integer, String> changes) {
    Map<Integer, String> wanted = new HashMap<>();
    for (int type : TYPES) {
      String change = changes.get(type);
      wanted.put(type, change == null ? settings.getPrefixForDocumentType(type) : change.strip());
    }
    Set<String> seen = new HashSet<>();
    for (int type : TYPES) {
      String prefix = wanted.get(type);
      if (!VALID.matcher(prefix).matches()) {
        throw new BadRequestException(ErrorCode.NUMBER_PREFIX_INVALID.with("prefix", prefix));
      }
      if (!seen.add(prefix.toLowerCase(Locale.ROOT))) {
        throw new BadRequestException(ErrorCode.NUMBER_PREFIX_DUPLICATE.with("prefix", prefix));
      }
    }
    Map<Integer, String> changed = new HashMap<>();
    for (int type : TYPES) {
      String prefix = wanted.get(type);
      if (!prefix.equals(settings.getPrefixForDocumentType(type))) {
        if (series.isPrefixUsedByOtherType(prefix, type)) {
          throw new BadRequestException(ErrorCode.NUMBER_PREFIX_IN_USE.with("prefix", prefix));
        }
        changed.put(type, prefix);
      }
    }
    settings.updateDocumentPrefixes(changed);
  }

  /**
   * A document number as {@code DocumentNumberService} builds it.
   *
   * @param prefix the prefix
   * @param year the year
   * @param sequence the counter
   * @return e.g. {@code RE-2026-008}
   */
  static String format(String prefix, int year, int sequence) {
    return String.format(Locale.ROOT, "%s-%d-%03d", prefix, year, sequence);
  }
}
