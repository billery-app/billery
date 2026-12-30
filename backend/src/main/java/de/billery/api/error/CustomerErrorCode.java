package de.billery.api.error;

/**
 * The messages about customers, like {@link ErrorCode}: the German template is the text of the
 * error answer, the SPA shows {@code errors.<code>} from its message files. A code never changes
 * once released ({@code errorCodes.spec.ts} checks both message files); {@code
 * customer.hasDocuments} moved here from {@code ErrorCode} with #119, unchanged.
 */
// constant names mirror the codes; short names would hide their meaning
@SuppressWarnings("PMD.LongVariable")
public enum CustomerErrorCode implements MessageCode {
  CUSTOMER_BILLING_ADDRESS_INCOMPLETE(
      "customer.billingAddressIncomplete",
      "Für eine abweichende Rechnungsadresse müssen mindestens Postleitzahl und Ort angegeben werden."),
  CUSTOMER_COMPANY_REQUIRED("customer.companyRequired", "Bitte den Firmennamen angeben."),
  CUSTOMER_HAS_DOCUMENTS(
      "customer.hasDocuments",
      "Der Kunde hat Dokumente und kann nicht gelöscht werden (Aufbewahrungspflicht)."),
  CUSTOMER_NAME_REQUIRED("customer.nameRequired", "Bitte Vor- und Nachnamen angeben."),
  CUSTOMER_PREFERRED_TEMPLATE_NOT_FOUND(
      "customer.preferredTemplateNotFound", "Die gewählte bevorzugte Vorlage existiert nicht."),
  CUSTOMER_PRESET_INVALID(
      "customer.presetInvalid", "Die angegebenen Kundenvorgaben sind ungültig."),
  CUSTOMER_PRICE_ITEM_NOT_FOUND(
      "customer.priceItemNotFound", "Ein angegebener Artikel oder eine Leistung existiert nicht."),
  CUSTOMER_PRICING_MODE_CONFLICT(
      "customer.pricingModeConflict",
      "Kundenspezifische Preise und ein kundenweiter Rabatt schließen sich aus; bitte nur eines von beiden angeben."),
  CUSTOMER_TYPE_INVALID("customer.typeInvalid", "Die Kundenart ist „Person“ oder „Firma“.");

  private final String key;
  private final String text;

  CustomerErrorCode(String key, String text) {
    this.key = key;
    this.text = text;
  }

  @Override
  public String code() {
    return key;
  }

  @Override
  public String template() {
    return text;
  }
}
