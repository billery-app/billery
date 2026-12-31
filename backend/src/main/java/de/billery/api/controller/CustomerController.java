package de.billery.api.controller;

import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.CustomerPageDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.CustomerErrorCode;
import de.billery.api.error.ErrorBody;
import de.billery.api.error.RequestErrorCode;
import de.billery.data.Customer;
import de.billery.data.CustomerType;
import de.billery.repository.CustomerRepository;
import de.billery.repository.InvoiceRepository;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/customers")
public class CustomerController {

  /** Default page size of {@link #getCustomerPage}. */
  static final int DEFAULT_PAGE_SIZE = 50;

  /** Largest page {@link #getCustomerPage} returns. */
  static final int MAX_PAGE_SIZE = 200;

  /** Highest page number {@link #getCustomerPage} accepts (bounded offset, no int overflow). */
  static final int MAX_PAGE = 10_000;

  private final CustomerRepository customerRepository;
  private final InvoiceRepository invoiceRepository;
  private final TransactionTemplate transactions;

  @Autowired
  public CustomerController(
      CustomerRepository customerRepository,
      InvoiceRepository invoiceRepository,
      TransactionTemplate transactions) {
    this.customerRepository = customerRepository;
    this.invoiceRepository = invoiceRepository;
    this.transactions = transactions;
  }

  public CustomerController(
      CustomerRepository customerRepository, InvoiceRepository invoiceRepository) {
    this(customerRepository, invoiceRepository, null);
  }

  /**
   * One page of customers, searched in the database: first name, last name, "first last", street,
   * city, postal code, phone or e-mail contain {@code q} (case-insensitive, {@code %} and {@code _}
   * literal).
   *
   * @param page 0-based page number, 0 to {@value #MAX_PAGE}; a page past the end is empty
   * @param size customers per page, 1 to {@value #MAX_PAGE_SIZE}
   * @param q search text, optional
   * @param sort {@code id} (default, the customer list) or {@code name} (last name, first name; the
   *     customer picker)
   * @return the page; 400 for a page or size out of range or an unknown sort
   */
  @GetMapping("/page")
  public ResponseEntity<CustomerPageDto> getCustomerPage(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size,
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "id") String sort) {
    if (page < 0 || page > MAX_PAGE || size < 1 || size > MAX_PAGE_SIZE) {
      throw ApiException.badRequest(RequestErrorCode.PAGE_INVALID);
    }
    if (!"id".equals(sort) && !"name".equals(sort)) {
      throw ApiException.badRequest(RequestErrorCode.PAGE_INVALID);
    }
    return ResponseEntity.ok(
        new CustomerPageDto(
            customerRepository.findPage(q, "name".equals(sort), page * size, size),
            page,
            size,
            customerRepository.count(q)));
  }

  @GetMapping("/{id}")
  public ResponseEntity<Customer> getCustomer(@PathVariable Integer id) {
    Customer customer = customerRepository.findById(id);
    if (customer == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_CUSTOMER);
    }
    return ResponseEntity.ok(customer);
  }

  /**
   * Creates a customer.
   *
   * @param customerDto the customer; a person needs first and last name, a company its name
   * @return the stored customer; 400 for a missing name or an unknown customer type
   */
  @PostMapping
  public Customer createCustomer(@RequestBody CustomerDto customerDto) {
    return inTransaction(() -> customerRepository.save(toCustomer(0, customerDto)));
  }

  /**
   * Updates a customer.
   *
   * @param id the customer
   * @param customerDto the new data, checked as for {@link #createCustomer}
   * @return the stored customer, 404 if unknown
   */
  @PutMapping("/{id}")
  public ResponseEntity<Customer> updateCustomer(
      @PathVariable Integer id, @RequestBody CustomerDto customerDto) {
    return ResponseEntity.ok(
        inTransaction(
            () -> {
              if (customerRepository.findById(id) == null) {
                throw ApiException.notFound(RequestErrorCode.NOT_FOUND_CUSTOMER);
              }
              Customer updated = toCustomer(id, customerDto);
              customerRepository.update(updated);
              return updated;
            }));
  }

  /**
   * Deletes a customer that has no documents. The database cascades a customer delete to all of the
   * customer's documents, and issued invoices must be retained (GoBD), so customers with documents
   * are refused with 409.
   *
   * @param id the customer id
   * @return 200, 404 if unknown, 409 with a message if the customer has documents
   */
  @DeleteMapping("/{id}")
  public ResponseEntity<Map<String, Object>> deleteCustomer(@PathVariable Integer id) {
    if (customerRepository.findById(id) == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_CUSTOMER);
    }
    if (!invoiceRepository.findByCustomerId(id).isEmpty()) {
      return ResponseEntity.status(HttpStatus.CONFLICT)
          .body(ErrorBody.from(CustomerErrorCode.CUSTOMER_HAS_DOCUMENTS.with()));
    }
    customerRepository.delete(id);
    return ResponseEntity.ok().build();
  }

  /**
   * The customer of a request, checked by hand (#119): a person needs first and last name, a
   * company its name (first and last name are then its optional contact person).
   *
   * @throws BadRequestException (400) for a missing name or an unknown customer type
   */
  private Customer toCustomer(int id, CustomerDto dto) {
    CustomerType type = CustomerType.parse(dto.customerType());
    if (type == null) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_TYPE_INVALID.with());
    }
    if (type == CustomerType.PERSON && (isBlank(dto.firstName()) || isBlank(dto.lastName()))) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_NAME_REQUIRED.with());
    }
    if (type == CustomerType.COMPANY && isBlank(dto.companyName())) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_COMPANY_REQUIRED.with());
    }
    Customer customer =
        new Customer(
            id,
            dto.firstName(),
            dto.lastName(),
            dto.postalCode(),
            dto.city(),
            dto.street(),
            houseNumberOrZero(dto.houseNumber()),
            dto.phone(),
            dto.email(),
            dto.taxId(),
            dto.note());
    customer.setBuyerReference(dto.buyerReference());
    customer.setCustomerType(type);
    customer.setCompanyName(type == CustomerType.COMPANY ? dto.companyName().strip() : null);
    CustomerPresetValidation.applyCustomerPresets(customer, dto, customerRepository);
    return customer;
  }

  private <T> T inTransaction(Supplier<T> work) {
    return transactions != null ? transactions.execute(status -> work.get()) : work.get();
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  /** The house number is optional (e.g. P.O. boxes); the entity stores 0 for "none". */
  private static int houseNumberOrZero(Integer houseNumber) {
    return houseNumber != null ? houseNumber : 0;
  }
}
