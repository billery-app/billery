package de.billery.datev;

import de.billery.api.error.MessageCode;

/**
 * The messages of the DATEV export (#73), like {@code ErrorCode}: the German template is the text
 * of the error answer, the SPA shows {@code errors.<code>} from its message files. A code never
 * changes once released ({@code errorCodes.spec.ts} checks both message files).
 */
public enum DatevErrorCode implements MessageCode {
  DATEV_SETTINGS_MISSING(
      "datev.settingsMissing",
      "Bitte zuerst Beraternummer und Mandantennummer unter Einstellungen → Steuerberater (DATEV) eintragen."),
  DATEV_CONSULTANT_NUMBER(
      "datev.consultantNumber", "Die Beraternummer liegt zwischen 1001 und 9999999."),
  DATEV_CLIENT_NUMBER("datev.clientNumber", "Die Mandantennummer liegt zwischen 1 und 99999."),
  DATEV_ACCOUNT_LENGTH("datev.accountLength", "Die Sachkontenlänge liegt zwischen 4 und 8."),
  DATEV_FISCAL_YEAR(
      "datev.fiscalYear", "Das Wirtschaftsjahr beginnt am Ersten eines Monats (Monat 1 bis 12)."),
  DATEV_CHART("datev.chart", "Der Kontenrahmen ist SKR03 oder SKR04."),
  DATEV_ACCOUNT(
      "datev.account",
      "Das Konto „{account}“ hat nicht höchstens {length} Ziffern (Sachkontenlänge)."),
  DATEV_PERIOD(
      "datev.period",
      "Ein DATEV-Export umfasst höchstens ein Wirtschaftsjahr, hier {start} bis {end}."),
  DATEV_DOCUMENT_NUMBER(
      "datev.documentNumber",
      "Die Belegnummer „{number}“ nimmt DATEV nicht an: erlaubt sind höchstens 36 Buchstaben, Ziffern und _ $ & % * + - / (keine Leerzeichen, Umlaute, Punkte)."),
  DATEV_CUSTOMER_NUMBER(
      "datev.customerNumber",
      "Kunde {customer} hat eine zu hohe Nummer für ein Debitorenkonto mit {digits} Stellen."),
  DATEV_LINK_DAYS("datev.linkDays", "Ein Link gilt 1 bis {max} Tage."),
  DATEV_LINK_INVALID(
      "datev.linkInvalid",
      "Dieser Link ist ungültig, abgelaufen oder wurde widerrufen. Bitte beim Unternehmen einen neuen Link anfordern."),
  DATEV_LINK_LOCKED(
      "datev.linkLocked",
      "Dieser Link wurde nach zu vielen falschen PINs gesperrt. Bitte beim Unternehmen einen neuen Link anfordern."),
  DATEV_LINK_NUMBERS("datev.linkNumbers", "Bitte Beraternummer und Mandantennummer angeben."),
  DATEV_LINK_PERIOD(
      "datev.linkPeriod", "Dieser Link gibt nur den Zeitraum {start} bis {end} frei."),
  DATEV_LINK_PIN(
      "datev.linkPin",
      "Die PIN ist falsch. Nach {left} weiteren falschen Versuchen wird der Link gesperrt."),
  DATEV_TAX_RATE(
      "datev.taxRate", "Für den Steuersatz {rate} % in Beleg {number} gibt es kein Erlöskonto.");

  private final String key;
  private final String text;

  DatevErrorCode(String key, String text) {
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
