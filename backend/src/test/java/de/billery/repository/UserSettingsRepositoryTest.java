package de.billery.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.TestWiring;
import de.billery.data.TestDatabase;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Reading and upserting {@code user_settings} on the MariaDB-compatible H2 database. */
@TestDatabase
class UserSettingsRepositoryTest {

  private static UserSettingsRepository settings;

  @BeforeAll
  static void setup() throws Exception {
    settings = TestWiring.settingsRepository();
  }

  @Test
  void missingKeyReturnsTheDefault() {
    assertEquals("RE", settings.getPrefixForDocumentType(1));
  }

  @Test
  void updateSettingInsertsAndThenOverwrites() {
    settings.updateSetting("prefix_offer", "ANG");
    assertEquals("ANG", settings.getSetting("prefix_offer", "AN"));

    settings.updateSetting("prefix_offer", "OF");
    assertEquals("OF", settings.getPrefixForDocumentType(2));
    assertEquals(Map.of("prefix_offer", "OF"), settings.getAllSettings());
  }

  @Test
  void updateDocumentPrefixesWritesOnlyKnownTypes() {
    settings.updateDocumentPrefixes(Map.of(1, "INV", 99, "XX"));

    assertEquals(Map.of("prefix_invoice", "INV"), settings.getAllSettings());
  }
}
