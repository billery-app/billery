package de.billery.export;

import de.billery.config.AppVersion;
import de.billery.data.Owner;
import de.billery.db.Database;
import de.billery.desktop.BackupDescription;
import de.billery.document.DocumentStrategyRegistry;
import de.billery.numbering.NumberSchemeService;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.DocumentNumberSeriesRepository;
import de.billery.repository.MailAccountRepository;
import de.billery.repository.OwnerRepository;
import de.billery.repository.UserSettingsRepository;
import de.billery.template.export.OfficeParagraphs;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Builds the German working copy from explicitly selected, non-credential fields. */
@Service
public class ProcedureDocumentation {
  private final OwnerRepository owners;
  private final MailAccountRepository mail;
  private final DocumentHistoryRepository history;
  private final NumberSchemeService numbering;
  private final UserSettingsRepository settings;
  private final AppVersion version;
  private final ProcedureTeam team;
  private final boolean desktop;

  /** Uses the application's tenant-aware repositories and active deployment profile. */
  @Autowired
  public ProcedureDocumentation(
      OwnerRepository owners,
      MailAccountRepository mail,
      DocumentHistoryRepository history,
      NumberSchemeService numbering,
      UserSettingsRepository settings,
      AppVersion version,
      Optional<ProcedureTeam> team,
      Environment environment) {
    this(
        owners,
        mail,
        history,
        numbering,
        settings,
        version,
        team.orElse(null),
        environment.matchesProfiles("desktop"));
  }

  private ProcedureDocumentation(
      OwnerRepository owners,
      MailAccountRepository mail,
      DocumentHistoryRepository history,
      NumberSchemeService numbering,
      UserSettingsRepository settings,
      AppVersion version,
      ProcedureTeam team,
      boolean desktop) {
    this.owners = owners;
    this.mail = mail;
    this.history = history;
    this.numbering = numbering;
    this.settings = settings;
    this.version = version;
    this.team = team;
    this.desktop = desktop;
  }

  /** Local controllers constructed without a Spring context share the active database. */
  public static ProcedureDocumentation local(boolean desktop) {
    DataSource source = Database.dataSource();
    JdbcClient jdbc = JdbcClient.create(source);
    TransactionTemplate transactions =
        new TransactionTemplate(new DataSourceTransactionManager(source));
    UserSettingsRepository settings = new UserSettingsRepository(jdbc);
    NumberSchemeService numbering =
        new NumberSchemeService(
            settings, new DocumentNumberSeriesRepository(jdbc, transactions), transactions);
    return new ProcedureDocumentation(
        new OwnerRepository(jdbc),
        new MailAccountRepository(jdbc),
        new DocumentHistoryRepository(jdbc),
        numbering,
        settings,
        AppVersion.current(),
        null,
        desktop);
  }

  /** Reads on the caller's thread, joining the package snapshot when there is one. */
  public ProcedureDocument generate(String requested, ExportLimits limits) throws IOException {
    String format = ProcedureDocument.format(requested);
    OfficeParagraphs doc = new OfficeParagraphs();
    doc.heading("Verfahrensdokumentation – Billery");
    doc.paragraph(
        "Stand der Einstellungen: "
            + LocalDate.now()
            + ". Bitte alle Angaben prüfen, ergänzen und unterschreiben.");
    doc.heading("1. Unternehmen");
    company(doc, owners.findOwner());
    List<String> senders = mail.senderAddresses();
    if (senders.isEmpty()) {
      field(doc, "Absenderkonto", null);
    }
    for (String sender : senders) {
      field(doc, "Absenderkonto", sender);
    }
    doc.heading("2. Betrieb und Zugriff");
    field(doc, "Betriebsart", mode());
    field(doc, "Billery-Version", version.version());
    field(doc, "Datenbank", Database.getUrl().startsWith("jdbc:postgresql:") ? "PostgreSQL" : "H2");
    field(
        doc,
        "Upload-Speicher",
        team != null && team.objectStorage() ? "S3-Objektspeicher" : "Lokales Dateisystem");
    if (team != null) {
      team.members().forEach(doc::paragraph);
    } else {
      doc.paragraph("Einzelbetrieb ohne Rollenverwaltung in Billery.");
    }
    if (desktop) {
      backups(doc, BackupDescription.read(settings));
    }
    doc.heading("3. Belege und Nummernkreise");
    doc.paragraph(
        "Entwürfe erhalten erst beim Ausstellen eine Nummer. Ausgestellte Rechnungen und Stornorechnungen bleiben unveränderlich. Korrekturen erfolgen durch Storno und Neuausstellung. Zahlungen und Gegenbuchungen werden fortlaufend erfasst.");
    doc.paragraph(
        "Das PDF beruht auf dem gespeicherten Stand bei Ausstellung. Billery protokolliert Änderungen und den Versand. Eine E-Mail-Kopie liegt bei aktivierter Option „Kopie an mich“ im Postfach des Absenders.");
    int imported = history.importedCount();
    if (imported > 0) {
      doc.paragraph(
          "Übernommene Belege: " + imported + " (aus Firmenexporten, siehe Änderungsprotokoll).");
    }
    DocumentStrategyRegistry registry = new DocumentStrategyRegistry();
    for (NumberSchemeService.TypeScheme scheme : numbering.schemes()) {
      String name =
          switch (scheme.documentTypeId()) {
            case 3 -> "Kostenvoranschlag";
            case 4 -> "Abschlags- und Teilrechnung";
            default -> registry.getStrategy(scheme.documentTypeId()).getDisplayName();
          };
      doc.paragraph(
          name
              + " – Präfix: "
              + scheme.prefix()
              + ", Muster: "
              + scheme.pattern()
              + ", Zähler: "
              + scheme.nextSequence()
              + " ("
              + (scheme.yearly() ? "jährlich" : "fortlaufend")
              + "), nächste Nummer: "
              + scheme.nextNumber());
    }
    archive(doc, limits);
    manual(doc);
    return new ProcedureDocument(format, doc.write(format));
  }

  private String mode() {
    if (team != null) {
      return "SaaS";
    }
    return desktop ? "Desktop" : "Self-Host";
  }

  private static String value(String label, String text) {
    return text == null || text.isBlank() ? "[Bitte ergänzen: " + label + "]" : text;
  }

  private static void field(OfficeParagraphs doc, String label, String text) {
    doc.paragraph(label + ": " + value(label, text));
  }

  private static void company(OfficeParagraphs doc, Owner o) {
    field(doc, "Firma", o == null ? null : o.getCompanyName());
    field(doc, "Rechtsform", o == null ? null : o.getCompanyType());
    field(doc, "Vorname", o == null ? null : o.getFirstName());
    field(doc, "Nachname", o == null ? null : o.getLastName());
    field(
        doc,
        "Straße und Hausnummer",
        o == null
            ? null
            : value("Straße", o.getStreet())
                + " "
                + value(
                    "Hausnummer",
                    o.getHouseNumber() > 0 ? Integer.toString(o.getHouseNumber()) : null));
    field(
        doc,
        "PLZ und Ort",
        o == null ? null : value("PLZ", o.getPostalCode()) + " " + value("Ort", o.getCity()));
    field(doc, "Telefon", o == null ? null : o.getPhone());
    field(doc, "E-Mail", o == null ? null : o.getEmail());
    field(doc, "Website", o == null ? null : o.getUrl());
    field(doc, "Steuer-ID", o == null ? null : o.getTaxId());
    field(doc, "IBAN", o == null ? null : o.getIban());
    String taxation = null;
    if (o != null && o.getSmallBusiness() != null) {
      taxation = o.isSmallBusiness() ? "Kleinunternehmen (§ 19 UStG)" : "Regelbesteuerung";
    }
    field(doc, "Besteuerung", taxation);
  }

  private static void backups(OfficeParagraphs doc, BackupDescription b) {
    doc.paragraph(
        "Die Desktop-Sicherung umfasst Datenbank und Uploads. Vor einer Wiederherstellung legt Billery eine dauerhafte Sicherheitskopie an und behält höhere Nummernzähler bei.");
    field(doc, "Sicherungsordner", b.directory());
    field(doc, "Aufbewahrte Sicherungen", Integer.toString(b.keep()));
    field(doc, "Sicherung beim Beenden", b.onExit() ? "ja" : "nein");
    field(doc, "Verschlüsselung", b.encrypted() ? "ja" : "nein");
  }

  private static void archive(OfficeParagraphs doc, ExportLimits limits) {
    doc.heading("4. Archivierung und Datenzugriff");
    doc.paragraph(
        "Der GoBD-Export enthält ausgestellte Buchhaltungsbelege nach Belegdatum, Positionen, Zahlungen, Historie und Kunden als CSV mit GDPdU-Index. Optional enthält er PDFs und verfügbare XRechnungen. Bei Überschreitung der Grenzen den Zeitraum aufteilen.");
    doc.paragraph("Maximale Belege: " + limits.documents());
    doc.paragraph("Maximale Belege mit Dateien: " + limits.withFiles());
    doc.paragraph("Maximale Größe in Bytes: " + limits.bytes());
    doc.paragraph("Maximaler Zeitraum in Tagen: " + limits.days());
    doc.paragraph("Gleichzeitige Exporte je Instanz: " + limits.concurrent());
    doc.paragraph("Maximale Laufzeit in Minuten: " + limits.minutes());
  }

  private static void manual(OfficeParagraphs doc) {
    doc.heading("5. Betriebliche Abläufe und Freigabe");
    doc.paragraph("Direkte Änderungen an der Datenbank außerhalb von Billery sind nicht zulässig.");
    for (String prompt :
        List.of(
            "Wer bedient Billery und wer darf Rechnungen ausstellen?",
            "Rechner bzw. Server und Standort",
            "Datensicherung – Umfang, Häufigkeit und Ziel",
            "Wo wird das Passwort für die Sicherung verwahrt? Kein Passwort eintragen.",
            "Wiederherstellungstest – Ablauf, Datum und Ergebnis",
            "Aufbewahrungsort der Sicherheitskopien vor Wiederherstellungen und der Datei wiederherstellungen.log",
            "Wer hat Zugang zum Rechner oder Server?",
            "Wer hat Zugang zur Datenbank?",
            "Aufbewahrung der Rechnungen für 8 Jahre (§ 147 Abs. 3 AO) und Ablageort der regelmäßigen GoBD-Exporte",
            "Versandwege und Ablageort gesendeter E-Rechnungen",
            "Programmwechsel und Updates – Datum, Version und Ergebnis des Funktionstests",
            "Ort, Datum und Unterschrift")) {
      doc.paragraph("[Bitte ergänzen: " + prompt + "]");
    }
  }
}
