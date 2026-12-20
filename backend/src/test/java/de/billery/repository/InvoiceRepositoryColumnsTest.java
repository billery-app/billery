package de.billery.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.BillingSnapshot;
import de.billery.data.Invoice;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.IntSupplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Which value {@link InvoiceRepository#save} and {@link InvoiceRepository#update} write into which
 * column of {@code invoice} (#84). The row is read with plain SQL instead of the repository's own
 * mapper, so a mistake made in both directions cannot hide. All values of a document that could be
 * mixed up differ from each other: a swapped binding always changes the row.
 */
@TestDatabase
class InvoiceRepositoryColumnsTest {

  /** Stands for SQL NULL in the compared rows. */
  private static final String NULL = "<null>";

  private static final String LATEST = "is_latest";

  /** Every column the repository writes, and those {@code update} has to leave alone. */
  private static final List<String> COLUMNS =
      List.of(
          "customer_id",
          "invoice_date",
          "due_date",
          "total_price",
          "tax_rate",
          "paid_date",
          "notes",
          "document_number",
          "document_type_id",
          "document_status_id",
          "version",
          LATEST,
          "version_group_id",
          "rendered_html",
          "work_start_date",
          "work_end_date",
          "template_id",
          "cancels_invoice_id",
          "tax_treatment",
          "tax_exemption_reason",
          "offer_valid_until",
          "parent_invoice_id",
          "billing_snapshot",
          "party_snapshot",
          "converted_to_invoice_id");

  private static final BillingSnapshot STORED_BILLING =
      billing(BillingSnapshot.Kind.PARTIAL, "00000000-0000-0000-0000-000000000001", "gespeichert");

  private static final BillingSnapshot OTHER_BILLING =
      billing(BillingSnapshot.Kind.FINAL, "00000000-0000-0000-0000-000000000002", "abweichend");

  private final InvoiceRepository repository = TestWiring.invoiceRepository();

  /** Ids and small numbers already in use; see {@link #unusedId}. */
  private final Set<Integer> used = new HashSet<>();

  private References stored;
  private References changed;

  /** The rows a document refers to; every id is valid and occurs only once in a test. */
  private record References(int customer, int template, int group, int cancels, int parent) {}

  @BeforeEach
  void createReferences() {
    // Types, statuses and versions of the documents below.
    IntStream.rangeClosed(0, 20).forEach(used::add);
    stored = references();
    changed = references();
  }

  @Test
  void saveWritesEachValueIntoItsColumn() {
    Invoice invoice = storedDocument();
    invoice.setDocumentStatusId(6);
    invoice.setPaidDate("2024-03-03");

    repository.save(invoice);

    Map<String, String> expected = storedRow();
    expected.put("document_status_id", "6");
    expected.put("paid_date", "2024-03-03");
    assertEquals(expected, row(invoice.getId()), "every column after save");
  }

  @Test
  void saveStoresUnsetValuesAsNull() {
    Invoice invoice = blankDocument();

    repository.save(invoice);

    assertEquals(blankRow(), row(invoice.getId()), "a document with only the required values");
  }

  @Test
  void updateWritesEachValueAndKeepsTheLinksAndTheBilling() {
    int id = savedStoredDocument();

    repository.update(changedDocument(id));

    assertEquals(changedRow(), row(id), "every column after update");
  }

  @Test
  void updateClearsUnsetValuesButKeepsTheLinksAndTheBilling() {
    int id = savedStoredDocument();
    Invoice blank = blankDocument();
    blank.setId(id);

    repository.update(blank);

    Map<String, String> expected = blankRow();
    expected.put("cancels_invoice_id", text(stored.cancels()));
    expected.put("parent_invoice_id", text(stored.parent()));
    expected.put("billing_snapshot", STORED_BILLING.toJson());
    assertEquals(expected, row(id), "an update with only the required values");
  }

  @Test
  void updateLeavesOtherDocumentsAlone() {
    int id = savedStoredDocument();
    Invoice other = storedDocument();
    other.setDocumentNumber("OTHER-1");
    repository.save(other);

    repository.update(changedDocument(id));

    Map<String, String> expected = storedRow();
    expected.put("document_number", "OTHER-1");
    assertEquals(expected, row(other.getId()), "a document that was not updated");
  }

  /** A document with every value set (no paid date: the schema allows it only with PAID). */
  private Invoice storedDocument() {
    Invoice invoice = new Invoice();
    invoice.setCustomerId(stored.customer());
    invoice.setInvoiceDate("2024-01-01");
    invoice.setDueDate("2024-02-02");
    invoice.setTotalPrice(new BigDecimal("1234.56"));
    invoice.setTaxRate(new BigDecimal("19"));
    invoice.setNotes("stored notes");
    invoice.setDocumentNumber("STORED-1");
    invoice.setDocumentTypeId(4);
    invoice.setDocumentStatusId(2);
    invoice.setVersion(11);
    invoice.setIsLatest(0);
    invoice.setVersionGroupId(stored.group());
    invoice.setRenderedHtml("<p>stored</p>");
    invoice.setWorkStartDate("2024-04-04");
    invoice.setWorkEndDate("2024-05-05");
    invoice.setTemplateId(stored.template());
    invoice.setCancelsInvoiceId(stored.cancels());
    invoice.setTaxTreatment("TAX_EXEMPT");
    invoice.setTaxExemptionReason("stored reason");
    invoice.setOfferValidUntil("2024-06-06");
    invoice.setParentInvoiceId(stored.parent());
    invoice.setBilling(STORED_BILLING);
    return invoice;
  }

  private Map<String, String> storedRow() {
    Map<String, String> row = blankRow();
    row.put("customer_id", text(stored.customer()));
    row.put("invoice_date", "2024-01-01");
    row.put("due_date", "2024-02-02");
    row.put("total_price", "1234.56");
    row.put("tax_rate", "0.1900");
    row.put("notes", "stored notes");
    row.put("document_number", "STORED-1");
    row.put("document_type_id", "4");
    row.put("document_status_id", "2");
    row.put("version", "11");
    row.put(LATEST, "0");
    row.put("version_group_id", text(stored.group()));
    row.put("rendered_html", "<p>stored</p>");
    row.put("work_start_date", "2024-04-04");
    row.put("work_end_date", "2024-05-05");
    row.put("template_id", text(stored.template()));
    row.put("cancels_invoice_id", text(stored.cancels()));
    row.put("tax_treatment", "TAX_EXEMPT");
    row.put("tax_exemption_reason", "stored reason");
    row.put("offer_valid_until", "2024-06-06");
    row.put("parent_invoice_id", text(stored.parent()));
    row.put("billing_snapshot", STORED_BILLING.toJson());
    return row;
  }

  /** Differs from {@link #storedDocument} in every value, also in those update must not write. */
  private Invoice changedDocument(int id) {
    Invoice invoice = new Invoice();
    invoice.setId(id);
    invoice.setCustomerId(changed.customer());
    invoice.setInvoiceDate("2025-07-07");
    invoice.setDueDate("2025-08-08");
    invoice.setTotalPrice(new BigDecimal("987.65"));
    invoice.setTaxRate(new BigDecimal("7"));
    invoice.setPaidDate("2025-09-09");
    invoice.setNotes("changed notes");
    invoice.setDocumentNumber("CHANGED-1");
    invoice.setDocumentTypeId(5);
    invoice.setDocumentStatusId(6);
    invoice.setVersion(12);
    invoice.setIsLatest(1);
    invoice.setVersionGroupId(changed.group());
    invoice.setRenderedHtml("<p>changed</p>");
    invoice.setWorkStartDate("2025-10-10");
    invoice.setWorkEndDate("2025-11-11");
    invoice.setTemplateId(changed.template());
    invoice.setCancelsInvoiceId(changed.cancels());
    invoice.setTaxTreatment("REVERSE_CHARGE");
    invoice.setTaxExemptionReason("changed reason");
    invoice.setOfferValidUntil("2025-12-12");
    invoice.setParentInvoiceId(changed.parent());
    invoice.setBilling(OTHER_BILLING);
    invoice.setPartySnapshot("{\"not\":\"written\"}");
    invoice.setConvertedToInvoiceId(changed.parent());
    return invoice;
  }

  /** The stored row after the update: the links and the billing keep their first values. */
  private Map<String, String> changedRow() {
    Map<String, String> row = storedRow();
    row.put("customer_id", text(changed.customer()));
    row.put("invoice_date", "2025-07-07");
    row.put("due_date", "2025-08-08");
    row.put("total_price", "987.65");
    row.put("tax_rate", "0.0700");
    row.put("paid_date", "2025-09-09");
    row.put("notes", "changed notes");
    row.put("document_number", "CHANGED-1");
    row.put("document_type_id", "5");
    row.put("document_status_id", "6");
    row.put("version", "12");
    row.put(LATEST, "1");
    row.put("version_group_id", text(changed.group()));
    row.put("rendered_html", "<p>changed</p>");
    row.put("work_start_date", "2025-10-10");
    row.put("work_end_date", "2025-11-11");
    row.put("template_id", text(changed.template()));
    row.put("tax_treatment", "REVERSE_CHARGE");
    row.put("tax_exemption_reason", "changed reason");
    row.put("offer_valid_until", "2025-12-12");
    return row;
  }

  /** A document with only the values the schema requires. */
  private Invoice blankDocument() {
    Invoice invoice = new Invoice();
    invoice.setCustomerId(changed.customer());
    invoice.setInvoiceDate("2026-01-01");
    return invoice;
  }

  private Map<String, String> blankRow() {
    Map<String, String> row = new TreeMap<>();
    COLUMNS.forEach(column -> row.put(column, NULL));
    row.put("customer_id", text(changed.customer()));
    row.put("invoice_date", "2026-01-01");
    row.put("total_price", "0.00");
    row.put("tax_rate", "0.1900");
    row.put("document_type_id", "1");
    row.put("document_status_id", "1");
    row.put("version", "1");
    row.put(LATEST, "1");
    row.put("version_group_id", "0");
    row.put("tax_treatment", "STANDARD");
    return row;
  }

  private References references() {
    int customer =
        unusedId(() -> TestWiring.customerRepository().save(TestFixtures.customer()).getId());
    int template =
        unusedId(
            () ->
                TestFixtures.saveDefaultTemplate(1, "Columns", TestFixtures.TOTALS_BLOCKS).getId());
    return new References(
        customer,
        template,
        unusedId(() -> savedFor(customer)),
        unusedId(() -> savedFor(customer)),
        unusedId(() -> savedFor(customer)));
  }

  /**
   * Inserts rows until one has an id that no other value of the test uses. The tables count their
   * ids separately, so the first customer, template and document would otherwise share one.
   */
  private int unusedId(IntSupplier insert) {
    int id = insert.getAsInt();
    while (!used.add(id)) {
      id = insert.getAsInt();
    }
    return id;
  }

  private int savedFor(int customer) {
    Invoice invoice = new Invoice();
    invoice.setCustomerId(customer);
    invoice.setInvoiceDate("2023-01-01");
    return saved(invoice);
  }

  /** Saves {@link #storedDocument}; its number is unique, so a row with a used id goes first. */
  private int savedStoredDocument() {
    Invoice invoice = storedDocument();
    int id = saved(invoice);
    while (!used.add(id)) {
      repository.delete(id);
      id = saved(invoice);
    }
    return id;
  }

  private int saved(Invoice invoice) {
    repository.save(invoice);
    return invoice.getId();
  }

  /** Reads one row directly, without {@code InvoiceRow}. */
  private static Map<String, String> row(int id) {
    return TestWiring.jdbcClient()
        .sql("SELECT * FROM invoice WHERE id = :id")
        .param("id", id)
        .query((rs, index) -> readColumns(rs))
        .single();
  }

  private static Map<String, String> readColumns(ResultSet rs) throws SQLException {
    Map<String, String> row = new TreeMap<>();
    for (String column : COLUMNS) {
      // BOOLEAN on H2, a number on PostgreSQL.
      String value = LATEST.equals(column) ? text(rs.getInt(column)) : rs.getString(column);
      row.put(column, value == null ? NULL : value);
    }
    return row;
  }

  private static String text(int value) {
    return Integer.toString(value);
  }

  private static BillingSnapshot billing(
      BillingSnapshot.Kind kind, String requestId, String statement) {
    return new BillingSnapshot(kind, UUID.fromString(requestId), List.of(1), List.of(), statement);
  }
}
