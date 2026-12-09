package de.billery.repository;

import de.billery.data.Dunning;
import de.billery.data.DunningSummary;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.document.DunningStage;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * JDBC access to payment reminders and dunning letters (#70). A dunning is an {@code invoice} row
 * of type 7 with {@code dunned_invoice_id}, {@code dunning_stage}, {@code dunning_fee} and {@code
 * dunning_open_amount}; this repository is the only one that writes or reads those columns ({@link
 * InvoiceRepository} sees the row as an ordinary document without them). The row has no number.
 *
 * <p>The fees of the earlier letters are summed when read, not stored: stages only rise and every
 * letter is frozen and never deleted, so the sum of the lower stages never changes.
 */
@Repository
public class DunningRepository extends BaseRepository {

  /** The dunning joined with the invoice it reminds of, and its last dispatch by mail. */
  private static final String SELECT =
      """
      SELECT d.id, d.dunned_invoice_id, d.dunning_stage, d.invoice_date, d.due_date,
             d.dunning_fee, d.dunning_open_amount, o.document_number AS invoice_number,
             o.invoice_date AS original_date, o.due_date AS original_due_date,
             (SELECT MAX(h.action_date) FROM document_history h
               WHERE h.invoice_id = d.id AND h.action = 'MAIL_SENT') AS last_sent_at,
             (SELECT COALESCE(SUM(p.dunning_fee), 0) FROM invoice p
               WHERE p.dunned_invoice_id = d.dunned_invoice_id
                 AND p.dunning_stage < d.dunning_stage) AS previous_fees
        FROM invoice d JOIN invoice o ON o.id = d.dunned_invoice_id
      """;

  private static final RowMapper<Dunning> MAPPER = (rs, rowNum) -> map(rs);

  private final JdbcClient jdbc;

  /**
   * Creates the repository.
   *
   * @param jdbc the shared JdbcClient
   */
  public DunningRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * The data of a new dunning row.
   *
   * @param invoiceId the dunned invoice
   * @param customerId its customer
   * @param taxRate its tax rate as a percentage like {@code Invoice.getTaxRate()} (the row needs
   *     one; a dunning carries no lines); stored as a fraction
   * @param taxTreatment its tax treatment
   * @param stage the stage
   * @param date the date of the letter
   * @param dueDate the new payment deadline
   * @param fee the fee, at least 0
   * @param openAmount the invoice's open amount now
   */
  public record NewDunning(
      int invoiceId,
      int customerId,
      BigDecimal taxRate,
      String taxTreatment,
      DunningStage stage,
      LocalDate date,
      LocalDate dueDate,
      BigDecimal fee,
      BigDecimal openAmount) {}

  /**
   * Inserts a dunning, issued (status SENT) and without number; its version group is itself.
   *
   * @param d the data
   * @return the new row's id
   */
  public int insert(NewDunning d) {
    return run(
        "insert dunning",
        () -> {
          KeyHolder keys = new GeneratedKeyHolder();
          jdbc.sql(
                  """
                  INSERT INTO invoice (customer_id, invoice_date, due_date, total_price, tax_rate,
                                       tax_treatment, document_type_id, document_status_id,
                                       version, is_latest, dunned_invoice_id, dunning_stage,
                                       dunning_fee, dunning_open_amount)
                  VALUES (:customerId, :date, :dueDate, 0, :taxRate, :taxTreatment, :type,
                          :status, 1, 1, :invoiceId, :stage, :fee, :openAmount)
                  """)
              .param("customerId", d.customerId())
              .param("date", d.date())
              .param("dueDate", d.dueDate())
              .param("taxRate", d.taxRate().movePointLeft(2))
              .param("taxTreatment", d.taxTreatment())
              .param("type", DocumentType.DUNNING)
              .param("status", DocumentStatus.SENT)
              .param("invoiceId", d.invoiceId())
              .param("stage", d.stage().level())
              .param("fee", d.fee())
              .param("openAmount", d.openAmount())
              .update(keys);
          int id = generatedId(keys);
          jdbc.sql("UPDATE invoice SET version_group_id = id WHERE id = :id")
              .param("id", id)
              .update();
          return id;
        });
  }

  /**
   * Loads a dunning.
   *
   * @param id the dunning's document id
   * @return the dunning, or {@code null} if there is none (or the document is no dunning)
   */
  public Dunning findById(int id) {
    return run(
        "findById dunning",
        () ->
            jdbc.sql(SELECT + " WHERE d.id = :id AND d.dunned_invoice_id IS NOT NULL")
                .param("id", id)
                .query(MAPPER)
                .optional()
                .orElse(null));
  }

  /**
   * Returns the dunnings of an invoice, lowest stage first.
   *
   * @param invoiceId the invoice
   * @return the dunnings (empty if none)
   */
  public List<Dunning> findByInvoiceId(int invoiceId) {
    return run(
        "findByInvoiceId dunnings",
        () ->
            jdbc.sql(SELECT + " WHERE d.dunned_invoice_id = :invoiceId ORDER BY d.dunning_stage")
                .param("invoiceId", invoiceId)
                .query(MAPPER)
                .list());
  }

  /**
   * Where each of the given invoices stands in dunning, in one query (for a page of the list).
   *
   * @param invoiceIds the invoices
   * @return invoice id to summary; invoices without dunning are missing
   */
  public Map<Integer, DunningSummary> summariesFor(Collection<Integer> invoiceIds) {
    if (invoiceIds.isEmpty()) {
      return new HashMap<>();
    }
    return run(
        "dunning summaries",
        () -> {
          Map<Integer, DunningSummary> result = new HashMap<>();
          jdbc.sql(
                  """
                  SELECT dunned_invoice_id, MAX(dunning_stage) AS stage, MAX(due_date) AS due
                    FROM invoice WHERE dunned_invoice_id IN (:ids) GROUP BY dunned_invoice_id
                  """)
              .param("ids", invoiceIds)
              .query(
                  rs -> {
                    result.put(
                        rs.getInt("dunned_invoice_id"),
                        new DunningSummary(rs.getInt("stage"), localDate(rs, "due")));
                  });
          return result;
        });
  }

  /**
   * Stores the letter text of a dunning, resolved once when it is created.
   *
   * @param id the dunning
   * @param notes the text
   */
  public void updateNotes(int id, String notes) {
    run(
        "dunning notes",
        () ->
            jdbc.sql("UPDATE invoice SET notes = :notes WHERE id = :id")
                .param("notes", notes)
                .param("id", id)
                .update());
  }

  private static Dunning map(ResultSet rs) throws SQLException {
    return new Dunning(
        rs.getInt("id"),
        rs.getInt("dunned_invoice_id"),
        DunningStage.fromLevel(rs.getInt("dunning_stage")),
        localDate(rs, "invoice_date"),
        localDate(rs, "due_date"),
        rs.getBigDecimal("dunning_fee").setScale(2),
        rs.getBigDecimal("previous_fees").setScale(2),
        rs.getBigDecimal("dunning_open_amount").setScale(2),
        rs.getString("invoice_number"),
        localDate(rs, "original_date"),
        localDate(rs, "original_due_date"),
        rs.getObject("last_sent_at", LocalDateTime.class));
  }

  private static LocalDate localDate(ResultSet rs, String column) throws SQLException {
    return rs.getObject(column, LocalDate.class);
  }
}
