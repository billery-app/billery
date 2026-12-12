package de.billery.api.controller;

import de.billery.api.dto.RecurringPlanDto;
import de.billery.api.dto.RecurringPlanRequest;
import de.billery.api.error.ApiException;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.RequestErrorCode;
import de.billery.data.RecurringPlan;
import de.billery.recurring.RecurringErrorCode;
import de.billery.recurring.RecurringInvoiceService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The recurring invoices of the company (#71): set up from an invoice in the document view, managed
 * under Settings → Wiederkehrende Rechnungen. The drafts themselves are created by the background
 * job; {@code POST /seen} dismisses the dashboard notice about them.
 */
@RestController
@RequestMapping("/api/recurring-plans")
public class RecurringPlanController {

  private final RecurringInvoiceService service;

  /**
   * @param service the plans
   */
  public RecurringPlanController(RecurringInvoiceService service) {
    this.service = service;
  }

  /**
   * @return the company's plans, active ones first, by next date
   */
  @GetMapping
  public List<RecurringPlanDto> list() {
    return service.list().stream().map(RecurringPlanDto::from).toList();
  }

  /**
   * Sets up a plan.
   *
   * @param request source, interval, start and optional end
   * @return the plan; 400 for a missing source, another document type, interval or impossible
   *     dates; 404 for a source that does not exist
   */
  @PostMapping
  public RecurringPlanDto create(@RequestBody RecurringPlanRequest request) {
    if (request == null || request.sourceInvoiceId() == null) {
      throw new BadRequestException(RecurringErrorCode.RECURRING_SOURCE.with());
    }
    boolean includePeriod =
        request.includeServicePeriod() == null || request.includeServicePeriod();
    return RecurringPlanDto.from(
        service.create(
            request.sourceInvoiceId(),
            intervalOf(request),
            request.startDate(),
            request.endDate(),
            includePeriod));
  }

  /**
   * Changes interval, end or pause of a plan.
   *
   * @param id the plan
   * @param request interval, end and {@code active}
   * @return the plan; 404 if it does not exist; 400 for an interval or end not possible
   */
  @PutMapping("/{id}")
  public ResponseEntity<RecurringPlanDto> update(
      @PathVariable int id, @RequestBody RecurringPlanRequest request) {
    if (request == null) {
      throw new BadRequestException(RecurringErrorCode.RECURRING_INTERVAL.with());
    }
    RecurringPlan existing = service.find(id);
    if (existing == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_RECURRING_PLAN);
    }
    boolean active = request.active() == null ? existing.active() : request.active();
    boolean includePeriod =
        request.includeServicePeriod() == null
            ? existing.includeServicePeriod()
            : request.includeServicePeriod();
    RecurringPlan updated =
        service.update(
            id, intervalOf(request), request.endDate(), active, includePeriod, LocalDate.now());
    if (updated == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_RECURRING_PLAN);
    }
    return ResponseEntity.ok(RecurringPlanDto.from(updated));
  }

  /**
   * Deletes a plan; the drafts it created stay.
   *
   * @param id the plan
   * @return 204, or 404 if it does not exist
   */
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> delete(@PathVariable int id) {
    if (!service.delete(id)) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_RECURRING_PLAN);
    }
    return ResponseEntity.noContent().build();
  }

  /**
   * Dismisses the notice about drafts created by plans.
   *
   * @return 204
   */
  @PostMapping("/seen")
  public ResponseEntity<Void> markSeen() {
    service.markSeen();
    return ResponseEntity.noContent().build();
  }

  private static int intervalOf(RecurringPlanRequest request) {
    if (request.intervalMonths() == null) {
      throw new BadRequestException(RecurringErrorCode.RECURRING_INTERVAL.with());
    }
    return request.intervalMonths();
  }
}
