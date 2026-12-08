package de.billery.service;

import static de.billery.TestMoney.assertAmount;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.DunningScenario;
import de.billery.TestWiring;
import de.billery.api.dto.DunningRequest;
import de.billery.api.dto.InvoiceDto;
import de.billery.data.DocumentHistoryEntry;
import de.billery.data.Dunning;
import de.billery.data.Invoice;
import de.billery.data.TestDatabase;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.document.DunningStage;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Creating payment reminders and dunning letters ({@link DunningService}, #70) against the H2 test
 * database: what a dunning row holds, the frozen letter, the history on both documents, and every
 * rule that refuses one.
 */
@TestDatabase
class DunningServiceTest {

  private DunningService service;
  private int customerId;

  @BeforeEach
  void fresh() {
    customerId = DunningScenario.setUp("max@kunde.de");
    service = TestWiring.dunningService();
  }

  @Test
  void aReminderIsAnIssuedFrozenLetterWithoutNumberAndInBothHistories() {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customerId, 16);

    Dunning dunning = service.create(invoice.id(), DunningScenario.request(0, "2.50"));

    assertEquals(DunningStage.REMINDER, dunning.stage());
    assertEquals(invoice.invoiceNumber(), dunning.invoiceNumber());
    assertAmount(119.00, dunning.openAmount(), 0.001);
    assertAmount(2.50, dunning.fee(), 0.001);
    assertAmount(121.50, dunning.total(), 0.001);
    assertEquals(LocalDate.now(), dunning.date());
    assertNull(dunning.lastSentAt());

    Invoice row = TestWiring.invoiceRepository().findById(dunning.id());
    assertEquals(DocumentType.DUNNING, row.getDocumentTypeId());
    assertEquals(DocumentStatus.SENT, row.getDocumentStatusId());
    assertTrue(row.getDocumentNumber() == null || row.getDocumentNumber().isEmpty(), "no number");
    assertEquals(
        "Rechnung "
            + invoice.invoiceNumber()
            + ": bitte 121,50 € bis "
            + de.billery.pdf.GermanFormat.date(LocalDate.now().plusDays(7))
            + ".",
        row.getNotes(),
        "the letter is stored as the customer reads it");
    String html = row.getRenderedHtml();
    assertNotNull(html, "frozen at creation");
    assertTrue(html.contains("Zahlungserinnerung"), "stage title");
    assertTrue(html.contains(invoice.invoiceNumber()), "the invoice to pay");
    assertTrue(html.contains("121,50"), "amount asked for");
    assertFalse(html.contains("{{"), "no placeholder left");
    assertNotNull(row.getPartySnapshot());

    assertEquals("CREATED", last(dunning.id()).action());
    DocumentHistoryEntry onInvoice = last(invoice.id());
    assertEquals("DUNNING_CREATED", onInvoice.action());
    assertTrue(onInvoice.notes().contains("Zahlungserinnerung"), onInvoice.notes());
    assertTrue(onInvoice.notes().contains("Mahngebühr 2,50 €"), onInvoice.notes());

    Invoice unchanged = TestWiring.invoiceRepository().findById(invoice.id());
    assertEquals(DocumentStatus.SENT, unchanged.getDocumentStatusId(), "the invoice stays as is");
    assertAmount(
        119.00, TestWiring.lifecycleService().grossAmount(unchanged), 0.001, "fee not added");
  }

  @Test
  void stagesMayBeSkippedButNeverRepeatedOrLowered() {
    int id = DunningScenario.issuedInvoice(customerId, 20).id();

    assertEquals(DunningStage.FIRST, service.create(id, DunningScenario.request(1, null)).stage());

    DocumentStateException lower =
        assertThrows(
            DocumentStateException.class,
            () -> service.create(id, DunningScenario.request(0, null)));
    assertEquals("dunning.stageNotHigher", lower.userMessage().code().code());
    assertThrows(
        DocumentStateException.class, () -> service.create(id, DunningScenario.request(1, null)));

    assertEquals(DunningStage.SECOND, service.create(id, DunningScenario.request(2, null)).stage());
    assertEquals(2, service.list(id).size());
  }

  @Test
  void aLaterLetterAsksForTheFeesOfTheEarlierOnesToo() {
    int id = DunningScenario.issuedInvoice(customerId, 20).id();
    Dunning reminder = service.create(id, DunningScenario.request(0, "2.50"));
    service.create(id, DunningScenario.request(1, "5.00"));

    Dunning second = service.create(id, DunningScenario.request(2, "10.00"));

    assertAmount(0.00, reminder.previousFees(), 0.001);
    assertAmount(7.50, second.previousFees(), 0.001);
    assertAmount(10.00, second.fee(), 0.001);
    assertAmount(136.50, second.total(), 0.001);
    String html = TestWiring.invoiceRepository().findById(second.id()).getRenderedHtml();
    assertTrue(html.contains("Bisherige Mahngebühren: 7,50 €"), "listed on the letter");
    assertTrue(html.contains("Zu zahlen: 136,50 €"), "and in the amount asked for");
    assertAmount(
        119.00,
        TestWiring.lifecycleService().grossAmount(TestWiring.invoiceRepository().findById(id)),
        0.001,
        "the invoice stays as is");
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 3})
  void anUnknownStageIsRefused(int stage) {
    int id = DunningScenario.issuedInvoice(customerId, 20).id();

    assertThrows(
        BadRequestException.class, () -> service.create(id, DunningScenario.request(stage, null)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"-0.01", "1.005", "100000000.00"})
  void anInvalidFeeIsRefused(String fee) {
    int id = DunningScenario.issuedInvoice(customerId, 20).id();

    assertThrows(
        BadRequestException.class, () -> service.create(id, DunningScenario.request(0, fee)));
  }

  @Test
  void theDeadlineMustBeAfterTodayAndTheTextShort() {
    int id = DunningScenario.issuedInvoice(customerId, 20).id();

    assertThrows(
        BadRequestException.class,
        () -> service.create(id, new DunningRequest(0, null, LocalDate.now(), "")));
    assertThrows(
        BadRequestException.class, () -> service.create(id, new DunningRequest(0, null, null, "")));
    assertThrows(
        BadRequestException.class,
        () ->
            service.create(
                id,
                new DunningRequest(
                    0,
                    null,
                    LocalDate.now().plusDays(1),
                    "x".repeat(DunningService.MAX_TEXT + 1))));
    assertThrows(BadRequestException.class, () -> service.create(id, null));
  }

  @Test
  void onlyOpenOverdueInvoicesAreDunned() {
    InvoiceDto notDue = DunningScenario.issuedInvoice(customerId, -3);
    assertRefused(notDue.id(), "dunning.notOverdue");

    InvoiceDto paid = DunningScenario.issuedInvoice(customerId, 20);
    TestWiring.lifecycleService().recordFullPayment(paid.id(), LocalDate.now());
    assertRefused(paid.id(), "dunning.notOverdue");

    InvoiceDto cancelled = DunningScenario.issuedInvoice(customerId, 20);
    TestWiring.lifecycleService().cancel(cancelled.id());
    assertRefused(cancelled.id(), "dunning.notOverdue");

    InvoiceDto draft =
        TestWiring.invoiceController()
            .createInvoice(
                de.billery.TestFixtures.invoiceDto(customerId)
                    .dueDate(LocalDate.now().minusDays(5))
                    .build());
    assertRefused(draft.id(), "dunning.notOverdue");

    assertThrows(
        DocumentNotFoundException.class,
        () -> service.create(999_999, DunningScenario.request(0, null)));
    assertThrows(DocumentNotFoundException.class, () -> service.list(999_999));
  }

  @Test
  void aPartlyPaidInvoiceIsDunnedForWhatIsStillOpen() {
    int id = DunningScenario.issuedInvoice(customerId, 20).id();
    TestWiring.lifecycleService()
        .recordPayment(id, LocalDate.now(), new BigDecimal("19.00"), "", "", "");

    Dunning dunning = service.create(id, DunningScenario.request(0, null));

    assertAmount(100.00, dunning.openAmount(), 0.001);
    assertAmount(0.00, dunning.fee(), 0.001);
  }

  @Test
  void theOpenAmountOfALetterStaysWhenThePaymentComesLater() {
    int id = DunningScenario.issuedInvoice(customerId, 20).id();
    Dunning dunning = service.create(id, DunningScenario.request(0, null));

    TestWiring.lifecycleService()
        .recordPayment(id, LocalDate.now(), new BigDecimal("50.00"), "", "", "");

    Dunning later = service.list(id).get(0);
    assertAmount(119.00, later.openAmount(), 0.001);
    assertEquals(
        TestWiring.invoiceRepository().findById(dunning.id()).getRenderedHtml(),
        TestWiring.invoiceRepository().findById(later.id()).getRenderedHtml());
  }

  private void assertRefused(int invoiceId, String code) {
    DocumentStateException refused =
        assertThrows(
            DocumentStateException.class,
            () -> service.create(invoiceId, DunningScenario.request(0, null)));
    assertEquals(code, refused.userMessage().code().code());
    assertTrue(service.list(invoiceId).isEmpty());
  }

  private static DocumentHistoryEntry last(int id) {
    List<DocumentHistoryEntry> history = TestWiring.historyRepository().findByInvoiceId(id);
    return history.get(history.size() - 1);
  }
}
