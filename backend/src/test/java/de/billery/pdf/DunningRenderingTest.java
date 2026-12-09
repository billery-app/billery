package de.billery.pdf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.data.Dunning;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.document.DunningStage;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** What a dunning adds to the render path ({@link DunningRendering}, #70); no database. */
class DunningRenderingTest {

  private static final Dunning DUNNING =
      new Dunning(
          7,
          3,
          DunningStage.FIRST,
          LocalDate.of(2026, 12, 6),
          LocalDate.of(2026, 12, 13),
          new BigDecimal("5.00"),
          new BigDecimal("2.50"),
          new BigDecimal("1234.50"),
          "RE-\"2026\"-001",
          LocalDate.of(2026, 10, 1),
          LocalDate.of(2026, 10, 15),
          null);

  @Test
  void plainTextGetsTheDunningValuesAndKeepsTheOtherVariables() {
    String text =
        "{{ mahnstufe }} zu {{bezug_rechnungsnummer}} vom {{bezug_rechnungsdatum}} (fällig"
            + " {{bezug_faelligkeitsdatum}}): {{offener_betrag}} + {{bisherige_mahngebuehren}}"
            + " + {{mahngebuehr}} = {{mahnbetrag}} = {{betrag}}, {{kunde}}";

    assertEquals(
        "1. Mahnung zu RE-\"2026\"-001 vom 01.10.2026 (fällig 15.10.2026): 1.234,50 € + 2,50 €"
            + " + 5,00 € = 1.242,00 € = 1.242,00 €, {{kunde}}",
        DunningRendering.resolve(DUNNING, text));
  }

  @Test
  void blockValuesAreJsonEscapedSoTheTemplateStillParses() throws Exception {
    InvoiceTemplate template = new InvoiceTemplate();
    template.setBlocks(
        "[{\"type\":\"notes\",\"data\":{\"content\":\"{{bezug_rechnungsnummer}}\"}}]");

    InvoiceTemplate resolved = DunningRendering.withValues(DUNNING, template);

    assertEquals(
        "RE-\"2026\"-001",
        new ObjectMapper()
            .readTree(resolved.getBlocks())
            .get(0)
            .get("data")
            .get("content")
            .asText());
    assertTrue(template.getBlocks().contains("{{bezug_rechnungsnummer}}"), "a copy");
  }

  @Test
  void theRenderCopyCarriesTheInvoiceNumberAndOtherDocumentsPassThrough() {
    Invoice doc = new Invoice();
    doc.setId(7);
    doc.setDocumentTypeId(7);
    doc.setNotes("Brief");

    Invoice copy = DunningRendering.renderCopy(DUNNING, doc);

    assertEquals("RE-\"2026\"-001", copy.getFormattedInvoiceNumber());
    assertEquals("Brief", copy.getNotes());
    assertSame(doc, DunningRendering.renderCopy(null, doc));
    assertEquals("{{mahnstufe}}", DunningRendering.resolve(null, "{{mahnstufe}}"));
    InvoiceTemplate template = new InvoiceTemplate();
    assertSame(template, DunningRendering.withValues(null, template));
  }

  @Test
  void theEditorPreviewShowsSampleValues() {
    InvoiceTemplate template = new InvoiceTemplate();
    template.setBlocks("[{\"data\":{\"invoiceTitle\":\"{{mahnstufe}} {{mahnbetrag}}\"}}]");

    assertTrue(
        DunningRendering.withSampleValues(template).getBlocks().contains("1. Mahnung 305,00 €"));
  }
}
