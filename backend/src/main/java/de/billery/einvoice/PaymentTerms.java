package de.billery.einvoice;

import de.billery.data.CashDiscount;
import de.billery.data.Invoice;

/**
 * Shared BT-20 payment terms text for both XRechnung (UBL) and ZUGFeRD (CII) so the two syntaxes
 * never drift apart. Includes the XRechnung 3.0 BR-DE-18 {@code #SKONTO#} line when Skonto was
 * frozen on the issued invoice (#142).
 */
final class PaymentTerms {

  private PaymentTerms() {}

  static String bt20(Invoice invoice, boolean creditNote) {
    if (creditNote) {
      return "Gutschrift zur Stornierung, keine Zahlung fällig.";
    }
    String base =
        XRechnungGenerator.blank(invoice.getDueDate())
            ? "Zahlbar sofort ohne Abzug."
            : "Zahlbar bis " + invoice.getDueDate() + " ohne Abzug.";
    CashDiscount skonto = invoice.getCashDiscount();
    return skonto == null ? base : base + "\n" + skonto.xrechnungSegment() + "\n";
  }
}
