package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.TextSnippetDto;
import de.billery.api.error.ApiException;
import de.billery.db.TestDatabase;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The settings catalog and the filtered field pickers see the same rows. */
@TestDatabase
class TextSnippetControllerTest {
  private static TextSnippetDto greeting(String name, String text) {
    return new TextSnippetDto(null, name, text, true, true, false, false);
  }

  @Test
  void filtersBeforePagingAndKeepsSpacing() {
    var api = TestWiring.snippets();
    var last = api.createSnippet(greeting(" Z ", " {{ kunde }}\n{{invoice_number}} "));
    var first = api.createSnippet(greeting("A", "Hi"));
    assertTrue(api.listSnippets("documentNotes", 0, 1).hasNext());
    assertEquals(List.of(first), api.listSnippets("documentNotes", 0, 1).items());
    assertEquals(List.of(last), api.listSnippets("lineDescription", 1, 1).items());
    assertEquals("Z", last.name());
    assertEquals(" {{ kunde }}\n{{invoice_number}} ", last.text());
    assertFalse(api.listSnippets("", 1, 1).hasNext());
    assertTrue(api.listSnippets("mail", 0, 1).items().isEmpty());
    var changed =
        api.updateSnippet(
            last.id(),
            new TextSnippetDto(first.id(), "New", "{{mahnstufe}}", false, false, true, true));
    assertEquals(last.id(), changed.id());
    assertEquals(List.of(changed), api.listSnippets("mail", 0, 1).items());
    assertEquals(List.of(changed), api.listSnippets("freeText", 0, 1).items());
    assertEquals(List.of(first), api.listSnippets("documentNotes", 0, 10).items());
    api.deleteSnippet(last.id());
    assertEquals(
        404, assertThrows(ApiException.class, () -> api.deleteSnippet(last.id())).status().value());
    assertEquals(
        404,
        assertThrows(ApiException.class, () -> api.updateSnippet(last.id(), first))
            .status()
            .value());
  }

  @Test
  void issuedNotesAndTheirHtmlAreIndependentOfTheCatalog() {
    TestFixtures.saveDefaultTemplates(
        """
        [{"id":"n","type":"notes","order":0,"data":{"content":"{{notizen}}"},"config":{}}]
        """);
    TestWiring.ownerRepository().save(TestFixtures.owner());
    int customer = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    var api = TestWiring.snippets();
    var source = api.createSnippet(greeting("Intro", "Original & Co."));
    var draft =
        TestWiring.invoiceController()
            .createInvoice(
                TestFixtures.invoiceDto(customer)
                    .notes(source.text())
                    .items(
                        List.of(
                            TestFixtures.line(
                                    "Service", java.math.BigDecimal.ONE, java.math.BigDecimal.TEN)
                                .build()))
                    .build());
    TestWiring.lifecycleService().issue(draft.id());
    var invoices = TestWiring.invoiceRepository();
    String html = invoices.findById(draft.id()).getRenderedHtml();
    assertTrue(html.contains("Original &amp; Co."));
    api.updateSnippet(source.id(), greeting("Intro", "Changed"));
    api.deleteSnippet(source.id());
    var issued = invoices.findById(draft.id());
    assertEquals(source.text(), issued.getNotes());
    assertEquals(html, issued.getRenderedHtml());
  }

  @Test
  void rejectsBadInputBeforeWriting() {
    var api = TestWiring.snippets();
    var original = api.createSnippet(greeting("A", "Hello"));
    for (var bad :
        List.of(
            greeting(" ", "Hello"),
            greeting("x".repeat(121), "Hello"),
            greeting("B", " "),
            new TextSnippetDto(null, "B", "Text", false, false, false, false),
            greeting("B", "{{kunde}} {{kund}}"),
            greeting("B", "{{}}"),
            greeting("B", "{{kunde"))) {
      assertEquals(
          400, assertThrows(ApiException.class, () -> api.createSnippet(bad)).status().value());
      assertEquals(
          400,
          assertThrows(ApiException.class, () -> api.updateSnippet(original.id(), bad))
              .status()
              .value());
    }
    assertThrows(ApiException.class, () -> api.listSnippets("", -1, 1));
    assertThrows(ApiException.class, () -> api.listSnippets("", 0, 101));
    assertThrows(ApiException.class, () -> api.listSnippets("other", 0, 1));
    assertEquals(List.of(original), api.listSnippets("", 0, 10).items());
  }
}
