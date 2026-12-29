package de.billery.document;

import static de.billery.TestMoney.bd;
import static de.billery.document.DocumentLayouts.assertBound;
import static de.billery.document.DocumentLayouts.blocks;
import static de.billery.document.DocumentLayouts.storedBlocks;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.InvoiceDto;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.db.TestDatabase;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A copied invoice draft or editable offer gets its own layout "Nur für dieses Dokument" (#185):
 * same look, separate template row, so changing ({@code PUT /api/templates/{id}}) or deleting
 * ({@code DELETE /api/invoices/{id}}) one side never touches the other. A chosen company template
 * stays shared.
 */
@TestDatabase
class CopiedDocumentLayoutTest {

  private static final String ORIGINAL = "ORIGINAL_OWN_LAYOUT";
  private static final String CHANGED = "CHANGED_OWN_LAYOUT";

  private int customerId;

  @BeforeEach
  void company() {
    customerId = DocumentLayouts.company();
  }

  /** A fresh draft of the type with its own layout showing {@link #ORIGINAL}; its id. */
  private int sourceWithOwnLayout(int type) {
    int id = create(type, null);
    DocumentLayouts.customize(id, ORIGINAL);
    return id;
  }

  private int create(int type, Integer templateId) {
    InvoiceDto dto =
        TestWiring.invoiceController()
            .createInvoice(
                TestFixtures.invoiceDto(customerId)
                    .documentTypeId(type)
                    .templateId(templateId)
                    .items(List.of(TestFixtures.line("Leistung", bd(1), bd(100)).build()))
                    .build());
    return dto.id();
  }

  /** Duplicates through {@code POST /api/invoices/{id}/clone}; the copy's id. */
  private static int duplicate(int sourceId) {
    InvoiceDto copy =
        TestWiring.invoiceController().cloneInvoice(sourceId, new HashMap<>()).getBody();
    assertNotNull(copy, "the clone endpoint answers with the copy");
    return copy.id();
  }

  private static Integer templateOf(int documentId) {
    Invoice row = TestWiring.invoiceRepository().findById(documentId);
    assertNotNull(row, "document row " + documentId + " exists");
    return row.getTemplateId();
  }

  @ParameterizedTest(name = "document type {0}")
  @ValueSource(ints = {DocumentType.INVOICE, DocumentType.OFFER})
  void aCopyStartsWithItsOwnLayoutOfTheSameLook(int type) throws Exception {
    int source = sourceWithOwnLayout(type);
    int sourceTemplate = templateOf(source);
    String sourceBlocks = storedBlocks(sourceTemplate);
    int templatesBefore = DocumentLayouts.templateCount();

    int copy = duplicate(source);

    Integer copyTemplate = templateOf(copy);
    assertNotNull(copyTemplate, "the copy has a layout of its own, not none");
    assertNotEquals(sourceTemplate, copyTemplate, "the copy has a separate layout row");
    assertEquals(templatesBefore + 1, DocumentLayouts.templateCount(), "one new layout row");
    assertBound(copy, copyTemplate, sourceBlocks, ORIGINAL, "copy");
    assertBound(source, sourceTemplate, sourceBlocks, ORIGINAL, "source");
  }

  /**
   * Changes one side's layout through PUT; the other side keeps its layout. {@code changeCopy} true
   * changes the copy's layout, false the original's.
   */
  @ParameterizedTest(name = "type {0}, change copy {1}")
  @CsvSource({"1,true", "1,false", "2,true", "2,false"})
  void changingOneSideLeavesTheOtherSideAsItIs(int type, boolean changeCopy) throws Exception {
    int source = sourceWithOwnLayout(type);
    int copy = duplicate(source);
    int sourceTemplate = templateOf(source);
    int copyTemplate = templateOf(copy);
    String sourceBlocks = storedBlocks(sourceTemplate);
    String copyBlocks = storedBlocks(copyTemplate);

    int changed = changeCopy ? copy : source;
    int changedTemplate = changeCopy ? copyTemplate : sourceTemplate;
    int other = changeCopy ? source : copy;
    int otherTemplate = changeCopy ? sourceTemplate : copyTemplate;
    String otherBlocks = changeCopy ? sourceBlocks : copyBlocks;

    DocumentLayouts.put(changedTemplate, CHANGED);

    assertBound(other, otherTemplate, otherBlocks, ORIGINAL, "unchanged side");
    assertBound(changed, changedTemplate, blocks(CHANGED), CHANGED, "changed side");
  }

  /**
   * Deletes one side; the other keeps its layout row and content. {@code deleteCopy} true deletes
   * the copy first, false the original.
   */
  @ParameterizedTest(name = "type {0}, delete copy {1}")
  @CsvSource({"1,true", "1,false", "2,true", "2,false"})
  void deletingOneSideKeepsTheLayoutOfTheOther(int type, boolean deleteCopy) throws Exception {
    int source = sourceWithOwnLayout(type);
    int copy = duplicate(source);
    int sourceTemplate = templateOf(source);
    int copyTemplate = templateOf(copy);
    String sourceBlocks = storedBlocks(sourceTemplate);
    String copyBlocks = storedBlocks(copyTemplate);

    int deleted = deleteCopy ? copy : source;
    int survivor = deleteCopy ? source : copy;
    int survivorTemplate = deleteCopy ? sourceTemplate : copyTemplate;
    String survivorBlocks = deleteCopy ? sourceBlocks : copyBlocks;

    DocumentLayouts.delete(deleted);

    assertNull(TestWiring.invoiceRepository().findById(deleted), "the deleted draft is gone");
    assertBound(survivor, survivorTemplate, survivorBlocks, ORIGINAL, "surviving side");
  }

  @Test
  void aChosenCompanyTemplateStaysSharedAndIsNotCopied() throws Exception {
    InvoiceTemplate company = new InvoiceTemplate();
    company.setName("Firmenvorlage");
    company.setDocumentTypeId(DocumentType.INVOICE);
    company.setDefault(false);
    company.setDocumentSpecific(false);
    company.setBlocks(blocks("COMPANY"));
    TestWiring.templateRepository().save(company);
    int source = create(DocumentType.INVOICE, company.getId());
    assertEquals(company.getId(), templateOf(source), "the company template is chosen");
    int templatesBefore = DocumentLayouts.templateCount();

    int copy = duplicate(source);

    assertEquals(company.getId(), templateOf(copy), "the copy uses the same company template");
    assertEquals(templatesBefore, DocumentLayouts.templateCount(), "no template row is copied");

    DocumentLayouts.delete(copy);

    InvoiceTemplate kept = TestWiring.templateRepository().findById(company.getId());
    assertNotNull(kept, "deleting the copy never deletes a company template");
    assertTrue(!kept.isDocumentSpecific(), "it stays a company template");
    assertEquals(blocks("COMPANY"), kept.getBlocks());
    assertEquals(company.getId(), templateOf(source), "the original still uses it");
  }
}
