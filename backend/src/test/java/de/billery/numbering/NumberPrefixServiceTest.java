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

  /** Two administrators at the same time give the same new prefix to two types: one wins. */
  @Test
  void simultaneousChangesNeverGiveTwoTypesTheSamePrefix() throws Exception {
    service.update(Map.of(1, "RE")); // the lock row exists from the first change on
    for (int round = 0; round < 5; round++) {
      String prefix = "X" + round;
      var start = new java.util.concurrent.CountDownLatch(1);
      var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
      try {
        var first = pool.submit(() -> change(start, Map.of(1, prefix)));
        var second = pool.submit(() -> change(start, Map.of(2, prefix)));
        start.countDown();
        assertEquals(1, first.get() + second.get(), "exactly one of the two is stored");
      } finally {
        pool.shutdownNow();
      }
      List<String> now = prefixes();
      assertEquals(now.size(), now.stream().distinct().count(), now.toString());
      service.update(Map.of(1, "RE", 2, "AN"));
    }
  }

  /** A prefix change waits for a document that is being numbered at that moment. */
  @Test
  void aChangeWaitsForADocumentBeingNumbered() throws Exception {
    TestWiring.settingsRepository().lockNumbering(); // the lock row exists after the first number
    var numbering = new java.util.concurrent.CountDownLatch(1);
    var release = new java.util.concurrent.CountDownLatch(1);
    var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      var issue =
          pool.submit(
              () ->
                  TestWiring.transactions()
                      .executeWithoutResult(
                          status -> {
                            // the first number of a year: no counter row exists to lock yet
                            TestWiring.documentNumberService().generateDocumentNumber(1, 2031);
                            numbering.countDown();
                            try {
                              release.await();
                            } catch (InterruptedException e) {
                              Thread.currentThread().interrupt();
                            }
                          }));
      numbering.await();
      var change = pool.submit(() -> TestWiring.numberPrefixService().update(Map.of(2, "NEU")));
      assertThrows(
          java.util.concurrent.TimeoutException.class,
          () -> change.get(300, java.util.concurrent.TimeUnit.MILLISECONDS),
          "the change waits while a number is handed out");
      release.countDown();
      issue.get();
      change.get();
      assertEquals("NEU", prefixes().get(1));
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  /** 1 when the change was stored, 0 when it was refused. */
  private static int change(java.util.concurrent.CountDownLatch start, Map<Integer, String> change)
      throws InterruptedException {
    start.await();
    try {
      TestWiring.numberPrefixService().update(change);
      return 1;
    } catch (BadRequestException refused) {
      return 0;
    }
  }

  @Test
  void formatsLikeTheNumberService() {
    assertEquals("R-2026-007", NumberPrefixService.format("R", 2026, 7));
    assertEquals("R-2026-1234", NumberPrefixService.format("R", 2026, 1234));
  }
}
