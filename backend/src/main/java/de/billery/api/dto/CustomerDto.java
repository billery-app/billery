package de.billery.api.dto;

import de.billery.data.CustomerPrice;
import java.math.BigDecimal;
import java.util.List;

/**
 * A customer as sent by the SPA.
 *
 * @param buyerReference XRechnung Käuferreferenz (BT-10), e.g. a Leitweg-ID; optional
 * @param customerType {@code PERSON} (default) or {@code COMPANY} (#119)
 * @param companyName required for a company; first and last name are then its optional contact
 *     person
 * @param paymentTermDays customer payment term in days (#142); {@code null} falls back to company
 * @param cashDiscountPercent customer Skonto percentage (#142); {@code null} falls back to company,
 *     {@code 0} with {@code null} days disables Skonto
 * @param cashDiscountDays customer Skonto days (#142); {@code null} for company default or none
 * @param discountPercent customer-wide percentage discount (#142); excludes {@code itemPrices}
 * @param billingStreet alternate billing street (#142)
 * @param billingHouseNumber alternate billing house number (#142)
 * @param billingPostalCode alternate billing postal code (#142)
 * @param billingCity alternate billing city (#142)
 * @param preferredTemplateId preferred template id (#142); {@code null} for type default
 * @param itemPrices customer-specific catalog prices (#142); excludes {@code discountPercent}
 */
public record CustomerDto(
    Integer id,
    String firstName,
    String lastName,
    String postalCode,
    String city,
    String street,
    Integer houseNumber,
    String phone,
    String email,
    String taxId,
    String note,
    String buyerReference,
    String customerType,
    String companyName,
    Integer paymentTermDays,
    BigDecimal cashDiscountPercent,
    Integer cashDiscountDays,
    BigDecimal discountPercent,
    String billingStreet,
    Integer billingHouseNumber,
    String billingPostalCode,
    String billingCity,
    Integer preferredTemplateId,
    List<CustomerPrice> itemPrices) {

  /** A customer without presets (tests and older clients). */
  public CustomerDto(
      Integer id,
      String firstName,
      String lastName,
      String postalCode,
      String city,
      String street,
      Integer houseNumber,
      String phone,
      String email,
      String taxId,
      String note,
      String buyerReference,
      String customerType,
      String companyName) {
    this(
        id,
        firstName,
        lastName,
        postalCode,
        city,
        street,
        houseNumber,
        phone,
        email,
        taxId,
        note,
        buyerReference,
        customerType,
        companyName,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  /** A person, as before the customer type existed (tests and older clients). */
  public CustomerDto(
      Integer id,
      String firstName,
      String lastName,
      String postalCode,
      String city,
      String street,
      Integer houseNumber,
      String phone,
      String email,
      String taxId,
      String note,
      String buyerReference) {
    this(
        id,
        firstName,
        lastName,
        postalCode,
        city,
        street,
        houseNumber,
        phone,
        email,
        taxId,
        note,
        buyerReference,
        null,
        null);
  }
}
