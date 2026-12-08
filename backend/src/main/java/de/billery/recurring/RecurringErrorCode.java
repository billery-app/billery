package de.billery.recurring;

import de.billery.api.error.MessageCode;

/**
 * The messages of the recurring invoices (#71), like {@code ErrorCode}: the German template is the
 * text of the error answer, the SPA shows {@code errors.<code>} from its message files. A code
 * never changes once released ({@code errorCodes.spec.ts} checks both message files).
 */
public enum RecurringErrorCode implements MessageCode {
  RECURRING_DATES("recurring.dates", "Das Ende einer Serie darf nicht vor ihrem Beginn liegen."),
  RECURRING_INTERVAL(
      "recurring.interval", "Eine Serie wiederholt sich monatlich, vierteljährlich oder jährlich."),
  RECURRING_SOURCE(
      "recurring.source", "Nur eine Rechnung kann als Serie wiederholt werden (keine Gutschrift)."),
  RECURRING_START_MISSING("recurring.startMissing", "Bitte das Datum der ersten Rechnung angeben.");

  private final String key;
  private final String text;

  RecurringErrorCode(String key, String text) {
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
