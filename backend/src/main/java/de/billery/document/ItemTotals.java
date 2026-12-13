package de.billery.document;

import de.billery.api.dto.InvoiceItemDto;
import de.billery.data.InvoiceItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * What the lines sent by a client come to, as the server stores them (Prüfbericht F4): the unit
 * price is rounded half-up to cents (the precision of {@code unit_price}), the quantity is taken as
 * entered after its check ({@link InvoiceItem#requireQuantity}), the line total is quantity × unit
 * price rounded half-up once ({@link InvoiceItem#lineTotal}). A {@code totalPrice} sent by the
 * client is ignored. The editor computes the same cents in {@code utils/documents/money.ts}.
 */
public final class ItemTotals {

  private ItemTotals() {}

  /**
   * @param sent the quantity of a priced line as sent, or null
   * @return it, 1 when none was sent
   * @throws de.billery.api.error.BadRequestException (400) for a negative, too large or too precise
   *     quantity
   */
  static BigDecimal quantity(BigDecimal sent) {
    return InvoiceItem.requireQuantity(sent != null ? sent : BigDecimal.ONE);
  }

  /**
   * @param sent the unit price of a priced line as sent, or null
   * @return it rounded half-up to cents, 0 when none was sent, so a reloaded row always satisfies
   *     total = quantity × unit price
   */
  static BigDecimal unitPrice(BigDecimal sent) {
    return (sent != null ? sent : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
  }

  /**
   * Net sum of all lines (roots and sub-items) as the server will store them: priced lines count
   * with their line total, {@code CUSTOM} note rows with nothing.
   *
   * @param items the lines as sent, or null
   * @return the net sum with scale 2
   */
  public static BigDecimal net(List<InvoiceItemDto> items) {
    BigDecimal total = BigDecimal.ZERO.setScale(2);
    if (items == null) {
      return total;
    }
    for (InvoiceItemDto item : items) {
      if (!InvoiceItem.ItemType.CUSTOM.getValue().equalsIgnoreCase(item.itemType())) {
        total =
            total.add(
                InvoiceItem.lineTotal(quantity(item.quantity()), unitPrice(item.unitPrice())));
      }
      total = total.add(net(item.children()));
    }
    return total;
  }
}
