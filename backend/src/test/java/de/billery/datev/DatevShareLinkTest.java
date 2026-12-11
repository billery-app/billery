package de.billery.datev;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.DatevLinkExportRequest;
import de.billery.api.dto.DatevLinkInfo;
import de.billery.api.dto.DatevSettingsDto;
import de.billery.api.dto.DatevShareLinkCreated;
import de.billery.api.dto.DatevShareLinkRequest;
import de.billery.api.error.BadRequestException;
import de.billery.audit.NoAuditTrail;
import de.billery.db.TestDatabase;
import de.billery.repository.DatevShareLinkRepository;
import de.billery.tenant.LocalShareLinkScope;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;

/**
 * Share links for the tax adviser (#73): what a link releases, to whom, until when, and that the
 * adviser's entries are never stored.
 */
@TestDatabase
class DatevShareLinkTest {

  private static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);
  private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);
  private static final DatevSettingsDto ADVISER =
      new DatevSettingsDto(29098, 55003, 1, 4, "SKR03", null, null, null, null, null, null);

  private final AtomicReference<Instant> now =
      new AtomicReference<>(Instant.parse("2026-03-01T10:00:00Z"));
  private DatevShareLinkRepository repository;
  private DatevSettingsService settings;
  private DatevShareLinkService links;

  @BeforeEach
  void setUp() throws Exception {
    TestWiring.ownerRepository().save(TestFixtures.owner());
    repository = new DatevShareLinkRepository(TestWiring.jdbcClient());
    settings = new DatevSettingsService(TestWiring.settingsRepository(), TestWiring.transactions());
    DatevExportService exports =
        new DatevExportService(
            TestWiring.invoiceRepository(),
            TestWiring.invoiceItemRepository(),
            TestWiring.paymentRepository(),
            TestWiring.customerRepository(),
            settings,
            10_000);
    Clock clock =
        new Clock() {
          @Override
          public ZoneId getZone() {
            return ZoneId.of("Europe/Berlin");
          }

          @Override
          public Clock withZone(ZoneId zone) {
            return this;
          }

          @Override
          public Instant instant() {
            return now.get();
          }
        };
    links =
        new DatevShareLinkService(
            repository,
            new LocalShareLinkScope(),
            exports,
            TestWiring.ownerRepository(),
            new NoAuditTrail(),
            clock);
  }

  @Test
  void aLinkWorksForFourteenDaysAndStoresOnlyTheHashOfItsToken() {
    DatevShareLinkCreated created = links.create(new DatevShareLinkRequest(null, null, null, null));

    assertEquals(43, created.token().length());
    assertNull(created.pin());
    assertEquals(LocalDate.of(2026, 3, 15), created.expiresAt().toLocalDate());
    String stored =
        repository.findByTokenHash(ShareLinkSecrets.tokenHash(created.token())).tokenHash();
    assertNotEquals(created.token(), stored);
    assertEquals("Muster & Söhne GmbH", links.info(created.token(), null).companyName());
    assertFalse(links.info(created.token(), null).pinRequired());

    now.set(now.get().plus(Duration.ofDays(14)));
    assertRefused(
        HttpStatus.NOT_FOUND, "datev.linkInvalid", () -> links.info(created.token(), null));
    assertEquals(List.of(), links.list(), "an expired link is no longer listed");
  }

  @Test
  void theAdviserExportsWithOwnNumbersThatAreNeverStored() {
    String token = links.create(new DatevShareLinkRequest(14, null, null, false)).token();

    DatevExportService.DatevExport export =
        links.export(token, new DatevLinkExportRequest(null, JAN_1, DEC_31, ADVISER));

    assertTrue(export.filename().endsWith(".zip"));
    assertNull(settings.get().consultantNumber(), "the adviser's entries are not stored");
    assertEquals(1, links.list().get(0).useCount());
    assertEquals(LocalDate.of(2026, 3, 1), links.list().get(0).lastUsedAt().toLocalDate());
  }

  @Test
  void theAdviserMustGiveConsultantAndClientNumber() {
    String token = links.create(new DatevShareLinkRequest(14, null, null, false)).token();
    DatevSettingsDto noNumbers =
        new DatevSettingsDto(null, null, 1, 4, "SKR03", null, null, null, null, null, null);

    BadRequestException e =
        assertThrows(
            BadRequestException.class,
            () -> links.export(token, new DatevLinkExportRequest(null, JAN_1, DEC_31, noNumbers)));
    assertEquals("datev.linkNumbers", e.userMessage().code().code());
  }

  @Test
  void aLinkReleasesOnlyItsPeriod() {
    String token =
        links
            .create(new DatevShareLinkRequest(14, JAN_1, LocalDate.of(2026, 6, 30), false))
            .token();

    BadRequestException e =
        assertThrows(
            BadRequestException.class,
            () -> links.export(token, new DatevLinkExportRequest(null, JAN_1, DEC_31, ADVISER)));
    assertEquals("datev.linkPeriod", e.userMessage().code().code());
    links.export(
        token, new DatevLinkExportRequest(null, JAN_1, LocalDate.of(2026, 6, 30), ADVISER));
  }

  @Test
  void fiveWrongPinsLockTheLinkEvenForTheRightPin() {
    DatevShareLinkCreated created = links.create(new DatevShareLinkRequest(14, null, null, true));
    assertTrue(created.pin().matches("\\d{6}"), created.pin());
    assertTrue(links.info(created.token(), null).pinRequired());
    String wrong = created.pin().equals("000000") ? "111111" : "000000";

    for (int left = 4; left >= 1; left--) {
      DatevLinkException e =
          assertThrows(
              DatevLinkException.class,
              () ->
                  links.export(
                      created.token(), new DatevLinkExportRequest(wrong, JAN_1, DEC_31, ADVISER)));
      assertEquals(HttpStatus.FORBIDDEN, e.status());
      assertEquals(left, e.userMessage().params().get("left"));
    }
    assertRefused(
        HttpStatus.GONE,
        "datev.linkLocked",
        () ->
            links.export(
                created.token(), new DatevLinkExportRequest(wrong, JAN_1, DEC_31, ADVISER)));
    assertRefused(
        HttpStatus.GONE,
        "datev.linkLocked",
        () ->
            links.export(
                created.token(),
                new DatevLinkExportRequest(created.pin(), JAN_1, DEC_31, ADVISER)));
    assertTrue(links.list().get(0).locked());
  }

  @Test
  void aLinkWithPinShowsNothingBeforeTheRightPin() {
    DatevShareLinkCreated created =
        links.create(new DatevShareLinkRequest(14, JAN_1, DEC_31, true));
    String wrong = created.pin().equals("000000") ? "111111" : "000000";

    DatevLinkInfo before = links.info(created.token(), null);
    assertTrue(before.pinRequired());
    assertNull(before.companyName());
    assertNull(before.expiresAt());
    assertNull(before.periodFrom());
    assertNull(before.periodTo());

    DatevLinkException e =
        assertThrows(DatevLinkException.class, () -> links.info(created.token(), wrong));
    assertEquals(HttpStatus.FORBIDDEN, e.status());
    assertEquals(4, e.userMessage().params().get("left"), "a wrong PIN here counts too");

    DatevLinkInfo after = links.info(created.token(), created.pin());
    assertEquals("Muster & Söhne GmbH", after.companyName());
    assertEquals(JAN_1, after.periodFrom());
  }

  @Test
  void parallelWrongPinsCannotCheckMoreThanFiveAttempts() throws Exception {
    DatevShareLinkCreated created = links.create(new DatevShareLinkRequest(14, null, null, true));
    String wrong = created.pin().equals("000000") ? "111111" : "000000";
    int tries = 20;
    java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.ExecutorService pool =
        java.util.concurrent.Executors.newFixedThreadPool(tries);
    List<java.util.concurrent.Future<HttpStatus>> results = new java.util.ArrayList<>();
    for (int i = 0; i < tries; i++) {
      results.add(
          pool.submit(
              () -> {
                start.await();
                try {
                  links.info(created.token(), wrong);
                  return HttpStatus.OK;
                } catch (DatevLinkException e) {
                  return e.status();
                }
              }));
    }
    start.countDown();
    List<HttpStatus> statuses = new java.util.ArrayList<>();
    for (java.util.concurrent.Future<HttpStatus> result : results) {
      statuses.add(result.get(30, java.util.concurrent.TimeUnit.SECONDS));
    }
    pool.shutdown();

    assertFalse(statuses.contains(HttpStatus.OK));
    assertEquals(
        DatevShareLinkService.MAX_FAILED_PINS,
        repository.findByTokenHash(ShareLinkSecrets.tokenHash(created.token())).failedPins(),
        "no more attempts than the lock allows were checked: " + statuses);
    assertRefused(
        HttpStatus.GONE, "datev.linkLocked", () -> links.info(created.token(), created.pin()));
  }

  @Test
  void aRightPinGivesItsAttemptBack() {
    DatevShareLinkCreated created = links.create(new DatevShareLinkRequest(14, null, null, true));
    for (int i = 0; i < 10; i++) {
      links.info(created.token(), created.pin());
    }

    assertEquals(
        0, repository.findByTokenHash(ShareLinkSecrets.tokenHash(created.token())).failedPins());
  }

  @Test
  void theRightPinExports() {
    DatevShareLinkCreated created = links.create(new DatevShareLinkRequest(14, null, null, true));

    links.export(
        created.token(),
        new DatevLinkExportRequest(" " + created.pin() + " ", JAN_1, DEC_31, ADVISER));

    assertEquals(1, links.list().get(0).useCount());
  }

  @Test
  void aRevokedOrUnknownLinkIsRefused() {
    DatevShareLinkCreated created = links.create(new DatevShareLinkRequest(14, null, null, false));
    links.revoke(created.id());

    assertRefused(
        HttpStatus.NOT_FOUND, "datev.linkInvalid", () -> links.info(created.token(), null));
    assertRefused(HttpStatus.NOT_FOUND, "datev.linkInvalid", () -> links.info("nope", null));
    assertRefused(HttpStatus.NOT_FOUND, "datev.linkInvalid", () -> links.info("", null));
    assertEquals(List.of(), links.list());
  }

  @Test
  void theValidityIsOneToNinetyDays() {
    for (int days : new int[] {0, 91}) {
      BadRequestException e =
          assertThrows(
              BadRequestException.class,
              () -> links.create(new DatevShareLinkRequest(days, null, null, false)));
      assertEquals("datev.linkDays", e.userMessage().code().code());
    }
    assertEquals(
        LocalDate.of(2026, 5, 30),
        links.create(new DatevShareLinkRequest(90, null, null, false)).expiresAt().toLocalDate());
  }

  private static void assertRefused(HttpStatus status, String code, Executable call) {
    DatevLinkException e = assertThrows(DatevLinkException.class, call);
    assertEquals(status, e.status());
    assertEquals(code, e.userMessage().code().code());
  }
}
