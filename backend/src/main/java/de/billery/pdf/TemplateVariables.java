package de.billery.pdf;

import de.billery.data.CashDiscount;
import de.billery.data.Customer;
import de.billery.data.Invoice;
import de.billery.data.Owner;
import de.billery.document.DocumentDeadline;
import de.billery.tax.TaxTreatment;
import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * The {@code {{variables}}} of template blocks (German names such as {@code {{rechnungsnummer}}},
 * see {@code docs/reference/variables.md}): resolved from company, customer and document, unknown
 * ones removed, the result HTML-escaped for the XHTML. Out of {@link TemplateBasedPdfGenerator}
 * (#84); the SPA resolves the same names for its preview ({@code invoiceVariables.ts}).
 */
final class TemplateVariables {

  /** A placeholder with spaces inside the braces, e.g. {@code {{ firma }}}. */
  private static final Pattern VARIABLE_WITH_SPACES =
      Pattern.compile("\\{\\{\\s*([^{}]+?)\\s*\\}\\}");

  /** Placeholders left after substitution: unknown or misspelled variable names. */
  private static final Pattern UNRESOLVED_VARIABLE = Pattern.compile("\\{\\{[^{}]*\\}\\}");

  private TemplateVariables() {}

  /** Escapes {@code & < > "} for text inside the XHTML; {@code null} becomes empty. */
  static String escapeHtml(String s) {
    if (s == null) {
      return "";
    }
    return s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }

  /**
   * Replaces the {@code {{variable}}} placeholders in a plain-text block field and XML-escapes the
   * result. Every block field passes through here exactly once before it is appended to the HTML,
   * so neither template text nor customer/owner data can break the XHTML (e.g. "Müller & Söhne").
   */
  /**
   * The data every block can reference through {@code {{variables}}}. Any part may be {@code null}
   * (e.g. a template preview without customer); its variables then resolve to empty text.
   */
  record VariableContext(Owner owner, Customer customer, Invoice invoice) {}

  /**
   * Resolves the variables of a block field and HTML-escapes the result.
   *
   * @param text the field value as stored in the template
   * @param vars the document data
   * @return escaped text, ready to be inserted into the HTML
   */
  static String substitute(String text, VariableContext vars) {
    return escapeHtml(replace(text, vars));
  }

  /**
   * Resolves all known variables and removes unknown ones. A misspelled placeholder must never
   * appear on a document sent to a customer; the template editor warns about it instead.
   *
   * @param text the field value as stored in the template
   * @param vars the document data
   * @return the text with every {@code {{...}}} replaced (not escaped)
   */
  static String replace(String text, VariableContext vars) {
    if (text == null || !text.contains("{{")) {
      return text;
    }
    // `{{ firma }}` means `{{firma}}` (the editor accepts the spaces too).
    String normalized = VARIABLE_WITH_SPACES.matcher(text).replaceAll("{{$1}}");
    String result = replace(normalized, vars.owner(), vars.customer(), vars.invoice());
    return UNRESOLVED_VARIABLE.matcher(result).replaceAll("");
  }

  private static String replace(String text, Owner owner, Customer customer, Invoice invoice) {
    if (text == null || !text.contains("{{")) {
      return text;
    }

    String result = text;

    if (owner != null) {
      result = result.replace("{{firma}}", nullToEmpty(owner.getCompanyName()));
      result = result.replace("{{company_name}}", nullToEmpty(owner.getCompanyName()));
      result =
          result.replace(
              "{{adresse}}",
              streetLine(owner.getStreet(), owner.getHouseNumber())
                  + ", "
                  + owner.getPostalCode()
                  + " "
                  + owner.getCity());
      result =
          result.replace(
              "{{company_address}}",
              streetLine(owner.getStreet(), owner.getHouseNumber())
                  + ", "
                  + owner.getPostalCode()
                  + " "
                  + owner.getCity());
      result = result.replace("{{telefon}}", nullToEmpty(owner.getPhone()));
      result = result.replace("{{company_phone}}", nullToEmpty(owner.getPhone()));
      result = result.replace("{{email}}", nullToEmpty(owner.getEmail()));
      result = result.replace("{{company_email}}", nullToEmpty(owner.getEmail()));
      result = result.replace("{{website}}", nullToEmpty(owner.getUrl()));
      result = result.replace("{{company_website}}", nullToEmpty(owner.getUrl()));
      result = result.replace("{{ust_id}}", nullToEmpty(owner.getTaxId()));
      result = result.replace("{{company_tax_id}}", nullToEmpty(owner.getTaxId()));
    }

    if (customer != null) {
      // the company name of a company, "First Last" of a person (#119)
      result = result.replace("{{kunde}}", customer.getDisplayName());
      result = result.replace("{{client_name}}", customer.getDisplayName());
      result = result.replace("{{kunde_ansprechpartner}}", customer.getContactName());
      String street =
          customer.effectiveStreet() != null
              ? streetLine(customer.effectiveStreet(), customer.effectiveHouseNumber())
              : "";
      result = result.replace("{{kunde_strasse}}", street);
      result = result.replace("{{client_address}}", street);
      result =
          result.replace(
              "{{kunde_plz_ort}}",
              nullToEmpty(customer.effectivePostalCode())
                  + " "
                  + nullToEmpty(customer.effectiveCity()));
      result = result.replace("{{kunde_email}}", nullToEmpty(customer.getEmail()));
      result = result.replace("{{client_email}}", nullToEmpty(customer.getEmail()));
      result = result.replace("{{kunde_telefon}}", nullToEmpty(customer.getPhone()));
      result = result.replace("{{client_phone}}", nullToEmpty(customer.getPhone()));
    }

    if (invoice != null) {
      result =
          result.replace("{{rechnungsnummer}}", nullToEmpty(invoice.getFormattedInvoiceNumber()));
      result =
          result.replace("{{invoice_number}}", nullToEmpty(invoice.getFormattedInvoiceNumber()));
      result = result.replace("{{rechnungsdatum}}", GermanFormat.date(invoice.getInvoiceDate()));
      result = result.replace("{{invoice_date}}", GermanFormat.date(invoice.getInvoiceDate()));
      String dueDate = GermanFormat.date(DocumentDeadline.dueDate(invoice));
      result = result.replace("{{faelligkeitsdatum}}", dueDate);
      result = result.replace("{{due_date}}", dueDate);
      result =
          result.replace(
              "{{gueltig_bis}}", GermanFormat.date(DocumentDeadline.validUntil(invoice)));
      result = result.replace("{{leistungsdatum}}", GermanFormat.date(invoice.getWorkStartDate()));
      result =
          result.replace(
              "{{leistungszeitraum}}",
              GermanFormat.period(invoice.getWorkStartDate(), invoice.getWorkEndDate()));

      result = result.replace("{{netto}}", GermanFormat.money(invoice.getNetAmount()));
      result = result.replace("{{net_amount}}", GermanFormat.money(invoice.getNetAmount()));
      result = result.replace("{{steuersatz}}", String.format("%.1f", invoice.getTaxRate()));
      result = result.replace("{{tax_rate}}", String.format("%.1f", invoice.getTaxRate()));
      result = result.replace("{{steuer}}", GermanFormat.money(invoice.getTaxAmount()));
      result = result.replace("{{tax_amount}}", GermanFormat.money(invoice.getTaxAmount()));
      result = result.replace("{{betrag}}", GermanFormat.money(invoice.getGrossAmount()));
      result = result.replace("{{gross_amount}}", GermanFormat.money(invoice.getGrossAmount()));
      result = result.replace("{{rabatt}}", GermanFormat.money(BigDecimal.ZERO));
      result = result.replace("{{discount}}", GermanFormat.money(BigDecimal.ZERO));
      result = result.replace("{{waehrung}}", "EUR");
      result = result.replace("{{currency}}", "EUR");
      result = result.replace("{{notizen}}", nullToEmpty(invoice.getNotes()));
      result = result.replace("{{notes}}", nullToEmpty(invoice.getNotes()));
      if (TaxTreatment.parse(invoice.getTaxTreatment()) == TaxTreatment.SMALL_BUSINESS) {
        result =
            result.replace(
                "{{kleinunternehmer_hinweis}}",
                "Hinweis: Als Kleinunternehmer im Sinne von § 19 Abs. 1 UStG wird Umsatzsteuer nicht berechnet");
      } else {
        result = result.replace("{{kleinunternehmer_hinweis}}", "");
      }
      CashDiscount skonto = CashDiscount.forRender(invoice, customer, owner);
      result = result.replace("{{skonto_prozent}}", skonto != null ? skonto.formatPercent() : "");
      result =
          result.replace("{{skonto_tage}}", skonto != null ? String.valueOf(skonto.days()) : "");
      result =
          result.replace(
              "{{skonto_frist}}", skonto != null ? skonto.deadline(invoice.getInvoiceDate()) : "");
      result =
          result.replace(
              "{{skonto_hinweis}}", skonto != null ? skonto.notice(invoice.getInvoiceDate()) : "");
    }

    if (owner != null) {
      result = result.replace("{{bank_name}}", "");
      result = result.replace("{{iban}}", nullToEmpty(owner.getIban()));
      result = result.replace("{{bic}}", "");
      result =
          result.replace(
              "{{verwendungszweck}}",
              invoice != null ? nullToEmpty(invoice.getFormattedInvoiceNumber()) : "");
    }

    return result;
  }

  /** Street and number; a number of 0 means none (P.O. box, or a street line with its number). */
  private static String streetLine(String street, int houseNumber) {
    return houseNumber > 0 ? street + " " + houseNumber : String.valueOf(street);
  }

  private static String nullToEmpty(String value) {
    return value != null ? value : "";
  }
}
