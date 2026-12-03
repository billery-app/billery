package de.billery.numbering;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestWiring;
import de.billery.data.TestDatabaseConfig;
import de.billery.service.BadRequestException;
import java.time.Year;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link NumberPrefixService}: own prefixes (#82), never one that could give a number twice. */
class NumberPrefixServiceTest {

  private NumberPrefixService service;

  @BeforeAll
  static void setup() throws Exception {
    TestDatabaseConfig.setupH2Database();
  }

  @AfterAll
  static void tearDown() {
    TestDatabaseConfig.resetDatabaseConfig();
  }

  @BeforeEach
  void fresh() throws Exception {
    TestDatabaseConfig.clearData();
    service = TestWiring.numberPrefixService();
  }

  private List<String> prefixes() {
    return service.prefixes().stream().map(NumberPrefixService.TypePrefix::prefix).toList();
  }

  @Test
  void listsTheDefaultsWithTheNextNumber() {
    assertEquals(List.of("RE", "AN", "KV", "TR", "SR", "ST"), prefixes());
    NumberPrefixService.TypePrefix invoice = service.prefixes().get(0);
    int year = Year.now().getValue();
    assertEquals(year, invoice.year());
    assertEquals(String.format("RE-%d-%03d", year, invoice.nextSequence()), invoice.nextNumber());
  }

  @Test
  void storesTheNamedTypesAndKeepsTheOthers() {
    service.update(Map.of(1, "INV", 6, "CN_1"));
    assertEquals(List.of("INV", "AN", "KV", "TR", "SR", "CN_1"), prefixes());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "R/E", "R E", "ÄB", "ELEVENCHARS", "R.2"})
  void refusesAnInvalidPrefix(String prefix) {
    BadRequestException refused =
        assertThrows(BadRequestException.class, () -> service.update(Map.of(1, prefix)));
    assertEquals("numberPrefix.invalid", refused.userMessage().code().code());
    assertEquals("RE", prefixes().get(0));
  }

  @Test
  void refusesTheSamePrefixForTwoTypesIgnoringCaseAndStoresNothing() {
    BadRequestException refused =
        assertThrows(BadRequestException.class, () -> service.update(Map.of(1, "NEU", 2, "neu")));
    assertEquals("numberPrefix.duplicate", refused.userMessage().code().code());
    assertThrows(BadRequestException.class, () -> service.update(Map.of(1, "an")));
    assertEquals(List.of("RE", "AN", "KV", "TR", "SR", "ST"), prefixes());
  }

  @Test
  void formatsLikeTheNumberService() {
    assertEquals("R-2026-007", NumberPrefixService.format("R", 2026, 7));
    assertEquals("R-2026-1234", NumberPrefixService.format("R", 2026, 1234));
  }
}
