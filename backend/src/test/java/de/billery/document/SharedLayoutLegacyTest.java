package de.billery.document;

import static de.billery.document.DocumentLayouts.assertBound;
import static de.billery.document.DocumentLayouts.blocks;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import de.billery.TestWiring;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.db.Database;
import de.billery.db.DatabaseMigration;
import de.billery.db.TestDatabase;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Layouts "Nur für dieses Dokument" that documents already share from before #185 (two drafts and
 * an issued invoice copied from one another): deleting a draft keeps the layout while another
 * document uses it, and the start of an installed (desktop) database gives every document its own
 * layout row of the same content, without touching the issued invoice's frozen snapshot.
 */
@TestDatabase
class SharedLayoutLegacyTest {

  private static final String LEGACY = "LEGACY_SHARED_LAYOUT";
  private static final String CHANGED = "LEGACY_CHANGED_LAYOUT";
  private static final String FROZEN = "<html><body>FROZEN_SNAPSHOT_OF_ISSUED</body></html>";

  private int customerId;
  private int sharedTemplate;
  private String legacyBlocks;
  private int draftA;
  private int draftB;
  private int issued;

  /** Two drafts and an issued invoice bound to one shared document-specific layout. */
  @BeforeEach
  void sharedLayoutFromBeforeTheFix() {
    customerId = DocumentLayouts.company();
    InvoiceTemplate shared = new InvoiceTemplate();
    shared.setName("Nur für dieses Dokument");
    shared.setDocumentTypeId(DocumentType.INVOICE);
    shared.setDefault(false);
    shared.setDocumentSpecific(true);
    shared.setBlocks(blocks(LEGACY));
    TestWiring.templateRepository().save(shared);
    sharedTemplate = shared.getId();
    legacyBlocks = DocumentLayouts.storedBlocks(sharedTemplate);
    draftA = save(DocumentStatus.DRAFT, "", null);
    draftB = save(DocumentStatus.DRAFT, "", null);
    issued = save(DocumentStatus.SENT, "RE-LEGACY-1", FROZEN);
  }

  private int save(int status, String number, String snapshot) {
    Invoice invoice = new Invoice();
    invoice.setCustomerId(customerId);
    invoice.setInvoiceDate("2026-11-02");
    invoice.setDocumentTypeId(DocumentType.INVOICE);
    invoice.setDocumentStatusId(status);
    invoice.setDocumentNumber(number);
    invoice.setTemplateId(sharedTemplate);
    invoice.setRenderedHtml(snapshot);
    TestWiring.invoiceRepository().save(invoice);
    return invoice.getId();
  }

  private static Integer templateOf(int documentId) {
    Invoice row = TestWiring.invoiceRepository().findById(documentId);
    assertNotNull(row, "document row " + documentId + " exists");
    return row.getTemplateId();
  }

  private void assertIssuedIntact(int templateId, String what) throws Exception {
    assertBound(issued, templateId, legacyBlocks, LEGACY, what + ": issued invoice");
    assertEquals(
        FROZEN,
        TestWiring.invoiceRepository().findById(issued).getRenderedHtml(),
        what + ": the issued invoice keeps its frozen snapshot");
  }

  /** Startup of an installed desktop database (H2); the step is H2's. */
  private static void startup() {
    assumeTrue(Database.getUrl().startsWith("jdbc:h2:"), "the startup step is H2's (desktop)");
    DatabaseMigration.runMigrations();
  }

  /** Runs the startup twice and returns the layout ids captured after the first one. */
  private Map<Integer, Integer> separatedTwice() throws Exception {
    startup();
    Map<Integer, Integer> ids = new HashMap<>();
    for (int document : new int[] {draftA, draftB, issued}) {
      Integer id = templateOf(document);
      assertNotNull(id, "document " + document + " keeps a layout after the startup");
      ids.put(document, id);
    }
    startup();
    for (Map.Entry<Integer, Integer> entry : ids.entrySet()) {
      assertEquals(entry.getValue(), templateOf(entry.getKey()), "a second startup changes no id");
    }
    return ids;
  }

  @ParameterizedTest(name = "delete draft {0} first")
  @ValueSource(strings = {"A", "B"})
  void deletingASharedDraftKeepsTheLayoutWhileAnotherDocumentUsesIt(String first) throws Exception {
    int deleted = "A".equals(first) ? draftA : draftB;
    int other = "A".equals(first) ? draftB : draftA;

    DocumentLayouts.delete(deleted);

    assertNull(TestWiring.invoiceRepository().findById(deleted), "the first draft is gone");
    assertBound(other, sharedTemplate, legacyBlocks, LEGACY, "other draft");
    assertIssuedIntact(sharedTemplate, "after the first deletion");

    DocumentLayouts.delete(other);

    assertNull(TestWiring.invoiceRepository().findById(other), "the last draft is gone");
    assertIssuedIntact(sharedTemplate, "after the last draft's deletion");
  }

  @Test
  void startupGivesEveryDocumentItsOwnLayoutOfTheSameContent() throws Exception {
    Map<Integer, Integer> ids = separatedTwice();

    int a = ids.get(draftA);
    int b = ids.get(draftB);
    int c = ids.get(issued);
    assertNotEquals(a, b, "the two drafts no longer share a layout");
    assertNotEquals(a, c, "draft A and the issued invoice no longer share a layout");
    assertNotEquals(b, c, "draft B and the issued invoice no longer share a layout");
    for (Invoice invoice : TestWiring.invoiceRepository().findAll()) {
      if (invoice.getId() != draftA && invoice.getTemplateId() != null) {
        assertNotEquals(a, invoice.getTemplateId(), "layout of A is referenced only by A");
      }
      if (invoice.getId() != draftB && invoice.getTemplateId() != null) {
        assertNotEquals(b, invoice.getTemplateId(), "layout of B is referenced only by B");
      }
      if (invoice.getId() != issued && invoice.getTemplateId() != null) {
        assertNotEquals(c, invoice.getTemplateId(), "layout of the issued one only by it");
      }
    }
    assertBound(draftA, a, legacyBlocks, LEGACY, "draft A");
    assertBound(draftB, b, legacyBlocks, LEGACY, "draft B");
    assertIssuedIntact(c, "after two startups");
  }

  @ParameterizedTest(name = "change draft {0}")
  @ValueSource(strings = {"A", "B"})
  void afterStartupChangingOneDraftLeavesTheOthers(String which) throws Exception {
    Map<Integer, Integer> ids = separatedTwice();
    int changed = "A".equals(which) ? draftA : draftB;
    int other = "A".equals(which) ? draftB : draftA;

    DocumentLayouts.put(ids.get(changed), CHANGED);

    assertBound(other, ids.get(other), legacyBlocks, LEGACY, "other draft");
    assertIssuedIntact(ids.get(issued), "after the change");
    assertBound(changed, ids.get(changed), blocks(CHANGED), CHANGED, "changed draft");
  }

  @ParameterizedTest(name = "delete draft {0} first")
  @ValueSource(strings = {"A", "B"})
  void afterStartupDeletingTheDraftsKeepsTheOthers(String first) throws Exception {
    Map<Integer, Integer> ids = separatedTwice();
    int deleted = "A".equals(first) ? draftA : draftB;
    int other = "A".equals(first) ? draftB : draftA;

    DocumentLayouts.delete(deleted);

    assertNull(TestWiring.invoiceRepository().findById(deleted), "the first draft is gone");
    assertBound(other, ids.get(other), legacyBlocks, LEGACY, "other draft");
    assertIssuedIntact(ids.get(issued), "after the first deletion");

    DocumentLayouts.delete(other);

    assertNull(TestWiring.invoiceRepository().findById(other), "the last draft is gone");
    assertIssuedIntact(ids.get(issued), "after the last draft's deletion");
  }
}
