package de.billery.service;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestWiring;
import de.billery.data.TestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@TestDatabase
class DocumentNumberServiceTest {

  private static DocumentNumberService service;

  @BeforeAll
  static void setup() throws Exception {
    service = TestWiring.documentNumberService();
  }

  @Test
  void numbersStartAt001InTheCurrentYearAndCountUp() {
    int year = java.time.LocalDate.now().getYear();
    assertEquals("RE-" + year + "-001", service.generateDocumentNumber(1));
    assertEquals("RE-" + year + "-002", service.generateDocumentNumber(1));
    assertEquals("RE-" + year + "-003", service.generateDocumentNumber(1));
  }

  @ParameterizedTest(name = "type {0} -> {1}")
  @CsvSource({"1, RE-", "2, AN-", "3, KV-", "4, TR-", "5, SR-"})
  void everyTypeHasItsDefaultPrefix(int documentTypeId, String prefix) {
    assertTrue(service.generateDocumentNumber(documentTypeId).startsWith(prefix));
  }

  @ParameterizedTest(name = "{0} is version {1} of {2}")
  @CsvSource({
    "RE-2026-001, 1, RE-2026-001",
    "RE-2026-001/2, 2, RE-2026-001",
    "RE-2026-001/3, 3, RE-2026-001"
  })
  void versionsAreASuffixOfTheBaseNumber(String number, int version, String base) {
    assertEquals(version, service.extractVersion(number));
    assertEquals(base, service.extractBaseNumber(number));
    assertEquals(number, service.generateVersionedNumber(base, version));
  }

  @Test
  void aMissingNumberIsVersionOne() {
    assertEquals(1, service.extractVersion(null));
  }

  @ParameterizedTest(name = "{1} -> {2}")
  @CsvSource({"RE, 1, RE-2026-001", "RE, 12, RE-2026-012", "RE, 123, RE-2026-123"})
  void theCounterIsPaddedToThreeDigits(String prefix, int counter, String expected) {
    assertEquals(expected, service.formatNumber(prefix, 2026, counter));
  }
}
