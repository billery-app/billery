package de.billery.repository;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.Customer;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.db.DatabaseException;
import de.billery.db.TestDatabase;
import java.util.List;
import org.junit.jupiter.api.*;

/**
 * Tests the tree-shaping behaviour of {@link InvoiceItemRepository#findByInvoiceId(int)}, which
 * internally uses {@code nestInvoiceItems} to group child rows under their parent.
 */
@TestDatabase
class InvoiceItemNestingTest {

  private static InvoiceItemRepository repository;
  private static CustomerRepository customerRepository;
  private static int customerId;

  @BeforeAll
  static void setup() throws Exception {
    repository = TestWiring.invoiceItemRepository();
    customerRepository = TestWiring.customerRepository();
  }

  @BeforeEach
  void clearData() throws Exception {
    customerId = insertCustomer();
  }

  @Test
  void singleRootHasNoChildren() {
    int invoiceId = insertInvoice();
    InvoiceItem root = newRoot(invoiceId, 1, 2.0, 50.0);
    repository.save(root);

    List<InvoiceItem> items = repository.findByInvoiceId(invoiceId);

    assertEquals(1, items.size(), "single root should yield one root");
    assertNull(items.get(0).getChildren(), "root with no children should have null children list");
    assertEquals(0, items.get(0).getParentItemId());
  }

  @Test
  void childIsAttachedToItsParent() {
    int invoiceId = insertInvoice();
    InvoiceItem root = newRoot(invoiceId, 1, 1.0, 100.0);
    repository.save(root);
    InvoiceItem child = newChild(invoiceId, root.getId(), "service", 1, 1.0, 25.0);
    repository.save(child);

    List<InvoiceItem> items = repository.findByInvoiceId(invoiceId);

    assertEquals(1, items.size(), "only the root should be returned at top level");
    InvoiceItem loadedRoot = items.get(0);
    assertNotNull(loadedRoot.getChildren());
    assertEquals(1, loadedRoot.getChildren().size());
    InvoiceItem loadedChild = loadedRoot.getChildren().get(0);
    assertEquals(child.getId(), loadedChild.getId());
    assertEquals(root.getId(), loadedChild.getParentItemId());
  }

  @Test
  void twoLevelsOfNestingArePreserved() {
    int invoiceId = insertInvoice();
    InvoiceItem root = newRoot(invoiceId, 1, 1.0, 100.0);
    repository.save(root);
    InvoiceItem mid = newChild(invoiceId, root.getId(), "custom", 0, 1.0, 10.0);
    repository.save(mid);
    InvoiceItem leaf = newChild(invoiceId, mid.getId(), "custom", 0, 1.0, 5.0);
    repository.save(leaf);

    List<InvoiceItem> items = repository.findByInvoiceId(invoiceId);

    assertEquals(1, items.size(), "only the root at top level");
    InvoiceItem loadedRoot = items.get(0);
    assertEquals(1, loadedRoot.getChildren().size());
    InvoiceItem loadedMid = loadedRoot.getChildren().get(0);
    assertEquals(mid.getId(), loadedMid.getId());
    assertEquals(1, loadedMid.getChildren().size());
    assertEquals(leaf.getId(), loadedMid.getChildren().get(0).getId());
  }

  @Test
  void mixedRootsAndChildrenReturnRootsOnly() {
    int invoiceId = insertInvoice();
    InvoiceItem root1 = newRoot(invoiceId, 1, 1.0, 10.0);
    repository.save(root1);
    InvoiceItem root2 = newRoot(invoiceId, 2, 2.0, 20.0);
    repository.save(root2);
    InvoiceItem childOf1 = newChild(invoiceId, root1.getId(), "custom", 0, 1.0, 1.0);
    repository.save(childOf1);
    InvoiceItem childOf2 = newChild(invoiceId, root2.getId(), "custom", 0, 1.0, 2.0);
    repository.save(childOf2);

    List<InvoiceItem> items = repository.findByInvoiceId(invoiceId);

    assertEquals(2, items.size());
    for (InvoiceItem root : items) {
      assertEquals(1, root.getChildren().size(), "each root should have one child");
    }
  }

  @Test
  void savingSubItemWithMissingParentFailsAndLeavesTreeIntact() {
    int invoiceId = insertInvoice();
    InvoiceItem root = newRoot(invoiceId, 1, 1.0, 10.0);
    repository.save(root);
    InvoiceItem orphan = newChild(invoiceId, 9999, "custom", 0, 1.0, 1.0);

    // The parent_item_id FK rejects the row; the repository must report it, not swallow it.
    assertThrows(DatabaseException.class, () -> repository.save(orphan));

    List<InvoiceItem> items = repository.findByInvoiceId(invoiceId);
    assertEquals(1, items.size());
    assertEquals(root.getId(), items.get(0).getId());
  }

  @Test
  void deletingParentCascadesToChildren() {
    int invoiceId = insertInvoice();
    InvoiceItem root = newRoot(invoiceId, 1, 1.0, 10.0);
    repository.save(root);
    InvoiceItem child = newChild(invoiceId, root.getId(), "custom", 0, 1.0, 1.0);
    repository.save(child);

    TestWiring.jdbcClient()
        .sql("DELETE FROM invoice_item WHERE id = :id")
        .param("id", root.getId())
        .update();

    List<InvoiceItem> items = repository.findByInvoiceId(invoiceId);
    assertEquals(0, items.size(), "ON DELETE CASCADE should remove the child too");
  }

  /**
   * {@code copyTree} serves the duplicate, a period's draft and the credit note: the copy has the
   * same shape, texts, unit and rate; {@code adjust} reaches every line; a note stays a note.
   */
  @Test
  void copyTreeCopiesTheWholeTreeIntoAnotherDocument() {
    int source = insertInvoice();
    InvoiceItem root = newRoot(source, 1, 2.0, 50.0);
    root.setItemName("Heizung");
    root.setUnit("Stk");
    root.setTaxRatePercent(bd(7));
    repository.save(root);
    InvoiceItem service = newChild(source, root.getId(), "service", 2, 3.0, 80.0);
    service.setItemName("Montage");
    repository.save(service);
    InvoiceItem note = newChild(source, root.getId(), "custom", 0, 1.0, 0.0);
    note.setItemName("Hinweis");
    repository.save(note);
    int target = insertInvoice();

    repository.copyTree(source, target, item -> item.setItemName(item.getItemName() + " (Kopie)"));

    List<InvoiceItem> copied = repository.findByInvoiceId(target);
    assertEquals(1, copied.size());
    InvoiceItem copiedRoot = copied.get(0);
    assertNotEquals(root.getId(), copiedRoot.getId(), "new rows, not the source's");
    assertEquals("Heizung (Kopie)", copiedRoot.getItemName());
    assertEquals("Stk", copiedRoot.getUnit());
    assertEquals(0, bd(7).compareTo(copiedRoot.getTaxRatePercent()));
    assertEquals(0, bd(100).compareTo(copiedRoot.getTotalPrice()));
    List<InvoiceItem> children = copiedRoot.getChildren();
    assertEquals(
        List.of("Montage (Kopie)", "Hinweis (Kopie)"),
        children.stream().map(InvoiceItem::getItemName).toList());
    assertEquals(copiedRoot.getId(), children.get(0).getParentItemId());
    assertEquals(0, bd(240).compareTo(children.get(0).getTotalPrice()));
    assertEquals(0, children.get(1).getUnitPrice().signum(), "a note carries no price");
    InvoiceItem sourceRoot = repository.findByInvoiceId(source).get(0);
    assertEquals("Heizung", sourceRoot.getItemName(), "the source is unchanged");
    assertEquals(2, sourceRoot.getChildren().size());
  }

  private int insertCustomer() {
    Customer customer = TestFixtures.customer();
    Customer saved = customerRepository.save(customer);
    return saved.getId();
  }

  private int insertInvoice() {
    Invoice invoice = new Invoice();
    invoice.setCustomerId(customerId);
    invoice.setInvoiceDate("2026-01-01");
    invoice.setTaxRate(bd(19.0));
    TestWiring.invoiceRepository().save(invoice);
    return invoice.getId();
  }

  private InvoiceItem newRoot(int invoiceId, int itemId, double qty, double price) {
    InvoiceItem item =
        new InvoiceItem(
            0,
            invoiceId,
            InvoiceItem.ItemType.ARTICLE,
            itemId,
            bd(qty),
            bd(price),
            bd(qty * price));
    item.setParentItemId(0);
    return item;
  }

  private InvoiceItem newChild(
      int invoiceId, int parentId, String type, int itemId, double qty, double price) {
    InvoiceItem.ItemType itemType = InvoiceItem.ItemType.fromValue(type);
    InvoiceItem item =
        new InvoiceItem(0, invoiceId, itemType, itemId, bd(qty), bd(price), bd(qty * price));
    item.setParentItemId(parentId);
    return item;
  }
}
