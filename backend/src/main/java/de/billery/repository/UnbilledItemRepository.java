package de.billery.repository;

import static de.billery.db.DatabaseUtils.emptyToNull;

import de.billery.api.dto.UnbilledItemDto;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

/**
 * Unbilled work and running timers ({@code unbilled_item}). A row is billed while a line of a
 * document points at it ({@code invoice_item.unbilled_item_id}); the list reads that link with the
 * row, in the same query.
 */
@org.springframework.stereotype.Repository
public class UnbilledItemRepository extends BaseRepository {

  /** Which rows a list shows. */
  public enum State {
    /** Not billed and no timer running: ready to bill. */
    OPEN("li.id IS NULL AND u.timer_started_at IS NULL"),
    /** A timer runs. */
    RUNNING("u.timer_started_at IS NOT NULL"),
    /** A line of a document bills it. */
    BILLED("li.id IS NOT NULL");

    private final String condition;

    State(String condition) {
      this.condition = condition;
    }
  }

  private static final String OPERATION = "unbilled items";

  private static final String SELECT =
      """
      SELECT u.*, li.invoice_id AS billed_invoice_id, i.document_number AS billed_number
      FROM unbilled_item u
      LEFT JOIN invoice_item li ON li.unbilled_item_id = u.id
      LEFT JOIN invoice i ON i.id = li.invoice_id
      """;

  private static final RowMapper<UnbilledItemDto> MAPPER =
      (rs, row) ->
          new UnbilledItemDto(
              rs.getInt("id"),
              rs.getInt("customer_id"),
              rs.getString("item_type").toLowerCase(Locale.ROOT),
              rs.getInt("item_id"),
              rs.getString("item_name"),
              rs.getString("item_description"),
              rs.getString("unit"),
              decimalOrZero(rs, "quantity"),
              decimalOrZero(rs, "unit_price"),
              decimalOrZero(rs, "tax_rate_percent"),
              rs.getObject("work_date", java.time.LocalDate.class),
              rs.getObject("timer_started_at", LocalDateTime.class),
              (Integer) rs.getObject("billed_invoice_id"),
              rs.getString("billed_number"));

  private final JdbcClient jdbc;

  /**
   * @param jdbc the shared JdbcClient
   */
  public UnbilledItemRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  private static String where(Integer customerId, State state) {
    return " WHERE "
        + state.condition
        + (customerId != null ? " AND u.customer_id = :customer" : "");
  }

  /**
   * One page of rows in a state, newest work first.
   *
   * @param customerId one customer, or null for all (the running timers of every customer)
   * @param state open, running or billed
   * @param offset rows to skip
   * @param limit rows to return
   * @return the rows
   */
  public List<UnbilledItemDto> findPage(Integer customerId, State state, int offset, int limit) {
    return run(
        OPERATION,
        () -> {
          JdbcClient.StatementSpec spec =
              jdbc.sql(
                      SELECT
                          + where(customerId, state)
                          + " ORDER BY u.work_date DESC, u.id DESC LIMIT :limit OFFSET :offset")
                  .param("limit", limit)
                  .param("offset", offset);
          if (customerId != null) {
            spec = spec.param("customer", customerId);
          }
          return spec.query(MAPPER).list();
        });
  }

  /**
   * @param customerId as for {@link #findPage}
   * @param state as for {@link #findPage}
   * @return how many rows there are
   */
  public long count(Integer customerId, State state) {
    return run(
        OPERATION,
        () -> {
          JdbcClient.StatementSpec spec =
              jdbc.sql(
                  "SELECT COUNT(*) FROM unbilled_item u"
                      + " LEFT JOIN invoice_item li ON li.unbilled_item_id = u.id"
                      + where(customerId, state));
          if (customerId != null) {
            spec = spec.param("customer", customerId);
          }
          return spec.query(Long.class).single();
        });
  }

  /**
   * @param id the row
   * @return it with its billing link, or null if there is none
   */
  public UnbilledItemDto findById(int id) {
    return run(
        OPERATION,
        () ->
            jdbc.sql(SELECT + " WHERE u.id = :id")
                .param("id", id)
                .query(MAPPER)
                .optional()
                .orElse(null));
  }

  /**
   * Stores a new row.
   *
   * @param item the row; its id is ignored
   * @return the new id
   */
  public int insert(UnbilledItemDto item) {
    return run(
        OPERATION,
        () -> {
          KeyHolder keys = new GeneratedKeyHolder();
          bind(
                  jdbc.sql(
                      """
                      INSERT INTO unbilled_item (customer_id, item_type, item_id, item_name,
                          item_description, unit, quantity, unit_price, tax_rate_percent,
                          work_date, timer_started_at)
                      VALUES (:customer, :type, :itemId, :name, :description, :unit, :quantity,
                          :price, :rate, :workDate, :timer)
                      """),
                  item)
              .update(keys);
          return generatedId(keys);
        });
  }

  /**
   * Overwrites a row's fields (not its customer).
   *
   * @param id the row
   * @param item the new values
   */
  public void update(int id, UnbilledItemDto item) {
    run(
        OPERATION,
        () ->
            bind(
                    jdbc.sql(
                        """
                        UPDATE unbilled_item SET item_type = :type, item_id = :itemId,
                            item_name = :name, item_description = :description, unit = :unit,
                            quantity = :quantity, unit_price = :price, tax_rate_percent = :rate,
                            work_date = :workDate, timer_started_at = :timer
                        WHERE id = :id
                        """),
                    item)
                .param("id", id)
                .update());
  }

  /**
   * @param id the row to delete
   */
  public void delete(int id) {
    run(
        OPERATION,
        () -> jdbc.sql("DELETE FROM unbilled_item WHERE id = :id").param("id", id).update());
  }

  private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec spec, UnbilledItemDto i) {
    return spec.param("customer", i.customerId())
        .param("type", i.itemType().toUpperCase(Locale.ROOT))
        .param("itemId", i.itemId() == null ? 0 : i.itemId())
        .param("name", i.itemName())
        .param("description", emptyToNull(i.itemDescription()))
        .param("unit", emptyToNull(i.unit()))
        .param("quantity", i.quantity())
        .param("price", i.unitPrice())
        .param("rate", i.taxRate())
        .param("workDate", i.workDate())
        .param("timer", i.timerStartedAt());
  }
}
