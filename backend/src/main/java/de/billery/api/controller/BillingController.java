package de.billery.api.controller;

import de.billery.api.dto.InvoiceDto;
import de.billery.document.BillingRequest;
import de.billery.document.BillingService;
import org.springframework.web.bind.annotation.*;

/** Progress billing for one accepted offer. All amounts come from its stored item tree. */
@RestController
@RequestMapping("/api/invoices/{id}/billing")
public class BillingController {
  private final BillingService billing;
  private final InvoiceDtoMapper dtos;

  public BillingController(BillingService billing, InvoiceDtoMapper dtos) {
    this.billing = billing;
    this.dtos = dtos;
  }

  /** Latest twenty stages first, with totals for the whole job. */
  @GetMapping
  public BillingService.Summary summary(
      @PathVariable int id, @RequestParam(defaultValue = "0") int page) {
    return billing.summary(id, page);
  }

  /**
   * Start an unnumbered draft. The usual issue, payment, deletion and cancellation routes apply.
   */
  @PostMapping
  public InvoiceDto create(@PathVariable int id, @RequestBody BillingRequest request) {
    return dtos.one(billing.create(id, request));
  }
}
