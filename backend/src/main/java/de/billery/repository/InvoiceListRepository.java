package de.billery.repository;

import static de.billery.db.DatabaseUtils.nullToEmpty;

import de.billery.api.dto.SearchResult.SearchInvoice;
import de.billery.data.Invoice;
import de.billery.document.DocumentDeadline;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The document list and the search (#84, out of {@link InvoiceRepository}): one page in SQL with
 * its filters ({@link InvoiceListQuery}), the total for the pager, the years for the year filter,
 * which listed invoices are cancelled, and the full-text search of the Cmd+K box. Dunning letters
 * (type 7) are never listed.
 */
@Repository
public class InvoiceListRepository extends BaseRepository {

  /** Columns and joins of {@link #search}. */
  private static final String SEARCH_SELECT =
      """
      SELECT i.*,
             %s as customer_name,
             dt.name as document_type_name,
             ds.name as document_status_name
      FROM invoice i
      LEFT JOIN customer c ON i.customer_id = c.id
      LEFT JOIN document_type dt ON i.document_type_id = dt.id
      LEFT JOIN document_status ds ON i.document_status_id = ds.id
      """
          .formatted(CustomerNames.displayNameSql("c"));

  /** Search predicate over number, customer, notes and dates (raw and transliterated query). */
  private static final String SEARCH_PREDICATE =
      """
      COALESCE(i.document_type_id, 1) <> 7 AND (CAST(i.id AS VARCHAR(50)) LIKE :pattern
       OR LOWER(i.document_number) LIKE LOWER(:pattern)
       OR LOWER(c.company_name) LIKE LOWER(:pattern)
       OR LOWER(c.first_name) LIKE LOWER(:pattern)
       OR LOWER(c.last_name) LIKE LOWER(:pattern)
       OR LOWER(c.email) LIKE LOWER(:pattern)
       OR LOWER(i.notes) LIKE LOWER(:pattern)
       OR CAST(i.invoice_date AS VARCHAR(10)) LIKE :date OR CAST(i.due_date AS VARCHAR(10)) LIKE :date OR CAST(i.paid_date AS VARCHAR(10)) LIKE :date
       OR LOWER(i.document_number) LIKE LOWER(:normalized)
       OR LOWER(c.company_name) LIKE LOWER(:normalized)
       OR LOWER(c.first_name) LIKE LOWER(:normalized)
       OR LOWER(c.last_name) LIKE LOWER(:normalized)
       OR LOWER(c.email) LIKE LOWER(:normalized)
       OR LOWER(i.notes) LIKE LOWER(:normalized)
       OR CAST(i.invoice_date AS VARCHAR(10)) LIKE :date OR CAST(i.due_date AS VARCHAR(10)) LIKE :date OR CAST(i.paid_date AS VARCHAR(10)) LIKE :date)
      """;

  /** Source of the paged list; the customer join serves the name search. */
  private static final String PAGE_FROM =
      " FROM invoice i LEFT JOIN customer c ON c.id = i.customer_id";

  /** Maps a search hit (the {@link #SEARCH_SELECT} columns). */
  private static final RowMapper<SearchInvoice> SEARCH_MAPPER =
      (rs, rowNum) ->
          new SearchInvoice(
              rs.getInt("id"),
              rs.getInt("customer_id"),
              nullToEmpty(rs.getString("customer_name")),
              nullToEmpty(rs.getString("document_number")),
              nullToEmpty(rs.getString("invoice_date")),
              // an offer shows its validity, a cost calculation no deadline (Prüfbericht F5)
              DocumentDeadline.shown(
                  rs.getInt("document_type_id"),
                  rs.getString("due_date"),
                  rs.getString("offer_valid_until")),
              decimalOrZero(rs, "total_price"),
              decimalOrZero(rs, "tax_rate").movePointRight(2),
              nullToEmpty(rs.getString("paid_date")),
              nullToEmpty(rs.getString("notes")),
              rs.getInt("document_type_id"),
              nullToEmpty(rs.getString("document_type_name")),
              rs.getInt("document_status_id"),
              nullToEmpty(rs.getString("document_status_name")));

  private final JdbcClient jdbc;

  /**
   * @param jdbc the shared JdbcClient
   */
  public InvoiceListRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * One page of the document list, filtered in SQL.
   *
   * @param query the filters
   * @param offset rows to skip
   * @param limit rows to return
   * @return the documents of the page in {@link InvoiceRepository#PAGE_ORDER}
   */
  public List<Invoice> findPage(InvoiceListQuery query, int offset, int limit) {
    InvoiceListQuery.Where where = query.toWhere();
    return run(
        "findPage invoices",
        () ->
            jdbc.sql(
                    "SELECT i.*"
                        + PAGE_FROM
                        + where.sql()
                        + InvoiceRepository.PAGE_ORDER
                        + " LIMIT :limit OFFSET :offset")
                .params(where.params())
                .param("limit", limit)
                .param("offset", offset)
                .query(InvoiceRepository.INVOICE_MAPPER)
                .list());
  }

  /**
   * Number of documents matching the filters, for the pager.
   *
   * @param query the filters
   * @return the total across all pages
   */
  public long count(InvoiceListQuery query) {
    InvoiceListQuery.Where where = query.toWhere();
    return run(
        "count invoices",
        () ->
            jdbc.sql("SELECT COUNT(*)" + PAGE_FROM + where.sql())
                .params(where.params())
                .query(Long.class)
                .single());
  }

  /**
   * The years that have documents, for the year filter. Like the former in-browser list it covers
   * all document types and only depends on active / archived.
   *
   * @param archived {@code true} for the archive
   * @return the years, newest first
   */
  public List<Integer> findYears(boolean archived) {
    return run(
        "findYears invoices",
        () ->
            jdbc
                .sql(
                    "SELECT DISTINCT EXTRACT(YEAR FROM invoice_date) AS y FROM invoice"
                        + " WHERE invoice_date IS NOT NULL AND COALESCE(archived, 0) = :archived"
                        + " AND COALESCE(document_type_id, 1) <> 7") // dunnings are not listed
                .param("archived", archived ? 1 : 0)
                .query((rs, row) -> rs.getInt("y"))
                .list()
                .stream()
                .sorted(Comparator.reverseOrder())
                .toList());
  }

  /**
   * Maps the cancelled ones of the given documents to the credit notes that cancel them, in one
   * query.
   *
   * @param invoiceIds the document ids
   * @return cancelled invoice id → credit note id
   */
  public Map<Integer, Integer> findCreditNoteIdsForInvoices(Collection<Integer> invoiceIds) {
    if (invoiceIds.isEmpty()) {
      return new HashMap<>();
    }
    return run(
        "findCreditNoteIdsForInvoices",
        () -> {
          Map<Integer, Integer> result = new HashMap<>();
          jdbc.sql("SELECT id, cancels_invoice_id FROM invoice WHERE cancels_invoice_id IN (:ids)")
              .param("ids", invoiceIds)
              .query(
                  rs -> {
                    result.put(rs.getInt("cancels_invoice_id"), rs.getInt("id"));
                  });
          return result;
        });
  }

  /**
   * Searches documents by id, number, customer, notes and dates, case-insensitively, against the
   * raw query and a variant with umlauts and ß transliterated.
   *
   * @param query the user's search text
   * @return up to 50 hits, newest invoice date first
   */
  public List<SearchInvoice> search(String query) {
    return run(
        "search invoices",
        () ->
            bindSearch(
                    jdbc.sql(
                        SEARCH_SELECT
                            + " WHERE "
                            + SEARCH_PREDICATE
                            + " ORDER BY i.invoice_date DESC LIMIT 50"),
                    query)
                .query(SEARCH_MAPPER)
                .list());
  }

  /** Binds the three search patterns: raw, transliterated (ä → a, ß → ss) and date. */
  private static JdbcClient.StatementSpec bindSearch(JdbcClient.StatementSpec spec, String query) {
    String normalizedQuery =
        query
            .replace("ä", "a")
            .replace("ö", "o")
            .replace("ü", "u")
            .replace("Ä", "A")
            .replace("Ö", "O")
            .replace("Ü", "U")
            .replace("ß", "ss");
    String searchPattern = "%" + query + "%";
    return spec.param("pattern", searchPattern)
        .param("normalized", "%" + normalizedQuery + "%")
        .param("date", searchPattern);
  }
}
