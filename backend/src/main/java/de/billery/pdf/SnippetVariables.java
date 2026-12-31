package de.billery.pdf;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks snippet placeholders before storage. The PDF deliberately drops unknown names, so
 * rendering alone cannot validate a snippet. The editor's variableRegistry.spec.ts checks these
 * names against the picker, aliases, TemplateVariables and DunningRendering.
 */
public final class SnippetVariables {
  private static final Set<String> NAMES =
      Set.of(
          "firma",
          "adresse",
          "telefon",
          "email",
          "website",
          "ust_id",
          "kunde",
          "kunde_ansprechpartner",
          "kunde_strasse",
          "kunde_plz_ort",
          "kunde_email",
          "kunde_telefon",
          "rechnungsnummer",
          "rechnungsdatum",
          "faelligkeitsdatum",
          "skonto_prozent",
          "skonto_tage",
          "skonto_frist",
          "skonto_hinweis",
          "gueltig_bis",
          "leistungsdatum",
          "leistungszeitraum",
          "notizen",
          "kleinunternehmer_hinweis",
          "netto",
          "steuersatz",
          "steuer",
          "betrag",
          "rabatt",
          "waehrung",
          "bank_name",
          "iban",
          "bic",
          "verwendungszweck",
          "mahnstufe",
          "offener_betrag",
          "mahngebuehr",
          "bisherige_mahngebuehren",
          "mahnbetrag",
          "bezug_rechnungsnummer",
          "bezug_rechnungsdatum",
          "bezug_faelligkeitsdatum",
          "company_name",
          "company_address",
          "company_phone",
          "company_email",
          "company_website",
          "company_tax_id",
          "client_name",
          "client_address",
          "client_email",
          "client_phone",
          "invoice_number",
          "invoice_date",
          "due_date",
          "net_amount",
          "tax_rate",
          "tax_amount",
          "gross_amount",
          "discount",
          "currency",
          "notes");
  private static final Pattern TOKEN = Pattern.compile("\\{\\{([^{}]*)}}|\\{\\{|}}");

  private SnippetVariables() {}

  /** Accept ordinary prose and complete, recognised placeholders with optional spaces. */
  public static boolean valid(String text) {
    Matcher token = TOKEN.matcher(text);
    while (token.find()) {
      if (token.group(1) == null || !NAMES.contains(token.group(1).strip())) {
        return false;
      }
    }
    return true;
  }
}
