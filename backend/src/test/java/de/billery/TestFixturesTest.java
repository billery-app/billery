package de.billery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.InvoiceItemDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The defaults the other tests rely on (#84): a change here changes what they test. */
class TestFixturesTest {

  @Test
  void aNewDocumentIsAnInvoiceOfTodayDueInFourteenDays() {
    InvoiceDto draft = TestFixtures.invoiceDto(7).build();
    LocalDate today = LocalDate.now();
    assertEquals(7, draft.customerId());
    assertEquals(today, draft.invoiceDate());
    assertEquals(today.plusDays(14), draft.dueDate());
    assertEquals(today, draft.workStartDate());
    assertEquals(0, new BigDecimal("19").compareTo(draft.taxRate()));
    assertEquals(1, draft.documentTypeId());
    assertEquals(List.of(), draft.items());
    assertFalse(draft.archived());
    assertNull(draft.id());
    assertNull(draft.invoiceNumber(), "the server gives the number");
    assertNull(draft.documentStatusId());
  }

  @Test
  void aStoredDocumentIsSentBackWithOnlyTheChangedFields() {
    InvoiceDto stored =
        TestFixtures.invoiceDto(3).id(42).invoiceNumber("RE-2026-001").notes("alt").build();
    InvoiceDto changed = TestFixtures.invoiceDto(stored).notes("neu").build();
    assertEquals(42, changed.id());
    assertEquals("RE-2026-001", changed.invoiceNumber());
    assertEquals("neu", changed.notes());
    assertEquals(stored.dueDate(), changed.dueDate());
  }

  @Test
  void aLineIsAFreeArticleLine() {
    InvoiceItemDto line =
        TestFixtures.line("Kabel", BigDecimal.ONE, new BigDecimal("2.50")).build();
    assertEquals("article", line.itemType());
    assertEquals(0, line.itemId());
    assertEquals("Stk", line.unit());
    assertEquals(0, new BigDecimal("2.50").compareTo(line.unitPrice()));
    assertEquals(List.of(), line.children());
    assertNull(line.taxRate(), "the document's default rate");
  }

  @Test
  void masterDataAreCompleteEnoughForAnEInvoice() {
    var owner = TestFixtures.owner();
    assertTrue(!owner.getCompanyName().isEmpty() && !owner.getIban().isEmpty());
    assertTrue(!owner.getTaxId().isEmpty() && !owner.getEmail().isEmpty());
    var customer = TestFixtures.customer();
    assertEquals("Test", customer.getFirstName());
    assertEquals("Musterstadt", customer.getCity());
  }
}
