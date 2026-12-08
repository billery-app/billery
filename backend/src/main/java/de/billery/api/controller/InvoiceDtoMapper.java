package de.billery.api.controller;

import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.data.Customer;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.document.InvoiceLifecycleService;
import de.billery.repository.CustomerRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.PaymentRepository;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatBreakdown;
import de.billery.tax.VatCalculator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Turns stored documents into the {@link InvoiceDto}s the SPA receives (#84, out of {@link
 * InvoiceController}): the customer's name, the item tree, the VAT totals ({@link VatCalculator}),
 * the paid amount and the credit note of a cancelled invoice. A single document loads its related
 * data one by one; the lists ({@link #page}, {@link #forCustomer}) load them in batches, so their
 * cost does not grow with a query per document. Both paths end in the same {@code toDto}, so a
 * document looks the same in the list and opened.
 */
@Component
public class InvoiceDtoMapper {

  private final InvoiceRepository invoiceRepository;
  private final CustomerRepository customerRepository;
  private final PaymentRepository paymentRepository;
  private final InvoiceLifecycleService lifecycleService;

  /**
   * @param invoiceRepository items, credit notes and the documents of a customer
   * @param customerRepository the customers' names
   * @param paymentRepository the paid sums of the lists
   * @param lifecycleService the paid amount of a single document
   */
  public InvoiceDtoMapper(
      InvoiceRepository invoiceRepository,
      CustomerRepository customerRepository,
      PaymentRepository paymentRepository,
      InvoiceLifecycleService lifecycleService) {
    this.invoiceRepository = invoiceRepository;
    this.customerRepository = customerRepository;
    this.paymentRepository = paymentRepository;
    this.lifecycleService = lifecycleService;
  }

  /**
   * Converts one document, loading its customer, items, payments and credit note individually. List
   * endpoints use {@link #page} or {@link #forCustomer} instead.
   *
   * @param invoice the document
   * @return its DTO
   */
  public InvoiceDto one(Invoice invoice) {
    BigDecimal paidAmount =
        hasPayments(invoice)
            ? lifecycleService.paidAmount(invoice.getId())
            : BigDecimal.ZERO.setScale(2);
    return toDto(
        invoice,
        customerName(customerRepository.findById(invoice.getCustomerId())),
        invoiceRepository.findItemsByInvoiceId(invoice.getId()),
        paidAmount,
        creditNoteIdOf(invoice));
  }

  /**
   * All documents of a customer, with a fixed number of queries (customers, payment sums, credit
   * notes, items) instead of several per document.
   *
   * @param customerId the customer
   * @return the DTOs of the customer's documents
   */
  public List<InvoiceDto> forCustomer(int customerId) {
    return convertAll(
        invoiceRepository.findByCustomerId(customerId),
        invoiceRepository.findItemsGroupedByInvoiceForCustomer(customerId),
        customerRepository.findAll(),
        paymentRepository.sumsByInvoice(),
        invoiceRepository.findCreditNoteIdsByCancelledInvoice());
  }

  /**
   * Converts one page of documents; every query is restricted to the page's documents and
   * customers, so the cost depends on the page size, not on the number of stored documents.
   *
   * @param invoices the page's documents
   * @return their DTOs, in the same order
   */
  public List<InvoiceDto> page(List<Invoice> invoices) {
    List<Integer> ids = invoices.stream().map(Invoice::getId).toList();
    List<Integer> customerIds = invoices.stream().map(Invoice::getCustomerId).distinct().toList();
    return convertAll(
        invoices,
        invoiceRepository.findItemsGroupedByInvoiceIds(ids),
        customerRepository.findByIds(customerIds),
        paymentRepository.sumsByInvoiceIds(ids),
        invoiceRepository.findCreditNoteIdsForInvoices(ids));
  }

  /** The shared conversion; the callers decide how much related data to load. */
  private List<InvoiceDto> convertAll(
      List<Invoice> invoices,
      Map<Integer, List<InvoiceItem>> itemsByInvoice,
      List<Customer> customers,
      Map<Integer, BigDecimal> paidByInvoice,
      Map<Integer, Integer> creditNotes) {
    Map<Integer, String> customerNames = new HashMap<>();
    for (Customer customer : customers) {
      customerNames.put(customer.getId(), customerName(customer));
    }
    BigDecimal zero = BigDecimal.ZERO.setScale(2);

    List<InvoiceDto> result = new ArrayList<>(invoices.size());
    for (Invoice invoice : invoices) {
      BigDecimal paidAmount =
          hasPayments(invoice) ? paidByInvoice.getOrDefault(invoice.getId(), zero) : zero;
      Integer cancelledBy = isCancelledInvoice(invoice) ? creditNotes.get(invoice.getId()) : null;
      result.add(
          toDto(
              invoice,
              customerNames.getOrDefault(invoice.getCustomerId(), ""),
              itemsByInvoice.getOrDefault(invoice.getId(), List.of()),
              paidAmount,
              cancelledBy));
    }
    return result;
  }

  /** "First Last" of a customer, or {@code ""} when there is none. */
  private static String customerName(Customer customer) {
    if (customer == null) {
      return "";
    }
    String firstName = customer.getFirstName() != null ? customer.getFirstName() : "";
    String lastName = customer.getLastName() != null ? customer.getLastName() : "";
    return firstName + " " + lastName;
  }

  /** Only issued invoice types carry payments; drafts and offers always show 0. */
  private static boolean hasPayments(Invoice invoice) {
    return DocumentType.isInvoice(invoice.getDocumentTypeId())
        && invoice.getDocumentStatusId() != DocumentStatus.DRAFT;
  }

  /** Only a cancelled invoice type can have a credit note pointing at it. */
  private static boolean isCancelledInvoice(Invoice invoice) {
    return invoice.getDocumentStatusId() == DocumentStatus.CANCELLED
        && DocumentType.isInvoice(invoice.getDocumentTypeId());
  }

  /** Builds the DTO from a document and its already loaded related data. */
  private InvoiceDto toDto(
      Invoice invoice,
      String customerName,
      List<InvoiceItem> items,
      BigDecimal paidAmount,
      Integer cancelledBy) {
    List<InvoiceItemDto> itemDtos = convertItemsToDto(items);

    LocalDate invoiceDate =
        invoice.getInvoiceDate() != null && !invoice.getInvoiceDate().isEmpty()
            ? LocalDate.parse(invoice.getInvoiceDate())
            : null;
    LocalDate dueDate =
        invoice.getDueDate() != null && !invoice.getDueDate().isEmpty()
            ? LocalDate.parse(invoice.getDueDate())
            : null;
    LocalDate workStartDate =
        invoice.getWorkStartDate() != null && !invoice.getWorkStartDate().isEmpty()
            ? LocalDate.parse(invoice.getWorkStartDate())
            : null;
    LocalDate workEndDate =
        invoice.getWorkEndDate() != null && !invoice.getWorkEndDate().isEmpty()
            ? LocalDate.parse(invoice.getWorkEndDate())
            : null;
    TaxTreatment treatment = TaxTreatment.parse(invoice.getTaxTreatment());
    VatBreakdown vat = VatCalculator.calculate(items, treatment);

    return new InvoiceDto(
        invoice.getId(),
        invoice.getCustomerId(),
        customerName,
        invoice.getFormattedInvoiceNumber(),
        invoice.getDocumentStatusId(),
        invoiceDate,
        dueDate,
        vat.net(),
        invoice.getTaxRate(),
        vat.tax(),
        vat.gross(),
        invoice.getPaidDateAsLocalDate(),
        invoice.getNotes(),
        invoice.getDocumentTypeId(),
        itemDtos,
        invoice.isArchived(),
        workStartDate,
        workEndDate,
        invoice.getTemplateId(),
        paidAmount,
        invoice.getCancelsInvoiceId() > 0 ? invoice.getCancelsInvoiceId() : null,
        cancelledBy,
        treatment.name(),
        invoice.getTaxExemptionReason(),
        vat.groups());
  }

  /** The id of the credit note that cancelled this invoice, or {@code null}. */
  private Integer creditNoteIdOf(Invoice invoice) {
    if (!isCancelledInvoice(invoice)) {
      return null;
    }
    Invoice creditNote = invoiceRepository.findCreditNoteFor(invoice.getId());
    return creditNote == null ? null : creditNote.getId();
  }

  private List<InvoiceItemDto> convertItemsToDto(List<InvoiceItem> items) {
    List<InvoiceItemDto> result = new ArrayList<>();
    for (InvoiceItem item : items) {
      List<InvoiceItemDto> children = new ArrayList<>();
      List<InvoiceItem> itemChildren = item.getChildren();
      if (itemChildren != null && !itemChildren.isEmpty()) {
        children = convertItemsToDto(itemChildren);
      }
      result.add(
          new InvoiceItemDto(
              item.getId(),
              item.getInvoiceId(),
              item.getItemType(),
              item.getItemId(),
              item.getItemName(),
              item.getItemDescription(),
              item.getUnit(),
              item.getQuantity(),
              item.getUnitPrice(),
              item.getTotalPrice(),
              item.getParentItemId() > 0 ? item.getParentItemId() : null,
              children,
              item.getTaxRatePercent()));
    }
    return result;
  }
}
