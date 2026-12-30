package de.billery.api.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.math.BigDecimal;

/**
 * The company master data as the SPA sends it ({@code POST} / {@code PUT /api/owners}).
 *
 * @param logoUrl the company logo (#94), an uploaded image's address; missing or empty for none
 * @param paymentTermDays default payment term in days (#142); {@code null} for none
 * @param cashDiscountPercent default Skonto percentage (#142); {@code null} for none
 * @param cashDiscountDays default Skonto days (#142); {@code null} for none
 */
public record OwnerDto(
    Integer id,
    String firstName,
    String lastName,
    String companyName,
    String companyType,
    String postalCode,
    String city,
    String street,
    Integer houseNumber,
    String phone,
    String email,
    String url,
    String taxId,
    String iban,
    @JsonAlias("smallBusiness") Boolean isSmallBusiness,
    String logoUrl,
    Integer paymentTermDays,
    BigDecimal cashDiscountPercent,
    Integer cashDiscountDays) {

  /** Company master data without default payment term / Skonto (older clients and tests). */
  public OwnerDto(
      Integer id,
      String firstName,
      String lastName,
      String companyName,
      String companyType,
      String postalCode,
      String city,
      String street,
      Integer houseNumber,
      String phone,
      String email,
      String url,
      String taxId,
      String iban,
      Boolean isSmallBusiness,
      String logoUrl) {
    this(
        id,
        firstName,
        lastName,
        companyName,
        companyType,
        postalCode,
        city,
        street,
        houseNumber,
        phone,
        email,
        url,
        taxId,
        iban,
        isSmallBusiness,
        logoUrl,
        null,
        null,
        null);
  }

  /**
   * Whether the owner is a Kleinunternehmer (§ 19 UStG). Missing or {@code null} means no: Jackson
   * 3 refuses a missing primitive, and the owner the API returns names the flag {@code
   * smallBusiness} (accepted here as well), so an edited owner sent back as it was read used to
   * fail with 400.
   *
   * @return {@code true} only for an explicit {@code true}
   */
  public boolean smallBusiness() {
    return Boolean.TRUE.equals(isSmallBusiness);
  }
}
