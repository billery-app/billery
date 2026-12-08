package de.billery.repository;

import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Key/value application settings ({@code user_settings}), e.g. the document number prefixes per
 * document type. All statements run through the shared {@link JdbcClient}; database errors surface
 * as {@code DatabaseException} (see {@link BaseRepository}).
 */
@Repository
public class UserSettingsRepository extends BaseRepository {

  /** The setting whose row is the numbering lock ({@link #lockNumbering}). */
  public static final String NUMBERING_LOCK = "numbering_lock";

  /** Setting key and default of the number prefix per document type (1-6). */
  private static final Map<Integer, String[]> PREFIXES =
      Map.of(
          1, new String[] {"prefix_invoice", "RE"},
          2, new String[] {"prefix_offer", "AN"},
          3, new String[] {"prefix_cost_calculation", "KV"},
          4, new String[] {"prefix_parted_invoice", "TR"},
          5, new String[] {"prefix_final_invoice", "SR"},
          6, new String[] {"prefix_credit_note", "ST"});

  private final JdbcClient jdbc;

  /**
   * Creates the repository.
   *
   * @param jdbc the shared JdbcClient
   */
  public UserSettingsRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * Returns a setting's value.
   *
   * @param key the setting key
   * @param defaultValue returned when the key does not exist
   * @return the stored value (may be null if stored as NULL), or {@code defaultValue}
   */
  public String getSetting(String key, String defaultValue) {
    return run(
        "Failed to get setting " + key,
        () ->
            jdbc
                .sql("SELECT setting_value FROM user_settings WHERE setting_key = :key")
                .param("key", key)
                .query((rs, rowNum) -> rs.getString("setting_value"))
                .list()
                .stream()
                .findFirst()
                .orElse(defaultValue));
  }

  /**
   * The number prefix of a document type ({@code RE-2026-007}): the stored {@code prefix_*}
   * setting, or the default of the type (RE, AN, KV, TR, SR, ST). An unknown type reads as an
   * invoice.
   *
   * @param documentTypeId the document type (1-6)
   * @return the prefix
   */
  public String getPrefixForDocumentType(int documentTypeId) {
    String[] keyAndDefault = PREFIXES.getOrDefault(documentTypeId, PREFIXES.get(1));
    return getSetting(keyAndDefault[0], keyAndDefault[1]);
  }

  /**
   * The structure of a type's numbers (#82): the stored {@code number_pattern_*} setting, or {@code
   * {präfix}-{jahr}-{nr:3}}, the structure every type had before.
   *
   * @param documentTypeId the document type (1-6)
   * @return the pattern as stored (checked when it was saved)
   */
  public String getNumberPattern(int documentTypeId) {
    return getSetting(schemeKey("number_pattern_", documentTypeId), "{präfix}-{jahr}-{nr:3}");
  }

  /**
   * Whether a type's counter starts again at 1 every year (the default) or runs on for good.
   *
   * @param documentTypeId the document type (1-6)
   * @return {@code true} for a counter per year
   */
  public boolean isYearlyCounter(int documentTypeId) {
    return !"0".equals(getSetting(schemeKey("number_yearly_", documentTypeId), "1"));
  }

  /**
   * Stores the structure and the counter of a type; checking them is the caller's job ({@code
   * NumberSchemeService}).
   *
   * @param documentTypeId the document type (1-6)
   * @param pattern the pattern
   * @param yearly whether the counter starts again every year
   */
  public void updateNumberScheme(int documentTypeId, String pattern, boolean yearly) {
    updateSetting(schemeKey("number_pattern_", documentTypeId), pattern);
    updateSetting(schemeKey("number_yearly_", documentTypeId), yearly ? "1" : "0");
  }

  /** {@code number_pattern_invoice} from {@code prefix_invoice}: one name per type. */
  private static String schemeKey(String start, int documentTypeId) {
    String prefixKey = PREFIXES.getOrDefault(documentTypeId, PREFIXES.get(1))[0];
    return start + prefixKey.substring("prefix_".length());
  }

  /**
   * Takes the numbering lock of this installation (in SaaS: of the active company) until the
   * transaction ends, by writing its row. Handing out a document number and changing the number
   * prefixes both take it first, so they run one after the other: a prefix change waits for a
   * document being numbered and sees it once saved, numbering after a change reads the new prefix.
   * Must run inside a transaction to hold.
   */
  public void lockNumbering() {
    updateSetting(NUMBERING_LOCK, "1");
  }

  /**
   * Removes a setting; nothing happens when it does not exist.
   *
   * @param key the setting key
   */
  public void deleteSetting(String key) {
    run(
        "Failed to delete setting " + key,
        () ->
            jdbc.sql("DELETE FROM user_settings WHERE setting_key = :key")
                .param("key", key)
                .update());
  }

  /**
   * Inserts or overwrites a setting ({@code updated_at} is maintained by the column default and a
   * trigger). Uses the standard {@code MERGE}, which PostgreSQL and H2 both run.
   *
   * @param key the setting key
   * @param value the new value
   */
  public void updateSetting(String key, String value) {
    run(
        "Failed to update setting " + key,
        () ->
            jdbc.sql(
                    "MERGE INTO user_settings AS t"
                        + " USING (VALUES (CAST(:key AS VARCHAR(100)), CAST(:value AS TEXT)))"
                        + " AS s (setting_key, setting_value)"
                        + " ON t.setting_key = s.setting_key"
                        + " WHEN MATCHED THEN UPDATE SET setting_value = s.setting_value"
                        + " WHEN NOT MATCHED THEN INSERT (setting_key, setting_value)"
                        + " VALUES (s.setting_key, s.setting_value)")
                .param("key", key)
                .param("value", value)
                .update());
  }

  /**
   * Stores the number prefixes of the given document types; unknown types are ignored. Checking
   * them is the caller's job ({@code NumberSchemeService}).
   *
   * @param prefixes the new prefix per document type
   */
  public void updateDocumentPrefixes(Map<Integer, String> prefixes) {
    prefixes.forEach(
        (type, prefix) -> {
          if (PREFIXES.containsKey(type)) {
            updateSetting(PREFIXES.get(type)[0], prefix);
          }
        });
  }

  /**
   * Returns all settings.
   *
   * @return every key with its value
   */
  public Map<String, String> getAllSettings() {
    return run(
        "Failed to get all settings",
        () -> {
          Map<String, String> settings = new HashMap<>();
          jdbc.sql("SELECT setting_key, setting_value FROM user_settings")
              .query(
                  rs -> {
                    settings.put(rs.getString("setting_key"), rs.getString("setting_value"));
                  });
          return settings;
        });
  }
}
