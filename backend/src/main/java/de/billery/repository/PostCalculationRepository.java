package de.billery.repository;

import de.billery.data.BillingSnapshot;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Follow explicit conversions and billing links. Never infer a job from a shared customer. */
@Repository
public class PostCalculationRepository extends BaseRepository {
  private final JdbcClient jdbc;

  /**
   * p is the baseline. For a cost calculation its converted offer o supplies the invoice links. The
   * OR joins a final only once even though it also closes the offer. Archived invoices count.
   */
  private static final String LINKS =
      """
      FROM invoice p
      LEFT JOIN invoice o ON p.document_type_id = 3 AND o.id = p.converted_to_invoice_id
        AND o.document_type_id = 2 AND o.customer_id = p.customer_id
      JOIN invoice i ON i.customer_id = p.customer_id AND i.document_type_id IN (1,4,5)
        AND i.document_status_id IN (2,6,9)
        AND ((i.id = COALESCE(o.converted_to_invoice_id, p.converted_to_invoice_id)
              AND i.billing_snapshot IS NULL)
          OR (i.parent_invoice_id = COALESCE(o.id,p.id) AND i.billing_snapshot IS NOT NULL))
      """;

  public PostCalculationRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * One row per job, in the period of the latest active invoice. Prefer the offer over its
   * estimate.
   */
  public List<Integer> page(LocalDate from, LocalDate to, int offset, int limit) {
    return run(
        "post-calculation page",
        () ->
            jdbc.sql(
                    "SELECT p.id "
                        + LINKS
                        + """
          WHERE p.document_type_id IN (2,3) AND o.id IS NULL
          GROUP BY p.id HAVING MAX(i.invoice_date) BETWEEN :start AND :endDate
          ORDER BY MAX(i.invoice_date) DESC, p.id DESC LIMIT :limit OFFSET :offset
          """)
                .param("start", from)
                .param("endDate", to)
                .param("limit", limit)
                .param("offset", offset)
                .query(Integer.class)
                .list());
  }

  /** Only report fields, without stored HTML or party snapshots. */
  public record Entry(
      int planId,
      int planType,
      String planNumber,
      String customer,
      int invoiceId,
      String invoiceNumber,
      LocalDate date,
      BillingSnapshot billing) {}

  /** Fetch all stages for a page of plans, including work invoiced before the page's period. */
  public List<Entry> entries(List<Integer> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    return run(
        "post-calculation documents",
        () ->
            jdbc.sql(
                    """
          SELECT p.id, p.document_type_id, p.document_number, %s AS customer_name,
                 i.id AS billed_id, i.document_number AS billed_number, i.invoice_date, i.billing_snapshot
          """
                            .formatted(CustomerNames.displayNameSql("c"))
                        + LINKS
                        + """
          JOIN customer c ON c.id = p.customer_id
          WHERE p.document_type_id IN (2,3) AND p.id IN (:ids)
          ORDER BY i.invoice_date, i.id
          """)
                .param("ids", ids)
                .query(
                    (rs, row) ->
                        new Entry(
                            rs.getInt("id"),
                            rs.getInt("document_type_id"),
                            rs.getString("document_number"),
                            rs.getString("customer_name"),
                            rs.getInt("billed_id"),
                            rs.getString("billed_number"),
                            rs.getObject("invoice_date", LocalDate.class),
                            BillingSnapshot.fromJson(rs.getString("billing_snapshot"))))
                .list());
  }
}
