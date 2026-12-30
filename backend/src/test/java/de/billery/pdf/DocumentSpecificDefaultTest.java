package de.billery.pdf;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.controller.InvoiceTemplateController;
import de.billery.api.dto.InvoiceTemplateDto;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.db.TestDatabase;
import de.billery.repository.InvoiceTemplateRepository;
import org.junit.jupiter.api.Test;

/**
 * Data written before #186 can flag a document-specific layout as the default of its type. The
 * editor ({@code GET /api/templates/default/{type}}) and the PDF must then still agree on one
 * usable company template.
 */
@TestDatabase
class DocumentSpecificDefaultTest {

  private static final String BLOCKS =
      "[{\"id\":\"t\",\"type\":\"header\",\"order\":0,"
          + "\"data\":{\"companyName\":\"X\"},\"config\":{\"layout\":\"logo-left\"}}]";

  private static InvoiceTemplate seed(String name, boolean documentSpecific) {
    InvoiceTemplate template = new InvoiceTemplate();
    template.setName(name);
    template.setDocumentTypeId(1);
    template.setBlocks(BLOCKS);
    template.setDefault(false);
    template.setDocumentSpecific(documentSpecific);
    return TestWiring.templateRepository().save(template);
  }

  @Test
  void editorAndPdfUseTheSameCompanyTemplateWhenALayoutIsFlaggedDefault() {
    InvoiceTemplateRepository templates = TestWiring.templateRepository();
    seed("B Firma", false);
    seed("A Firma", false);
    InvoiceTemplate layout = seed("[doc #9] B Firma", true);
    // The contradictory state the old set-default left behind, written past the API.
    TestWiring.jdbcClient()
        .sql("UPDATE invoice_template SET is_default = 1 WHERE id = :id")
        .param("id", layout.getId())
        .update();
    assertTrue(templates.findById(layout.getId()).isDefault(), "precondition: legacy data");

    Invoice invoice = new Invoice();
    invoice.setCustomerId(TestWiring.customerRepository().save(TestFixtures.customer()).getId());
    invoice.setInvoiceDate("2024-01-01");
    invoice.setDocumentTypeId(1);
    TestWiring.invoiceRepository().save(invoice);

    InvoiceTemplateController controller = TestWiring.templateController();
    InvoiceTemplateDto editorDefault = controller.getDefaultTemplate(1).getBody();
    InvoiceTemplate pdfTemplate = TestWiring.pdfGenerator().loadTemplateForInvoice(invoice);

    assertNotNull(editorDefault, "the editor gets a default");
    assertNotEquals(
        layout.getId(), editorDefault.id(), "the editor does not start from a document's layout");
    assertNotEquals(Boolean.TRUE, editorDefault.documentSpecific(), "a company template");
    assertFalse(pdfTemplate.isDocumentSpecific(), "the PDF uses a company template");
    assertEquals(
        pdfTemplate.getId(), editorDefault.id(), "editor and PDF start from the same template");
  }
}
