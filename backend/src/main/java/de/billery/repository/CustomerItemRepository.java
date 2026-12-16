package de.billery.repository;

import de.billery.api.dto.CustomerItemDto;
import java.util.List;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The lines a customer was offered or billed before: for the price history ("zuletzt 65,00 €") and
 * to take lines over into a new document. Counted are invoices, offers, cost calculations and
 * progress billing that left the draft stage and are not cancelled; notes, dunning letters and
 * credit notes are not.
 */
@org.springframework.stereotype.Repository
public class CustomerItemRepository extends BaseRepository {

  private static final String FROM =
      """
       FROM invoice_item ii JOIN invoice i ON i.id = ii.invoice_id
       WHERE i.customer_id = :customer AND i.document_type_id IN (1, 2, 3, 4, 5)
         AND i.document_status_id NOT IN (1, 8) AND ii.item_type <> 'CUSTOM'
      """;

  private static final String COLUMNS =
      "SELECT i.id AS document_id, i.document_number, i.document_type_id, i.invoice_date,"
          + " ii.item_type, ii.item_id, ii.item_name, ii.item_description, ii.unit, ii.quantity,"
          + " ii.unit_price, ii.tax_rate_percent";

  private static final RowMapper<CustomerItemDto> MAPPER =
      (rs, row) ->
          new CustomerItemDto(
              rs.getInt("document_id"),
              rs.getString("document_number"),
              rs.getInt("document_type_id"),
              rs.getObject("invoice_date", java.time.LocalDate.class),
              // the API speaks lower case ("service"), like InvoiceItemDto
              rs.getString("item_type").toLowerCase(java.util.Locale.ROOT),
              rs.getInt("item_id"),
              rs.getString("item_name"),
              rs.getString("item_description"),
              rs.getString("unit"),
              decimalOrZero(rs, "quantity"),
              decimalOrZero(rs, "unit_price"),
              decimalOrZero(rs, "tax_rate_percent"));

  private final JdbcClient jdbc;

  /**
   * @param jdbc the shared JdbcClient
   */
  public CustomerItemRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  private static String searchCondition(String search) {
    return search == null || search.isBlank()
        ? ""
        : " AND (LOWER(ii.item_name) LIKE :search ESCAPE '!'"
            + " OR LOWER(COALESCE(ii.item_description, '')) LIKE :search ESCAPE '!')";
  }

  /**
   * One page of the customer's lines, newest document first.
   *
   * @param customerId the customer
   * @param search text in the name or description, or null / blank for all
   * @param offset lines to skip
   * @param limit lines to return
   * @return the lines
   */
  public List<CustomerItemDto> findPage(int customerId, String search, int offset, int limit) {
    String sql =
        COLUMNS
            + FROM
            + searchCondition(search)
            + " ORDER BY i.invoice_date DESC, i.id DESC, ii.id LIMIT :limit OFFSET :offset";
    return run(
        "findPage customer items",
        () -> {
          JdbcClient.StatementSpec spec =
              jdbc.sql(sql)
                  .param("customer", customerId)
                  .param("limit", limit)
                  .param("offset", offset);
          if (!searchCondition(search).isEmpty()) {
            spec = spec.param("search", containsPattern(search));
          }
          return spec.query(MAPPER).list();
        });
  }

  /**
   * @param customerId the customer
   * @param search as for {@link #findPage}
   * @return how many lines match
   */
  public long count(int customerId, String search) {
    String sql = "SELECT COUNT(*)" + FROM + searchCondition(search);
    return run(
        "count customer items",
        () -> {
          JdbcClient.StatementSpec spec = jdbc.sql(sql).param("customer", customerId);
          if (!searchCondition(search).isEmpty()) {
            spec = spec.param("search", containsPattern(search));
          }
          return spec.query(Long.class).single();
        });
  }

  /**
   * The newest line of each of the given catalog items the customer was offered or billed: the
   * price history the editor shows next to a line. One query for all of them.
   *
   * @param customerId the customer
   * @param itemIds the catalog ids asked for (articles and services); the caller keeps the types it
   *     asked for
   * @return at most one line per catalog item (type and id), newest document first
   */
  public List<CustomerItemDto> lastPrices(int customerId, java.util.Collection<Integer> itemIds) {
    if (itemIds.isEmpty()) {
      return List.of();
    }
    String sql =
        "SELECT * FROM ("
            + COLUMNS
            + ", ROW_NUMBER() OVER (PARTITION BY ii.item_type, ii.item_id"
            + " ORDER BY i.invoice_date DESC, i.id DESC, ii.id DESC) AS rank_in_item"
            + FROM
            + " AND ii.item_id IN (:ids)) ranked WHERE rank_in_item = 1"
            + " ORDER BY invoice_date DESC, document_id DESC";
    return run(
        "lastPrices",
        () ->
            jdbc.sql(sql).param("customer", customerId).param("ids", itemIds).query(MAPPER).list());
  }
}
