package de.billery.document;

import de.billery.api.error.ErrorCode;
import de.billery.data.Customer;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatCalculator;
import java.util.List;
import java.util.function.Supplier;

/**
 * The mandatory fields of an invoice (§14 Abs. 4 UStG) that {@link InvoiceLifecycleService#issue}
 * checks before it assigns a number: invoice and service date, at least one line, an allowed VAT
 * rate on every priced line of a VAT-charging invoice, the exemption reason of a tax-exempt one and
 * the customer's VAT id for reverse charge. Pure: the caller loads the lines and, only if reverse
 * charge needs it, the customer.
 */
final class InvoiceIssueCheck {

  private InvoiceIssueCheck() {}

  /**
   * Refuses an invoice that lacks a mandatory field.
   *
   * @param invoice the draft to issue
   * @param items its lines (a tree)
   * @param customer loads the customer (asked for reverse charge only)
   * @throws DocumentStateException naming the first missing field
   */
  static void requireMandatoryFields(
      Invoice invoice, List<InvoiceItem> items, Supplier<Customer> customer) {
    if (invoice.getInvoiceDate() == null || invoice.getInvoiceDate().isEmpty()) {
      throw new DocumentStateException(ErrorCode.INVOICE_DATE_MISSING.with());
    }
    if (invoice.getWorkStartDate() == null || invoice.getWorkStartDate().isEmpty()) {
      throw new DocumentStateException(ErrorCode.INVOICE_SERVICE_DATE_MISSING.with());
    }
    if (items.isEmpty()) {
      throw new DocumentStateException(ErrorCode.INVOICE_NO_ITEMS.with());
    }
    TaxTreatment treatment = TaxTreatment.parse(invoice.getTaxTreatment());
    if (treatment.chargesVat()) {
      checkRates(items);
    }
    if (treatment == TaxTreatment.TAX_EXEMPT && invoice.getTaxExemptionReason().isBlank()) {
      throw new DocumentStateException(ErrorCode.INVOICE_EXEMPTION_REASON_MISSING.with());
    }
    if (treatment == TaxTreatment.REVERSE_CHARGE) {
      Customer buyer = customer.get();
      if (buyer == null || buyer.getTaxId() == null || buyer.getTaxId().isBlank()) {
        throw new DocumentStateException(ErrorCode.INVOICE_REVERSE_CHARGE_TAX_ID.with());
      }
    }
  }

  /** Every priced line of a VAT-charging invoice must carry 19 % or 7 %. */
  private static void checkRates(List<InvoiceItem> items) {
    for (InvoiceItem item : items) {
      boolean isNote = InvoiceItem.ItemType.CUSTOM.getValue().equalsIgnoreCase(item.getItemType());
      if (!isNote && !VatCalculator.isAllowedRate(item.getTaxRatePercent())) {
        throw new DocumentStateException(
            ErrorCode.INVOICE_TAX_RATE_NOT_ALLOWED.with(
                "item", item.getItemName(), "rate", item.getTaxRatePercent()));
      }
      if (item.getChildren() != null) {
        checkRates(item.getChildren());
      }
    }
  }
}
