package de.billery.api.error;

/**
 * The messages of payment reminders and dunning letters (#70) with their codes; like {@link
 * ErrorCode}, checked by {@code errorCodes.spec.ts} against the SPA's message files. A released
 * code never changes.
 */
public enum DunningErrorCode implements MessageCode {
  DAYS_INVALID("dunning.daysInvalid", "Die Zahlungsfrist muss 1 bis {max} Tage betragen."),
  DUE_DATE_INVALID(
      "dunning.dueDateInvalid", "Die neue Zahlungsfrist muss nach dem heutigen Tag liegen."),
  FEE_INVALID(
      "dunning.feeInvalid",
      "Die Mahngebühr muss zwischen 0 und {max} liegen und darf höchstens zwei Nachkommastellen haben."),
  IMMUTABLE(
      "dunning.immutable", "Eine Mahnung kann nach dem Erstellen nicht mehr geändert werden."),
  NOT_CLONABLE("dunning.notClonable", "Mahnungen können nicht dupliziert werden."),
  NOT_OVERDUE("dunning.notOverdue", "Gemahnt werden nur offene, überfällige Rechnungen."),
  NOTHING_OPEN("dunning.nothingOpen", "Die Rechnung hat keinen offenen Betrag mehr."),
  ONLY_FROM_INVOICE(
      "dunning.onlyFromInvoice", "Mahnungen entstehen nur aus einer überfälligen Rechnung."),
  REQUEST_MISSING("dunning.requestMissing", "Bitte Mahnstufe und Zahlungsfrist angeben."),
  STAGE_INVALID("dunning.stageInvalid", "Unbekannte Mahnstufe."),
  STAGE_NOT_HIGHER(
      "dunning.stageNotHigher",
      "Für diese Rechnung gibt es bereits die Stufe „{stage}“; wählen Sie eine höhere Stufe."),
  TEXT_TOO_LONG("dunning.textTooLong", "Der Text darf höchstens {max} Zeichen lang sein.");

  private final String key;
  private final String text;

  DunningErrorCode(String key, String text) {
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
