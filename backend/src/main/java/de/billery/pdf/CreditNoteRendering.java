package de.billery.pdf;

import de.billery.data.Customer;
import de.billery.data.CustomerType;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.data.Owner;
import de.billery.data.PartySnapshot;
import de.billery.data.PartySnapshot.Party;
import de.billery.document.DocumentType;
import java.math.BigDecimal;
import java.util.List;

/**
 * What a Stornorechnung renders differently: its amounts are stored positive and shown negative,
 * and its parties (#121) are the frozen ones. A Stornorechnung reverses exactly the invoice it
 * cancels, so its PDF and mail texts show the buyer and seller frozen with it (the cancelled
 * invoice's party snapshot), like its XRechnung, not the customer and company data of today. Other
 * documents render the current data (an issued one is rendered once, at issue, when both are the
 * same). What the snapshot does not hold (website, logo, company type) stays current.
 */
final class CreditNoteRendering {

  private CreditNoteRendering() {}

  /**
   * @param doc the document being rendered
   * @param current the customer as stored today
   * @return the frozen buyer of a credit note with a snapshot, otherwise {@code current}
   */
  static Customer buyer(Invoice doc, Customer current) {
    Party buyer = frozen(doc) == null ? null : frozen(doc).buyer();
    if (buyer == null) {
      return current;
    }
    // The snapshot holds the display name and the contact person; as a company with the contact
    // as first name, the customer shows exactly those two.
    Customer customer =
        new Customer(
            doc.getCustomerId(),
            buyer.contactName(),
            "",
            buyer.postalCode(),
            buyer.city(),
            buyer.street(),
            0,
            buyer.phone(),
            buyer.email(),
            buyer.taxId(),
            "");
    customer.setCustomerType(CustomerType.COMPANY);
    customer.setCompanyName(buyer.name());
    customer.setBuyerReference(buyer.buyerReference());
    return customer;
  }

  /**
   * @param doc the document being rendered
   * @param current the company as stored today; changed in place (each render loads its own)
   * @return the company with the frozen seller data of a credit note, otherwise {@code current}
   */
  static Owner seller(Invoice doc, Owner current) {
    Party seller = frozen(doc) == null ? null : frozen(doc).seller();
    if (seller == null || current == null) {
      return current;
    }
    if (current.getCompanyName() != null && !current.getCompanyName().isBlank()) {
      current.setCompanyName(seller.name());
    }
    current.setStreet(seller.street());
    current.setHouseNumber(0);
    current.setPostalCode(seller.postalCode());
    current.setCity(seller.city());
    current.setEmail(seller.email());
    current.setPhone(seller.phone());
    current.setTaxId(seller.taxId());
    current.setIban(seller.iban());
    return current;
  }

  /**
   * Returns a copy of a credit note whose net amount is negated, so net, tax and gross render (and
   * substitute into variables) as negative values. Never persisted. It keeps the tax treatment: a
   * credit note of a reverse-charge or small-business invoice charges no VAT either.
   */
  static Invoice negatedCopy(Invoice source) {
    Invoice copy = source.copy();
    copy.setTotalPrice(source.getTotalPrice().negate());
    return copy;
  }

  /** Negates unit and line prices of a render-local item tree; quantities stay positive. */
  static void negateItems(List<InvoiceItem> items) {
    if (items == null) {
      return;
    }
    for (InvoiceItem item : items) {
      BigDecimal total = item.getTotalPrice();
      item.setUnitPrice(item.getUnitPrice().negate());
      item.setTotalPrice(total.negate()); // BigDecimal has no negative zero
      negateItems(item.getChildren());
    }
  }

  private static PartySnapshot frozen(Invoice doc) {
    return doc.getDocumentTypeId() == DocumentType.CREDIT_NOTE
        ? PartySnapshot.fromJson(doc.getPartySnapshot())
        : null;
  }
}
