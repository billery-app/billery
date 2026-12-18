package de.billery.api.controller;

import static de.billery.TestMoney.assertAmount;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.ApiExceptionHandler;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.ErrorCode;
import de.billery.data.DocumentHistoryEntry;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentStateException;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.document.InvalidStatusChangeException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Draft edits via PUT and status changes via PATCH for offers and cost calculations. */
@TestDatabase
class OfferStatusFlowTest {

  private static final int[] QUOTE_TYPES = {DocumentType.OFFER, DocumentType.COST_CALCULATION};

  private InvoiceController controller;
  private static int customerId;

  @BeforeEach
  void freshData() throws Exception {
    customerId =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null, "Max", "Kunde", "1", "Ort", "Weg", 1, "", "max@kunde.de", "", "", ""))
            .getId();
    controller = TestWiring.invoiceController();
  }

  @Test
  void aDraftCanBeAcceptedDirectly() {
    for (int type : QUOTE_TYPES) {
      int id = draft(type);

      assertEquals(
          HttpStatus.OK, change(id, DocumentStatus.ACCEPTED).getStatusCode(), "type " + type);
      assertEquals(DocumentStatus.ACCEPTED, statusOf(id));
    }
  }

  @Test
  void aSentOfferIsAcceptedAndThenConverted() {
    for (int type : QUOTE_TYPES) {
      int id = draft(type);

      change(id, DocumentStatus.SENT);
      assertEquals(DocumentStatus.SENT, statusOf(id));
      change(id, DocumentStatus.ACCEPTED);
      change(id, DocumentStatus.CONVERTED);

      assertEquals(DocumentStatus.CONVERTED, statusOf(id), "type " + type);
    }
  }

  @Test
  void aRejectedOfferCanStillBeAccepted() {
    int id = draft(DocumentType.OFFER);
    change(id, DocumentStatus.SENT);
    change(id, DocumentStatus.REJECTED);
    assertEquals(DocumentStatus.REJECTED, statusOf(id));

    assertEquals(HttpStatus.OK, change(id, DocumentStatus.ACCEPTED).getStatusCode());
    assertEquals(DocumentStatus.ACCEPTED, statusOf(id));
  }

  @Test
  void aStatusChangeIsLoggedWithBothStatusNames() {
    int id = draft(DocumentType.OFFER);

    change(id, DocumentStatus.SENT);
    change(id, DocumentStatus.ACCEPTED);

    assertEquals(List.of("Entwurf → Gesendet", "Gesendet → Angenommen"), statusChangeNotes(id));
  }

  @Test
  void putEditsADraftInPlaceAndOnlyPatchChangesItsStatus() {
    for (int type : QUOTE_TYPES) {
      int id = draft(type);

      controller.updateInvoice(id, TestFixtures.update(dto(type, DocumentStatus.SENT, 150)));

      InvoiceDto saved = controller.getInvoice(id).getBody();
      assertAmount(150, saved.items().getFirst().unitPrice(), 0);
      assertEquals(DocumentStatus.DRAFT, saved.documentStatusId());
      assertTrue(statusChangeNotes(id).isEmpty());
      change(id, DocumentStatus.SENT);
      assertEquals(List.of("Entwurf → Gesendet"), statusChangeNotes(id));
    }
  }

  @ParameterizedTest
  @ValueSource(ints = {DocumentStatus.SENT, DocumentStatus.ACCEPTED, DocumentStatus.REJECTED})
  void putCannotOverwriteAQuoteEvenWhenOnlyThePriceChanges(int status) {
    TestFixtures.saveDefaultTemplates(
        "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]");
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    for (int type : QUOTE_TYPES) {
      int id = draft(type);
      change(id, DocumentStatus.SENT);
      if (status != DocumentStatus.SENT) {
        change(id, status);
      }
      String snapshot = TestWiring.invoiceRepository().findById(id).getRenderedHtml();
      assertFalse(snapshot.isBlank());
      int historyBefore = TestWiring.historyRepository().findByInvoiceId(id).size();

      DocumentStateException refusal =
          assertThrows(
              DocumentStateException.class,
              () -> controller.updateInvoice(id, TestFixtures.update(dto(type, status, 150))));
      var response = new ApiExceptionHandler().handleDocumentState(refusal);

      assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
      assertEquals("request.revisionRefused", response.getBody().get("code"));
      InvoiceDto saved = controller.getInvoice(id).getBody();
      assertEquals(status, saved.documentStatusId());
      assertAmount(100, saved.items().getFirst().unitPrice(), 0);
      assertEquals(snapshot, TestWiring.invoiceRepository().findById(id).getRenderedHtml());
      assertEquals(historyBefore, TestWiring.historyRepository().findByInvoiceId(id).size());
    }
  }

  private static List<String> statusChangeNotes(int id) {
    return TestWiring.historyRepository().findByInvoiceId(id).stream()
        .filter(entry -> "STATUS_CHANGED".equals(entry.action()))
        .map(DocumentHistoryEntry::notes)
        .toList();
  }

  @Test
  void settingTheCurrentStatusAgainIsANoOpWithoutHistory() {
    int id = draft(DocumentType.OFFER);
    change(id, DocumentStatus.ACCEPTED);
    int historyBefore = TestWiring.historyRepository().findByInvoiceId(id).size();

    ResponseEntity<InvoiceDto> again = change(id, DocumentStatus.ACCEPTED);

    assertEquals(HttpStatus.OK, again.getStatusCode());
    assertEquals(DocumentStatus.ACCEPTED, again.getBody().documentStatusId());
    assertEquals(historyBefore, TestWiring.historyRepository().findByInvoiceId(id).size());
  }

  @Test
  void aRefusedChangeNamesBothStatusesAndWhatIsPossible() {
    int id = draft(DocumentType.OFFER);
    change(id, DocumentStatus.SENT);
    change(id, DocumentStatus.REJECTED);

    InvalidStatusChangeException e =
        assertThrows(InvalidStatusChangeException.class, () -> change(id, DocumentStatus.SENT));

    assertTrue(e.getMessage().contains("Abgelehnt"), e.getMessage());
    assertTrue(e.getMessage().contains("Gesendet"), e.getMessage());
    assertTrue(e.getMessage().contains("Möglich: Angenommen, Storniert."), e.getMessage());
    assertEquals(DocumentStatus.REJECTED, statusOf(id), "a refused change leaves the status");
  }

  @Test
  void aFinalStatusSaysThatNoChangeIsPossibleAnymore() {
    int id = draft(DocumentType.COST_CALCULATION);
    change(id, DocumentStatus.ACCEPTED);
    change(id, DocumentStatus.CONVERTED);

    InvalidStatusChangeException e =
        assertThrows(InvalidStatusChangeException.class, () -> change(id, DocumentStatus.ACCEPTED));

    assertTrue(e.getMessage().contains("kein Wechsel mehr möglich"), e.getMessage());
  }

  @Test
  void aRefusedChangeIsAnsweredWithAJsonMessageAndHttp400() {
    ResponseEntity<Map<String, Object>> response =
        new ApiExceptionHandler()
            .handleInvalidStatusChange(
                new InvalidStatusChangeException(ErrorCode.STATUS_NAME_OTHER.with("id", "x")));

    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    assertEquals("x", response.getBody().get("message"));
  }

  private ResponseEntity<InvoiceDto> change(int id, int status) {
    return controller.updateInvoiceStatus(id, new StatusChangeRequest(status, null, null));
  }

  private int statusOf(int id) {
    return controller.getInvoice(id).getBody().documentStatusId();
  }

  private int draft(int documentTypeId) {
    return controller.createInvoice(dto(documentTypeId, null, 100)).id();
  }

  private static InvoiceDto dto(int documentTypeId, Integer statusId, int price) {
    InvoiceItemDto item =
        TestFixtures.line("Beratung", BigDecimal.ONE, BigDecimal.valueOf(price))
            .unit("Std")
            .taxRate(new BigDecimal("19"))
            .build();
    LocalDate date = LocalDate.of(2026, 3, 1);
    return TestFixtures.invoiceDto(customerId)
        .invoiceDate(date)
        .dueDate(date.plusDays(14))
        .workStartDate(date)
        .documentStatusId(statusId)
        .documentTypeId(documentTypeId)
        .items(List.of(item))
        .build();
  }
}
