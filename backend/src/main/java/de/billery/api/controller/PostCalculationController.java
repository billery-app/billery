package de.billery.api.controller;

import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.statistics.PostCalculation;
import de.billery.statistics.PostCalculation.PostCalculationPage;
import de.billery.statistics.PostCalculationService;
import java.time.LocalDate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only net comparison for an individual plan or one page of jobs. */
@RestController
@RequestMapping("/api/invoices")
public class PostCalculationController {
  private final PostCalculationService reports;

  public PostCalculationController(PostCalculationService reports) {
    this.reports = reports;
  }

  /** Includes both boundary dates. */
  @GetMapping("/post-calculations")
  public PostCalculationPage page(
      @RequestParam LocalDate from,
      @RequestParam LocalDate to,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "5") int size) {
    if (page < 0
        || page > InvoiceController.MAX_PAGE
        || size < 1
        || size > InvoiceController.MAX_PAGE_SIZE) {
      throw ApiException.badRequest(RequestErrorCode.PAGE_INVALID);
    }
    if (from.isAfter(to)) {
      throw ApiException.badRequest(RequestErrorCode.PERIOD_INVALID);
    }
    return reports.page(from, to, page, size);
  }

  /** A plan with no active invoices returns 204, a missing document 404. */
  @GetMapping("/{id}/post-calculation")
  public ResponseEntity<PostCalculation> detail(@PathVariable int id) {
    return reports
        .detail(id)
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.noContent().build());
  }
}
