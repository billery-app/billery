package de.billery.api.error;

/**
 * The messages for refused requests and for failures of the server or the services it depends on,
 * like {@link ErrorCode}. Which HTTP status each one answers with, and what a server failure means
 * for the operator, is in {@code docs/reference/error-responses.md}.
 */
public enum RequestErrorCode implements MessageCode {
  INVOICE_IBAN_CONFLICT("invoice.ibanConflict", "In allen Zahlungsblöcken dieselbe IBAN angeben."),
  INVOICE_IBAN_INVALID("invoice.ibanInvalid", "Im Zahlungsblock eine gültige IBAN angeben."),
  BILLING_SOURCE("billing.source", "Bitte ein angenommenes Angebot für die Abrechnung öffnen."),
  BILLING_LOCKED(
      "billing.locked", "Bitte diesen Auftrag über die Abrechnung im Angebot verwalten."),
  BILLING_DRAFT(
      "billing.draft", "Bitte den vorhandenen Abrechnungsentwurf ausstellen oder löschen."),
  BILLING_CLOSED(
      "billing.closed", "Bitte zuerst die Schlussrechnung stornieren oder deren Entwurf löschen."),
  BILLING_OPEN(
      "billing.open",
      "Vor der Schlussrechnung müssen alle Abschläge vollständig bezahlt oder storniert sein."),
  BILLING_INVALID(
      "billing.invalid", "Bitte Abrechnungsart, Betrag, Positionen und Datumsangaben prüfen."),
  BILLING_EXCESS(
      "billing.excess",
      "Der Betrag überschreitet die verbleibende Leistung oder den verfügbaren Steueranteil."),
  BILLING_REFUND(
      "billing.refund", "Bitte zuerst die Zahlungen auf stornierte Rechnungen rückbuchen."),
  BILLING_STALE("billing.stale", "Das Angebot hat sich geändert. Bitte erneut öffnen."),
  APP_WINDOW_ONLY("request.appWindowOnly", "Das geht nur im Fenster der Desktop-App."),
  CLONE_INPUT_INVALID(
      "request.cloneInputInvalid", "Die Angaben für die Kopie sind ungültig (Datum prüfen)."),
  PRICE_ADJUSTMENT_INVALID(
      "request.priceAdjustmentInvalid",
      "Die Preisanpassung braucht einen Prozentwert von −50 bis +100 und mindestens einen Artikel oder eine Leistung."),
  REVISION_REFUSED(
      "request.revisionRefused",
      "Eine neue Version gibt es nur für ein gesendetes, angenommenes oder abgelehntes Angebot oder einen Kostenvoranschlag."),
  CONVERSION_REFUSED(
      "request.conversionRefused",
      "Dieses Dokument kann nicht umgewandelt werden: nur ein angenommenes Angebot in eine Rechnung oder ein Kostenvoranschlag in ein Angebot."),
  DATABASE_UNAVAILABLE(
      "server.databaseUnavailable",
      "Die Datenbank ist gerade nicht erreichbar. Bitte gleich noch einmal versuchen."),
  FILTER_INVALID("request.filterInvalid", "Der Filter ist ungültig (Jahr, Zeitraum oder Status)."),
  ITEM_TYPE_UNKNOWN("request.itemTypeUnknown", "Unbekannte Positionsart: {type}."),
  QUANTITY_INVALID(
      "request.quantityInvalid",
      "Ungültige Menge {quantity}: höchstens 4 Nachkommastellen, 0 bis 99.999.999,9999."),
  METHOD_NOT_ALLOWED("request.methodNotAllowed", "Diese Aktion ist hier nicht möglich."),
  NOT_FOUND("request.notFound", "Das Angeforderte gibt es nicht."),
  NOT_FOUND_ARTICLE("notFound.article", "Diesen Artikel gibt es nicht (mehr)."),
  NOT_FOUND_CUSTOMER("notFound.customer", "Diesen Kunden gibt es nicht (mehr)."),
  NOT_FOUND_SNIPPET("notFound.snippet", "Diesen Textbaustein gibt es nicht (mehr)."),
  SNIPPET_INVALID(
      "request.snippetInvalid",
      "Bitte einen Namen (maximal 120 Zeichen), Text und mindestens einen Einsatzort angeben."),
  SNIPPET_VARIABLE(
      "request.snippetVariable",
      "Der Textbaustein enthält einen unbekannten oder unvollständigen Platzhalter."),
  NOT_FOUND_UNBILLED("notFound.unbilled", "Diesen offenen Posten gibt es nicht (mehr)."),
  UNBILLED_INVALID(
      "request.unbilledInvalid",
      "Ein offener Posten braucht eine Bezeichnung, eine gültige Menge (höchstens 4 Nachkommastellen), einen Preis ab 0 und, für eine Zeiterfassung, eine Leistung oder Bezeichnung."),
  UNBILLED_BILLED(
      "request.unbilledBilled",
      "Dieser Posten ist schon abgerechnet und lässt sich nicht mehr ändern oder löschen."),
  UNBILLED_NOT_AVAILABLE(
      "request.unbilledNotAvailable",
      "Der Posten „{name}“ ist schon abgerechnet oder seine Zeiterfassung läuft noch."),
  TIMER_NOT_RUNNING("request.timerNotRunning", "Für diesen Posten läuft keine Zeiterfassung."),
  NOT_FOUND_EQUIPMENT("notFound.equipment", "Diese Ausstattung gibt es nicht (mehr)."),
  NOT_FOUND_FEEDBACK("notFound.feedback", "Rückmeldungen sind hier nicht eingeschaltet."),
  NOT_FOUND_MAIL_ACCOUNT("notFound.mailAccount", "Dieses E-Mail-Konto gibt es nicht (mehr)."),
  NOT_FOUND_OWNER("notFound.owner", "Es sind noch keine Firmendaten angelegt."),
  NOT_FOUND_RECURRING_PLAN(
      "notFound.recurringPlan", "Diese wiederkehrende Rechnung gibt es nicht (mehr)."),
  NOT_FOUND_SERVICE("notFound.service", "Diese Leistung gibt es nicht (mehr)."),
  NOT_FOUND_PACKAGE("notFound.package", "Dieses Leistungspaket gibt es nicht (mehr)."),
  PACKAGE_INVALID(
      "request.packageInvalid",
      "Ein Leistungspaket braucht einen Namen (maximal 120 Zeichen) und 1 bis 100 Positionen: oben Artikel oder Leistungen, darunter auch Hinweise mit Text, Mengen mit höchstens 4 und Preise mit höchstens 2 Nachkommastellen ab 0."),
  PACKAGE_CATALOG_MISSING(
      "request.packageCatalogMissing",
      "Ein Artikel oder eine Leistung des Pakets ist nicht mehr im Katalog."),
  NOT_FOUND_TEMPLATE("notFound.template", "Diese Vorlage gibt es nicht (mehr)."),
  ORIGIN_UNTRUSTED(
      "request.originUntrusted",
      "Die Anfrage kommt nicht von Billery selbst und wurde abgewiesen."),
  PAGE_INVALID("request.pageInvalid", "Seite, Seitengröße oder Sortierung sind ungültig."),
  PERIOD_INVALID(
      "request.periodInvalid",
      "Der Zeitraum ist ungültig: Datum unlesbar, Ende vor Beginn oder zu lang."),
  PREVIEW_INCOMPLETE("request.previewIncomplete", "Für die Vorschau fehlt die Vorlage."),
  REQUEST_INVALID("request.invalid", "Die Anfrage ist ungültig."),
  SEARCH_EMPTY("request.searchEmpty", "Bitte einen Suchbegriff eingeben."),
  STATUS_MISSING("request.statusMissing", "Bitte einen Status angeben."),
  STATUS_UNSUPPORTED(
      "request.statusUnsupported", "Dieser Status kann für dieses Dokument nicht gesetzt werden."),
  STORAGE_REFUSED(
      "server.storageRefused",
      "Der Dateispeicher lehnt den Zugriff ab. Bitte dem Betreiber melden."),
  STORAGE_UNAVAILABLE(
      "server.storageUnavailable",
      "Der Dateispeicher ist gerade nicht erreichbar. Bitte gleich noch einmal versuchen."),
  SWITCH_MISSING(
      "request.switchMissing", "Bitte angeben, ob es an- oder ausgeschaltet werden soll."),
  TEMPLATE_DEFAULT_SCOPE(
      "request.templateDefaultScope",
      "Nur eine Firmenvorlage kann als Standard festgelegt werden."),
  TEMPLATE_SOURCE_MISSING(
      "request.templateSourceMissing", "Die Vorlage, von der kopiert werden soll, gibt es nicht."),
  UNEXPECTED(
      "server.unexpected",
      "Unerwarteter Fehler (Kennung {reference}). Bitte dem Betreiber mit dieser Kennung melden."),
  UNSUPPORTED_MEDIA_TYPE("request.mediaType", "Das Format der Anfrage wird nicht unterstützt.");

  private final String key;
  private final String text;

  RequestErrorCode(String key, String text) {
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
