package de.billery.repository;

import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Which catalog items come together on the issued invoices (not drafts, not cancelled; invoices,
 * progress and final invoices): the counts behind the reminder of a forgotten line.
 */
@org.springframework.stereotype.Repository
public class ItemCompanionRepository extends BaseRepository {

  private static final String OPERATION = "item companions";

  /** The invoices that bill the item. */
  private static final String INVOICES_WITH_ITEM =
      """
      SELECT b.invoice_id FROM invoice_item b JOIN invoice i ON i.id = b.invoice_id
      WHERE UPPER(b.item_type) = :type AND b.item_id = :id
        AND i.document_type_id IN (1, 4, 5) AND i.document_status_id NOT IN (1, 8)
      """;

  private final JdbcClient jdbc;

  /**
   * A catalog item and on how many of the invoices it appears.
   *
   * @param itemType {@code service} or {@code article}
   * @param itemId its catalog id
   * @param invoices the invoices with both
   */
  public record Count(String itemType, int itemId, long invoices) {}

  /**
   * @param jdbc the shared JdbcClient
   */
  public ItemCompanionRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * @param itemType {@code service} or {@code article}
   * @param itemId its catalog id
   * @return on how many issued invoices the item is billed
   */
  public long invoicesWith(String itemType, int itemId) {
    return run(
        OPERATION,
        () ->
            jdbc.sql("SELECT COUNT(DISTINCT x.invoice_id) FROM (" + INVOICES_WITH_ITEM + ") x")
                .param("type", itemType.toUpperCase(Locale.ROOT))
                .param("id", itemId)
                .query(Long.class)
                .single());
  }

  /**
   * The other catalog items on those invoices, most frequent first.
   *
   * @param itemType {@code service} or {@code article}
   * @param itemId its catalog id
   * @param limit how many to return
   * @return each other item with the number of invoices it shares with the item
   */
  public List<Count> companions(String itemType, int itemId, int limit) {
    return run(
        OPERATION,
        () ->
            jdbc.sql(
                    "SELECT ii.item_type, ii.item_id, COUNT(DISTINCT ii.invoice_id) AS together"
                        + " FROM invoice_item ii WHERE ii.invoice_id IN ("
                        + INVOICES_WITH_ITEM
                        + ") AND ii.item_id > 0 AND UPPER(ii.item_type) IN ('ARTICLE', 'SERVICE')"
                        + " AND NOT (UPPER(ii.item_type) = :type AND ii.item_id = :id)"
                        + " GROUP BY ii.item_type, ii.item_id"
                        + " ORDER BY together DESC, ii.item_type, ii.item_id LIMIT :limit")
                .param("type", itemType.toUpperCase(Locale.ROOT))
                .param("id", itemId)
                .param("limit", limit)
                .query(
                    (rs, row) ->
                        new Count(
                            rs.getString("item_type").toLowerCase(Locale.ROOT),
                            rs.getInt("item_id"),
                            rs.getLong("together")))
                .list());
  }
}
