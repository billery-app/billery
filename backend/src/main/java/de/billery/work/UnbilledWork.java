package de.billery.work;

import de.billery.api.dto.UnbilledItemDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.data.InvoiceItem;
import de.billery.data.Service;
import de.billery.document.DocumentStateException;
import de.billery.repository.CustomerRepository;
import de.billery.repository.ServiceRepository;
import de.billery.repository.UnbilledItemRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Work noted for a customer between invoices (offene Posten), and the timer that notes it: start at
 * the customer, stop when done, bill later together with the rest. A row is billed while a line of
 * a document points at it; billed work is not changed or deleted any more.
 */
@org.springframework.stereotype.Service
public class UnbilledWork {

  /** A stopped timer counts in quarter hours, rounded up: 37 minutes are 0.75 h. */
  static final int MINUTES_PER_STEP = 15;

  private static final BigDecimal DEFAULT_RATE = new BigDecimal("19.00");

  private final UnbilledItemRepository items;
  private final CustomerRepository customers;
  private final ServiceRepository services;
  private final Clock clock;

  /**
   * @param items stores the work
   * @param customers checks the customer
   * @param services the catalog service a timer bills
   */
  @Autowired
  public UnbilledWork(
      UnbilledItemRepository items, CustomerRepository customers, ServiceRepository services) {
    this(items, customers, services, Clock.systemDefaultZone());
  }

  UnbilledWork(
      UnbilledItemRepository items,
      CustomerRepository customers,
      ServiceRepository services,
      Clock clock) {
    this.items = items;
    this.customers = customers;
    this.services = services;
    this.clock = clock;
  }

  /**
   * Notes work.
   *
   * @param item what was done; the id, timer and billing fields are ignored
   * @return it as stored
   * @throws ApiException 404 for an unknown customer, 400 for a missing name, a wrong quantity or a
   *     negative price
   */
  public UnbilledItemDto create(UnbilledItemDto item) {
    requireCustomer(item.customerId());
    return items.findById(items.insert(valid(item, item.customerId(), null)));
  }

  /**
   * Changes work that is not billed yet.
   *
   * @param id the row
   * @param item the new values; the customer stays
   * @return it as stored
   * @throws ApiException 404 for an unknown row, 400 as for {@link #create}
   * @throws DocumentStateException 409 when it is billed
   */
  public UnbilledItemDto update(int id, UnbilledItemDto item) {
    UnbilledItemDto stored = requireOpen(id);
    items.update(id, valid(item, stored.customerId(), stored.timerStartedAt()));
    return items.findById(id);
  }

  /**
   * Deletes work that is not billed yet, or a timer that runs.
   *
   * @param id the row
   * @throws ApiException 404 for an unknown row
   * @throws DocumentStateException 409 when it is billed
   */
  public void delete(int id) {
    requireOpen(id);
    items.delete(id);
  }

  /**
   * Starts a timer for a customer: a row with the service's name, price, unit and rate (or just a
   * name), the hours set when it stops.
   *
   * @param customerId the customer
   * @param serviceId the catalog service, or null
   * @param name the name when there is no service
   * @return the running timer
   * @throws ApiException 404 for an unknown customer or service, 400 without service and name
   */
  public UnbilledItemDto startTimer(int customerId, Integer serviceId, String name) {
    requireCustomer(customerId);
    LocalDateTime now = LocalDateTime.now(clock).withNano(0);
    UnbilledItemDto timer;
    if (serviceId != null && serviceId > 0) {
      Service service = services.findById(serviceId);
      if (service == null) {
        throw ApiException.notFound(RequestErrorCode.NOT_FOUND);
      }
      timer =
          new UnbilledItemDto(
              null,
              customerId,
              "service",
              serviceId,
              service.getName(),
              service.getDescription(),
              service.getUnit(),
              BigDecimal.ZERO,
              service.getPrice(),
              service.getTaxRatePercent(),
              now.toLocalDate(),
              now,
              null,
              null);
    } else {
      if (name == null || name.isBlank()) {
        throw ApiException.badRequest(RequestErrorCode.UNBILLED_INVALID);
      }
      timer =
          new UnbilledItemDto(
              null,
              customerId,
              "service",
              0,
              name.trim(),
              "",
              "Std",
              BigDecimal.ZERO,
              BigDecimal.ZERO,
              DEFAULT_RATE,
              now.toLocalDate(),
              now,
              null,
              null);
    }
    return items.findById(items.insert(timer));
  }

  /**
   * Stops a running timer: the hours since its start, rounded up to the quarter hour (at least
   * one), become its quantity; the row is then open work like any other.
   *
   * @param id the timer
   * @return the stopped row
   * @throws ApiException 404 for an unknown row
   * @throws DocumentStateException 409 when no timer runs
   */
  public UnbilledItemDto stopTimer(int id) {
    UnbilledItemDto timer = requireOpen(id);
    if (timer.timerStartedAt() == null) {
      throw new DocumentStateException(RequestErrorCode.TIMER_NOT_RUNNING.with());
    }
    long minutes =
        Math.max(1, Duration.between(timer.timerStartedAt(), LocalDateTime.now(clock)).toMinutes());
    long steps = (minutes + MINUTES_PER_STEP - 1) / MINUTES_PER_STEP;
    BigDecimal hours =
        BigDecimal.valueOf(steps * MINUTES_PER_STEP)
            .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    items.update(
        id,
        new UnbilledItemDto(
            id,
            timer.customerId(),
            timer.itemType(),
            timer.itemId(),
            timer.itemName(),
            timer.itemDescription(),
            timer.unit(),
            hours,
            timer.unitPrice(),
            timer.taxRate(),
            timer.workDate(),
            null,
            null,
            null));
    return items.findById(id);
  }

  private UnbilledItemDto requireOpen(int id) {
    UnbilledItemDto stored = items.findById(id);
    if (stored == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_UNBILLED);
    }
    if (stored.billedInvoiceId() != null) {
      throw new DocumentStateException(RequestErrorCode.UNBILLED_BILLED.with());
    }
    return stored;
  }

  private void requireCustomer(Integer customerId) {
    if (customerId == null || customers.findById(customerId) == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_CUSTOMER);
    }
  }

  /** The values as stored: checked, a missing type or date filled in. */
  private UnbilledItemDto valid(UnbilledItemDto in, int customerId, LocalDateTime timer) {
    String type = in.itemType() == null ? "service" : in.itemType().toLowerCase(Locale.ROOT);
    if (in.itemName() == null
        || in.itemName().isBlank()
        || !"service".equals(type) && !"article".equals(type)
        || in.unitPrice() != null && in.unitPrice().signum() < 0) {
      throw ApiException.badRequest(RequestErrorCode.UNBILLED_INVALID);
    }
    BigDecimal quantity =
        InvoiceItem.requireQuantity(in.quantity() == null ? BigDecimal.ONE : in.quantity());
    BigDecimal price =
        (in.unitPrice() == null ? BigDecimal.ZERO : in.unitPrice())
            .setScale(2, RoundingMode.HALF_UP);
    return new UnbilledItemDto(
        null,
        customerId,
        type,
        in.itemId() == null ? 0 : in.itemId(),
        in.itemName().trim(),
        in.itemDescription(),
        in.unit(),
        quantity,
        price,
        in.taxRate() == null ? DEFAULT_RATE : in.taxRate(),
        in.workDate() == null ? LocalDate.now(clock) : in.workDate(),
        timer,
        null,
        null);
  }
}
