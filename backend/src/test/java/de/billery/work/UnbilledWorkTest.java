package de.billery.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestFixtures;
import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.controller.InvoiceController;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.dto.UnbilledItemDto;
import de.billery.api.error.ApiException;
import de.billery.data.Service;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentStateException;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.repository.UnbilledItemRepository;
import de.billery.repository.UnbilledItemRepository.State;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unbilled work (offene Posten) and time tracking: noted, timed, billed once by a line of an
 * invoice, open again when that line or draft goes.
 */
@TestDatabase
class UnbilledWorkTest {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final Instant NINE = Instant.parse("2026-12-16T08:00:00Z");

  private UnbilledItemRepository rows;
  private InvoiceController invoices;
  private int anna;
  private int hour;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates(
        "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]");
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    rows = new UnbilledItemRepository(TestWiring.jdbcClient());
    invoices = TestWiring.invoiceController();
    anna =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(null, "Anna", "A", "1", "O", "W", 1, "", "", "", "", null))
            .getId();
    hour =
        TestWiring.serviceRepository()
            .save(new Service(0, "Arbeitsstunde", 0, "", new BigDecimal("65.00"), "Std", ""))
            .getId();
  }

  private UnbilledWork at(Instant now) {
    return new UnbilledWork(
        rows,
        TestWiring.customerRepository(),
        TestWiring.serviceRepository(),
        Clock.fixed(now, BERLIN));
  }

  private UnbilledItemDto material(String quantity) {
    return new UnbilledItemDto(
        null,
        anna,
        "article",
        0,
        "Silikon",
        "",
        "Kartusche",
        new BigDecimal(quantity),
        new BigDecimal("8.90"),
        null,
        LocalDate.of(2026, 12, 10),
        null,
        null,
        null);
  }

  private List<Integer> ids(State state) {
    return rows.findPage(anna, state, 0, 50).stream().map(UnbilledItemDto::id).toList();
  }

  private InvoiceDto draftBilling(UnbilledItemDto row) {
    return invoices.createInvoice(
        TestFixtures.invoiceDto(anna)
            .items(
                List.of(
                    TestFixtures.line(row.itemName(), BigDecimal.ONE, row.unitPrice())
                        .unbilledItemId(row.id())
                        .build()))
            .build());
  }

  @Test
  void aTimerCountsInQuarterHoursRoundedUp() {
    UnbilledItemDto running = at(NINE).startTimer(anna, hour, null);
    assertNotNull(running.timerStartedAt());
    assertEquals("Arbeitsstunde", running.itemName());
    TestMoney.assertAmount(65.00, running.unitPrice(), 0);
    assertEquals(List.of(running.id()), ids(State.RUNNING));
    assertEquals(List.of(), ids(State.OPEN), "a running timer is not ready to bill");

    UnbilledItemDto stopped = at(NINE.plusSeconds(37 * 60)).stopTimer(running.id());

    assertNull(stopped.timerStartedAt());
    TestMoney.assertAmount(0.75, stopped.quantity(), 0); // 37 minutes → 45 minutes
    assertEquals(List.of(running.id()), ids(State.OPEN));
    assertThrows(DocumentStateException.class, () -> at(NINE).stopTimer(running.id()));
  }

  @Test
  void aTimerWithoutServiceNeedsAName() {
    assertEquals(
        400,
        assertThrows(ApiException.class, () -> at(NINE).startTimer(anna, null, " "))
            .status()
            .value());
    assertEquals("Beratung", at(NINE).startTimer(anna, null, "Beratung").itemName());
  }

  @Test
  void noteChangeAndDeleteOpenWork() {
    UnbilledWork work = at(NINE);
    UnbilledItemDto row = work.create(material("3"));
    assertEquals("article", row.itemType());

    UnbilledItemDto changed = work.update(row.id(), material("4.5"));
    TestMoney.assertAmount(4.5, changed.quantity(), 0);
    assertThrows(Exception.class, () -> work.create(material("0.12345")), "five decimals");

    work.delete(row.id());
    assertEquals(List.of(), ids(State.OPEN));
    assertEquals(
        404, assertThrows(ApiException.class, () -> work.delete(row.id())).status().value());
  }

  @Test
  void aLineBillsWorkOnceAndItIsOpenAgainWhenTheDraftGoes() {
    UnbilledWork work = at(NINE);
    UnbilledItemDto row = work.create(material("3"));

    InvoiceDto draft = draftBilling(row);

    assertEquals(List.of(row.id()), ids(State.BILLED));
    assertEquals(List.of(), ids(State.OPEN));
    assertEquals(row.id(), draft.items().get(0).unbilledItemId());
    assertThrows(DocumentStateException.class, () -> draftBilling(row), "billed once");
    assertThrows(DocumentStateException.class, () -> work.update(row.id(), material("1")));
    assertThrows(DocumentStateException.class, () -> work.delete(row.id()));

    invoices.deleteInvoice(draft.id());
    assertEquals(List.of(row.id()), ids(State.OPEN), "the draft is gone: open again");
  }

  @Test
  void editingTheDraftWithoutTheLineOpensTheWorkAgain() {
    UnbilledItemDto row = at(NINE).create(material("3"));
    InvoiceDto draft = draftBilling(row);

    invoices.updateInvoice(
        draft.id(),
        TestFixtures.update(
            TestFixtures.invoiceDto(draft)
                .items(
                    List.of(TestFixtures.line("Anderes", BigDecimal.ONE, BigDecimal.TEN).build()))
                .build()));

    assertEquals(List.of(row.id()), ids(State.OPEN));
  }

  @Test
  void workOfAnotherCustomerIsNotBilledHere() {
    UnbilledItemDto row = at(NINE).create(material("3"));
    int otto =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(null, "Otto", "O", "1", "O", "W", 1, "", "", "", "", null))
            .getId();

    assertThrows(
        DocumentStateException.class,
        () ->
            invoices.createInvoice(
                TestFixtures.invoiceDto(otto)
                    .items(
                        List.of(
                            TestFixtures.line("Silikon", BigDecimal.ONE, BigDecimal.TEN)
                                .unbilledItemId(row.id())
                                .build()))
                    .build()));
    assertEquals(List.of(row.id()), ids(State.OPEN));
  }

  @Test
  void anOfferDoesNotBillWork() {
    UnbilledItemDto row = at(NINE).create(material("3"));

    assertThrows(
        DocumentStateException.class,
        () ->
            invoices.createInvoice(
                TestFixtures.invoiceDto(anna)
                    .documentTypeId(DocumentType.OFFER)
                    .items(
                        List.of(
                            TestFixtures.line("Silikon", BigDecimal.ONE, BigDecimal.TEN)
                                .unbilledItemId(row.id())
                                .build()))
                    .build()));
    assertEquals(List.of(row.id()), ids(State.OPEN));
  }

  @Test
  void savingTheDraftAgainWithTheLineKeepsTheWorkBilled() {
    UnbilledItemDto row = at(NINE).create(material("3"));
    InvoiceDto draft = draftBilling(row);

    InvoiceDto again =
        invoices
            .updateInvoice(draft.id(), TestFixtures.update(TestFixtures.invoiceDto(draft).build()))
            .getBody();

    assertEquals(row.id(), again.items().get(0).unbilledItemId());
    assertEquals(List.of(row.id()), ids(State.BILLED));
  }

  @Test
  void aRunningTimerCannotBeBilledAndACreditNoteDoesNotBillAgain() {
    UnbilledItemDto running = at(NINE).startTimer(anna, hour, null);
    assertThrows(DocumentStateException.class, () -> draftBilling(running));

    UnbilledItemDto row = at(NINE).create(material("3"));
    InvoiceDto draft = draftBilling(row);
    invoices.updateInvoiceStatus(
        draft.id(), new StatusChangeRequest(DocumentStatus.SENT, null, null));
    // cancelling copies the lines into a credit note, without the reference (it is unique)
    invoices.cancelInvoice(draft.id());
    assertEquals(List.of(row.id()), ids(State.BILLED), "billed by the cancelled invoice");
  }
}
