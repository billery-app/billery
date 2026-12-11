package de.billery.einvoice;

import static de.billery.einvoice.XRechnungGenerator.blank;
import static de.billery.einvoice.XRechnungGenerator.isVatId;

import de.billery.data.PartySnapshot.Party;

/**
 * The seller (BG-4) and buyer (BG-7) of the XRechnung in UBL: name, address, VAT ID or tax number,
 * contacts. Written from the document's frozen party snapshot.
 */
final class UblParties {

  private UblParties() {}

  static void writeSeller(XmlWriter xml, Party seller) {
    xml.open("cac:AccountingSupplierParty");
    xml.open("cac:Party");
    xml.leaf("cbc:EndpointID", seller.email(), "schemeID=\"EM\"");
    writeAddress(xml, seller);
    writeTaxScheme(xml, seller.taxId(), true);
    xml.open("cac:PartyLegalEntity");
    xml.leaf("cbc:RegistrationName", seller.name());
    xml.close("cac:PartyLegalEntity");
    xml.open("cac:Contact");
    xml.leaf("cbc:Name", seller.contactName());
    xml.leaf("cbc:Telephone", seller.phone());
    xml.leaf("cbc:ElectronicMail", seller.email());
    xml.close("cac:Contact");
    xml.close("cac:Party");
    xml.close("cac:AccountingSupplierParty");
  }

  static void writeBuyer(XmlWriter xml, Party buyer) {
    xml.open("cac:AccountingCustomerParty");
    xml.open("cac:Party");
    xml.leaf("cbc:EndpointID", buyer.email(), "schemeID=\"EM\"");
    writeAddress(xml, buyer);
    boolean vatId = isVatId(buyer.taxId());
    if (vatId) {
      writeTaxScheme(xml, buyer.taxId(), false);
    }
    xml.open("cac:PartyLegalEntity");
    xml.leaf("cbc:RegistrationName", buyer.name());
    if (!vatId && !blank(buyer.taxId())) {
      xml.leaf("cbc:CompanyID", buyer.taxId());
    }
    xml.close("cac:PartyLegalEntity");
    if (!blank(buyer.contactName())) {
      // BT-56: the contact person of a company customer (#119)
      xml.open("cac:Contact");
      xml.leaf("cbc:Name", buyer.contactName());
      xml.close("cac:Contact");
    }
    xml.close("cac:Party");
    xml.close("cac:AccountingCustomerParty");
  }

  private static void writeAddress(XmlWriter xml, Party party) {
    xml.open("cac:PostalAddress");
    if (!blank(party.street())) {
      xml.leaf("cbc:StreetName", party.street());
    }
    xml.leaf("cbc:CityName", party.city());
    xml.leaf("cbc:PostalZone", party.postalCode());
    xml.open("cac:Country");
    xml.leaf("cbc:IdentificationCode", party.countryCode());
    xml.close("cac:Country");
    xml.close("cac:PostalAddress");
  }

  /**
   * A VAT ID goes into the {@code VAT} scheme (BT-31 / BT-48); a German tax number of the seller
   * into the {@code FC} scheme (BT-32).
   */
  private static void writeTaxScheme(XmlWriter xml, String taxId, boolean seller) {
    if (blank(taxId)) {
      return;
    }
    boolean vatId = isVatId(taxId);
    if (!vatId && !seller) {
      return;
    }
    xml.open("cac:PartyTaxScheme");
    xml.leaf("cbc:CompanyID", vatId ? taxId.replace(" ", "") : taxId);
    xml.open("cac:TaxScheme");
    xml.leaf("cbc:ID", vatId ? "VAT" : "FC");
    xml.close("cac:TaxScheme");
    xml.close("cac:PartyTaxScheme");
  }
}
