package de.billery.pdf;

import de.billery.data.Customer;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The sample document of the template editor's exact preview when no real document is chosen: a
 * customer, two lines with different VAT rates (so the VAT column shows) and a document dated
 * today. Never stored.
 */
final class PreviewSamples {

  private PreviewSamples() {}

  /**
   * @return the sample line items: two VAT rates
   */
  static List<InvoiceItem> items() {
    List<InvoiceItem> items = new ArrayList<>();
    items.add(item("Beratung und Planung", "5", "Std.", "100.00", "19"));
    items.add(item("Fachbuch", "1", "Stk.", "50.00", "7"));
    return items;
  }

  /**
   * The sample document, dated today, net = sum of the sample items.
   *
   * @param documentTypeId the type of the previewed template
   * @param items the sample items
   * @return the document
   */
  static Invoice invoice(int documentTypeId, List<InvoiceItem> items) {
    Invoice invoice = new Invoice();
    LocalDate today = LocalDate.now();
    invoice.setDocumentTypeId(documentTypeId);
    invoice.setDocumentNumber("MUSTER-0001");
    invoice.setInvoiceDate(today.toString());
    invoice.setDueDate(today.plusDays(14).toString());
    invoice.setOfferValidUntil(today.plusDays(30).toString()); // read for an offer only
    invoice.setWorkStartDate(today.toString());
    invoice.setNotes("Dies ist eine Vorschau mit Beispieldaten.");
    invoice.setTotalPrice(
        items.stream().map(InvoiceItem::getTotalPrice).reduce(BigDecimal.ZERO, BigDecimal::add));
    return invoice;
  }

  /**
   * @return the sample customer
   */
  static Customer customer() {
    return new Customer(
        "Anna", "Müller", "54321", "Beispielstadt", "Beispielweg", 5, "", "", "", "");
  }

  private static InvoiceItem item(
      String name, String quantity, String unit, String unitPrice, String ratePercent) {
    InvoiceItem item = new InvoiceItem();
    item.setItemType(InvoiceItem.ItemType.SERVICE.getValue());
    item.setItemName(name);
    item.setQuantity(new BigDecimal(quantity));
    item.setUnit(unit);
    item.setUnitPrice(new BigDecimal(unitPrice));
    item.setTotalPrice(new BigDecimal(quantity).multiply(new BigDecimal(unitPrice)));
    item.setTaxRatePercent(new BigDecimal(ratePercent));
    return item;
  }
}
