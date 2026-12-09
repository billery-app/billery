package de.billery.document;

import static de.billery.TestMoney.assertAmount;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestWiring;
import de.billery.api.dto.DunningStageSettings;
import de.billery.api.error.BadRequestException;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The defaults per dunning stage ({@link DunningSettingsService}, #70). */
@TestDatabase
class DunningSettingsServiceTest {

  private final DunningSettingsService service = TestWiring.dunningSettingsService();

  @Test
  void everyStageHasDefaultsUntilItIsSaved() {
    List<DunningStageSettings> all = service.all();

    assertEquals(List.of(0, 1, 2), all.stream().map(DunningStageSettings::stage).toList());
    all.forEach(s -> assertAmount(0.00, s.fee(), 0.001));
    all.forEach(s -> assertEquals(DunningSettingsService.DEFAULT_DAYS, s.days()));
    assertTrue(all.get(0).text().contains("{{bezug_rechnungsnummer}}"), all.get(0).text());
    assertTrue(all.get(1).text().contains("{{mahnbetrag}}"), all.get(1).text());
  }

  @Test
  void savedStagesChangeAndTheOthersStay() {
    service.save(List.of(new DunningStageSettings(1, new BigDecimal("5"), 10, "Eigener Text")));

    DunningStageSettings first = service.all().get(1);
    assertAmount(5.00, first.fee(), 0.001);
    assertEquals(10, first.days());
    assertEquals("Eigener Text", first.text());
    assertEquals(DunningSettingsService.DEFAULT_DAYS, service.all().get(0).days());
  }

  @Test
  void invalidValuesAreRefusedAndNothingIsStored() {
    for (DunningStageSettings invalid :
        List.of(
            new DunningStageSettings(3, BigDecimal.ONE, 7, ""),
            new DunningStageSettings(0, new BigDecimal("-1"), 7, ""),
            new DunningStageSettings(0, BigDecimal.ONE, 0, ""),
            new DunningStageSettings(0, BigDecimal.ONE, 366, ""),
            new DunningStageSettings(0, BigDecimal.ONE, 7, "x".repeat(20_001)))) {
      List<DunningStageSettings> request =
          List.of(new DunningStageSettings(1, new BigDecimal("9"), 9, "gültig"), invalid);
      assertThrows(BadRequestException.class, () -> service.save(request), invalid.toString());
    }
    assertThrows(BadRequestException.class, () -> service.save(null));
    assertEquals(DunningSettingsService.DEFAULT_DAYS, service.all().get(1).days());
  }
}
