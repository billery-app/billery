package de.billery.api.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * One line of a {@link ServicePackageDto}. A request sends the first five fields and the children;
 * the answer adds what the catalog entry is now, so the editor can insert the line without another
 * request.
 *
 * @param itemType {@code article}, {@code service} or {@code custom} (a note, sub-line only)
 * @param itemId the article or service; null for a note
 * @param note the text of a note; null otherwise
 * @param quantity the default quantity (0 to 99 999 999.9999, at most 4 decimals)
 * @param unitPrice the package's own net unit price, or null for the catalog price at insertion
 * @param itemName answer only: the catalog entry's name
 * @param itemDescription answer only: the catalog entry's description
 * @param unit answer only: the catalog entry's unit
 * @param catalogPrice answer only: the catalog entry's current net price
 * @param taxRate answer only: the catalog entry's VAT rate in percent
 * @param children the sub-lines (one level; a sub-line has none)
 */
public record ServicePackageLineDto(
    String itemType,
    Integer itemId,
    String note,
    BigDecimal quantity,
    BigDecimal unitPrice,
    String itemName,
    String itemDescription,
    String unit,
    BigDecimal catalogPrice,
    BigDecimal taxRate,
    List<ServicePackageLineDto> children) {

  /** A missing list is an empty one. */
  public ServicePackageLineDto {
    children = children == null ? List.of() : children;
  }

  /**
   * @param subs the sub-lines
   * @return this line with those sub-lines
   */
  public ServicePackageLineDto withChildren(List<ServicePackageLineDto> subs) {
    return new ServicePackageLineDto(
        itemType,
        itemId,
        note,
        quantity,
        unitPrice,
        itemName,
        itemDescription,
        unit,
        catalogPrice,
        taxRate,
        subs);
  }
}
