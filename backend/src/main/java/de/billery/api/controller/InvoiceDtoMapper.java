package de.billery.api.controller;

import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.InvoicePageDto;
import de.billery.data.Customer;
import de.billery.data.DunningSummary;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.document.InvoiceLifecycleService;
import de.billery.repository.CustomerRepository;
import de.billery.repository.DunningRepository;
import de.billery.repository.InvoiceItemRepository;
import de.billery.repository.InvoiceListQuery;
import de.billery.repository.InvoiceListRepository;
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
 * the paid amount, the credit note of a cancelled invoice and the dunning stage (#70). A single
 * document loads its related data one by one; the lists ({@link #page}, {@link #forCustomer}) load
 * them in batches, so their cost does not grow with a query per document. Both paths end in the
 * same {@code toDto}, so a document looks the same in the list and opened.
 */
@Component
public class InvoiceDtoMapper {

  private final InvoiceRepository invoiceRepository;
  private final InvoiceItemRepository invoiceItems;
  private final InvoiceListRepository invoiceList;
  private final CustomerRepository customerRepository;
  private final PaymentRepository paymentRepository;
  private final DunningRepository dunningRepository;
  private final InvoiceLifecycleService lifecycleService;

  /**
   * Creates the mapper.
   *
   * @param invoiceRepository the documents
   * @param invoiceItems the line items of the documents
   * @param invoiceList the document list: pages, totals, years, cancelled invoices
   * @param customerRepository the customer names
   * @param paymentRepository the payment sums
   * @param dunningRepository the dunning stage of invoices (#70)
   * @param lifecycleService the paid amount of a single document
   */
  public InvoiceDtoMapper(
      InvoiceRepository invoiceRepository,
      InvoiceItemRepository invoiceItems,
      InvoiceListRepository invoiceList,
      CustomerRepository customerRepository,
      PaymentRepository paymentRepository,
      DunningRepository dunningRepository,
      InvoiceLifecycleService lifecycleService) {
    this.invoiceRepository = invoiceRepository;
    this.invoiceItems = invoiceItems;
    this.invoiceList = invoiceList;
    this.customerRepository = customerRepository;
    this.paymentRepository = paymentRepository;
    this.dunningRepository = dunningRepository;
    this.lifecycleService = lifecycleService;
  }

  /**
   * Converts one document, loading its related data individually. Lists use {@link #page} or {@link
   * #forCustomer} instead.
   *
   * @param invoice the document
   * @return the DTO
   */
  public InvoiceDto one(Invoice invoice) {
    BigDecimal paidAmount =
        hasPayments(invoice)
            ? lifecycleService.paidAmount(invoice.getId())
            : BigDecimal.ZERO.setScale(2);
    return toDto(
        invoice,
        customerName(customerRepository.findById(invoice.getCustomerId())),
        invoiceItems.findByInvoiceId(invoice.getId()),
        paidAmount,
        creditNoteIdOf(invoice),
        hasPayments(invoice)
            ? dunningRepository.summariesFor(List.of(invoice.getId())).get(invoice.getId())
            : null);
  }

  /**
   * One page of the document list: its documents filtered and ordered in SQL, converted with every
   * query restricted to the page's documents and customers, the total for the pager and the years
   * for the year filter.
   *
   * @param query the filters
   * @param page the page, from 0
   * @param size documents per page
   * @param archived whether the year filter is the archive's
   * @return the page
   */
  public InvoicePageDto page(InvoiceListQuery query, int page, int size, boolean archived) {
    List<Invoice> invoices = invoiceList.findPage(query, page * size, size);
    List<Integer> ids = invoices.stream().map(Invoice::getId).toList();
    return new InvoicePageDto(
        convertAll(invoices, ids, invoiceItems.findGroupedByInvoiceIds(ids)),
        page,
        size,
        invoiceList.count(query),
        invoiceList.findYears(archived));
  }

  /**
   * Converts the documents of one customer, without its dunning letters (they belong to their
   * invoice, #70).
   *
   * @param customerId the customer
   * @return the DTOs
   */
  public List<InvoiceDto> forCustomer(int customerId) {
    List<Invoice> invoices =
        invoiceRepository.findByCustomerId(customerId).stream()
            .filter(i -> i.getDocumentTypeId() != DocumentType.DUNNING)
            .toList();
    List<Integer> ids = invoices.stream().map(Invoice::getId).toList();
    return convertAll(invoices, ids, invoiceItems.findGroupedByCustomer(customerId));
  }

  /** The shared list conversion with a fixed number of queries. */
  private List<InvoiceDto> convertAll(
      List<Invoice> invoices, List<Integer> ids, Map<Integer, List<InvoiceItem>> itemsByInvoice) {
    List<Integer> customerIds = invoices.stream().map(Invoice::getCustomerId).distinct().toList();
    Map<Integer, String> customerNames = new HashMap<>();
    for (Customer customer : customerRepository.findByIds(customerIds)) {
      customerNames.put(customer.getId(), customerName(customer));
    }
    Map<Integer, BigDecimal> paidByInvoice = paymentRepository.sumsByInvoiceIds(ids);
    Map<Integer, Integer> creditNotes = invoiceList.findCreditNoteIdsForInvoices(ids);
    Map<Integer, DunningSummary> dunnings = dunningRepository.summariesFor(ids);
    BigDecimal zero = BigDecimal.ZERO.setScale(2);

    List<InvoiceDto> result = new ArrayList<>(invoices.size());
    for (Invoice invoice : invoices) {
      boolean payable = hasPayments(invoice);
      BigDecimal paidAmount = payable ? paidByInvoice.getOrDefault(invoice.getId(), zero) : zero;
      Integer cancelledBy = isCancelledInvoice(invoice) ? creditNotes.get(invoice.getId()) : null;
      result.add(
          toDto(
              invoice,
              customerNames.getOrDefault(invoice.getCustomerId(), ""),
              itemsByInvoice.getOrDefault(invoice.getId(), List.of()),
              paidAmount,
              cancelledBy,
              payable ? dunnings.get(invoice.getId()) : null));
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

  /** Only issued invoice types carry payments (and dunnings); drafts and offers always show 0. */
  private static boolean hasPayments(Invoice invoice) {
    return DocumentType.isInvoice(invoice.getDocumentTypeId())
        && invoice.getDocumentStatusId() != DocumentStatus.DRAFT;
  }

  /** Only a cancelled invoice type can have a credit note pointing at it. */
  private static boolean isCancelledInvoice(Invoice invoice) {
    return invoice.getDocumentStatusId() == DocumentStatus.CANCELLED
        && DocumentType.isInvoice(invoice.getDocumentTypeId());
  }

  /** The id of the credit note that cancelled this invoice, or {@code null}. */
  private Integer creditNoteIdOf(Invoice invoice) {
    if (!isCancelledInvoice(invoice)) {
      return null;
    }
    Invoice creditNote = invoiceRepository.findCreditNoteFor(invoice.getId());
    return creditNote == null ? null : creditNote.getId();
  }

  /** Builds the DTO from a document and its already loaded related data. */
  private static InvoiceDto toDto(
      Invoice invoice,
      String customerName,
      List<InvoiceItem> items,
      BigDecimal paidAmount,
      Integer cancelledBy,
      DunningSummary dunning) {
    TaxTreatment treatment = TaxTreatment.parse(invoice.getTaxTreatment());
    VatBreakdown vat = VatCalculator.calculate(items, treatment);
    // A dunning has no number of its own (#70); "ENTWURF" would be wrong.
    String number =
        invoice.getDocumentTypeId() == DocumentType.DUNNING
            ? null
            : invoice.getFormattedInvoiceNumber();

    return new InvoiceDto(
        invoice.getId(),
        invoice.getCustomerId(),
        customerName,
        number,
        invoice.getDocumentStatusId(),
        date(invoice.getInvoiceDate()),
        date(invoice.getDueDate()),
        vat.net(),
        invoice.getTaxRate(),
        vat.tax(),
        vat.gross(),
        invoice.getPaidDateAsLocalDate(),
        invoice.getNotes(),
        invoice.getDocumentTypeId(),
        convertItems(items),
        invoice.isArchived(),
        date(invoice.getWorkStartDate()),
        date(invoice.getWorkEndDate()),
        invoice.getTemplateId(),
        paidAmount,
        invoice.getCancelsInvoiceId() > 0 ? invoice.getCancelsInvoiceId() : null,
        cancelledBy,
        treatment.name(),
        invoice.getTaxExemptionReason(),
        vat.groups(),
        dunning);
  }

  private static LocalDate date(String iso) {
    return iso != null && !iso.isEmpty() ? LocalDate.parse(iso) : null;
  }

  private static List<InvoiceItemDto> convertItems(List<InvoiceItem> items) {
    List<InvoiceItemDto> result = new ArrayList<>();
    for (InvoiceItem item : items) {
      List<InvoiceItemDto> children = new ArrayList<>();
      List<InvoiceItem> itemChildren = item.getChildren();
      if (itemChildren != null && !itemChildren.isEmpty()) {
        children = convertItems(itemChildren);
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
