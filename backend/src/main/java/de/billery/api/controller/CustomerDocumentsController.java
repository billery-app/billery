package de.billery.api.controller;

import de.billery.api.dto.CustomerSummaryDto;
import de.billery.api.dto.InvoicePageDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.repository.CustomerRepository;
import de.billery.repository.InvoiceItemRepository;
import de.billery.repository.InvoiceListQuery;
import de.billery.repository.InvoiceListRepository;
import de.billery.repository.PaymentRepository;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatCalculator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The documents of the customer card, a page at a time, and the figures above them (Prüfbericht F7:
 * the card used to load every document of the customer at once).
 */
@RestController
public class CustomerDocumentsController {

  /** Documents per page of a tab of the customer card, unless the request asks for another size. */
  static final int DEFAULT_PAGE_SIZE = 20;

  private static final int MAX_PAGE_SIZE = 200;
  private static final int MAX_PAGE = 10_000;

  /** Documents loaded per batch while the summary adds up the open amounts. */
  private static final int SUMMARY_BATCH = 500;

  /**
   * The tabs of the card: issued invoices that are not cancelled, and offers and cost calculations
   * still in play.
   */
  enum Tab {
    INVOICES(
        List.of(DocumentType.INVOICE, DocumentType.PARTED_INVOICE, DocumentType.FINAL_INVOICE),
        "issued"),
    OFFERS(List.of(DocumentType.OFFER), "active"),
    CALCULATIONS(List.of(DocumentType.COST_CALCULATION), "active");

    final List<Integer> types;
    final String status;

    Tab(List<Integer> types, String status) {
      this.types = types;
      this.status = status;
    }

    /** Active and archived documents alike, as the card always showed them. */
    InvoiceListQuery query(int customerId) {
      return new InvoiceListQuery(
          types, null, null, null, null, null, status, LocalDate.now(), customerId);
    }
  }

  private final CustomerRepository customers;
  private final InvoiceListRepository invoiceList;
  private final InvoiceItemRepository invoiceItems;
  private final PaymentRepository payments;
  private final InvoiceDtoMapper dtos;

  /**
   * @param customers checks that the customer exists
   * @param invoiceList pages and counts the documents
   * @param invoiceItems the lines of a batch of invoices, for their gross amounts
   * @param payments the payments of a batch of invoices
   * @param dtos converts a page of documents
   */
  public CustomerDocumentsController(
      CustomerRepository customers,
      InvoiceListRepository invoiceList,
      InvoiceItemRepository invoiceItems,
      PaymentRepository payments,
      InvoiceDtoMapper dtos) {
    this.customers = customers;
    this.invoiceList = invoiceList;
    this.invoiceItems = invoiceItems;
    this.payments = payments;
    this.dtos = dtos;
  }

  /**
   * One page of a tab of the customer card, newest first (drafts on top).
   *
   * @param id the customer
   * @param tab {@code invoices}, {@code offers} or {@code calculations}
   * @param page 0-based page number, 0 to 10 000
   * @param size documents per page, 1 to 200
   * @return the page; 404 for an unknown customer, 400 for an unknown tab or page
   */
  @GetMapping("/api/customers/{id}/documents")
  public InvoicePageDto documents(
      @PathVariable int id,
      @RequestParam String tab,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
    requireCustomer(id);
    if (page < 0 || page > MAX_PAGE || size < 1 || size > MAX_PAGE_SIZE) {
      throw ApiException.badRequest(RequestErrorCode.PAGE_INVALID);
    }
    return dtos.page(tab(tab).query(id), page, size, false);
  }

  /**
   * The figures of the customer card, summed on the server.
   *
   * @param id the customer
   * @return received and open amounts and the number of documents per tab; 404 for an unknown
   *     customer
   */
  @GetMapping("/api/customers/{id}/summary")
  public CustomerSummaryDto summary(@PathVariable int id) {
    requireCustomer(id);
    BigDecimal received = BigDecimal.ZERO.setScale(2);
    BigDecimal open = BigDecimal.ZERO.setScale(2);
    InvoiceListQuery issued = Tab.INVOICES.query(id);
    for (int offset = 0; ; offset += SUMMARY_BATCH) {
      List<Invoice> batch = invoiceList.findPage(issued, offset, SUMMARY_BATCH);
      List<Integer> ids = batch.stream().map(Invoice::getId).toList();
      Map<Integer, BigDecimal> paid = payments.sumsByInvoiceIds(ids);
      Map<Integer, List<InvoiceItem>> items = invoiceItems.findGroupedByInvoiceIds(ids);
      for (Invoice invoice : batch) {
        BigDecimal paidAmount = paid.getOrDefault(invoice.getId(), BigDecimal.ZERO);
        received = received.add(paidAmount);
        if (invoice.getDocumentStatusId() != DocumentStatus.PAID) {
          BigDecimal gross =
              VatCalculator.calculate(
                      items.getOrDefault(invoice.getId(), List.of()),
                      TaxTreatment.parse(invoice.getTaxTreatment()))
                  .gross();
          open = open.add(gross.subtract(paidAmount));
        }
      }
      if (batch.size() < SUMMARY_BATCH) {
        break;
      }
    }
    return new CustomerSummaryDto(
        received,
        open,
        invoiceList.count(issued),
        invoiceList.count(Tab.OFFERS.query(id)),
        invoiceList.count(Tab.CALCULATIONS.query(id)));
  }

  private void requireCustomer(int id) {
    if (customers.findById(id) == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_CUSTOMER);
    }
  }

  private static Tab tab(String name) {
    for (Tab t : Tab.values()) {
      if (t.name().equalsIgnoreCase(name)) {
        return t;
      }
    }
    throw ApiException.badRequest(RequestErrorCode.FILTER_INVALID);
  }
}
