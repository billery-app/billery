package de.billery.api.controller;

import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.OwnerDto;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.CustomerErrorCode;
import de.billery.data.Customer;
import de.billery.data.CustomerPrice;
import de.billery.data.Owner;
import de.billery.repository.CustomerRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Validates and applies company default presets and customer presets (#142): payment term, Skonto,
 * mutually exclusive pricing modes (customer-specific catalog prices or a customer-wide percentage
 * discount, never both), alternate billing address and preferred template existence.
 */
final class CustomerPresetValidation {

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private CustomerPresetValidation() {}

  /** Validates and applies default payment term and Skonto to an {@link Owner}. */
  static void applyOwnerDefaults(Owner owner, OwnerDto dto) {
    validatePaymentTerm(dto.paymentTermDays());
    validateSkonto(dto.cashDiscountPercent(), dto.cashDiscountDays());
    owner.setPaymentTermDays(dto.paymentTermDays());
    owner.setCashDiscountPercent(dto.cashDiscountPercent());
    owner.setCashDiscountDays(dto.cashDiscountDays());
  }

  /**
   * Validates and applies all presets of a customer request before anything is written.
   *
   * @param customer the target entity
   * @param dto the request payload
   * @param repository checks whether a requested preferred template exists
   * @throws BadRequestException (400) for a pricing-mode conflict, unknown template, or invalid
   *     values
   */
  static void applyCustomerPresets(
      Customer customer, CustomerDto dto, CustomerRepository repository) {
    List<CustomerPrice> rawPrices = dto.itemPrices() == null ? List.of() : dto.itemPrices();
    boolean hasPrices = !rawPrices.isEmpty();
    boolean hasDiscount = dto.discountPercent() != null;
    if (hasPrices && hasDiscount) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRICING_MODE_CONFLICT.with());
    }
    validatePaymentTerm(dto.paymentTermDays());
    validateSkonto(dto.cashDiscountPercent(), dto.cashDiscountDays());
    if (hasDiscount
        && (dto.discountPercent().signum() <= 0 || dto.discountPercent().compareTo(HUNDRED) > 0)) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
    }
    if (dto.preferredTemplateId() != null
        && !repository.templateExists(dto.preferredTemplateId())) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PREFERRED_TEMPLATE_NOT_FOUND.with());
    }
    List<CustomerPrice> normalized = normalizePrices(rawPrices);

    customer.setPaymentTermDays(dto.paymentTermDays());
    customer.setCashDiscountPercent(dto.cashDiscountPercent());
    customer.setCashDiscountDays(dto.cashDiscountDays());
    customer.setDiscountPercent(dto.discountPercent());
    customer.setBillingStreet(stripOrEmpty(dto.billingStreet()));
    customer.setBillingHouseNumber(
        dto.billingHouseNumber() != null && dto.billingHouseNumber() > 0
            ? dto.billingHouseNumber()
            : null);
    customer.setBillingPostalCode(stripOrEmpty(dto.billingPostalCode()));
    customer.setBillingCity(stripOrEmpty(dto.billingCity()));
    customer.setPreferredTemplateId(dto.preferredTemplateId());
    customer.setItemPrices(normalized);
  }

  private static void validatePaymentTerm(Integer days) {
    if (days != null && days < 0) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
    }
  }

  private static void validateSkonto(BigDecimal percent, Integer days) {
    if (percent == null && days == null) {
      return;
    }
    if (percent == null
        || days == null
        || percent.signum() <= 0
        || percent.compareTo(HUNDRED) > 0
        || days <= 0) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
    }
  }

  private static List<CustomerPrice> normalizePrices(List<CustomerPrice> raw) {
    List<CustomerPrice> result = new ArrayList<>(raw.size());
    Set<String> seen = new HashSet<>();
    for (CustomerPrice price : raw) {
      if (price == null || price.itemType() == null || price.unitPrice() == null) {
        throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
      }
      String type = price.itemType().strip().toLowerCase(Locale.ROOT);
      if ((!"article".equals(type) && !"service".equals(type))
          || price.itemId() <= 0
          || price.unitPrice().signum() < 0
          || !seen.add(type + ":" + price.itemId())) {
        throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
      }
      result.add(new CustomerPrice(type, price.itemId(), price.unitPrice()));
    }
    return result;
  }

  private static String stripOrEmpty(String value) {
    return value == null ? "" : value.strip();
  }
}
