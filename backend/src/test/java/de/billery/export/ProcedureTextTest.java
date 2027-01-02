package de.billery.export;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

/**
 * Self-tests of {@link ProcedureText}: each check accepts a fitting paragraph and refuses the near
 * miss it exists for. They pass before #75 is implemented.
 */
class ProcedureTextTest {

  /** One fitting placeholder paragraph per check of Teil 2. */
  static List<String> completePartTwo() {
    return new ArrayList<>(
        List.of(
            "[Bitte ergänzen: Wer bedient das Programm und wer darf Rechnungen ausstellen?]",
            "[Bitte ergänzen: Rechner bzw. Server und Standort]",
            "[Bitte ergänzen: Datensicherung – Umfang, Häufigkeit und Ziel]",
            "[Bitte ergänzen: Wo wird das Passwort einer verschlüsselten Sicherung verwahrt?]",
            "[Bitte ergänzen: Wie wird die Wiederherstellung geprüft (Wiederherstellungstest)?]",
            "[Bitte ergänzen: Aufbewahrungsort der Sicherheitskopien vor Wiederherstellungen"
                + " und von wiederherstellungen.log]",
            "[Bitte ergänzen: Wer hat Zugang zum Rechner bzw. Server?]",
            "[Bitte ergänzen: Wer hat Zugang zur Datenbank?]",
            "Direkte Änderungen an der Datenbank außerhalb des Programms sind nicht zulässig.",
            "[Bitte ergänzen: Rechnungen 8 Jahre (§ 147 Abs. 3 AO); Aufbewahrungsort der"
                + " regelmäßigen GoBD-Exporte]",
            "[Bitte ergänzen: Sonstige Versandwege und Ablageort gesendeter E-Rechnungen]",
            "[Bitte ergänzen: Updates – Datum, Version, Ergebnis des Funktionstests]",
            "[Bitte ergänzen: Ort, Datum, Unterschrift]"));
  }

  @Test
  void aCompletePartTwoPasses() {
    ProcedureText.assertPartTwo(completePartTwo(), "Selbsttest");
  }

  /** Replaces the paragraph of one check and expects the check to fail. */
  private static void refused(int index, String nearMiss) {
    List<String> paragraphs = completePartTwo();
    paragraphs.set(index, nearMiss);
    assertThrows(
        AssertionFailedError.class, () -> ProcedureText.assertPartTwo(paragraphs, "Selbsttest"));
  }

  @Test
  void aPeriodIsNoPlaceOfStorage() {
    refused(
        5,
        "[Bitte ergänzen: Aufbewahrungsdauer der Sicherheitskopien vor Wiederherstellungen und"
            + " von wiederherstellungen.log]");
    assertTrue(
        ProcedureText.STORAGE_PLACE.matcher("wo die Sicherheitskopien aufbewahrt werden").find(),
        "Selbsttest Ort");
  }

  @Test
  void directDatabaseChangesMustBeForbidden() {
    refused(8, "Direkte Änderungen an der Datenbank sind zulässig.");
    assertFalse(
        ProcedureText.DATABASE_BAN
            .matcher("Direkte Änderungen an der Datenbank sind zulässig.")
            .find(),
        "Selbsttest Verbot");
    refused(6, "[Bitte ergänzen: Wer darf das Programm nutzen?]");
    refused(7, "[Bitte ergänzen: Wer hat Zugang zum Rechner?]");
  }

  @Test
  void aSingleGobdExportIsNotRegular() {
    refused(
        9,
        "[Bitte ergänzen: Rechnungen 8 Jahre (§ 147 Abs. 3 AO); Aufbewahrungsort des einmaliger"
            + " GoBD-Export]");
    refused(
        9,
        "[Bitte ergänzen: Rechnungen 18 Jahre (§ 147 Abs. 3 AO); Aufbewahrungsort der"
            + " regelmäßigen GoBD-Exporte]");
  }

  @Test
  void receivedEInvoicesAreNotSentOnes() {
    refused(10, "[Bitte ergänzen: Sonstige Versandwege und Ablage eingegangener E-Rechnungen]");
    refused(11, "[Bitte ergänzen: Updates – Datum und Version]");
    refused(0, "Wer das Programm bedient und Rechnungen ausstellen darf."); // no placeholder
  }

  @Test
  void theNextNumberAloneDoesNotStateThePrefix() {
    Pattern invoice = ProcedureText.p("(?<!\\p{L})rechnung");
    String onlyNumber =
        "Rechnung: nächste Nummer NLR-2026-0041, Aufbau {präfix}-{jahr}-{nr:4}, nächster Zähler"
            + " 41, jährlich neu";
    assertFalse(
        ProcedureText.series(
            List.of(onlyNumber),
            invoice,
            "NLR",
            "{präfix}-{jahr}-{nr:4}",
            true,
            41,
            "NLR-2026-0041"),
        "Selbsttest Präfix nur in der Nummer");
    String full =
        "Rechnung: Präfix NLR, Aufbau {präfix}-{jahr}-{nr:4}, nächster Zähler 41, jährlich neu,"
            + " nächste Nummer NLR-2026-0041";
    assertTrue(
        ProcedureText.series(
            List.of(full), invoice, "NLR", "{präfix}-{jahr}-{nr:4}", true, 41, "NLR-2026-0041"),
        "Selbsttest vollständig");
    assertFalse(
        ProcedureText.series(
            List.of(full), invoice, "NLR", "{präfix}-{jahr}-{nr:4}", false, 41, "NLR-2026-0041"),
        "Selbsttest Zählermodus");
    assertFalse(
        ProcedureText.series(
            List.of(full.replace("41,", "42,")),
            invoice,
            "NLR",
            "{präfix}-{jahr}-{nr:4}",
            true,
            41,
            "NLR-2026-0041"),
        "Selbsttest Zähler");
  }

  @Test
  void fieldsAndYesNoSettings() {
    List<String> doc =
        List.of(
            "E-Mail: kontakt@nordlicht.example",
            "Absenderkonto: Versand <rechnungen@versand.example>",
            "IBAN: DE89 3704 0044 0532 0130 00",
            "Telefon: [Bitte ergänzen: Telefonnummer]",
            "Sicherung beim Beenden: ja");
    assertTrue(
        ProcedureText.field(
            doc,
            ProcedureText.label("e-?mail"),
            "kontakt@nordlicht.example",
            "rechnungen@versand.example"),
        "Selbsttest E-Mail");
    assertFalse(
        ProcedureText.field(doc, ProcedureText.label("e-?mail"), "rechnungen@versand.example"),
        "Selbsttest Absender ist nicht die Inhaber-E-Mail");
    assertTrue(
        ProcedureText.field(doc, ProcedureText.label("iban"), "DE89370400440532013000"),
        "Selbsttest IBAN");
    assertFalse(
        ProcedureText.field(doc, ProcedureText.label("telefon"), "Telefonnummer"),
        "Selbsttest Platzhalter ist kein Wert");
    assertTrue(
        ProcedureText.placeholderField(doc, ProcedureText.label("telefon"), "+49 40 5551234"),
        "Selbsttest Platzhalter");
    Pattern onExit = ProcedureText.label("sicherung\\s+beim\\s+beenden");
    assertTrue(ProcedureText.yesNo(doc, onExit, true), "Selbsttest ja");
    assertFalse(ProcedureText.yesNo(doc, onExit, false), "Selbsttest nein");
  }

  @Test
  void aValueCountsOnlyAfterTheColon() {
    Pattern storage = label("[^:]*(?:upload|hochgeladen)[^:]*");
    Pattern local = p("lokal|dateisystem|verzeichnis");
    Pattern s3 = p("(?<!\\p{L})s3(?!\\p{L})|objektspeicher");
    assertTrue(
        ProcedureText.valueAfter(
            List.of("Upload-Speicher: lokales Verzeichnis /srv/uploads"), storage, local, s3),
        "Selbsttest lokal");
    assertTrue(
        ProcedureText.valueAfter(List.of("Upload-Speicher: S3-Objektspeicher"), storage, s3, local),
        "Selbsttest S3");
    assertFalse(
        ProcedureText.valueAfter(List.of("Upload-Verzeichnis:"), storage, local, s3),
        "Selbsttest leeres Upload-Verzeichnis");
    assertFalse(
        ProcedureText.valueAfter(List.of("S3-Upload-Speicher:"), storage, s3, local),
        "Selbsttest leerer S3-Upload-Speicher");
    assertFalse(
        ProcedureText.valueAfter(
            List.of("Upload-Speicher: [Bitte ergänzen: lokal oder S3]"), storage, local, s3),
        "Selbsttest Platzhalter");
    assertFalse(
        ProcedureText.valueAfter(
            List.of("Upload-Speicher: lokales Verzeichnis oder S3"), storage, local, s3),
        "Selbsttest nicht eindeutig");
  }

  private static Pattern label(String label) {
    return ProcedureText.label(label);
  }

  private static Pattern p(String regex) {
    return ProcedureText.p(regex);
  }
}
