package de.billery.api.controller;

import de.billery.api.dto.UnbilledItemDto;
import de.billery.api.dto.UnbilledItemPageDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.repository.UnbilledItemRepository;
import de.billery.work.UnbilledWork;
import java.util.Locale;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unbilled work and time tracking ({@link UnbilledWork}): note hours and material for a customer,
 * start and stop a timer, and list what is open, running or billed. The document editor takes open
 * rows over into an invoice; its lines point at them.
 */
@RestController
public class UnbilledItemController {

  private static final int MAX_PAGE_SIZE = 200;
  private static final int MAX_PAGE = 10_000;

  private final UnbilledWork work;
  private final UnbilledItemRepository rows;

  /**
   * @param work the rules of unbilled work
   * @param rows reads the lists
   */
  public UnbilledItemController(UnbilledWork work, UnbilledItemRepository rows) {
    this.work = work;
    this.rows = rows;
  }

  /**
   * Body of {@code POST /api/unbilled/timer}.
   *
   * @param customerId the customer
   * @param serviceId the catalog service the time is billed as, or null
   * @param name the name when there is no service
   */
  public record TimerRequest(Integer customerId, Integer serviceId, String name) {}

  /**
   * One page of rows, newest work first.
   *
   * @param customerId one customer, or none for all
   * @param state {@code open} (default), {@code running} or {@code billed}
   * @param page 0-based page number, 0 to 10 000
   * @param size rows per page, 1 to 200
   * @return the page; 400 for an unknown state or a page outside the range
   */
  @GetMapping("/api/unbilled")
  public UnbilledItemPageDto list(
      @RequestParam(required = false) Integer customerId,
      @RequestParam(defaultValue = "open") String state,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    if (page < 0 || page > MAX_PAGE || size < 1 || size > MAX_PAGE_SIZE) {
      throw ApiException.badRequest(RequestErrorCode.PAGE_INVALID);
    }
    UnbilledItemRepository.State which;
    try {
      which = UnbilledItemRepository.State.valueOf(state.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw ApiException.badRequest(RequestErrorCode.FILTER_INVALID, e);
    }
    return new UnbilledItemPageDto(
        rows.findPage(customerId, which, page * size, size),
        page,
        size,
        rows.count(customerId, which));
  }

  /**
   * Notes work.
   *
   * @param item what was done
   * @return it as stored; 404 for an unknown customer, 400 for incomplete or wrong values
   */
  @PostMapping("/api/unbilled")
  public UnbilledItemDto create(@RequestBody UnbilledItemDto item) {
    return work.create(item);
  }

  /**
   * Changes work that is not billed yet.
   *
   * @param id the row
   * @param item the new values
   * @return it as stored; 404 for an unknown row, 409 when it is billed
   */
  @PutMapping("/api/unbilled/{id}")
  public UnbilledItemDto update(@PathVariable int id, @RequestBody UnbilledItemDto item) {
    return work.update(id, item);
  }

  /**
   * Deletes work that is not billed yet.
   *
   * @param id the row
   * @return 204; 404 for an unknown row, 409 when it is billed
   */
  @DeleteMapping("/api/unbilled/{id}")
  public ResponseEntity<Void> delete(@PathVariable int id) {
    work.delete(id);
    return ResponseEntity.noContent().build();
  }

  /**
   * Starts a timer.
   *
   * @param request the customer and the service or a name
   * @return the running timer; 404 for an unknown customer or service, 400 without either
   */
  @PostMapping("/api/unbilled/timer")
  public UnbilledItemDto startTimer(@RequestBody TimerRequest request) {
    if (request == null || request.customerId() == null) {
      throw ApiException.badRequest(RequestErrorCode.UNBILLED_INVALID);
    }
    return work.startTimer(request.customerId(), request.serviceId(), request.name());
  }

  /**
   * Stops a running timer; its hours, rounded up to the quarter hour, become its quantity.
   *
   * @param id the timer
   * @return the stopped row; 404 for an unknown row, 409 when no timer runs
   */
  @PostMapping("/api/unbilled/{id}/stop")
  public UnbilledItemDto stopTimer(@PathVariable int id) {
    return work.stopTimer(id);
  }
}
