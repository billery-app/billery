package de.billery.repository;

import static de.billery.db.DatabaseUtils.emptyToNull;

import de.billery.data.Invoice;
import de.billery.db.Database;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Repository for documents ({@code invoice}: invoices, offers, cost calculations, credit notes, …)
 * and their line items ({@code invoice_item}, a tree via {@code parent_item_id}).
 *
 * <p>All statements run through the shared {@link JdbcClient}, so they join the caller's
 * transaction; database errors surface as {@code DatabaseException} (see {@link BaseRepository}).
 * {@code invoice.tax_rate} is stored as a fraction (0.19) and exposed as a percentage (19).
 */
@Repository
public class InvoiceRepository extends BaseRepository {

  private static final String OPERATION = "operation";
  private static final int PAID_STATUS_ID = 6;

  /**
   * First key of the export lock (arbitrary, app-specific: "bill"); the second is the tenant. The
   * two-key advisory locks are a key space of their own, apart from the single-key locks of {@code
   * SchemaMigrator} and {@code DailyQuota}.
   */
  private static final int EXPORT_LOCK_KIND = 0x62696C6C;

  /**
   * The order of documents (#82): drafts without number first, then the numbers newest first by the
   * year and counter recorded when they were given, not by their text (which sorts {@code R9} after
   * {@code R10}). A version of an offer ({@code AN-2026-005/2}) stands where its group's first
   * document stands; the id breaks ties. Explicit, because PostgreSQL and H2 sort {@code NULL}
   * differently.
   */
  static final String PAGE_ORDER =
      " ORDER BY CASE WHEN i.document_number IS NULL THEN 0 ELSE 1 END, COALESCE(i.number_year, (SELECT g.number_year FROM invoice g WHERE g.id = i.version_group_id), 0) DESC, COALESCE(i.number_sequence, (SELECT g.number_sequence FROM invoice g WHERE g.id = i.version_group_id), 0) DESC, i.document_number DESC, i.id DESC";

  /** Maps an {@code invoice} row ({@code SELECT *}). */
  static final RowMapper<Invoice> INVOICE_MAPPER =
      (rs, rowNum) -> {
        Invoice invoice = new Invoice();
        invoice.setId(rs.getInt("id"));
        invoice.setCustomerId(rs.getInt("customer_id"));
        invoice.setInvoiceDate(rs.getString("invoice_date"));
        invoice.setDueDate(rs.getString("due_date"));
        invoice.setTotalPrice(decimalOrZero(rs, "total_price"));
        invoice.setTaxRate(decimalOrZero(rs, "tax_rate").movePointRight(2));
        invoice.setPaidDate(rs.getString("paid_date"));
        invoice.setNotes(rs.getString("notes"));
        invoice.setDocumentNumber(rs.getString("document_number"));
        invoice.setVersion(rs.getInt("version"));
        invoice.setIsLatest(rs.getInt("is_latest"));
        invoice.setDocumentTypeId(rs.getInt("document_type_id"));
        invoice.setDocumentStatusId(rs.getInt("document_status_id"));
        invoice.setVersionGroupId(rs.getInt("version_group_id"));
        invoice.setWorkStartDate(rs.getString("work_start_date"));
        invoice.setWorkEndDate(rs.getString("work_end_date"));
        invoice.setParentInvoiceId(rs.getInt("parent_invoice_id"));
        invoice.setPeriodId(rs.getInt("period_id"));
        invoice.setConvertedToInvoiceId(rs.getInt("converted_to_invoice_id"));
        invoice.setOfferValidUntil(rs.getString("offer_valid_until"));
        invoice.setCostCalculationBasis(rs.getString("cost_calculation_basis"));
        invoice.setTermsAndConditions(rs.getString("terms_and_conditions"));
        invoice.setArchived(rs.getInt("archived"));
        invoice.setRenderedHtml(rs.getString("rendered_html"));
        int templateId = rs.getInt("template_id");
        invoice.setTemplateId(rs.wasNull() ? null : templateId);
        invoice.setCancelsInvoiceId(rs.getInt("cancels_invoice_id"));
        invoice.setTaxTreatment(rs.getString("tax_treatment"));
        invoice.setTaxExemptionReason(rs.getString("tax_exemption_reason"));
        invoice.setPartySnapshot(rs.getString("party_snapshot"));
        return invoice;
      };

  private final JdbcClient jdbc;

  /**
   * Creates the repository.
   *
   * @param jdbc the shared JdbcClient
   */
  public InvoiceRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * Returns all documents, newest number first.
   *
   * @return all documents
   */
  public List<Invoice> findAll() {
    return run(
        "findAll invoices",
        () -> jdbc.sql("SELECT * FROM invoice i" + PAGE_ORDER).query(INVOICE_MAPPER).list());
  }

  /**
   * Returns the documents whose document date lies in the period, newest number first.
   *
   * @param from first document date (inclusive)
   * @param to last document date (inclusive)
   * @return the documents of the period
   */
  public List<Invoice> findByInvoiceDateBetween(LocalDate from, LocalDate to) {
    return run(
        "findByInvoiceDateBetween invoices",
        () ->
            jdbc.sql(
                    "SELECT * FROM invoice i WHERE invoice_date BETWEEN :from AND :to" + PAGE_ORDER)
                .param("from", from)
                .param("to", to)
                .query(INVOICE_MAPPER)
                .list());
  }

  /**
   * Takes the lock "this tenant is exporting" for the rest of the current transaction, if no one
   * else holds it. On PostgreSQL it is a transaction-level advisory lock, so it is shared by every
   * instance on the same database and released automatically when the transaction ends (also when
   * the connection breaks). H2 serves one desktop instance only; there it always succeeds and the
   * caller's in-process slot is the lock.
   *
   * @param tenant whose export it is (the second key of the lock)
   * @return whether the lock was taken; {@code false} if another export of the tenant holds it
   * @throws IllegalStateException on PostgreSQL if no transaction is active (the lock would be
   *     released at once)
   */
  public boolean tryLockForExport(int tenant) {
    if (Database.getUrl().startsWith("jdbc:h2:")) {
      return true;
    }
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("The export lock needs a transaction");
    }
    return run(
        "tryLockForExport",
        () ->
            Boolean.TRUE.equals(
                jdbc.sql("SELECT pg_try_advisory_xact_lock(:kind, :tenant)")
                    .param("kind", EXPORT_LOCK_KIND)
                    .param("tenant", tenant)
                    .query(Boolean.class)
                    .single()));
  }

  /**
   * Finds a document by id.
   *
   * @param id the document id
   * @return the document, or null if not found
   */
  public Invoice findById(int id) {
    return run("findById invoice", () -> queryOne("SELECT * FROM invoice WHERE id = :v", id));
  }

  /**
   * Returns a customer's documents, newest number first.
   *
   * @param customerId the customer id
   * @return the customer's documents
   */
  public List<Invoice> findByCustomerId(int customerId) {
    return run(
        OPERATION,
        () ->
            jdbc.sql("SELECT * FROM invoice i WHERE customer_id = :customerId" + PAGE_ORDER)
                .param("customerId", customerId)
                .query(INVOICE_MAPPER)
                .list());
  }

  /**
   * Inserts a document; the generated id is set on the passed object. The percentage tax rate is
   * stored as a fraction.
   *
   * @param invoice the document to insert
   */
  public void save(Invoice invoice) {
    run(
        OPERATION,
        () -> {
          KeyHolder keys = new GeneratedKeyHolder();
          bindInvoice(
                  jdbc.sql(
                      """
                      INSERT INTO invoice (customer_id, invoice_date, due_date, total_price,
                                         tax_rate, paid_date, notes, document_number,
                                         document_type_id, document_status_id,
                                         version, is_latest, version_group_id, rendered_html,
                                         work_start_date, work_end_date, template_id,
                                         cancels_invoice_id, tax_treatment, tax_exemption_reason,
                                         offer_valid_until)
                      VALUES (:customerId, :invoiceDate, :dueDate, :totalPrice, :taxRate,
                              :paidDate, :notes, :documentNumber, :documentTypeId,
                              :documentStatusId, :version, :isLatest, :versionGroupId,
                              :renderedHtml, :workStartDate, :workEndDate, :templateId,
                              :cancelsInvoiceId, :taxTreatment, :taxExemptionReason,
                              :offerValidUntil)
                      """),
                  invoice)
              .param(
                  "cancelsInvoiceId",
                  invoice.getCancelsInvoiceId() > 0 ? invoice.getCancelsInvoiceId() : null)
              .update(keys);
          invoice.setId(generatedId(keys));
          return null;
        });
  }

  /**
   * Overwrites a document's columns (not {@code cancels_invoice_id}, {@code party_snapshot} or the
   * conversion link), identified by its id.
   *
   * @param invoice the document with updated values
   */
  public void update(Invoice invoice) {
    run(
        OPERATION,
        () ->
            bindInvoice(
                    jdbc.sql(
                        """
                        UPDATE invoice SET customer_id = :customerId, invoice_date = :invoiceDate,
                                          due_date = :dueDate, total_price = :totalPrice,
                                          tax_rate = :taxRate, paid_date = :paidDate,
                                          notes = :notes, document_number = :documentNumber,
                                          document_type_id = :documentTypeId,
                                          document_status_id = :documentStatusId,
                                          version = :version, is_latest = :isLatest,
                                          version_group_id = :versionGroupId,
                                          rendered_html = :renderedHtml,
                                          work_start_date = :workStartDate,
                                          work_end_date = :workEndDate,
                                          template_id = :templateId,
                                          tax_treatment = :taxTreatment,
                                          tax_exemption_reason = :taxExemptionReason,
                                          offer_valid_until = :offerValidUntil
                        WHERE id = :id
                        """),
                    invoice)
                .param("id", invoice.getId())
                .update());
  }

  /**
   * Stores the rendered HTML snapshot of a document.
   *
   * @param invoiceId the document id
   * @param renderedHtml the snapshot (empty is stored as NULL)
   */
  public void updateRenderedHtml(int invoiceId, String renderedHtml) {
    run(
        "updateRenderedHtml",
        () ->
            jdbc.sql("UPDATE invoice SET rendered_html = :html WHERE id = :id")
                .param("html", emptyToNull(renderedHtml))
                .param("id", invoiceId)
                .update());
  }

  /**
   * Deletes a document (its items cascade).
   *
   * @param id the document id
   */
  public void delete(int id) {
    run(OPERATION, () -> update("DELETE FROM invoice WHERE id = :v", id));
  }

  /**
   * Atomically deletes a document only if it is still a draft, preventing a concurrent {@code
   * issue} from leaving an issued invoice deleted (GoBD).
   *
   * @param id the document id
   * @param draftStatusId {@link de.billery.document.DocumentStatus#DRAFT}
   * @return {@code true} if the draft row was deleted, {@code false} if its status changed
   */
  public boolean deleteIfDraft(int id, int draftStatusId) {
    return deleteIfStatus(id, draftStatusId);
  }

  /**
   * Atomically deletes a document only while it still has the given status (the tour cleanup: a
   * draft, or an offer already converted).
   *
   * @param id the document id
   * @param statusId the status the document must still have
   * @return {@code true} if the row was deleted, {@code false} if its status changed
   */
  public boolean deleteIfStatus(int id, int statusId) {
    return run(
        "deleteIfStatus",
        () ->
            jdbc.sql("DELETE FROM invoice WHERE id = :id AND document_status_id = :status")
                    .param("id", id)
                    .param("status", statusId)
                    .update()
                > 0);
  }

  /**
   * Nulls {@code invoice.template_id} on every row that references the given template. Used by
   * {@code DELETE /api/templates/{id}} so that a deleted template doesn't leave referencing
   * invoices with a dangling integer — the renderer falls back to the type default at PDF time.
   * Returns the number of rows updated.
   */
  public int nullTemplateIdForTemplate(int templateId) {
    return run(
        "nullTemplateIdForTemplate",
        () -> update("UPDATE invoice SET template_id = NULL WHERE template_id = :v", templateId));
  }

  /**
   * Sets the status and the paid date in one statement, so the {@code chk_invoice_paid_date_status}
   * invariant (a paid date only with status PAID) holds after every call.
   *
   * @param id the document id
   * @param statusId the new status
   * @param paidDate the date the invoice was fully paid ({@code yyyy-MM-dd}); ignored unless {@code
   *     statusId} is PAID
   */
  public void updateStatus(int id, int statusId, String paidDate) {
    LocalDate paid =
        statusId == PAID_STATUS_ID && paidDate != null && !paidDate.isEmpty()
            ? LocalDate.parse(paidDate)
            : null;
    run(
        "updateStatus",
        () ->
            jdbc.sql(
                    "UPDATE invoice SET document_status_id = :statusId, paid_date = :paidDate"
                        + " WHERE id = :id")
                .param("statusId", statusId)
                .param("paidDate", paid)
                .param("id", id)
                .update());
  }

  /**
   * Issues a draft: stores its document number and the status SENT. The {@code WHERE} clause on the
   * draft status makes a concurrent second issue a no-op instead of a second number.
   *
   * @param id the document id
   * @param documentNumber the number reserved from the series
   * @param sentStatusId the status id of SENT
   * @param draftStatusId the status id of DRAFT
   * @return {@code true} if the draft was issued, {@code false} if it was no longer a draft
   */
  public boolean issue(int id, String documentNumber, int sentStatusId, int draftStatusId) {
    return run(
        "issue",
        () ->
            jdbc.sql(
                        "UPDATE invoice SET document_number = :number, document_status_id = :sent"
                            + " WHERE id = :id AND document_status_id = :draft")
                    .param("number", documentNumber)
                    .param("sent", sentStatusId)
                    .param("id", id)
                    .param("draft", draftStatusId)
                    .update()
                == 1);
  }

  /**
   * Stores the seller and buyer data frozen when a document is issued (see {@code PartySnapshot}).
   *
   * @param id the document
   * @param json the snapshot as JSON
   */
  public void updatePartySnapshot(int id, String json) {
    run(
        "updatePartySnapshot",
        () ->
            jdbc.sql("UPDATE invoice SET party_snapshot = :json WHERE id = :id")
                .param("json", json)
                .param("id", id)
                .update());
  }

  /**
   * Links a converted offer or cost calculation to the document it was converted into.
   *
   * @param id the converted source document
   * @param targetId the document created from it
   */
  public void setConvertedToInvoiceId(int id, int targetId) {
    run(
        "setConvertedToInvoiceId",
        () ->
            jdbc.sql("UPDATE invoice SET converted_to_invoice_id = :targetId WHERE id = :id")
                .param("targetId", targetId)
                .param("id", id)
                .update());
  }

  /**
   * Clears {@code converted_to_invoice_id} on the given source document itself before deleting it.
   *
   * @param id the source document
   */
  public void clearConvertedLink(int id) {
    run(
        "clearConvertedLink",
        () -> update("UPDATE invoice SET converted_to_invoice_id = NULL WHERE id = :v", id));
  }

  /**
   * Finds the credit note (Stornorechnung) that cancels the given invoice.
   *
   * @param invoiceId the cancelled invoice
   * @return the credit note, or {@code null} if the invoice has not been cancelled by one
   */
  public Invoice findCreditNoteFor(int invoiceId) {
    return run(
        "findCreditNoteFor",
        () -> queryOne("SELECT * FROM invoice WHERE cancels_invoice_id = :v", invoiceId));
  }

  /** Runs a single-row {@code SELECT *} on {@code invoice} with one parameter {@code :v}. */
  private Invoice queryOne(String sql, Object value) {
    return jdbc.sql(sql).param("v", value).query(INVOICE_MAPPER).optional().orElse(null);
  }

  /** Runs an update with one parameter {@code :v} and returns the affected row count. */
  private int update(String sql, Object value) {
    return jdbc.sql(sql).param("v", value).update();
  }

  /**
   * Binds the document columns shared by insert and update. Empty strings are stored as NULL (an
   * empty document number would collide on the unique index), the percentage tax rate as a
   * fraction, and the ISO date strings of the entity as typed dates.
   */
  private static JdbcClient.StatementSpec bindInvoice(
      JdbcClient.StatementSpec spec, Invoice invoice) {
    return spec.param("customerId", invoice.getCustomerId())
        .param("invoiceDate", dateOrNull(invoice.getInvoiceDate()))
        .param("dueDate", dateOrNull(invoice.getDueDate()))
        .param("totalPrice", invoice.getTotalPrice())
        .param("taxRate", invoice.getTaxRate().movePointLeft(2))
        .param("paidDate", dateOrNull(invoice.getPaidDate()))
        .param("notes", emptyToNull(invoice.getNotes()))
        .param("documentNumber", emptyToNull(invoice.getDocumentNumber()))
        .param("documentTypeId", invoice.getDocumentTypeId())
        .param("documentStatusId", invoice.getDocumentStatusId())
        .param("version", invoice.getVersion())
        .param("isLatest", invoice.getIsLatest())
        .param("versionGroupId", invoice.getVersionGroupId())
        .param("renderedHtml", emptyToNull(invoice.getRenderedHtml()))
        .param("workStartDate", dateOrNull(invoice.getWorkStartDate()))
        .param("workEndDate", dateOrNull(invoice.getWorkEndDate()))
        .param("templateId", invoice.getTemplateId())
        .param("taxTreatment", invoice.getTaxTreatment())
        .param("taxExemptionReason", emptyToNull(invoice.getTaxExemptionReason()))
        .param("offerValidUntil", dateOrNull(invoice.getOfferValidUntil()));
  }

  /**
   * Marks a document as archived.
   *
   * @param invoiceId the document id
   */
  public void archive(int invoiceId) {
    run("archive", () -> update("UPDATE invoice SET archived = 1 WHERE id = :v", invoiceId));
  }

  /**
   * Removes the archived mark from a document.
   *
   * @param invoiceId the document id
   */
  public void unarchive(int invoiceId) {
    run("unarchive", () -> update("UPDATE invoice SET archived = 0 WHERE id = :v", invoiceId));
  }

  /**
   * Finds a document by its number.
   *
   * @param documentNumber the number
   * @return the document, or null if not found
   */
  public Invoice findByDocumentNumber(String documentNumber) {
    return run(
        "findByDocumentNumber",
        () -> queryOne("SELECT * FROM invoice WHERE document_number = :v", documentNumber));
  }

  /**
   * Next version number within a version group.
   *
   * @param versionGroupId the group
   * @return the highest version + 1 (1 for an empty group)
   */
  public int getNextVersion(int versionGroupId) {
    return run(
        "getNextVersion",
        () ->
            jdbc.sql(
                        "SELECT COALESCE(MAX(version), 0) FROM invoice"
                            + " WHERE version_group_id = :group")
                    .param("group", versionGroupId)
                    .query(Integer.class)
                    .single()
                + 1);
  }

  /**
   * Clears the latest flag on every version of a group except one.
   *
   * @param versionGroupId the group
   * @param excludeId the version that stays latest
   */
  public void resetIsLatestForGroup(int versionGroupId, int excludeId) {
    run(
        "resetIsLatestForGroup",
        () ->
            jdbc.sql(
                    "UPDATE invoice SET is_latest = 0"
                        + " WHERE version_group_id = :group AND id != :excludeId")
                .param("group", versionGroupId)
                .param("excludeId", excludeId)
                .update());
  }

  public int resolveVersionGroupId(String baseDocumentNumber) {
    Invoice base = findByDocumentNumber(baseDocumentNumber);
    if (base == null) {
      return 0;
    }
    int vgId = base.getVersionGroupId();
    if (vgId != 0) {
      return vgId;
    }
    return base.getId();
  }

  /**
   * Tells whether any document exists (the tour starts by itself only in an installation without
   * documents, so it does not appear in existing installations after an update).
   *
   * @return true if at least one document is stored
   */
  public boolean hasDocuments() {
    return run(
        "hasDocuments",
        () -> jdbc.sql("SELECT COUNT(*) FROM invoice").query(Long.class).single() > 0);
  }
}
