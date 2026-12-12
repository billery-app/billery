package de.billery.recurring;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.error.BadRequestException;
import de.billery.data.Invoice;
import de.billery.data.RecurringPlan;
import de.billery.db.TestDatabase;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Recurring invoices (#71): which drafts a plan creates, when, and with what. */
@TestDatabase
class RecurringInvoiceServiceTest {

  private static final LocalDate JAN_31 = LocalDate.of(2027, 1, 31);

  private RecurringInvoiceService service;
  private int customerId;
  private int sourceId;

  @BeforeEach
  void company() {
    service = TestWiring.recurringInvoiceService();
    TestFixtures.saveDefaultTemplates(TestFixtures.TOTALS_BLOCKS);
    TestWiring.ownerRepository().save(TestFixtures.owner());
    customerId = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    var line = TestFixtures.line("Wartung {{ leistungszeitraum }}", bd(1), bd(100)).build();
    InvoiceDto source =
        TestWiring.invoiceController()
            .createInvoice(
                TestFixtures.invoiceDto(customerId)
                    .invoiceDate(LocalDate.of(2026, 12, 1))
                    .dueDate(LocalDate.of(2026, 12, 15))
                    .items(List.of(line))
                    .build());
    sourceId = source.id();
  }

  /** The drafts the plans created, oldest first (everything but the source). */
  private List<Invoice> drafts() {
    return TestWiring.invoiceRepository().findAll().stream()
        .filter(i -> i.getId() != sourceId)
        .sorted(Comparator.comparing(Invoice::getInvoiceDate))
        .toList();
  }

  @Test
  void missedDatesAreCaughtUpWithOneDraftPerPeriod() {
    RecurringPlan plan = service.create(sourceId, 1, JAN_31, null);

    assertEquals(3, service.createDueDrafts(LocalDate.of(2027, 4, 2)));

    List<Invoice> drafts = drafts();
    assertEquals(
        List.of("2027-01-31", "2027-02-28", "2027-03-31"),
        drafts.stream().map(Invoice::getInvoiceDate).toList(),
        "a plan of the 31st returns to the 31st after February");
    Invoice february = drafts.get(1);
    assertEquals("2027-02-28", february.getWorkStartDate());
    assertEquals("2027-03-30", february.getWorkEndDate(), "the period ends before the next date");
    assertEquals("2027-03-14", february.getDueDate(), "the source's 14 days to pay");
    assertEquals(1, february.getDocumentStatusId(), "a draft, never issued by itself");
    var item = TestWiring.invoiceItemRepository().findByInvoiceId(february.getId()).get(0);
    assertEquals("Wartung 28.02.2027 – 30.03.2027", item.getItemName());
    var history = TestWiring.historyRepository().findByInvoiceId(february.getId());
    assertEquals(
        "Aus Serie (monatlich) von Entwurf vom 01.12.2026",
        history.get(0).notes(),
        "the source is still a draft without number");

    RecurringPlan after = service.find(plan.id());
    assertEquals(LocalDate.of(2027, 4, 30), after.nextDate());
    assertEquals(3, after.unseenDrafts());
    assertEquals(0, service.createDueDrafts(LocalDate.of(2027, 4, 2)), "a second run adds nothing");
    service.markSeen();
    assertEquals(0, service.find(plan.id()).unseenDrafts());
  }

  @Test
  void theEndDateIsTheLastPossibleDate() {
    service.create(sourceId, 3, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 7, 1));

    assertEquals(3, service.createDueDrafts(LocalDate.of(2028, 1, 1)), "January, April, July");
    assertEquals(0, service.createDueDrafts(LocalDate.of(2029, 1, 1)));
  }

  @Test
  void aPlanFarBehindCatchesUpOverSeveralRuns() {
    service.create(sourceId, 1, LocalDate.of(2020, 1, 1), null);

    assertEquals(
        RecurringInvoiceService.MAX_DRAFTS_PER_RUN,
        service.createDueDrafts(LocalDate.of(2027, 1, 1)));
  }

  @Test
  void aResumedPlanDoesNotCatchUpItsPause() {
    RecurringPlan plan = service.create(sourceId, 1, LocalDate.of(2027, 1, 10), null);
    service.update(plan.id(), 1, null, false, LocalDate.of(2027, 1, 1));
    assertEquals(0, service.createDueDrafts(LocalDate.of(2027, 5, 1)), "paused");

    RecurringPlan resumed = service.update(plan.id(), 1, null, true, LocalDate.of(2027, 5, 1));

    assertEquals(LocalDate.of(2027, 5, 10), resumed.nextDate());
    assertEquals(0, service.createDueDrafts(LocalDate.of(2027, 5, 1)));
    assertEquals(1, service.createDueDrafts(LocalDate.of(2027, 5, 10)));
  }

  @Test
  void onlyAnInvoiceWithAPossibleScheduleBecomesAPlan() {
    int offer =
        TestWiring.invoiceController()
            .createInvoice(TestFixtures.invoiceDto(customerId).documentTypeId(2).build())
            .id();
    assertEquals("recurring.source", code(() -> service.create(offer, 1, JAN_31, null)));
    assertEquals("recurring.interval", code(() -> service.create(sourceId, 2, JAN_31, null)));
    assertEquals("recurring.startMissing", code(() -> service.create(sourceId, 1, null, null)));
    assertEquals(
        "recurring.dates", code(() -> service.create(sourceId, 1, JAN_31, JAN_31.minusDays(1))));
    assertTrue(service.list().isEmpty());
  }

  @Test
  void planWithoutServicePeriodLeavesWorkDatesEmptyAndKeepsLineText() {
    var line = TestFixtures.line("Rasenmähen", bd(1), bd(65)).build();
    int mowingSource =
        TestWiring.invoiceController()
            .createInvoice(
                TestFixtures.invoiceDto(customerId)
                    .invoiceDate(LocalDate.of(2026, 12, 1))
                    .workStartDate(LocalDate.of(2026, 12, 1))
                    .workEndDate(LocalDate.of(2026, 12, 1))
                    .items(List.of(line))
                    .build())
            .id();
    RecurringPlan plan = service.create(mowingSource, 1, LocalDate.of(2027, 4, 1), null, false);
    assertEquals(false, plan.includeServicePeriod());

    assertEquals(1, service.createDueDrafts(LocalDate.of(2027, 4, 1)));

    Invoice april =
        TestWiring.invoiceRepository().findAll().stream()
            .filter(i -> i.getId() != sourceId && i.getId() != mowingSource)
            .findFirst()
            .orElseThrow();
    assertEquals("2027-04-01", april.getInvoiceDate());
    assertEquals("", april.getWorkStartDate(), "single-day recurring job gets no period start");
    assertEquals("", april.getWorkEndDate(), "single-day recurring job gets no period end");
    var item = TestWiring.invoiceItemRepository().findByInvoiceId(april.getId()).get(0);
    assertEquals("Rasenmähen", item.getItemName());

    RecurringPlan toggled =
        service.update(plan.id(), 1, null, true, true, LocalDate.of(2027, 4, 2));
    assertTrue(toggled.includeServicePeriod());
  }

  @Test
  void deletingTheSourceDraftDeletesThePlan() {
    RecurringPlan plan = service.create(sourceId, 12, JAN_31, null);
    assertEquals(1, service.list().size());

    TestWiring.invoiceController().deleteInvoice(sourceId);

    assertNull(service.find(plan.id()));
  }

  private static String code(Runnable call) {
    return assertThrows(BadRequestException.class, call::run).userMessage().code().code();
  }
}
