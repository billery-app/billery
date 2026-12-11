package de.billery.api.dto;

/**
 * A customer as sent by the SPA.
 *
 * @param buyerReference XRechnung Käuferreferenz (BT-10), e.g. a Leitweg-ID; optional
 * @param customerType {@code PERSON} (default) or {@code COMPANY} (#119)
 * @param companyName required for a company; first and last name are then its optional contact
 *     person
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
    String companyName) {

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
