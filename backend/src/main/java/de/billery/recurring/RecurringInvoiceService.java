package de.billery.recurring;

import de.billery.api.error.BadRequestException;
import de.billery.data.Invoice;
import de.billery.data.RecurringPlan;
import de.billery.document.DocumentNotFoundException;
import de.billery.document.DocumentService;
import de.billery.document.DocumentType;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.RecurringPlanRepository;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Recurring invoices (#71): plans that copy an invoice into a new draft on every due date. A draft
 * is dated on its due date, bills the period from that date to the day before the next one ({@code
 * {{leistungszeitraum}}} in its line texts is replaced) and keeps the source's payment term.
 * Billery never issues or sends such a draft; that stays one click of the user.
 *
 * <p>{@link #createDueDrafts} is called by the background job of the mode (self-host and desktop
 * {@code RecurringInvoiceJob}, SaaS once per company with due plans). It catches up missed dates,
 * one draft per date and at most {@link #MAX_DRAFTS_PER_RUN} per plan and run, each plan in its own
 * transaction under its row lock, so a failing plan does not stop the others and two instances
 * never create the same period.
 */
@Service
public class RecurringInvoiceService {

  /** The most drafts one plan gets in one run (a plan dated years back catches up over runs). */
  static final int MAX_DRAFTS_PER_RUN = 24;

  private static final Logger LOG = Logger.getLogger(RecurringInvoiceService.class.getName());
  private static final Map<Integer, String> INTERVAL_NAMES =
      Map.of(1, "monatlich", 3, "vierteljährlich", 12, "jährlich");

  private final RecurringPlanRepository plans;
  private final InvoiceRepository invoices;
  private final DocumentService documents;
  private final TransactionTemplate transactions;

  /**
   * @param plans the plans
   * @param invoices reads the source invoices
   * @param documents copies a source into a period's draft
   * @param transactions one transaction per plan and run
   */
  public RecurringInvoiceService(
      RecurringPlanRepository plans,
      InvoiceRepository invoices,
      DocumentService documents,
      TransactionTemplate transactions) {
    this.plans = plans;
    this.invoices = invoices;
    this.documents = documents;
    this.transactions = transactions;
  }

  /**
   * @return the company's plans with their source's number, date and customer
   */
  public List<RecurringPlan> list() {
    return plans.findAll();
  }

  /**
   * @param id the plan
   * @return the plan (without the list's source columns), or null
   */
  public RecurringPlan find(int id) {
    return plans.findById(id);
  }

  /**
   * Sets up a plan. Its first draft is created on {@code startDate} (by the next run of the job
   * when that date has already come).
   *
   * @param sourceInvoiceId the invoice to repeat (an invoice type, not a credit note)
   * @param intervalMonths 1, 3 or 12
   * @param startDate the date of the first draft
   * @param endDate the last possible date, or null for none
   * @return the plan
   * @throws DocumentNotFoundException (404) when the source does not exist
   * @throws BadRequestException (400) for another document type, interval or impossible dates
   */
  public RecurringPlan create(
      int sourceInvoiceId, int intervalMonths, LocalDate startDate, LocalDate endDate) {
    return create(sourceInvoiceId, intervalMonths, startDate, endDate, true);
  }

  /**
   * Sets up a plan. Its first draft is created on {@code startDate} (by the next run of the job
   * when that date has already come).
   *
   * @param sourceInvoiceId the invoice to repeat (an invoice type, not a credit note)
   * @param intervalMonths 1, 3 or 12
   * @param startDate the date of the first draft
   * @param endDate the last possible date, or null for none
   * @param includeServicePeriod true to set each draft's service period to the interval, false for
   *     recurring single-day services without a billing period
   * @return the plan
   * @throws DocumentNotFoundException (404) when the source does not exist
   * @throws BadRequestException (400) for another document type, interval or impossible dates
   */
  public RecurringPlan create(
      int sourceInvoiceId,
      int intervalMonths,
      LocalDate startDate,
      LocalDate endDate,
      boolean includeServicePeriod) {
    Invoice source = invoices.findById(sourceInvoiceId);
    if (source == null) {
      throw new DocumentNotFoundException(sourceInvoiceId);
    }
    if (source.getBilling() != null || !DocumentType.isInvoice(source.getDocumentTypeId())) {
      throw new BadRequestException(RecurringErrorCode.RECURRING_SOURCE.with());
    }
    check(intervalMonths, startDate, endDate);
    return plans.findById(
        plans.insert(sourceInvoiceId, intervalMonths, startDate, endDate, includeServicePeriod));
  }

  /** Changes a plan, keeping its {@code includeServicePeriod} setting. */
  public RecurringPlan update(
      int id, int intervalMonths, LocalDate endDate, boolean active, LocalDate today) {
    RecurringPlan plan = plans.findById(id);
    if (plan == null) {
      return null;
    }
    return update(id, intervalMonths, endDate, active, plan.includeServicePeriod(), today);
  }

  /**
   * Changes a plan. A paused plan that is resumed continues with its first date from today on, so
   * the dates of the pause are not caught up.
   *
   * @param id the plan
   * @param intervalMonths 1, 3 or 12
   * @param endDate the last possible date, or null
   * @param active false to pause
   * @param includeServicePeriod whether generated drafts get a service period
   * @param today the current date
   * @return the plan, or null if it does not exist
   * @throws BadRequestException (400) for an interval or end date that is not possible
   */
  public RecurringPlan update(
      int id,
      int intervalMonths,
      LocalDate endDate,
      boolean active,
      boolean includeServicePeriod,
      LocalDate today) {
    RecurringPlan plan = plans.findById(id);
    if (plan == null) {
      return null;
    }
    check(intervalMonths, plan.startDate(), endDate);
    RecurringPlan changed =
        new RecurringPlan(
            id,
            plan.sourceInvoiceId(),
            intervalMonths,
            plan.startDate(),
            endDate,
            plan.nextDate(),
            active,
            includeServicePeriod,
            plan.unseenDrafts(),
            "",
            "",
            "");
    LocalDate next = plan.nextDate();
    if (active && !plan.active()) {
      while (next.isBefore(today)) {
        next = changed.after(next);
      }
    }
    plans.update(id, intervalMonths, endDate, active, includeServicePeriod, next);
    return plans.findById(id);
  }

  /**
   * Deletes a plan; the drafts it created stay.
   *
   * @param id the plan
   * @return true if it existed
   */
  public boolean delete(int id) {
    return plans.delete(id);
  }

  /** Acknowledges the drafts created so far (the dashboard notice). */
  public void markSeen() {
    plans.clearUnseen();
  }

  /**
   * Creates the drafts due on {@code today} for every plan of the active company.
   *
   * @param today the current date
   * @return how many drafts were created
   */
  public int createDueDrafts(LocalDate today) {
    int created = 0;
    for (int id : plans.findDueIds(today)) {
      try {
        created += transactions.execute(status -> createDrafts(id, today));
      } catch (RuntimeException e) {
        LOG.log(Level.WARNING, "Recurring plan " + id + " created no draft", e);
      }
    }
    return created;
  }

  /** Creates one plan's due drafts under its row lock; returns how many. */
  private int createDrafts(int id, LocalDate today) {
    RecurringPlan plan = plans.lock(id);
    if (plan == null || !plan.isDue(today)) {
      return 0; // deleted, paused or handled by another instance meanwhile
    }
    Invoice source = invoices.findById(plan.sourceInvoiceId());
    long paymentDays = paymentDays(source);
    String note =
        "Aus Serie ("
            + INTERVAL_NAMES.getOrDefault(plan.intervalMonths(), "")
            + ") von "
            + sourceName(source);
    LocalDate date = plan.nextDate();
    int count = 0;
    while (count < MAX_DRAFTS_PER_RUN
        && !date.isAfter(today)
        && (plan.endDate() == null || !date.isAfter(plan.endDate()))) {
      LocalDate next = plan.after(date);
      documents.copyForPeriod(
          source,
          date,
          paymentDays < 0 ? null : date.plusDays(paymentDays),
          plan.includeServicePeriod() ? date : null,
          plan.includeServicePeriod() ? next.minusDays(1) : null,
          note);
      date = next;
      count++;
    }
    plans.advance(id, date, count);
    return count;
  }

  /** The source's number, or "Entwurf vom 08.09.2026" while it has none. */
  private static String sourceName(Invoice source) {
    String number = source.getDocumentNumber();
    if (number != null && !number.isEmpty()) {
      return number;
    }
    String date = source.getInvoiceDate();
    return date == null || date.isEmpty()
        ? "Entwurf"
        : "Entwurf vom "
            + java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")
                .format(LocalDate.parse(date));
  }

  /** The source's payment term in days, or -1 when it has no due date. */
  private static long paymentDays(Invoice source) {
    String invoiceDate = source.getInvoiceDate();
    String dueDate = source.getDueDate();
    if (invoiceDate == null || invoiceDate.isEmpty() || dueDate == null || dueDate.isEmpty()) {
      return -1;
    }
    long days = ChronoUnit.DAYS.between(LocalDate.parse(invoiceDate), LocalDate.parse(dueDate));
    return Math.max(0, days);
  }

  private static void check(int intervalMonths, LocalDate startDate, LocalDate endDate) {
    if (!RecurringPlan.INTERVALS.contains(intervalMonths)) {
      throw new BadRequestException(RecurringErrorCode.RECURRING_INTERVAL.with());
    }
    if (startDate == null) {
      throw new BadRequestException(RecurringErrorCode.RECURRING_START_MISSING.with());
    }
    if (endDate != null && endDate.isBefore(startDate)) {
      throw new BadRequestException(RecurringErrorCode.RECURRING_DATES.with());
    }
  }
}
