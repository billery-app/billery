package de.billery.api.controller;

import de.billery.api.dto.FullPaymentRequest;
import de.billery.api.dto.PaymentRequest;
import de.billery.data.Payment;
import de.billery.document.DocumentNotFoundException;
import de.billery.document.InvoiceLifecycleService;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.PaymentRepository;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The payments of an invoice ({@code /api/invoices/{id}/payments}): list, record, record the whole
 * open amount at once ("Bezahlt", #72) and reverse. Payments are append-only (GoBD); every write
 * goes through {@link InvoiceLifecycleService}, which derives the status and locks the invoice row,
 * so two requests at the same time can never pay an invoice twice.
 */
@RestController
@RequestMapping("/api/invoices/{id}/payments")
public class PaymentController {

  private final InvoiceLifecycleService lifecycleService;
  private final InvoiceRepository invoiceRepository;
  private final PaymentRepository paymentRepository;

  /**
   * Creates the controller.
   *
   * @param lifecycleService records and reverses payments
   * @param invoiceRepository checks that the document exists
   * @param paymentRepository lists the payments
   */
  public PaymentController(
      InvoiceLifecycleService lifecycleService,
      InvoiceRepository invoiceRepository,
      PaymentRepository paymentRepository) {
    this.lifecycleService = lifecycleService;
    this.invoiceRepository = invoiceRepository;
    this.paymentRepository = paymentRepository;
  }

  /**
   * Lists the payments of a document, reversals included.
   *
   * @param id the document
   * @return the payments, oldest first
   */
  @GetMapping
  public List<Payment> getPayments(@PathVariable Integer id) {
    if (invoiceRepository.findById(id) == null) {
      throw new DocumentNotFoundException(id);
    }
    return paymentRepository.findByInvoiceId(id);
  }

  /**
   * Records a payment for an issued, open invoice; the status follows from the paid sum.
   *
   * @param id the invoice
   * @param body date, amount and optional details
   * @return the saved payment
   */
  @PostMapping
  public Payment recordPayment(@PathVariable Integer id, @RequestBody PaymentRequest body) {
    return lifecycleService.recordPayment(
        id,
        body.paymentDate(),
        body.amount(),
        body.paymentMethod(),
        body.reference(),
        body.notes());
  }

  /**
   * Records the whole open amount as one payment ("Bezahlt" in the list and on the dashboard). The
   * open amount is read under the lock, so a second click pays nothing twice but is refused.
   *
   * @param id the invoice
   * @param body the day the money arrived
   * @return the saved payment (its id lets the SPA offer "Rückgängig")
   */
  @PostMapping("/full")
  public Payment recordFullPayment(@PathVariable Integer id, @RequestBody FullPaymentRequest body) {
    return lifecycleService.recordFullPayment(id, body.paymentDate());
  }

  /**
   * Reverses a mistaken payment with a negative counter-entry (payments are never deleted).
   *
   * @param id the invoice
   * @param paymentId the payment to reverse
   * @return the reversal row
   */
  @PostMapping("/{paymentId}/reverse")
  public Payment reversePayment(@PathVariable Integer id, @PathVariable Integer paymentId) {
    return lifecycleService.reversePayment(id, paymentId);
  }
}
