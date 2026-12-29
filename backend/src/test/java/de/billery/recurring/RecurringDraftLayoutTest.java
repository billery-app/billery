package de.billery.recurring;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentLayouts;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Every draft of a recurring plan gets its own layout "Nur für dieses Dokument" (#185): two drafts
 * of one plan (January and February) and the plan's source never share a template row, so a {@code
 * PUT /api/templates/{id}} or a {@code DELETE /api/invoices/{id}} of one draft leaves the other
 * draft and the source as they are. A chosen company template stays shared.
 */
@TestDatabase
class RecurringDraftLayoutTest {

  private static final String ORIGINAL = "SERIES_OWN_LAYOUT";
  private static final String CHANGED = "SERIES_CHANGED_LAYOUT";
  private static final LocalDate JANUARY = LocalDate.of(2027, 1, 1);
  private static final LocalDate FEBRUARY = LocalDate.of(2027, 2, 1);

  private int customerId;

  @BeforeEach
  void company() {
    customerId = DocumentLayouts.company();
  }

  private int createSource(Integer templateId) {
    return TestWiring.invoiceController()
        .createInvoice(
            TestFixtures.invoiceDto(customerId)
                .invoiceDate(LocalDate.of(2026, 12, 1))
                .dueDate(LocalDate.of(2026, 12, 15))
                .templateId(templateId)
                .items(List.of(TestFixtures.line("Wartung", bd(1), bd(100)).build()))
                .build())
        .id();
  }

  /** Runs a monthly plan of the source until both drafts (January, February) exist. */
  private static List<Invoice> twoDrafts(int sourceId) {
    RecurringInvoiceService service = TestWiring.recurringInvoiceService();
    service.create(sourceId, 1, JANUARY, null);
    assertEquals(2, service.createDueDrafts(FEBRUARY), "January and February");
    List<Invoice> drafts =
        TestWiring.invoiceRepository().findAll().stream()
            .filter(i -> i.getId() != sourceId)
            .sorted(Comparator.comparing(Invoice::getInvoiceDate))
            .toList();
    assertEquals(2, drafts.size());
    assertEquals(JANUARY.toString(), drafts.get(0).getInvoiceDate());
    assertEquals(FEBRUARY.toString(), drafts.get(1).getInvoiceDate());
    return drafts;
  }

  private static Integer templateOf(int documentId) {
    Invoice row = TestWiring.invoiceRepository().findById(documentId);
    assertNotNull(row, "document row " + documentId + " exists");
    return row.getTemplateId();
  }

  @Test
  void eachDraftStartsWithItsOwnLayoutOfTheSameLook() throws Exception {
    int source = createSource(null);
    int sourceTemplate = DocumentLayouts.customize(source, ORIGINAL);
    String blocks = DocumentLayouts.storedBlocks(sourceTemplate);

    List<Invoice> drafts = twoDrafts(source);

    Integer january = templateOf(drafts.get(0).getId());
    Integer february = templateOf(drafts.get(1).getId());
    assertNotNull(january, "the January draft has a layout of its own, not none");
    assertNotNull(february, "the February draft has a layout of its own, not none");
    assertNotEquals(sourceTemplate, january, "January does not share the source's layout");
    assertNotEquals(sourceTemplate, february, "February does not share the source's layout");
    assertNotEquals(january, february, "the two drafts do not share a layout");
    DocumentLayouts.assertBound(drafts.get(0).getId(), january, blocks, ORIGINAL, "January");
    DocumentLayouts.assertBound(drafts.get(1).getId(), february, blocks, ORIGINAL, "February");
    DocumentLayouts.assertBound(source, sourceTemplate, blocks, ORIGINAL, "source");
  }

  /** Changes the layout of one draft (January or February first) while both drafts exist. */
  @ParameterizedTest(name = "change the draft of month {0}")
  @ValueSource(ints = {1, 2})
  void changingOneDraftLeavesTheOtherDraftAndTheSource(int month) throws Exception {
    int source = createSource(null);
    int sourceTemplate = DocumentLayouts.customize(source, ORIGINAL);
    List<Invoice> drafts = twoDrafts(source);
    int changed = drafts.get(month - 1).getId();
    int other = drafts.get(2 - month).getId();
    int changedTemplate = templateOf(changed);
    int otherTemplate = templateOf(other);
    String sourceBlocks = DocumentLayouts.storedBlocks(sourceTemplate);
    String otherBlocks = DocumentLayouts.storedBlocks(otherTemplate);

    DocumentLayouts.put(changedTemplate, CHANGED);

    DocumentLayouts.assertBound(other, otherTemplate, otherBlocks, ORIGINAL, "other draft");
    DocumentLayouts.assertBound(source, sourceTemplate, sourceBlocks, ORIGINAL, "source");
    DocumentLayouts.assertBound(
        changed, changedTemplate, DocumentLayouts.blocks(CHANGED), CHANGED, "changed draft");
  }

  /** Deletes one draft (January or February first) while both drafts exist. */
  @ParameterizedTest(name = "delete the draft of month {0}")
  @ValueSource(ints = {1, 2})
  void deletingOneDraftKeepsTheLayoutOfTheOtherDraftAndTheSource(int month) throws Exception {
    int source = createSource(null);
    int sourceTemplate = DocumentLayouts.customize(source, ORIGINAL);
    List<Invoice> drafts = twoDrafts(source);
    int deleted = drafts.get(month - 1).getId();
    int other = drafts.get(2 - month).getId();
    int otherTemplate = templateOf(other);
    String sourceBlocks = DocumentLayouts.storedBlocks(sourceTemplate);
    String otherBlocks = DocumentLayouts.storedBlocks(otherTemplate);

    DocumentLayouts.delete(deleted);

    assertNull(TestWiring.invoiceRepository().findById(deleted), "the deleted draft is gone");
    DocumentLayouts.assertBound(other, otherTemplate, otherBlocks, ORIGINAL, "other draft");
    DocumentLayouts.assertBound(source, sourceTemplate, sourceBlocks, ORIGINAL, "source");
  }

  @Test
  void aChosenCompanyTemplateStaysSharedByTheDrafts() {
    InvoiceTemplate company = new InvoiceTemplate();
    company.setName("Firmenvorlage");
    company.setDocumentTypeId(1);
    company.setDefault(false);
    company.setDocumentSpecific(false);
    company.setBlocks(DocumentLayouts.blocks("COMPANY"));
    TestWiring.templateRepository().save(company);
    int source = createSource(company.getId());
    int templatesBefore = DocumentLayouts.templateCount();

    List<Invoice> drafts = twoDrafts(source);

    assertEquals(company.getId(), templateOf(drafts.get(0).getId()));
    assertEquals(company.getId(), templateOf(drafts.get(1).getId()));
    assertEquals(templatesBefore, DocumentLayouts.templateCount(), "no template is copied");
    DocumentLayouts.delete(drafts.get(0).getId());
    assertNotNull(TestWiring.templateRepository().findById(company.getId()));
    assertEquals(company.getId(), templateOf(drafts.get(1).getId()));
    assertEquals(company.getId(), templateOf(source));
  }
}
