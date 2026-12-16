package de.billery.document;

import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.error.ErrorCode;
import de.billery.api.error.RequestErrorCode;
import de.billery.data.InvoiceItem;
import de.billery.repository.InvoiceItemRepository;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatCalculator;
import java.math.BigDecimal;
import java.util.List;

/** Validates and persists editable draft lines. */
final class DraftItems {
  private final InvoiceItemRepository invoiceItems;

  DraftItems(InvoiceItemRepository invoiceItems) {
    this.invoiceItems = invoiceItems;
  }

  /**
   * Saves an item tree depth-first.
   *
   * @param parentId the item the {@code items} hang under, 0 for the roots
   * @param treatment the document's treatment; under STANDARD every priced line must carry 19 % or
   *     7 %
   * @param defaultRate the rate of lines that were sent without one
   * @throws DocumentStateException for a rate that is not allowed
   */
  void saveItems(
      int invoiceId,
      List<InvoiceItemDto> items,
      int parentId,
      TaxTreatment treatment,
      BigDecimal defaultRate) {
    if (items == null) {
      return;
    }
    for (InvoiceItemDto itemDto : items) {
      InvoiceItem item = buildItem(invoiceId, itemDto, treatment, defaultRate);
      item.setParentItemId(parentId);
      invoiceItems.save(item);
      saveItems(invoiceId, itemDto.children(), item.getId(), treatment, defaultRate);
    }
  }

  /**
   * Builds an {@link InvoiceItem} from a DTO, enforcing the CUSTOM invariant: a "Freitext" row
   * (item type {@code CUSTOM}) is a free-text note and must never carry a price. Any quantity,
   * unit-price or total-price value sent for a CUSTOM row is forced to neutral values; the unit
   * field is cleared.
   *
   * <p>The line's VAT rate is the sent one or the document default. Under STANDARD only 19 % and 7
   * % are accepted; under every other treatment the rate is kept but not charged.
   */
  private InvoiceItem buildItem(
      int invoiceId, InvoiceItemDto itemDto, TaxTreatment treatment, BigDecimal defaultRate) {
    // 400 for an unknown type, not 500 (error-responses.md)
    String itemType = InvoiceItem.ItemType.requireKnown(itemDto.itemType());
    boolean isNote = InvoiceItem.ItemType.CUSTOM.getValue().equalsIgnoreCase(itemType);
    BigDecimal quantity = isNote ? BigDecimal.ONE : ItemTotals.quantity(itemDto.quantity());
    BigDecimal unitPrice = isNote ? BigDecimal.ZERO : ItemTotals.unitPrice(itemDto.unitPrice());
    BigDecimal totalPrice = isNote ? BigDecimal.ZERO : InvoiceItem.lineTotal(quantity, unitPrice);
    String unit = isNote ? "" : (itemDto.unit() != null ? itemDto.unit() : "");
    int itemId = isNote ? 0 : (itemDto.itemId() != null ? itemDto.itemId() : 0);

    InvoiceItem item =
        new InvoiceItem(0, invoiceId, itemType, itemId, quantity, unitPrice, totalPrice);
    item.setUnit(unit);
    item.setItemName(itemDto.itemName() != null ? itemDto.itemName() : "");
    item.setItemDescription(itemDto.itemDescription() != null ? itemDto.itemDescription() : "");
    BigDecimal rate = itemDto.taxRate() == null ? defaultRate : itemDto.taxRate();
    if (treatment.chargesVat() && !isNote && !VatCalculator.isAllowedRate(rate)) {
      throw new DocumentStateException(
          ErrorCode.ITEM_TAX_RATE_INVALID.with(
              "rate", rate.stripTrailingZeros().toPlainString(), "item", item.getItemName()));
    }
    item.setTaxRatePercent(isNote ? defaultRate : rate);
    Integer unbilled = itemDto.unbilledItemId();
    if (!isNote && unbilled != null && unbilled > 0) {
      // the line bills noted work (offene Posten) of this customer: once, not while it is timed
      if (!invoiceItems.isUnbilledOpen(unbilled, invoiceId)) {
        throw new DocumentStateException(
            RequestErrorCode.UNBILLED_NOT_AVAILABLE.with("name", item.getItemName()));
      }
      item.setUnbilledItemId(unbilled);
    }
    return item;
  }
}
