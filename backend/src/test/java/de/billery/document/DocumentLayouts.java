package de.billery.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.controller.InvoiceTemplateController.CloneForDocumentRequest;
import de.billery.api.dto.InvoiceTemplateDto;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import java.util.Map;

/**
 * Test support for the layout "Nur für dieses Dokument" (#185): gives a document its own layout
 * through the real endpoints, changes a layout through {@code PUT /api/templates/{id}} and checks
 * what a document is bound to after reloading it from the database.
 */
public final class DocumentLayouts {

  /** Marker of the type default templates; a document showing it lost its own layout. */
  public static final String DEFAULT_MARKER = "TYPE_DEFAULT_LAYOUT";

  private DocumentLayouts() {}

  /**
   * Blocks with one header whose company name is the marker, so the rendered HTML shows it.
   *
   * @param marker the distinguishing text
   * @return the blocks JSON
   */
  public static String blocks(String marker) {
    return "[{\"id\":\"h\",\"type\":\"header\",\"order\":0,\"data\":{\"companyName\":\""
        + marker
        + "\"},\"config\":{\"layout\":\"logo-left\"}}]";
  }

  /** A company with owner, default templates of the types 1 to 4 and one customer; its id. */
  public static int company() {
    TestFixtures.saveDefaultTemplates(blocks(DEFAULT_MARKER));
    TestWiring.ownerRepository().save(TestFixtures.owner());
    return TestWiring.customerRepository().save(TestFixtures.customer()).getId();
  }

  /**
   * Gives the document its own layout as "Anpassen…" does ({@code POST
   * /api/templates/from-document/{id}}), then stores the marker's blocks in it ({@code PUT}).
   *
   * @param documentId the document
   * @param marker the distinguishing text of its layout
   * @return the id of the document's own layout
   */
  public static int customize(int documentId, String marker) {
    Map<String, Object> body =
        TestWiring.templateController()
            .cloneForDocument(documentId, new CloneForDocumentRequest(null, null))
            .getBody();
    assertNotNull(body, "the clone endpoint answers with the new id");
    int templateId = (Integer) body.get("id");
    put(templateId, marker);
    assertEquals(
        templateId,
        TestWiring.invoiceRepository().findById(documentId).getTemplateId(),
        "the document is bound to its new layout");
    return templateId;
  }

  /**
   * Changes a layout through {@code PUT /api/templates/{id}}, keeping everything but the blocks.
   *
   * @param templateId the layout
   * @param marker the new distinguishing text
   */
  public static void put(int templateId, String marker) {
    InvoiceTemplate current = TestWiring.templateRepository().findById(templateId);
    assertNotNull(current, "layout " + templateId + " exists before the PUT");
    TestWiring.templateController()
        .updateTemplate(
            templateId,
            new InvoiceTemplateDto(
                templateId,
                current.getName(),
                current.getDocumentTypeId(),
                current.getHtmlContent(),
                current.getCssContent(),
                current.getHeaderHtml(),
                current.getFooterHtml(),
                false,
                current.getMarginTopMm(),
                current.getMarginBottomMm(),
                current.getMarginLeftMm(),
                current.getMarginRightMm(),
                null,
                null,
                blocks(marker),
                current.isDocumentSpecific()));
  }

  /** Deletes a document through {@code DELETE /api/invoices/{id}}. */
  public static void delete(int documentId) {
    TestWiring.invoiceController().deleteInvoice(documentId);
  }

  /** The stored blocks of a layout (asserting that its row exists). */
  public static String storedBlocks(int templateId) {
    InvoiceTemplate template = TestWiring.templateRepository().findById(templateId);
    assertNotNull(template, "layout row " + templateId + " exists");
    return template.getBlocks();
  }

  /**
   * Reloads the document and checks that it still exists, is bound to exactly the expected layout,
   * that this layout row still exists as a document-specific layout with exactly the expected
   * blocks, and that the renderer uses it.
   *
   * @param documentId the document
   * @param templateId the layout id captured before the operation
   * @param blocks the blocks captured before the operation (or written by the PUT)
   * @param marker the marker these blocks render
   * @param what names the document in the messages
   */
  public static void assertBound(
      int documentId, int templateId, String blocks, String marker, String what) throws Exception {
    Invoice row = TestWiring.invoiceRepository().findById(documentId);
    assertNotNull(row, what + ": the document row still exists");
    assertNotNull(row.getTemplateId(), what + ": the document still has a layout (not null)");
    assertEquals(templateId, row.getTemplateId(), what + ": bound to exactly its own layout");
    InvoiceTemplate template = TestWiring.templateRepository().findById(templateId);
    assertNotNull(template, what + ": its layout row " + templateId + " still exists");
    assertTrue(template.isDocumentSpecific(), what + ": its layout stays document-specific");
    assertEquals(blocks, template.getBlocks(), what + ": its layout content is unchanged");
    InvoiceTemplate used = TestWiring.templateRepository().findForDocument(row);
    assertEquals(templateId, used.getId(), what + ": the renderer uses its own layout");
    String html = TestWiring.pdfGenerator().generateInvoiceHtml(row);
    assertTrue(html.contains(marker), what + ": rendered with " + marker);
    assertFalse(html.contains(DEFAULT_MARKER), what + ": not rendered with the default template");
  }

  /** The number of stored templates, document-specific ones included. */
  public static int templateCount() {
    return TestWiring.templateRepository().findAllIncludingDocumentSpecific().size();
  }
}
