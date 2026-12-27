# Verfahrensdokumentation (GoBD) – Billery

> **Zielgruppe:** Inhaber:in des Unternehmens, Steuerberatung, Betriebsprüfung.
> **Zweck:** Beschreibt, wie Billery Rechnungen erzeugt, unveränderbar
> aufbewahrt und für den Datenzugriff bereitstellt (GoBD Rz. 151 ff.).
> Teil 1 beschreibt die Software und gilt für jede Installation. Teil 2 listet, was
> das Unternehmen für seinen Betrieb selbst festhalten muss – erst beides zusammen
> ist die vollständige Verfahrensdokumentation.

Technische Details für Entwickler stehen in
[`architecture/data-model.md`](../architecture/data-model.md#invoice-lifecycle-gobd).

## Arbeitskopie und Prüfungspaket

Unter **Einstellungen → Daten & Export → GoBD-Export** wählen Sie DOCX (Standard)
oder ODT. Mit **Nur Verfahrensdokumentation speichern** erhalten Sie eine bearbeitbare
Arbeitskopie. Für **Unterlagen für die Betriebsprüfung** wählen Sie zusätzlich den
Zeitraum nach Belegdatum und entscheiden, ob PDF und E-Rechnung beiliegen sollen.
Das ZIP enthält den GoBD-Export als eigenes ZIP, das Änderungsprotokoll der
ausgewählten Belege als CSV und dieselbe Arbeitskopie.

Die Angaben zu Firma, Nummernkreisen, Absenderadressen und Betrieb entsprechen dem
Stand beim Export, auch für frühere Prüfzeiträume. Die Desktop-App ergänzt
Sicherungseinstellungen. In SaaS enthält die Datei auch die E-Mail-Adressen und
Rollen des Teams. Dort dürfen nur Inhaber und Administratoren beide Funktionen
nutzen. Prüfen Sie vor der Weitergabe insbesondere Bank- und Personendaten.
Vergleichen Sie den Stand mit dem Prüfzeitraum, ergänzen Sie alle mit
„[Bitte ergänzen …]“ markierten Stellen aus Teil 2 und fehlende Stammdaten,
und unterschreiben Sie die fertige Dokumentation. Tragen Sie keine Passwörter ein.

## Teil 1 – Software

### 1. Belegarten

| Belegart | Nummernkreis (Standard-Präfix) | Buchhaltungsrelevant |
|----------|-------------------------------|----------------------|
| Rechnung | `RE-JJJJ-NNN` | ja |
| Abschlagsrechnung und Teilrechnung | `TR-JJJJ-NNN` | ja |
| Schlussrechnung | `SR-JJJJ-NNN` | ja |
| Stornorechnung | `ST-JJJJ-NNN` | ja |
| Angebot | `AN-JJJJ-NNN` | nein |
| Kostenvoranschlag | `KV-JJJJ-NNN` | nein |

Bei einer Abrechnung in Etappen bleibt das angenommene Angebot die Grundlage.
Abschlags- und Teilrechnungen teilen sich einen Nummernkreis. Eine Teilrechnung
erfasst abgeschlossene Leistungen, die in der Schlussrechnung entfallen.
Die Schlussrechnung weist bezahlte Abschläge mit Nettobetrag und Umsatzsteuer aus
und zieht sie vom Gesamtbetrag der verbleibenden Leistungen ab. Offene Abschläge
müssen zuvor bezahlt oder storniert werden. Ein Storno der Schlussrechnung öffnet
das Angebot für eine korrigierte Abrechnung.

Je Belegart gibt es einen eigenen, lückenlos fortlaufenden Nummernkreis, der jedes Jahr
neu beginnt oder über die Jahre fortläuft (Tabelle `document_number_series`). Eine Nummer
ist im ganzen System eindeutig: Billery vergibt keine Nummer, die ein Beleg schon trägt.

Unter Einstellungen → Dokumentvorlagen → Nummernkreise lassen sich je Belegart ändern:

- das Präfix (1 bis 10 Buchstaben, Ziffern, `-`, `_`);
- der Aufbau der Nummer, zum Beispiel `{präfix}-{jahr}-{nr:3}` (`RE-2026-007`) oder
  `{jahr}-{nr:4}` (`2026-0815`), mit genau einem Zähler;
- ob der Zähler jedes Jahr neu beginnt oder fortläuft (ein jährlich neuer Zähler braucht
  das Jahr in der Nummer);
- der nächste Zähler, um einen bisherigen Nummernkreis fortzusetzen (nur erhöhbar).

Eine Änderung gilt nur für Nummern, die danach vergeben werden; ausgestellte Belege
behalten ihre Nummer. Abgelehnt wird jede Änderung, durch die eine Nummer doppelt vergeben
werden könnte: ein Präfix oder Aufbau, den eine andere Belegart schon hat, ein niedrigerer
Zähler oder ein Aufbau, der eine bereits vergebene Nummer noch einmal ergäbe. Wer den
Nummernkreis ändert, hält den neuen Aufbau, den Zählerstand und das Datum der Änderung in
dieser Dokumentation fest.

### 2. Lebenszyklus einer Rechnung

1. **Entwurf** – frei änderbar und löschbar, noch **ohne** Rechnungsnummer. Ein
   gelöschter Entwurf hinterlässt daher keine Lücke im Nummernkreis.
2. **Ausstellen** – erst jetzt wird die nächste Nummer des Jahres des
   Rechnungsdatums vergeben. Vorher prüft das Programm die Pflichtangaben
   (Rechnungsdatum, Leistungsdatum, mindestens eine Position, Steuersätze 19 % / 7 %,
   Befreiungsgrund bzw. USt-IdNr. des Kunden bei steuerfreien bzw.
   Reverse-Charge-Rechnungen). Gleichzeitig werden das Rechnungsbild (HTML, aus dem
   das PDF erzeugt wird) sowie die Daten von Rechnungssteller und Kunde
   **eingefroren**. Schlägt einer dieser Schritte fehl, wird nichts ausgestellt
   und keine Nummer verbraucht.
3. **Unveränderbarkeit** – eine ausgestellte Rechnung kann weder geändert noch
   gelöscht noch neu gestaltet werden; das Programm lehnt jeden solchen Versuch ab.
   PDF und E-Rechnung werden immer aus den eingefrorenen Daten erzeugt; spätere
   Änderungen an Kunden, Firmendaten oder Vorlagen wirken sich nicht aus.
4. **Zahlungen** – jeder Zahlungseingang wird mit tatsächlichem Datum und Betrag
   erfasst; der Status (offen / teilweise bezahlt / bezahlt) ergibt sich daraus.
   Zahlungen werden nie gelöscht: eine Fehlbuchung wird durch eine Gegenbuchung
   mit negativem Betrag korrigiert.
5. **Korrektur** – eine fehlerhafte Rechnung wird storniert. Dabei entsteht eine
   **Stornorechnung** mit eigener Nummer, die auf die Originalrechnung verweist
   und deren Positionen, Steuersätze und Besteuerungsart übernimmt. Die
   Originalrechnung bleibt unverändert erhalten und erhält nur den Status
   „Storniert“. Die korrigierte Rechnung wird als neuer Entwurf angelegt und
   regulär ausgestellt.

### 3. Umsatzsteuer

- Jede Position trägt ihren Steuersatz (19 % oder 7 %); die Steuer wird je
  Steuersatz summiert und gerundet.
- Besteuerungsarten: Regelbesteuerung, Kleinunternehmer (§ 19 UStG, automatisch,
  wenn in den Firmendaten hinterlegt), Steuerschuldnerschaft des
  Leistungsempfängers (§ 13b UStG) und steuerfreie Leistungen (§ 4 UStG mit
  Angabe des Befreiungsgrunds). Der jeweils vorgeschriebene Hinweis wird auf die
  Rechnung gedruckt.
- Innergemeinschaftliche Lieferungen und Ausfuhren werden derzeit nicht
  unterstützt (Kunden haben kein Länderfeld).

### 4. Protokollierung

Jeder Schritt (Anlegen, Bearbeiten eines Entwurfs, Ausstellen, Zahlung,
Gegenbuchung, Storno, Mahnung, Versand per E-Mail) wird mit Zeitpunkt und Details im
Änderungsprotokoll des Belegs festgehalten (Tabelle `document_history`).
Zahlungserinnerungen und Mahnungen entstehen nur auf Klick aus einer
überfälligen Rechnung; sie werden beim Erstellen eingefroren (Brieftext,
Beträge, Anschriften, PDF) und können danach nicht geändert oder gelöscht
werden. Erstellen und Versand stehen im Protokoll der Mahnung und der
gemahnten Rechnung. Eine Mahnung ist kein Buchungsbeleg: Die Mahngebühr
ändert die Rechnung nicht, und im GoBD-Export erscheint die Mahnung nicht als
eigener Beleg, wohl aber im Protokoll der Rechnung. Beim
Versand per E-Mail sind das Empfänger, Betreff, das verwendete Mailkonto und die
Namen der Anhänge; der Text der E-Mail wird nicht gespeichert. Der Anhang ist
das PDF des Belegs, bei ausgestellten Rechnungen derselbe eingefrorene Stand wie
beim Herunterladen (bei vollständigen Daten mit eingebetteter XRechnung). Einträge ausgestellter Belege
werden nie geändert oder gelöscht. Die Desktop- und die selbst betriebene
Version kennen keine Benutzerkonten; ein ausführender Benutzer wird dort daher
nicht protokolliert.

In der SaaS-Version speichert jeder Eintrag zusätzlich den angemeldeten
Benutzer, der den Schritt ausgeführt hat; die Belegansicht zeigt seinen Namen
oder seine E-Mail-Adresse. Verwaltungsschritte eines Unternehmens (Einladen,
Annehmen und Zurückziehen von Einladungen, Rollenwechsel, Entfernen und
Verlassen von Mitgliedern, Anlegen und Schließen des Unternehmens) stehen mit
Zeitpunkt, ausführendem Benutzer und Betroffenem in einem eigenen Protokoll
(Einstellungen → Unternehmen & Konto → Team & Zugriff, für Inhaber und Administratoren).

**Übernommene Belege.** Ein Unternehmen kann mit dem Firmen-Export von einer
Billery-Installation in eine andere umziehen (Desktop, eigener Server, SaaS;
Einstellungen → Daten & Export). Die Übernahme ist nur in ein leeres
Unternehmen möglich. Belege behalten dabei Nummer, eingefrorenen Stand,
Zahlungen und ihr Änderungsprotokoll; nur die Adressen hochgeladener Logos im
eingefrorenen Stand werden auf den neuen Speicherort umgeschrieben. Jeder
übernommene Beleg erhält im Änderungsprotokoll den Eintrag „Aus
Firmen-Export übernommen“ mit der Billery-Version und dem Zeitpunkt des
Exports. Was vor diesem Eintrag steht, hat die frühere Installation
protokolliert: Billery kann nicht prüfen, ob eine Export-Datei unverändert aus
einer anderen Installation stammt (ihre Prüfsummen schützen nur vor
Beschädigung). Das Unternehmen bewahrt die Export-Datei daher auf und hält den
Umzug in Teil 2 fest.

Die Anwendung kann Protokolleinträge nur anlegen und lesen, nicht ändern; das
setzt die Datenbank über Berechtigungen durch. Das ist **kein**
manipulationssicheres Protokoll: Der Betreiber der Datenbank kann Einträge
technisch ändern. Die Einträge werden so lange aufbewahrt wie die Daten des
Unternehmens und mit ihnen gelöscht.

### 5. E-Rechnung

Für ausgestellte Rechnungen und Stornorechnungen erzeugt das Programm eine
XRechnung 3.0 (UBL). Sie wird aus den beim Ausstellen eingefrorenen Daten
gebildet und ist daher bei jedem Abruf identisch. Die Erzeugung wird
automatisiert gegen den offiziellen KoSIT-Validator geprüft.

Das PDF einer ausgestellten Rechnung oder Stornorechnung ist eine
ZUGFeRD-Rechnung (Profil XRECHNUNG): ein PDF/A-3 mit eingebetteten Schriften,
in das dieselbe XRechnung in CII-Syntax als Datei `xrechnung.xml` eingebettet
ist. Das eingebettete XML ist die E-Rechnung, die sichtbare Seite ihre lesbare
Fassung; beide werden aus denselben eingefrorenen Daten erzeugt, und ein
automatischer Test vergleicht XML, XRechnung und Seite bei jeder Änderung.
Fehlen Pflichtangaben der E-Rechnung (z. B. die E-Mail-Adresse des Kunden),
enthält das PDF kein XML; das Programm nennt die fehlenden Angaben.

### 6. Datenzugriff (§ 147 Abs. 6 AO)

Unter *Einstellungen → Daten & Export → GoBD-Export* wird für einen frei wählbaren
Zeitraum ein ZIP-Archiv erzeugt mit:

- `belege.csv`, `positionen.csv`, `zahlungen.csv`, `historie.csv`, `kunden.csv`
  (Semikolon-getrennt, UTF-8, Dezimalkomma, Datum `TT.MM.JJJJ`),
- `index.xml` mit der Tabellenbeschreibung nach dem GDPdU-Beschreibungsstandard
  (automatisiert gegen die DTD `gdpdu-01-09-2004.dtd` geprüft), über die
  Prüfsoftware die CSV-Dateien einliest,
- optional dem PDF und der XRechnung jedes Belegs.

Exportiert werden alle ausgestellten Rechnungen und Stornorechnungen, deren
Belegdatum im Zeitraum liegt.

Ein Export ist durch Betriebsgrenzen beschränkt, damit er den Server nicht
überlastet: standardmäßig höchstens 3 660 Tage, 10 000 Belege (5 000, wenn PDF und
XRechnung mit erzeugt werden), 1 GiB Archivgröße, 30 Minuten Laufzeit einschließlich
Übertragung, und je Firma wird zur selben Zeit nur ein Export erzeugt (auch wenn das
Programm auf mehreren Servern läuft; die Übertragung eines fertig erzeugten Exports
kann noch laufen, während der nächste beginnt).
Alle Tabellen und Belegdateien eines Exports geben **einen** Datenstand wieder: den
Stand zu Beginn des Exports. Was andere währenddessen erfassen (etwa eine Zahlung),
fehlt in diesem Export vollständig und steht im nächsten; Belege, Summen und
Zahlungen widersprechen sich also nie.
Wird eine Grenze überschritten, lehnt das Programm den Export mit einer Meldung ab;
es kürzt ihn **nie** stillschweigend. Bricht ein Export unterwegs ab (etwa bei
einem Verbindungsabbruch, weil das PDF eines Belegs nicht erzeugt werden kann, oder
weil das Archiv größer als die Grenze wird oder die Laufzeit überschreitet; das steht
erst beim Schreiben fest), ist die angekommene Datei kein lesbares ZIP-Archiv,
und das Programm speichert sie nicht; der Export ist dann zu wiederholen. In dem Fall ist der Zeitraum auf mehrere
Exporte aufzuteilen oder ohne PDF und XRechnung zu exportieren. Der Betreiber kann
die Grenzen anpassen (Variablen `EXPORT_*`, siehe
[`../reference/env-vars.md`](../reference/env-vars.md#gobd-export-limits)).

### 7. Speicherung

Alle Daten liegen in einer relationalen Datenbank (PostgreSQL oder, in der
Desktop-Version, eine H2-Datei im Anwendungsdatenverzeichnis). Kunden mit Belegen
können nicht gelöscht werden; die Datenbank verhindert das zusätzlich.

### 8. Datensicherung und Wiederherstellung (Desktop-Version)

Die Desktop-Version sichert Datenbank und hochgeladene Dateien selbst
(*Einstellungen → Daten & Export → Datensicherung*): beim Beenden des Programms (abschaltbar) und
auf Knopfdruck, in einen wählbaren Ordner, auf Wunsch mit Passwort verschlüsselt
(AES-256-GCM; das Passwort selbst speichert das Programm nicht, es wird nur zum
Wiederherstellen gebraucht). Aufbewahrt werden die neuesten Sicherungen bis zur eingestellten
Anzahl; andere Dateien im Ordner bleiben unberührt.

Eine **Wiederherstellung** setzt das Programm auf den Stand der Sicherung zurück.
Damit dabei keine aufbewahrungspflichtigen Daten verloren gehen:

- zählt das Programm vorher, wie viele Belege nach der Sicherung ausgestellt oder
  storniert, wie viele Zahlungen erfasst, wie viele Änderungen an Dokumenten
  gemacht und wie viele hochgeladene Dateien (Logos, Anhänge) neu angelegt oder
  geändert wurden; ist es mindestens eins, muss die Wiederherstellung ausdrücklich
  bestätigt werden;
- nimmt es nach dem Vormerken bis zum Neustart keine Änderungen mehr an (auch
  keine an den Sicherungseinstellungen und keine neue Sicherung), damit
  nichts unbemerkt verloren geht, und zählt beim Neustart erneut;
- übernimmt es die Zählerstände der Nummernkreise aus dem ersetzten Bestand, wo sie
  höher sind: eine Belegnummer wird nie doppelt vergeben. Die nach der Sicherung
  vergebenen Nummern bilden eine Lücke, die durch Sicherheitskopie und Protokoll
  belegt ist;
- sichert es unmittelbar vor der Wiederherstellung den bisherigen Stand
  (`billery-…-vor-wiederherstellung.zip`, verschlüsselt, wenn ein Passwort
  eingestellt ist). Diese Sicherheitskopien löscht das Programm **nie**
  automatisch; sie enthalten die nach der Sicherung erfassten Belege und sind wie
  diese aufzubewahren;
- protokolliert es jede Wiederherstellung fortlaufend in
  `wiederherstellungen.log` im Anwendungsdatenverzeichnis und im Sicherungsordner
  neben der Sicherheitskopie (Zeitpunkt,
  wiederhergestellte Sicherung, Ablageort der Sicherheitskopie, Zahl der
  betroffenen Belege, Zahlungen, Änderungen und Dateien). Das Programm schreibt nur Zeilen
  hinzu. Gezählt wird ab dem Zeitpunkt, zu dem die Sicherung gezogen wurde; er steht,
  zusammen mit Prüfsummen der gesicherten Datenbank und jeder gesicherten Datei mit einem Schlüssel dieser
  Installation signiert (der Schlüssel liegt weder in der Datenbank noch in einer
  Sicherung), in der Sicherung selbst. Fehlt die
  Signatur oder passt sie nicht, zählt das Programm alle vorhandenen Belege.

Gegen das Löschen dieser Dateien auf dem eigenen Rechner kann das Programm nichts
tun; sie sind wie die Belege aufzubewahren (Teil 2).

Eine Wiederherstellung ist für den Verlust oder die Beschädigung der Daten
gedacht, nicht zum Rückgängigmachen ausgestellter Rechnungen; dafür ist die
Stornorechnung vorgesehen (Abschnitt 2).

## Teil 2 – Vom Unternehmen festzuhalten

Diese Angaben hängen vom Betrieb ab und können nicht von der Software
vorgegeben werden. Bitte als Anhang zu dieser Dokumentation führen:

- Wer das Programm bedient und wer Rechnungen ausstellen darf.
- Installationsart (Desktop oder Server), Rechner bzw. Server, eingesetzte Version.
- Datensicherung: Was wird wie oft wohin gesichert (bei der Desktop-Version der
  gewählte Sicherungsordner, siehe Abschnitt 8), wo das Passwort einer
  verschlüsselten Sicherung verwahrt wird, wie die Wiederherstellung geprüft wird,
  und wo die Sicherheitskopien vor Wiederherstellungen und
  `wiederherstellungen.log` aufbewahrt werden.
- Zugriffsschutz: Wer hat Zugang zum Rechner bzw. Server und zur Datenbank.
  Direkte Änderungen an der Datenbank außerhalb des Programms sind nicht zulässig.
- Aufbewahrung: Rechnungen 8 Jahre (§ 147 Abs. 3 AO), Aufbewahrungsort der
  regelmäßigen GoBD-Exporte.
- Versand: Auf welchem Weg Rechnungen und E-Rechnungen an Kunden gehen (per
  E-Mail aus Billery über das eigene Mailkonto, Einstellungen → E-Mail-Versand →
  Absenderkonten, oder auf anderem Weg) und wo gesendete E-Rechnungen
  abgelegt werden. Billery bewahrt den Beleg selbst auf und protokolliert den
  Versand; eine Kopie der E-Mail gibt es nur im Postfach des Absenders (Option
  „Kopie an mich“).
- Bei Programmwechsel oder Updates: Datum und Version, Ergebnis des
  Funktionstests.

Diese Dokumentation ersetzt keine steuerliche Beratung; sie sollte mit der
Steuerberatung abgestimmt werden.
