package de.billery.tour;

import de.billery.repository.UserSettingsRepository;
import org.springframework.stereotype.Component;

/**
 * The records the interactive first steps (#78) created, so that {@code POST /api/tour/cleanup}
 * deletes only those and never another record whose id a caller sends. The SPA marks its create
 * requests during the walkthrough with {@link #HEADER} ({@code TourRecordAdvice} notes the id of
 * the created record here); the cleanup asks {@link #contains} and forgets what it deleted.
 *
 * <p>One {@code user_settings} row per record ({@code tour_record:<kind>:<id>}), so two creates at
 * the same time never overwrite each other; in SaaS the rows belong to the active tenant like every
 * setting. Marking only ever applies to a record that the marked request itself creates, so the
 * header cannot make an existing record deletable.
 */
@Component
public class TourRecords {

  /** Request header the SPA sends with its create requests while the walkthrough runs. */
  public static final String HEADER = "X-Billery-Tour";

  private static final String PREFIX = "tour_record:";

  /** The kinds of records the walkthrough creates. */
  public enum Kind {
    /** The company owner (step 1). */
    OWNER,
    /** The first customer. */
    CUSTOMER,
    /** A catalog article. */
    ARTICLE,
    /** A catalog service. */
    SERVICE,
    /** An offer or the invoice draft it was converted into. */
    DOCUMENT
  }

  private final UserSettingsRepository settings;

  /**
   * Creates the register.
   *
   * @param settings where the marks are kept
   */
  public TourRecords(UserSettingsRepository settings) {
    this.settings = settings;
  }

  /**
   * Notes that the walkthrough created this record.
   *
   * @param kind the kind of record
   * @param id its id
   */
  public void note(Kind kind, int id) {
    if (id > 0) {
      settings.updateSetting(key(kind, id), "1");
    }
  }

  /**
   * Whether the walkthrough created this record.
   *
   * @param kind the kind of record
   * @param id its id, may be {@code null}
   * @return {@code true} only for a record noted by {@link #note}
   */
  public boolean contains(Kind kind, Integer id) {
    return id != null && id > 0 && settings.getSetting(key(kind, id), null) != null;
  }

  /**
   * Forgets a record (after it was deleted).
   *
   * @param kind the kind of record
   * @param id its id
   */
  public void forget(Kind kind, int id) {
    settings.deleteSetting(key(kind, id));
  }

  private static String key(Kind kind, int id) {
    return PREFIX + kind.name().toLowerCase(java.util.Locale.ROOT) + ":" + id;
  }
}
