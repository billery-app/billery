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
 * Validates and applies company default presets and customer presets (#142): payment term, Skonto
 * (company default / own / none for customers; none or positive for the company), mutually
 * exclusive pricing modes (customer-specific catalog prices or a customer-wide percentage discount,
 * never both), alternate billing address (requiring postal code and city once any field is filled),
 * catalog item existence, and preferred template existence.
 */
final class CustomerPresetValidation {

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private static final BigDecimal PRICE_LIMIT = new BigDecimal("100000000");
  private static final int MAX_DECIMALS = 2;

  private CustomerPresetValidation() {}

  /** Validates and applies default payment term and Skonto to an {@link Owner}. */
  static void applyOwnerDefaults(Owner owner, OwnerDto dto) {
    validatePaymentTerm(dto.paymentTermDays());
    validateOwnerSkonto(dto.cashDiscountPercent(), dto.cashDiscountDays());
    owner.setPaymentTermDays(dto.paymentTermDays());
    owner.setCashDiscountPercent(dto.cashDiscountPercent());
    owner.setCashDiscountDays(dto.cashDiscountDays());
  }

  /**
   * Validates and applies all presets of a customer request before anything is written.
   *
   * @param customer the target entity
   * @param dto the request payload
   * @param repository checks whether requested preferred template and catalog items exist
   * @throws BadRequestException (400) for a pricing-mode conflict, unknown template or catalog
   *     item, incomplete billing address, or invalid preset values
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
    validateCustomerSkonto(dto.cashDiscountPercent(), dto.cashDiscountDays());
    if (hasDiscount
        && (dto.discountPercent().signum() <= 0
            || dto.discountPercent().compareTo(HUNDRED) > 0
            || hasMoreThanTwoDecimals(dto.discountPercent()))) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
    }
    if (dto.preferredTemplateId() != null
        && !repository.templateExists(dto.preferredTemplateId())) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PREFERRED_TEMPLATE_NOT_FOUND.with());
    }
    List<CustomerPrice> normalized = normalizePrices(rawPrices);
    if (!normalized.isEmpty() && !repository.allCatalogItemsExist(normalized)) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRICE_ITEM_NOT_FOUND.with());
    }

    String billingStreet = stripOrEmpty(dto.billingStreet());
    if (dto.billingHouseNumber() != null && dto.billingHouseNumber() < 0) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
    }
    Integer billingHouseNumber =
        dto.billingHouseNumber() != null && dto.billingHouseNumber() > 0
            ? dto.billingHouseNumber()
            : null;
    String billingPostalCode = stripOrEmpty(dto.billingPostalCode());
    String billingCity = stripOrEmpty(dto.billingCity());
    boolean anyBillingField =
        !billingStreet.isEmpty()
            || billingHouseNumber != null
            || !billingPostalCode.isEmpty()
            || !billingCity.isEmpty();
    if (anyBillingField && (billingPostalCode.isEmpty() || billingCity.isEmpty())) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_BILLING_ADDRESS_INCOMPLETE.with());
    }

    customer.setPaymentTermDays(dto.paymentTermDays());
    customer.setCashDiscountPercent(dto.cashDiscountPercent());
    customer.setCashDiscountDays(dto.cashDiscountDays());
    customer.setDiscountPercent(dto.discountPercent());
    customer.setBillingStreet(billingStreet);
    customer.setBillingHouseNumber(billingHouseNumber);
    customer.setBillingPostalCode(billingPostalCode);
    customer.setBillingCity(billingCity);
    customer.setPreferredTemplateId(dto.preferredTemplateId());
    customer.setItemPrices(normalized);
  }

  private static void validatePaymentTerm(Integer days) {
    if (days != null && days < 0) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
    }
  }

  /**
   * Company default Skonto: either both absent or strictly positive percent (max 2 decimals) +
   * days.
   */
  private static void validateOwnerSkonto(BigDecimal percent, Integer days) {
    if (percent == null && days == null) {
      return;
    }
    if (percent == null
        || days == null
        || percent.signum() <= 0
        || percent.compareTo(HUNDRED) > 0
        || hasMoreThanTwoDecimals(percent)
        || days <= 0) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
    }
  }

  /**
   * Customer Skonto has three valid combinations: company default (both null), none (percent == 0,
   * days == null), or own (percent > 0 and <= 100 with at most 2 decimals, days > 0).
   */
  private static void validateCustomerSkonto(BigDecimal percent, Integer days) {
    if (percent == null && days == null) {
      return;
    }
    if (percent != null && hasMoreThanTwoDecimals(percent)) {
      throw new BadRequestException(CustomerErrorCode.CUSTOMER_PRESET_INVALID.with());
    }
    if (percent != null && percent.signum() == 0 && days == null) {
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

  private static boolean hasMoreThanTwoDecimals(BigDecimal value) {
    return value.stripTrailingZeros().scale() > MAX_DECIMALS;
  }

  /** Rejects prices that cannot be stored exactly in DECIMAL(10,2). */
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
          || price.unitPrice().compareTo(PRICE_LIMIT) >= 0
          || hasMoreThanTwoDecimals(price.unitPrice())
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
