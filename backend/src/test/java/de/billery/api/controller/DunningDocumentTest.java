package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.DunningScenario;
import de.billery.TestFixtures;
import de.billery.TestStatus;
import de.billery.TestWiring;
import de.billery.api.dto.DunningDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentStateException;
import de.billery.document.DocumentType;
import de.billery.statistics.InvoiceStatistics;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

/**
 * A dunning letter (#70) as a document: it cannot be changed in any way, it never shows up as a
 * document of its own (lists, search, statistics), the invoice carries its stage, the {@code
 * dunningDue} filter suggests the next stage, and its PDF is named after the invoice.
 */
@TestDatabase
class DunningDocumentTest {

  private InvoiceController invoices;
  private DunningController dunnings;
  private int customerId;

  @BeforeEach
  void fresh() {
    customerId = DunningScenario.setUp("max@kunde.de");
    invoices = TestWiring.invoiceController();
    dunnings = TestWiring.dunningController();
  }

  @Test
  void aDunningCannotBeChangedInAnyWay() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customerId, 20);
    int id = dunnings.create(invoice.id(), DunningScenario.request(1, "5.00")).id();
    InvoiceDto dunning = invoices.getInvoice(id).getBody();
    assertNull(dunning.invoiceNumber(), "no number of its own");
    String frozen = TestWiring.invoiceRepository().findById(id).getRenderedHtml();

    assertCode("dunning.immutable", () -> invoices.updateInvoice(id, TestFixtures.update(dunning)));
    assertCode("dunning.notClonable", () -> invoices.cloneInvoice(id, Map.of()));
    assertCode(
        "dunning.onlyFromInvoice",
        () ->
            invoices.createInvoice(
                TestFixtures.invoiceDto(customerId).documentTypeId(DocumentType.DUNNING).build()));
    assertThrows(DocumentStateException.class, () -> invoices.deleteInvoice(id));
    assertThrows(DocumentStateException.class, () -> invoices.cancelInvoice(id));
    assertThrows(
        DocumentStateException.class,
        () -> TestWiring.lifecycleService().recordFullPayment(id, LocalDate.now()));
    assertEquals(
        400,
        TestStatus.of(
                () -> invoices.updateInvoiceStatus(id, new StatusChangeRequest(8, null, null)))
            .value(),
        "no status change");
    assertThrows(
        DocumentStateException.class,
        () -> TestWiring.templateController().cloneForDocument(id, null));

    assertEquals(frozen, TestWiring.invoiceRepository().findById(id).getRenderedHtml());
  }

  @Test
  void thePdfIsTheFrozenLetterNamedAfterStageInvoiceAndDate() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customerId, 20);
    int id = dunnings.create(invoice.id(), DunningScenario.request(1, null)).id();

    var response = invoices.downloadInvoicePdf(id);

    assertEquals(
        "attachment; filename=\"1_Mahnung_"
            + invoice.invoiceNumber()
            + "_"
            + LocalDate.now()
            + ".pdf\"",
        response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
    assertTrue(response.getBody().contentLength() > 0);
  }

  @Test
  void dunningsAreNeverListedButTheInvoiceCarriesItsStage() {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customerId, 20);
    DunningDto dunning = dunnings.create(invoice.id(), DunningScenario.request(0, null));

    List<InvoiceDto> all = page(null);
    assertEquals(List.of(invoice.id()), all.stream().map(InvoiceDto::id).toList());
    assertEquals(0, all.get(0).dunning().stage());
    assertEquals(dunning.dueDate(), all.get(0).dunning().dueDate());
    assertEquals(all.get(0), invoices.getInvoice(invoice.id()).getBody(), "list = single");
    assertEquals(List.of(invoice.id()), ids(page("overdue")));
    assertEquals(List.of(invoice.id()), ids(page("open")));
    assertEquals(
        List.of(invoice.id()),
        ids(
            TestWiring.customerDocumentsController()
                .documents(customerId, "invoices", 0, 20)
                .items()),
        "the customer's documents");
    assertTrue(
        TestWiring.searchController().search("Max").getBody().invoices().stream()
            .noneMatch(hit -> hit.id() == dunning.id()),
        "search");

    InvoiceStatistics statistics =
        invoices.getStatistics(LocalDate.now().minusYears(1).toString(), null).getBody();
    assertEquals(1, statistics.getTotalInvoiceCount(), "not counted as a document");
  }

  @Test
  void theNextStageIsDueOnceTheLastDeadlineHasPassed() {
    InvoiceDto none = DunningScenario.issuedInvoice(customerId, 20);
    InvoiceDto running = DunningScenario.issuedInvoice(customerId, 20);
    InvoiceDto lapsed = DunningScenario.issuedInvoice(customerId, 40);
    InvoiceDto last = DunningScenario.issuedInvoice(customerId, 40);
    InvoiceDto notDue = DunningScenario.issuedInvoice(customerId, -5);
    dunnings.create(running.id(), DunningScenario.request(0, null));
    dunnings.create(lapsed.id(), DunningScenario.request(0, null));
    dunnings.create(last.id(), DunningScenario.request(2, null));
    // The reminder of "lapsed" ran out: move its deadline into the past.
    TestWiring.jdbcClient()
        .sql("UPDATE invoice SET due_date = :past WHERE dunned_invoice_id = :id")
        .param("past", LocalDate.now().minusDays(1))
        .param("id", lapsed.id())
        .update();

    List<Integer> due = ids(page("dunningDue"));

    assertTrue(due.contains(none.id()), "never reminded");
    assertTrue(due.contains(lapsed.id()), "deadline passed");
    assertFalse(due.contains(running.id()), "deadline still running");
    assertFalse(due.contains(last.id()), "last stage reached");
    assertFalse(due.contains(notDue.id()), "not overdue");
    assertEquals(2, due.size());
  }

  private List<InvoiceDto> page(String status) {
    return invoices.getInvoicePage(0, 50, null, false, null, null, status).getBody().items();
  }

  private static List<Integer> ids(List<InvoiceDto> list) {
    return list.stream().map(InvoiceDto::id).sorted().toList();
  }

  private static void assertCode(String code, Runnable call) {
    DocumentStateException refused = assertThrows(DocumentStateException.class, call::run);
    assertEquals(code, refused.userMessage().code().code());
  }
}
