package de.billery.repository;

import static de.billery.db.DatabaseUtils.nullToEmpty;

import de.billery.data.RecurringPlan;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * The recurring invoices of the company ({@code recurring_plan}, #71). In SaaS row-level security
 * limits every statement to the active company. {@link #lock} takes the row lock under which the
 * job creates a plan's drafts, so two instances never create the same period twice.
 */
@Repository
public class RecurringPlanRepository extends BaseRepository {

  private static final String COLUMNS =
      "p.id, p.source_invoice_id, p.interval_months, p.start_date, p.end_date, p.next_date,"
          + " p.active, p.include_service_period, p.unseen_drafts";

  private static final RowMapper<RecurringPlan> PLAN =
      (rs, rowNum) ->
          new RecurringPlan(
              rs.getInt("id"),
              rs.getInt("source_invoice_id"),
              rs.getInt("interval_months"),
              rs.getObject("start_date", LocalDate.class),
              rs.getObject("end_date", LocalDate.class),
              rs.getObject("next_date", LocalDate.class),
              rs.getInt("active") == 1,
              rs.getInt("include_service_period") == 1,
              rs.getInt("unseen_drafts"),
              "",
              "",
              "");

  private static final RowMapper<RecurringPlan> LISTED =
      (rs, rowNum) -> {
        RecurringPlan plan = PLAN.mapRow(rs, rowNum);
        LocalDate date = rs.getObject("invoice_date", LocalDate.class);
        String name = nullToEmpty(rs.getString("customer_name"));
        return new RecurringPlan(
            plan.id(),
            plan.sourceInvoiceId(),
            plan.intervalMonths(),
            plan.startDate(),
            plan.endDate(),
            plan.nextDate(),
            plan.active(),
            plan.includeServicePeriod(),
            plan.unseenDrafts(),
            nullToEmpty(rs.getString("document_number")),
            date == null ? "" : date.toString(),
            name);
      };

  private final JdbcClient jdbc;

  /**
   * @param jdbc the shared JdbcClient
   */
  public RecurringPlanRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * @return the company's plans with their source's number, date and customer, the next due first
   */
  public List<RecurringPlan> findAll() {
    return run(
        "findAll recurring plans",
        () ->
            jdbc.sql(
                    "SELECT "
                        + COLUMNS
                        + ", i.document_number, i.invoice_date, "
                        + CustomerNames.displayNameSql("c")
                        + " AS customer_name"
                        + " FROM recurring_plan p JOIN invoice i ON i.id = p.source_invoice_id"
                        + " LEFT JOIN customer c ON c.id = i.customer_id"
                        + " ORDER BY p.active DESC, p.next_date, p.id")
                .query(LISTED)
                .list());
  }

  /**
   * @param id the plan
   * @return the plan (without the list's source columns), or null
   */
  public RecurringPlan findById(int id) {
    return run(
        "findById recurring plan",
        () ->
            jdbc.sql("SELECT " + COLUMNS + " FROM recurring_plan p WHERE p.id = :id")
                .param("id", id)
                .query(PLAN)
                .optional()
                .orElse(null));
  }

  /**
   * Reads a plan and locks its row until the transaction ends.
   *
   * @param id the plan
   * @return the plan as it is now, or null if it is gone
   */
  public RecurringPlan lock(int id) {
    return run(
        "lock recurring plan",
        () ->
            jdbc.sql("SELECT " + COLUMNS + " FROM recurring_plan p WHERE p.id = :id FOR UPDATE")
                .param("id", id)
                .query(PLAN)
                .optional()
                .orElse(null));
  }

  /**
   * @param today the current date
   * @return the ids of the active plans with a draft due on {@code today}
   */
  public List<Integer> findDueIds(LocalDate today) {
    return run(
        "findDueIds recurring plans",
        () ->
            jdbc.sql(
                    """
                    SELECT id FROM recurring_plan
                    WHERE active = 1 AND next_date <= :today
                      AND (end_date IS NULL OR next_date <= end_date)
                    ORDER BY id
                    """)
                .param("today", today)
                .query(Integer.class)
                .list());
  }

  /**
   * Stores a new plan; its next date is its start.
   *
   * @param sourceInvoiceId the invoice to copy
   * @param intervalMonths 1, 3 or 12
   * @param startDate the first date
   * @param endDate the last possible date, or null
   * @return the plan's id
   */
  public int insert(
      int sourceInvoiceId,
      int intervalMonths,
      LocalDate startDate,
      LocalDate endDate,
      boolean includeServicePeriod) {
    return run(
        "insert recurring plan",
        () -> {
          KeyHolder keys = new GeneratedKeyHolder();
          jdbc.sql(
                  """
                  INSERT INTO recurring_plan (source_invoice_id, interval_months, start_date,
                      end_date, next_date, include_service_period)
                  VALUES (:source, :interval, :start, :end, :start, :includePeriod)
                  """)
              .param("source", sourceInvoiceId)
              .param("interval", intervalMonths)
              .param("start", startDate)
              .param("end", endDate)
              .param("includePeriod", includeServicePeriod ? 1 : 0)
              .update(keys, "id");
          return generatedId(keys);
        });
  }

  /**
   * Changes what the user may change of a plan.
   *
   * @param id the plan
   * @param intervalMonths 1, 3 or 12
   * @param endDate the last possible date, or null
   * @param active false to pause
   * @param includeServicePeriod whether generated drafts get a service period
   * @param nextDate the date of the next draft
   * @return true if the plan existed
   */
  public boolean update(
      int id,
      int intervalMonths,
      LocalDate endDate,
      boolean active,
      boolean includeServicePeriod,
      LocalDate nextDate) {
    return run(
        "update recurring plan",
        () ->
            jdbc.sql(
                        """
                        UPDATE recurring_plan SET interval_months = :interval, end_date = :end,
                            active = :active, include_service_period = :includePeriod,
                            next_date = :next
                        WHERE id = :id
                        """)
                    .param("id", id)
                    .param("interval", intervalMonths)
                    .param("end", endDate)
                    .param("active", active ? 1 : 0)
                    .param("includePeriod", includeServicePeriod ? 1 : 0)
                    .param("next", nextDate)
                    .update()
                > 0);
  }

  /**
   * Records drafts the job created.
   *
   * @param id the plan
   * @param nextDate the date of the next draft
   * @param created how many drafts were created
   */
  public void advance(int id, LocalDate nextDate, int created) {
    run(
        "advance recurring plan",
        () ->
            jdbc.sql(
                    """
                    UPDATE recurring_plan SET next_date = :next,
                        unseen_drafts = unseen_drafts + :created
                    WHERE id = :id
                    """)
                .param("id", id)
                .param("next", nextDate)
                .param("created", created)
                .update());
  }

  /** Marks every created draft as seen (the dashboard notice was dismissed). */
  public void clearUnseen() {
    run(
        "clearUnseen recurring plans",
        () ->
            jdbc.sql("UPDATE recurring_plan SET unseen_drafts = 0 WHERE unseen_drafts > 0")
                .update());
  }

  /**
   * @param id the plan
   * @return true if it existed
   */
  public boolean delete(int id) {
    return run(
        "delete recurring plan",
        () -> jdbc.sql("DELETE FROM recurring_plan WHERE id = :id").param("id", id).update() > 0);
  }
}
