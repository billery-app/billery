package de.billery.numbering;

import de.billery.api.error.MessageCode;

/**
 * The messages of the number structures (#82, step 2), like {@code ErrorCode}: the German template
 * is the text of the error answer, the SPA shows {@code errors.<code>} from its message files. A
 * code never changes once released ({@code errorCodes.spec.ts} checks both message files).
 */
// the constant names say what the message says, like the codes; short names would hide that
@SuppressWarnings("PMD.LongVariable")
public enum NumberingErrorCode implements MessageCode {
  NUMBERING_NEXT_LOWER(
      "numbering.nextLower",
      "Die nächste Nummer kann nur erhöht werden (mindestens {min}), sonst käme eine Nummer doppelt."),
  NUMBERING_NUMBER_TAKEN(
      "numbering.numberTaken",
      "Mit diesem Schema käme die Nummer {number} noch einmal, die schon vergeben ist. Bitte die nächste Nummer erhöhen oder das Schema ändern."),
  NUMBERING_PATTERN_INVALID(
      "numbering.patternInvalid",
      "Das Nummernschema „{pattern}“ ist ungültig. Es braucht genau einen Zähler (nr, oder nr:3 für drei Stellen), darf Präfix, Jahr, Jahr2 und Monat enthalten, keinen Schrägstrich, keine Leerzeichen und höchstens 40 Zeichen."),
  NUMBERING_SAME_STRUCTURE(
      "numbering.sameStructure",
      "Zwei Dokumenttypen hätten dasselbe Nummernschema („{pattern}“); getrennte Zähler würden dieselbe Nummer zweimal vergeben."),
  NUMBERING_YEARLY_NEEDS_YEAR(
      "numbering.yearlyNeedsYear",
      "Ein Zähler, der jedes Jahr wieder bei 1 beginnt, braucht das Jahr im Schema (jahr oder jahr2), sonst kämen die Nummern jedes Jahr wieder.");

  private final String key;
  private final String text;

  NumberingErrorCode(String key, String text) {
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
